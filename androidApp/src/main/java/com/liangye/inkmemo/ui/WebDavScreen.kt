package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liangye.inkmemo.data.SyncProvider
import com.liangye.inkmemo.data.InkMemoSettings
import com.liangye.inkmemo.data.WebDavConfig

@Composable
internal fun WebDavScreen(
    settings: InkMemoSettings,
    webDavConfig: WebDavConfig,
    profile: (SyncProvider) -> WebDavConfig,
    syncBusy: Boolean,
    syncMessage: String?,
    onBack: () -> Unit,
    onSaveWebDavConfig: (WebDavConfig) -> Unit,
    onSyncLibrary: () -> Unit,
    onSyncAudio: () -> Unit,
    onClearSyncStatus: () -> Unit,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    var provider by remember { mutableStateOf(webDavConfig.provider) }
    val selected = remember(provider, webDavConfig) { profile(provider) }
    val s3 = provider == SyncProvider.S3
    var bucket by remember(selected) { mutableStateOf(selected.bucket) }
    var region by remember(selected) { mutableStateOf(selected.region) }
    var server by remember(selected) { mutableStateOf(selected.serverUrl) }
    var username by remember(selected) { mutableStateOf(selected.username) }
    var password by remember(selected) { mutableStateOf(selected.password) }
    var folder by remember(selected) { mutableStateOf(selected.remoteFolder) }
    var configError by remember { mutableStateOf<String?>(null) }
    var savedNotice by remember { mutableStateOf<String?>(null) }
    var confirmAudioSync by rememberSaveable { mutableStateOf(false) }

    val draft = WebDavConfig(server, username, password, folder, provider, bucket, region)
    val ready = draft == webDavConfig && webDavConfig.isConfigured
    if (confirmAudioSync) {
        EinkConfirmDialog(
            title = "同步离线音频包",
            body = "离线音频包体积较大，将从 $provider 下载或上传缺失录音文件，确定现在同步吗？",
            confirmLabel = "开始同步",
            bg = bg,
            onConfirm = onSyncAudio,
            onDismiss = { confirmAudioSync = false },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        EinkTopBar(
            title = "云同步 · $provider",
            bg = bg,
            left = {
                Text(
                    text = "← 设置",
                    fontSize = EinkType.Secondary,
                    fontWeight = FontWeight.Bold,
                    color = EinkPalette.Ink,
                    modifier = Modifier.einkClickable(onClick = onBack),
                )
            },
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EinkIndexCard(
                    borderWidth = 1.5.dp,
                    headerLeft = { Text("服务器与账号配置", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink) },
                    headerRight = { Text(if (ready) "已启用" else "请保存后同步", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = EinkPalette.InkMuted) },
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        EinkBlockButton(if (s3) "切换到 WebDAV" else "切换到 S3", solid = false, enabled = !syncBusy) {
                            provider = if (s3) SyncProvider.WebDAV else SyncProvider.S3
                            savedNotice = null
                            configError = null
                            onClearSyncStatus()
                        }
                        if (s3) {
                            EinkInput("桶名 Bucket", bucket) { bucket = it.trim(); configError = null }
                            EinkInput("区域 Region", region) { region = it.trim(); configError = null }
                        }
                        EinkInput(
                            if (s3) "HTTPS 端点（不含桶名）" else "服务器地址",
                            server,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                        ) { server = it; configError = null; savedNotice = null }
                        EinkInput(
                            if (s3) "Access Key ID" else "账号",
                            username,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
                        ) { username = it; configError = null; savedNotice = null }
                        EinkInput(
                            if (s3) "Secret Key" else "第三方应用密码",
                            password,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(),
                        ) { password = it; configError = null; savedNotice = null }
                        EinkInput("远端目录", folder) { folder = it; configError = null; savedNotice = null }
                        configError?.let { Text(it, fontSize = EinkType.Secondary, color = EinkPalette.Ink) }
                        if (ready) savedNotice?.let { Text(it, fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink) }
                        EinkBlockButton("保存并启用 $provider", solid = true, enabled = !syncBusy) {
                            runCatching { onSaveWebDavConfig(draft) }
                                .onSuccess { savedNotice = "同步配置已保存" }
                                .onFailure { error -> configError = error.message ?: "无法保存并启用 $provider" }
                        }
                    }
                }

                EinkIndexCard(
                    borderWidth = 1.5.dp,
                    headerLeft = { Text("分离同步操作", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = EinkPalette.Ink) },
                    headerRight = { Text("SYNC", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = EinkPalette.InkMuted) },
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        EinkBlockButton(
                            text = if (syncBusy) "同步中…" else "1. 同步词库与进度",
                            trailing = "秒级 →",
                            solid = true,
                            enabled = !syncBusy && ready,
                            onClick = onSyncLibrary,
                        )
                        EinkBlockButton(
                            text = "2. 同步离线音频包",
                            trailing = "需确认 →",
                            solid = false,
                            enabled = !syncBusy && ready,
                            onClick = { confirmAudioSync = true },
                        )
                    }
                }
            }

            syncMessage?.let { msg ->
                EinkToast(
                    message = msg,
                    busy = syncBusy,
                    onDismiss = onClearSyncStatus,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}
