package com.neondrive.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioManager
import android.os.IBinder
import android.os.Parcel
import android.view.KeyEvent

/**
 * Hardware FM radio control for common Android head units (no internet audio).
 *
 * Supported directly:
 *  - FYT / SYU (com.syu.radio + com.syu.ms toolkit binder), e.g. UIS8581A / 7862 units;
 *    tuning, seek, next/prev and source/mute go straight to the MCU, without opening the stock UI.
 *  - Topway / Teyes (com.tw.radio via com.tw.service.xt CommandService).
 *  - Any other stock radio app: opens it and sends system media keys.
 */
object RadioModule {
    /* ---------------- Topway / Teyes ---------------- */
    private const val TW_RADIO_PKG = "com.tw.radio"
    private const val TW_SVC_PKG = "com.tw.service.xt"
    private const val TW_SVC_CLASS = "com.tw.service.xt.CommandService"
    private const val TW_ACTION = "com.tw.service.xt.CommandService.Bind"
    private const val TW_DESCRIPTOR = "com.tw.service.xt.aidl.ITWCommandAidl"

    private const val TX_MEDIA_PLAY = 57
    private const val TX_MEDIA_PAUSE = 58
    private const val TX_RADIO_NEXT = 11
    private const val TX_RADIO_PREVIOUS = 12
    private const val TX_RADIO_SEEK_UP = 13
    private const val TX_RADIO_TUNE = 15

    private var twBinder: IBinder? = null
    private var twBinding = false
    private var twPending: Pair<Int, Int?>? = null

    /* ---------------- FYT / SYU ---------------- */
    private const val SYU_RADIO_PKG = "com.syu.radio"
    private const val SYU_CARRADIO_PKG = "com.syu.carradio"
    private const val SYU_MS_PKG = "com.syu.ms"
    private const val SYU_TOOLKIT_ACTION = "com.syu.ms.toolkit"
    private const val SYU_TOOLKIT_DESCRIPTOR = "com.syu.ipc.IRemoteToolkit"
    private const val SYU_MODULE_DESCRIPTOR = "com.syu.ipc.IRemoteModule"

    private const val MODULE_MAIN = 0
    private const val MODULE_RADIO = 1
    private const val MODULE_SOUND = 4

    private const val RADIO_CMD_NEXT_CHANNEL = 0
    private const val RADIO_CMD_PREV_CHANNEL = 1
    private const val RADIO_CMD_SEEK_UP = 5
    private const val RADIO_CMD_SEEK_DOWN = 6
    private const val RADIO_CMD_BAND = 11
    private const val RADIO_CMD_FREQ = 13
    private const val BAND_FM = -3
    private const val MAIN_CMD_APP_ID = 0
    private const val APP_ID_RADIO = 1
    private const val APP_ID_CAR_RADIO = 11
    private const val SOUND_CMD_VOL = 0
    private const val VOL_MUTE = -3
    private const val VOL_UNMUTE = -4

    private var syuBinding = false
    private var syuToolkit: IBinder? = null
    private var syuMain: IBinder? = null
    private var syuRadio: IBinder? = null
    private var syuSound: IBinder? = null
    private var syuPending: (() -> Unit)? = null
    private var syuConnectedOnce = false

    private enum class Kind { FYT, TW, GENERIC, NONE }

    private fun detectKind(ctx: Context): Kind {
        if (hasPkg(ctx, SYU_MS_PKG)) return Kind.FYT
        if (hasPkg(ctx, TW_SVC_PKG) || hasPkg(ctx, TW_RADIO_PKG)) return Kind.TW
        if (genericRadioPkg(ctx) != null) return Kind.GENERIC
        return Kind.NONE
    }

    private fun hasPkg(ctx: Context, pkg: String): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    private fun isSyu(ctx: Context): Boolean =
        hasPkg(ctx, SYU_RADIO_PKG) || hasPkg(ctx, SYU_MS_PKG) || hasPkg(ctx, SYU_CARRADIO_PKG)

    private fun isTw(ctx: Context): Boolean =
        hasPkg(ctx, TW_RADIO_PKG) || hasPkg(ctx, TW_SVC_PKG)

