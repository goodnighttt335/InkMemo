package com.liangye.inkmemo.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.liangye.inkmemo.BuildConfig
import com.liangye.inkmemo.data.ReleaseUpdate
import kotlinx.coroutines.*
import java.util.Locale

@Composable
internal fun UpdateDialog(manual: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("updates", 0) }
    var release by remember {
        mutableStateOf(runCatching { ReleaseUpdate.parse(prefs.getString("policy", "")!!) }.getOrNull()
            ?.takeIf { it.required(BuildConfig.VERSION_CODE) })
    }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Pair<Long, Long?>?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(manual, revision) {
        if (started && !manual && release == null) return@LaunchedEffect
        started = true
        busy = true
        message = "正在检查 GitHub Releases…"
        try {
            val raw = withContext(Dispatchers.IO) { ReleaseUpdate.latest() }
            val next = ReleaseUpdate.parse(raw)
            prefs.edit().putString("policy", raw).apply()
            val dismissedCode = prefs.getInt("dismissed_version", 0)
            release = next.takeIf { it.shouldShow(manual, BuildConfig.VERSION_CODE, dismissedCode) }
            message = if (next.code <= BuildConfig.VERSION_CODE) "已是最新版" else "下载后将校验文件和签名。"
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = "无法取得更新信息，请检查网络或稍后重试。"
        } finally { busy = false }
    }
    val update = release
    val forced = update?.required(BuildConfig.VERSION_CODE) == true
    if (!manual && update == null) return
    val dismiss = {
        if (!forced) {
            downloadJob?.cancel()
            downloadJob = null
            downloadProgress = null
            update?.let { prefs.edit().putInt("dismissed_version", it.code).apply() }
            release = null
            close()
        }
    }
    EinkDialog(if (forced) "必须更新才能继续" else "软件更新", EinkPalette.PureWhite, dismiss) {
        Text("当前版本 ${BuildConfig.VERSION_NAME}" + (update?.let { " → ${it.tag}" } ?: ""))
        Text(message)
        if (!update?.notes.isNullOrBlank()) Text(update.notes)
        downloadProgress?.let { (downloaded, total) ->
            SegmentedProgressBar(downloaded, total)
        }
        if (update != null) {
            EinkBlockButton("下载并安装", solid = true, enabled = !busy) {
                busy = true
                downloadJob = scope.launch {
                    try {
                        if (!context.packageManager.canRequestPackageInstalls()) {
                            message = "允许安装后请返回，再点下载并安装。"
                            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                        } else {
                            message = "正在下载并校验…"
                            downloadProgress = 0L to null
                            var lastUiAt = 0L
                            var lastSegment = -1
                            val file = withContext(Dispatchers.IO) {
                                update.download(context) { downloaded, total ->
                                    val now = System.currentTimeMillis()
                                    val segment = if (total != null && total > 0L) {
                                        ((downloaded.toFloat() / total.toFloat()) * 16).toInt()
                                    } else -1
                                    val done = total != null && downloaded >= total
                                    if (done || segment != lastSegment || now - lastUiAt >= 150L) {
                                        lastUiAt = now
                                        lastSegment = segment
                                        downloadProgress = downloaded to total
                                    }
                                }
                            }
                            val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
                            context.startActivity(Intent(Intent.ACTION_VIEW)
                                .setDataAndType(uri, "application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            message = "请在系统安装器中确认更新。"
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        message = e.message?.takeIf { it.startsWith("签名不一致") } ?: "下载、校验或启动安装失败，请重试。"
                    } finally {
                        busy = false
                        downloadProgress = null
                        downloadJob = null
                    }
                }
            }
        }
        EinkBlockButton("重新检查", enabled = !busy) { revision++ }
        if (!forced) EinkBlockButton("关闭", onClick = dismiss)
    }
}

@Composable
private fun SegmentedProgressBar(downloaded: Long, total: Long?) {
    val segments = 16
    val knownTotal = total?.takeIf { it > 0L }
    val fraction = knownTotal?.let { (downloaded.toFloat() / it.toFloat()).coerceIn(0f, 1f) }
    val filled = fraction?.let { (it * segments).toInt().coerceIn(0, segments) }
    val active = ((downloaded / (256 * 1024)) % segments).toInt()
    val label = if (knownTotal != null && fraction != null) {
        "${(fraction * 100).toInt().coerceIn(0, 100)}%  ${formatMb(downloaded)} / ${formatMb(knownTotal)}"
    } else {
        "已下载 ${formatMb(downloaded)}"
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth()) {
            for (i in 0 until segments) {
                val lit = if (filled != null) i < filled else (i - active + segments) % segments < 3
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                        .border(1.5.dp, EinkPalette.Ink)
                        .background(if (lit) EinkPalette.Ink else EinkPalette.PureWhite),
                )
            }
        }
        Text(
            text = label,
            fontSize = EinkType.Secondary,
            fontWeight = FontWeight.Bold,
            color = EinkPalette.Ink,
        )
    }
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L) / (1024f * 1024f))
