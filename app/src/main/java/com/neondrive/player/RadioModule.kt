package com.neondrive.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel

/**
 * Controls the Topway/Teyes FM radio module through its stock command service.
 * No internet audio: tuning goes to the hardware tuner via binder transaction.
 */
object RadioModule {
    private const val RADIO_PKG = "com.tw.radio"
    private const val SVC_PKG = "com.tw.service.xt"
    private const val SVC_CLASS = "com.tw.service.xt.CommandService"
    private const val ACTION = "com.tw.service.xt.CommandService.Bind"
    private const val DESCRIPTOR = "com.tw.service.xt.aidl.ITWCommandAidl"

    private const val TX_MEDIA_PLAY = 57
    private const val TX_MEDIA_PAUSE = 58
    private const val TX_RADIO_NEXT = 11
    private const val TX_RADIO_PREVIOUS = 12
    private const val TX_RADIO_SEEK_UP = 13
    private const val TX_RADIO_TUNE = 15

    private var binder: IBinder? = null
    private var binding = false
    private var pending: Pair<Int, Int?>? = null
    private var appCtx: Context? = null

    fun hasModule(ctx: Context): Boolean =
        hasPkg(ctx, RADIO_PKG) || hasPkg(ctx, SVC_PKG)

    fun hasRadioApp(ctx: Context): Boolean = hasPkg(ctx, RADIO_PKG)

    private fun hasPkg(ctx: Context, pkg: String): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    fun openRadio(ctx: Context): Boolean {
        val intent = ctx.packageManager.getLaunchIntentForPackage(RADIO_PKG) ?: return false
        return runCatching {
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    private fun transact(b: IBinder, tx: Int, value: Int?): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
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

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binding = false
            binder = service
            val p = pending
            pending = null
            if (service != null && p != null) transact(service, p.first, p.second)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
        }
    }

    private fun bind(ctx: Context): Boolean {
        if (binding) return true
        binding = true
        val intent = Intent(ACTION).setClassName(SVC_PKG, SVC_CLASS)
        val ok = runCatching {
            ctx.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!ok) binding = false
        return ok
    }

    private fun send(ctx: Context, tx: Int, value: Int? = null): Boolean {
        val app = ctx.applicationContext
        appCtx = app
        if (!hasModule(ctx)) return false
        val b = binder
        if (b != null && b.isBinderAlive) return transact(b, tx, value)
        pending = tx to value
        return bind(app)
    }

    fun play(ctx: Context): Boolean {
        if (!send(ctx, TX_MEDIA_PLAY)) return openRadio(ctx)
        return true
    }

    fun pause(ctx: Context): Boolean =
        send(ctx, TX_MEDIA_PAUSE) || openRadio(ctx)

    fun search(ctx: Context): Boolean =
        send(ctx, TX_RADIO_SEEK_UP) || openRadio(ctx)

    fun next(ctx: Context): Boolean =
        send(ctx, TX_RADIO_NEXT) || openRadio(ctx)

    fun previous(ctx: Context): Boolean =
        send(ctx, TX_RADIO_PREVIOUS) || openRadio(ctx)

    fun tune(ctx: Context, freqMhz: Double): Boolean {
        val units = (freqMhz * 100.0 + 0.5).toInt() // 10 kHz tuner units, e.g. 87.50 -> 8750
        return send(ctx, TX_RADIO_TUNE, units) || openRadio(ctx)
    }
}
