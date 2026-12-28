package com.neondrive.player.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Bitmap
import android.graphics.Canvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class AppEntry(val label: String, val pkg: String, val icon: ImageBitmap)

@Composable
fun AppsPanel(
    onClose: () -> Unit,
    pickMode: Boolean = false,
    onPick: (String) -> Unit = {}
) {
    val ctx = LocalContext.current
    val apps by produceState<List<AppEntry>>(emptyList()) {
        value = withContext(Dispatchers.Default) {
            val pm = ctx.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            var found = pm.queryIntentActivities(intent, android.content.pm.PackageManager.MATCH_ALL)
            if (found.isEmpty()) {
                found = pm.getInstalledApplications(android.content.pm.PackageManager.GET_META_DATA)
                    .mapNotNull { ai ->
                        pm.getLaunchIntentForPackage(ai.packageName)?.let { li ->
                            android.content.pm.ResolveInfo().apply {
                                activityInfo = pm.getActivityInfo(li.component!!, 0)
                            }
                        }
                    }
            }
            found
                .filter { it.activityInfo.packageName != ctx.packageName }
                .distinctBy { it.activityInfo.packageName }
                .distinctBy { it.activityInfo.packageName }
                .map {
                    AppEntry(
                        it.loadLabel(pm).toString(),
                        it.activityInfo.packageName,
                        iconBitmap(it.loadIcon(pm))
                    )
                }
                .sortedBy { it.label.lowercase() }
        }
    }

    Box(
        Modifier.fillMaxSize()
            .background(Color(0xF5070912))
            .clickable(enabled = false) {}
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (pickMode) "Выберите приложение" else "Приложения", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                FilledTonalIconButton(
                    onClick = onClose,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color.White.copy(alpha = 0.1f),
                        contentColor = Color.White
                    )
                ) { Icon(Icons.Default.Close, contentDescription = "Закрыть") }
            }
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(88.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(apps, key = { it.pkg }) { app ->
                    Column(
                        Modifier.padding(4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (pickMode) {
                                    onPick(app.pkg)
                                } else {
                                    ctx.packageManager.getLaunchIntentForPackage(app.pkg)?.let {
                                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        ctx.startActivity(it)
                                    }
                                }
                                onClose()
                            }
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(app.icon, contentDescription = app.label, modifier = Modifier.size(52.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(app.label, color = Color.White, fontSize = 11.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

internal fun iconBitmap(d: android.graphics.drawable.Drawable): ImageBitmap {
    val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    d.setBounds(0, 0, 96, 96)
    d.draw(c)
    return bmp.asImageBitmap()
}

internal fun appLabelIcon(ctx: android.content.Context, pkg: String): Pair<String, ImageBitmap>? =
    runCatching {
        val pm = ctx.packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        pm.getApplicationLabel(info).toString() to iconBitmap(pm.getApplicationIcon(info))
    }.getOrNull()
