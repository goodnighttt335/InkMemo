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
import com.liangye.inkmemo.data.InkMemoSettings
import com.liangye.inkmemo.data.WebDavConfig

@Composable
internal fun WebDavScreen(
    settings: InkMemoSettings,
    webDavConfig: WebDavConfig,
    syncBusy: Boolean,
    syncMessage: String?,
    onBack: () -> Unit,
    onSaveWebDavConfig: (WebDavConfig) -> Unit,
    onSyncLibrary: () -> Unit,
    onSyncAudio: () -> Unit,
    onClearSyncStatus: () -> Unit,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    var server by remember(webDavConfig) { mutableStateOf(webDavConfig.serverUrl) }
    var username by remember(webDavConfig) { mutableStateOf(webDavConfig.username) }
    var password by remember(webDavConfig) { mutableStateOf(webDavConfig.password) }
    var folder by remember(webDavConfig) { mutableStateOf(webDavConfig.remoteFolder) }
    var configError by remember { mutableStateOf<String?>(null) }
    var savedNotice by remember { mutableStateOf<String?>(null) }
    var confirmAudioSync by rememberSaveable { mutableStateOf(false) }

    if (confirmAudioSync) {
        EinkConfirmDialog(
            title = "同步离线音频包",
            body = "离线音频包体积较大，将从 WebDAV 下载或上传缺失录音文件，确定现在同步吗？",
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
            title = "WebDAV 云同步",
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
                    headerRight = { Text(if (webDavConfig.isConfigured) "已配置" else "未配置", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = EinkPalette.InkMuted) },
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        EinkInput(
                            "服务器地址",
                            server,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                        ) { server = it; configError = null; savedNotice = null }
                        EinkInput(
                            "账号",
                            username,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
                        ) { username = it; configError = null; savedNotice = null }
                        EinkInput(
                            "第三方应用密码",
                            password,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(),
                        ) { password = it; configError = null; savedNotice = null }
                        EinkInput("远端目录", folder) { folder = it; configError = null; savedNotice = null }
                        configError?.let { Text(it, fontSize = EinkType.Secondary, color = EinkPalette.Ink) }
                        savedNotice?.let { Text(it, fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink) }
                        EinkBlockButton("保存同步配置", solid = true, enabled = !syncBusy) {
                            runCatching { onSaveWebDavConfig(WebDavConfig(server, username, password, folder)) }
                                .onSuccess { savedNotice = "同步配置已保存" }
                                .onFailure { error -> configError = error.message ?: "无法保存同步配置" }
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
                            enabled = !syncBusy,
                            onClick = onSyncLibrary,
                        )
                        EinkBlockButton(
                            text = "2. 同步离线音频包",
                            trailing = "需确认 →",
                            solid = false,
                            enabled = !syncBusy,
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
