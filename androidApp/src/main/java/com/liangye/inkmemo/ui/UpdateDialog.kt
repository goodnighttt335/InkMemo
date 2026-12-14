package com.liangye.inkmemo.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.liangye.inkmemo.BuildConfig
import com.liangye.inkmemo.data.ReleaseUpdate
import kotlinx.coroutines.*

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
    LaunchedEffect(manual, revision) {
        if (started && !manual && release == null) return@LaunchedEffect
        started = true
        busy = true
        message = "正在检查 GitHub Releases…"
        try {
            val raw = withContext(Dispatchers.IO) { ReleaseUpdate.latest() }
            val next = ReleaseUpdate.parse(raw)
            prefs.edit().putString("policy", raw).apply()
            release = next.takeIf { it.code > BuildConfig.VERSION_CODE }
            message = if (release == null) "已是最新版" else "下载后将校验文件和签名。"
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = "无法取得更新信息，请检查网络或稍后重试。"
        } finally { busy = false }
    }
    val update = release
    val forced = update?.required(BuildConfig.VERSION_CODE) == true
    if (!manual && update == null) return
    val dismiss = { if (!forced && !busy) { release = null; close() } }
    EinkDialog(if (forced) "必须更新才能继续" else "软件更新", EinkPalette.PureWhite, dismiss) {
        Text("当前版本 ${BuildConfig.VERSION_NAME}" + (update?.let { " → ${it.tag}" } ?: ""))
        Text(message)
        if (!update?.notes.isNullOrBlank()) Text(update.notes)
        if (update != null) {
            EinkBlockButton("下载并安装", solid = true, enabled = !busy) {
                busy = true
                scope.launch {
                    try {
                        if (!context.packageManager.canRequestPackageInstalls()) {
                            message = "允许安装后请返回，再点下载并安装。"
                            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                        } else {
                            message = "正在下载并校验…"
                            val file = withContext(Dispatchers.IO) { update.download(context) }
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
                    } finally { busy = false }
                }
            }
        }
        EinkBlockButton("重新检查", enabled = !busy) { revision++ }
        if (!forced) EinkBlockButton("关闭", enabled = !busy) { dismiss() }
    }
}