    fun hasModule(ctx: Context): Boolean =
        detectKind(ctx) != Kind.NONE

    /** True when a frequency can be tuned directly in the MCU (not just media keys). */
    fun tunesDirectly(ctx: Context): Boolean = detectKind(ctx) == Kind.FYT || detectKind(ctx) == Kind.TW

    /* ================= FYT / SYU binder ================= */

    private fun getRemoteModule(toolkit: IBinder, module: Int): IBinder? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(SYU_TOOLKIT_DESCRIPTOR)
            data.writeInt(module)
            toolkit.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)
            reply.readException()
            reply.readStrongBinder()
        } catch (_: Throwable) {
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun syuCmd(module: IBinder?, code: Int, ints: IntArray? = null): Boolean {
        if (module == null) return false
        val data = Parcel.obtain()
        return try {
            data.writeInterfaceToken(SYU_MODULE_DESCRIPTOR)
            data.writeInt(code)
            data.writeIntArray(ints)
            data.writeFloatArray(null)
            data.writeStringArray(null)
            module.transact(IBinder.FIRST_CALL_TRANSACTION, data, null, IBinder.FLAG_ONEWAY)
            true
        } catch (_: Throwable) {
            false
        } finally {
            data.recycle()
        }
    }

    private val syuConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            syuBinding = false
            syuToolkit = service
            if (service != null && service.isBinderAlive) {
                syuMain = getRemoteModule(service, MODULE_MAIN)
                syuRadio = getRemoteModule(service, MODULE_RADIO)
                syuSound = getRemoteModule(service, MODULE_SOUND)
            }
            syuConnectedOnce = syuRadio != null || syuMain != null
            val pending = syuPending
            syuPending = null
            if (syuConnectedOnce) runCatching { pending?.invoke() }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            syuToolkit = null
            syuMain = null
            syuRadio = null
            syuSound = null
        }
    }

    private fun syuBind(ctx: Context): Boolean {
        val app = ctx.applicationContext
        if (syuConnectedOnce && (syuRadio?.isBinderAlive == true || syuMain?.isBinderAlive == true)) return true
        if (syuBinding) return true
        if (!hasPkg(ctx, SYU_MS_PKG)) return false
        syuBinding = true
        val intent = Intent(SYU_TOOLKIT_ACTION).setPackage(SYU_MS_PKG)
            .setClassName(SYU_MS_PKG, "app.ToolkitService")
        val ok = runCatching {
            app.bindService(intent, syuConnection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!ok) syuBinding = false
        return ok
    }

    private fun syuRun(ctx: Context, action: () -> Unit): Boolean {
        if (syuRadio?.isBinderAlive == true || syuMain?.isBinderAlive == true) {
            action()
            return true
        }
        syuPending = action
        if (syuBind(ctx)) return true
        syuPending = null
        return false
    }

    private fun syuEnsureSource() {
        // Some FYT builds use 11 (UNISOC / 7862), older ones 1. Both are accepted; unmute SOUND.
        syuCmd(syuMain, MAIN_CMD_APP_ID, intArrayOf(APP_ID_CAR_RADIO))
        syuCmd(syuMain, MAIN_CMD_APP_ID, intArrayOf(APP_ID_RADIO))
        syuCmd(syuSound, SOUND_CMD_VOL, intArrayOf(VOL_UNMUTE))
    }

    private fun syuDeepLinkTune(ctx: Context, rawFreq: Int): Boolean {
        val uri = android.net.Uri.parse("radio://tune?freq=$rawFreq")
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, uri).setComponent(ComponentName(SYU_RADIO_PKG, "com.syu.radio.act.ActRadio")),
            Intent(Intent.ACTION_VIEW, uri).setPackage(SYU_RADIO_PKG),
            Intent(Intent.ACTION_VIEW, uri).setPackage(SYU_CARRADIO_PKG)
        )
        for (intent in candidates) {
            val ok = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    /* ================= Topway / Teyes ================= */

    private fun twTransact(b: IBinder, tx: Int, value: Int?): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(TW_DESCRIPTOR)
            if (value != null) data.writeInt(value)
            b.transact(tx, data, reply, 0)
            reply.readException()
            true
        } catch (_: Throwable) {
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private val twConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            twBinding = false
            twBinder = service
            val p = twPending
            twPending = null
            if (service != null && p != null) twTransact(service, p.first, p.second)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            twBinder = null
        }
    }

    private fun twBind(ctx: Context): Boolean {
        if (twBinding) return true
        twBinding = true
        val intent = Intent(TW_ACTION).setClassName(TW_SVC_PKG, TW_SVC_CLASS)
        val ok = runCatching {
            ctx.applicationContext.bindService(intent, twConnection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!ok) twBinding = false
        return ok
    }

    private fun twSend(ctx: Context, tx: Int, value: Int? = null): Boolean {
        if (detectKind(ctx) != Kind.TW) return false
        val b = twBinder
        if (b != null && b.isBinderAlive) return twTransact(b, tx, value)
        twPending = tx to value
        return twBind(ctx)
    }

    /* ================= generic fallback ================= */

    private fun dispatchMediaKey(ctx: Context, keyCode: Int): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            true
        }.getOrDefault(false)
    }

    private fun genericRadioPkg(ctx: Context): String? {
        val pm = ctx.packageManager
        val prefs = ctx.getSharedPreferences("neon", Context.MODE_PRIVATE)
        val saved = prefs.getString("radio_pkg", null)
        if (!saved.isNullOrBlank() && saved != ctx.packageName &&
            (saved.contains("radio", true) || saved.contains("fm") || saved.contains("тюнер")) &&
            !saved.contains("xradio", true) && !saved.contains("spotify", true) &&
            !saved.contains("youtube", true) && !saved.contains("music", true)
        ) {
            if (pm.getLaunchIntentForPackage(saved) != null) return saved
        }
        val known = listOf(
            "com.microntek.radio", "com.hcn.autoradio", "com.jancar.radio",
            "com.ts.radio", "com.mediatek.radio", "com.autochips.radio",
            "com.dofun.radio", "com.unisoc.radio", "com.syu.carradio"
        )
        for (pkg in known) {
            if (pkg != ctx.packageName && pm.getLaunchIntentForPackage(pkg) != null) return pkg
        }
        val apps = runCatching {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            )
        }.getOrDefault(emptyList())
        var best: String? = null
        var bestScore = 0
        for (ri in apps) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == ctx.packageName) continue
            val label = runCatching { ri.loadLabel(pm).toString().lowercase() }.getOrDefault("")
            val p = pkg.lowercase()
            if (p.contains("xradio") || p.contains("radio-browser") || p.contains("spotify") ||
                p.contains("music") || p.contains("youtube") || p.contains("deezer") || p.contains("soundcloud")
            ) continue
            if (label.contains("music") || label.contains("spotify") || label.contains("youtube") ||
                label.contains("телефон") || label.contains("погода")
            ) continue
            var score = 0
            if (p.contains("radio")) score += 40
            if (p.endsWith(".fm") || p.contains(".fm.")) score += 30
            if (label.contains("radio") || label.contains("радио")) score += 25
            if (label == "fm" || label.startsWith("fm ") || label.contains("fm-")) score += 20
            if (label.contains("fm")) score += 8
            if (label.contains("тюнер") || label.contains("tuner")) score += 15
            if (score > bestScore) { bestScore = score; best = pkg }
        }
        return if (bestScore >= 15) best else null
    }

    fun openRadio(ctx: Context): Boolean {
        val pkg = when {
            detectKind(ctx) == Kind.FYT && hasPkg(ctx, SYU_RADIO_PKG) -> SYU_RADIO_PKG
            detectKind(ctx) == Kind.FYT && hasPkg(ctx, SYU_CARRADIO_PKG) -> SYU_CARRADIO_PKG
            detectKind(ctx) == Kind.TW -> TW_RADIO_PKG
            else -> genericRadioPkg(ctx)
        } ?: return false
        val pm = ctx.packageManager
        val intents = mutableListOf<Intent>()
        if (pkg == SYU_RADIO_PKG) {
            intents += Intent().setClassName(SYU_RADIO_PKG, "com.syu.radio.Launch")
            intents += Intent().setClassName(SYU_RADIO_PKG, "com.syu.radio.act.ActRadio")
        }
        pm.getLaunchIntentForPackage(pkg)?.let { intents += it }
        intents += Intent(Intent.ACTION_MAIN).setPackage(pkg).addCategory(Intent.CATEGORY_LAUNCHER)
        for (intent in intents) {
            val ok = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    /* ================= public controls ================= */

    fun tune(ctx: Context, freqMhz: Double): Boolean {
        val units = (freqMhz * 100.0 + 0.5).toInt() // 87.50 -> 8750 (10 kHz units)
        if (detectKind(ctx) == Kind.FYT) {
            val ok = syuRun(ctx) {
                syuCmd(syuRadio, RADIO_CMD_BAND, intArrayOf(BAND_FM))
                syuEnsureSource()
                syuCmd(syuRadio, RADIO_CMD_FREQ, intArrayOf(1, units))
            }
            if (ok) return true
            return syuDeepLinkTune(ctx, units) || openRadio(ctx)
        }
        if (detectKind(ctx) == Kind.TW) {
            val ok = twSend(ctx, TX_RADIO_TUNE, units)
            if (ok) {
                twSend(ctx, TX_MEDIA_PLAY)
                return true
            }
            return openRadio(ctx)
        }
        // Unknown stock radio: open it when asked to tune; the carousel also sends NEXT/PREV.
        return openRadio(ctx)
    }

    fun play(ctx: Context, freqMhz: Double? = null): Boolean {
        if (detectKind(ctx) == Kind.FYT) {
            if (freqMhz != null) return tune(ctx, freqMhz)
            val ok = syuRun(ctx) { syuEnsureSource() }
            if (ok) return true
            return openRadio(ctx)
        }
        if (detectKind(ctx) == Kind.TW) {
            if (twSend(ctx, TX_MEDIA_PLAY)) return true
            if (freqMhz != null && twSend(ctx, TX_RADIO_TUNE, (freqMhz * 100.0 + 0.5).toInt())) return true
            return openRadio(ctx)
        }
        val launched = openRadio(ctx)
        dispatchMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY)
        return launched
    }

    fun pause(ctx: Context): Boolean {
        if (detectKind(ctx) == Kind.FYT) {
            val ok = syuRun(ctx) { syuCmd(syuSound, SOUND_CMD_VOL, intArrayOf(VOL_MUTE)) }
            if (ok) return true
        }
        if (detectKind(ctx) == Kind.TW) {
            if (twSend(ctx, TX_MEDIA_PAUSE)) return true
        }
        dispatchMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE)
        return true
    }

    fun search(ctx: Context): Boolean {
        if (detectKind(ctx) == Kind.FYT) {
            val ok = syuRun(ctx) {
                syuEnsureSource()
                syuCmd(syuRadio, RADIO_CMD_SEEK_UP)
            }
            if (ok) return true
        }
        if (detectKind(ctx) == Kind.TW) {
            if (twSend(ctx, TX_RADIO_SEEK_UP)) return true
        }
        dispatchMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT)
        return hasModule(ctx)
    }

    fun next(ctx: Context): Boolean {
        if (detectKind(ctx) == Kind.FYT) {
            val ok = syuRun(ctx) { syuCmd(syuRadio, RADIO_CMD_NEXT_CHANNEL) }
            if (ok) return true
        }
        if (detectKind(ctx) == Kind.TW) {
            if (twSend(ctx, TX_RADIO_NEXT)) return true
        }
        return dispatchMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    fun previous(ctx: Context): Boolean {
        if (detectKind(ctx) == Kind.FYT) {
            val ok = syuRun(ctx) { syuCmd(syuRadio, RADIO_CMD_PREV_CHANNEL) }
            if (ok) return true
        }
        if (detectKind(ctx) == Kind.TW) {
            if (twSend(ctx, TX_RADIO_PREVIOUS)) return true
        }
        return dispatchMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }
}
