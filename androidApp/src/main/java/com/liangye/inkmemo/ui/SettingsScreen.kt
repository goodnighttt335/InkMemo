package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liangye.inkmemo.data.FontSizeOption
import com.liangye.inkmemo.data.InkMemoSettings
import com.liangye.inkmemo.data.WebDavConfig

private enum class SettingsPanel { WEB_DAV, NEW_LIMIT, FONT }

@Composable
fun SettingsScreen(
    settings: InkMemoSettings,
    webDavConfig: WebDavConfig,
    statusMessage: String?,
    onUpdateSettings: ((InkMemoSettings) -> InkMemoSettings) -> Unit,
    onSaveWebDavConfig: (WebDavConfig) -> Unit,
    onSync: () -> Unit,
    syncBusy: Boolean = false,
    syncMessage: String? = null,
    onImport: () -> Unit,
    onExportBackup: () -> Unit,
    backupBusy: Boolean = false,
    backupMessage: String? = null,
    onSelectTab: (MainTab) -> Unit,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)
    var panel by rememberSaveable { mutableStateOf<SettingsPanel?>(null) }
    var configError by remember { mutableStateOf<String?>(null) }
    fun closePanel() {
        panel = null
        configError = null
    }

    Column(Modifier.fillMaxSize().background(bg)) {
        EinkTopBar(
            title = "设置",
            bg = bg,
            right = { Text("S4 E-Ink Edition", fontSize = 12.sp, color = EinkPalette.InkMuted) },
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SettingsSectionBar("墨水屏显示与交互")
            SettingsSwitchRow("纯白高对比底色", settings.pureWhiteBg) {
                onUpdateSettings { it.copy(pureWhiteBg = !it.pureWhiteBg) }
            }
            SettingsSwitchRow("音量键翻面 / 评分", settings.volumeKeyStudy) {
                onUpdateSettings { it.copy(volumeKeyStudy = !it.volumeKeyStudy) }
            }
            SettingsRow("字号大小", "${FontSizeOption.fromScale(settings.fontScale).label} →") {
                panel = SettingsPanel.FONT
            }

            SettingsSectionBar("学习与同步")
            SettingsSwitchRow("翻面/拼对后自动朗读", settings.autoPronounce) {
                onUpdateSettings { it.copy(autoPronounce = !it.autoPronounce) }
            }
            SettingsSwitchRow("打乱学习顺序", settings.shuffle) {
                onUpdateSettings { it.copy(shuffle = !it.shuffle) }
            }
            SettingsRow("默认每日新卡目标", "${limitLabel(settings.dailyNewLimit)} →") {
                panel = SettingsPanel.NEW_LIMIT
            }
            SettingsRow(
                title = "WebDAV 云同步",
                value = if (webDavConfig.isConfigured) "坚果云 · 已配置" else "未配置 →",
                action = if (webDavConfig.isConfigured) {
                    {
                        EinkActionChip(
                            label = if (syncBusy) "同步中…" else "同步",
                            enabled = !syncBusy,
                            onClick = onSync,
                        )
                    }
                } else null,
                onClick = { panel = SettingsPanel.WEB_DAV },
            )

            SettingsSectionBar("数据与备份")
            SettingsRow("导入词库 / 音频包", "选择 →", onClick = onImport)
            SettingsRow(
                "导出完整备份",
                if (backupBusy) "导出中…" else "ZIP →",
                enabled = !backupBusy,
                onClick = onExportBackup,
            )
            listOfNotNull(backupMessage, syncMessage, statusMessage).forEach {
                Text(it, fontSize = EinkType.Secondary, color = EinkPalette.Ink, modifier = Modifier.padding(14.dp))
            }
        }
        EinkBottomNav(current = MainTab.SETTINGS, bg = bg, onSelect = onSelectTab)
    }

    when (panel) {
        SettingsPanel.WEB_DAV -> EinkDialog("坚果云 WebDAV", bg, ::closePanel) {
            WebDavForm(
                config = webDavConfig,
                syncBusy = syncBusy,
                error = configError,
                onSave = {
                    runCatching { onSaveWebDavConfig(it) }
                        .onSuccess { closePanel() }
                        .onFailure { error -> configError = error.message ?: "无法保存同步配置" }
                },
                onDismiss = ::closePanel,
            )
        }
        SettingsPanel.NEW_LIMIT -> EinkDialog("默认每日新卡目标", bg, ::closePanel) {
            var draft by rememberSaveable { mutableStateOf(settings.dailyNewLimit.toString()) }
            val limit = draft.toIntOrNull()
            EinkInput("每日新卡数（0 为不限）", draft, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) {
                if (it.isEmpty() || it.all(Char::isDigit) && it.toIntOrNull() != null) draft = it
            }
            EinkBlockButton("保存", solid = true, enabled = limit != null) {
                if (limit != null) onUpdateSettings { it.copy(dailyNewLimit = limit) }
                closePanel()
            }
            EinkBlockButton("取消", onClick = ::closePanel)
        }
        SettingsPanel.FONT -> EinkDialog("字号大小", bg, ::closePanel) {
            FontSizeOption.entries.forEach { option ->
                val selected = settings.fontScale == option.scale
                EinkBlockButton(option.label, trailing = if (selected) "当前" else null, solid = selected) {
                    onUpdateSettings { it.copy(fontScale = option.scale) }
                    closePanel()
                }
            }
            EinkBlockButton("取消", onClick = ::closePanel)
        }
        null -> Unit
    }
}

@Composable
private fun SettingsSectionBar(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.ExtraBold,
        color = EinkPalette.InkMuted,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
    HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .einkClickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = EinkType.Body, fontWeight = FontWeight.Bold, color = EinkPalette.Ink, modifier = Modifier.weight(1f))
        EinkActionChip(label = stateLabel(checked), solid = checked, onClick = onToggle)
    }
    HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)
}

@Composable
private fun SettingsRow(
    title: String,
    value: String,
    action: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.weight(1f).einkClickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = EinkType.Body, fontWeight = FontWeight.Bold, color = EinkPalette.Ink, modifier = Modifier.weight(1f))
            Text(value, fontSize = EinkType.Secondary, color = EinkPalette.InkSub)
        }
        if (action != null) {
            Row(Modifier.padding(end = 14.dp)) { action() }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)
}

@Composable
private fun WebDavForm(
    config: WebDavConfig,
    syncBusy: Boolean,
    error: String?,
    onSave: (WebDavConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var server by remember { mutableStateOf(config.serverUrl) }
    var username by remember { mutableStateOf(config.username) }
    var password by remember { mutableStateOf(config.password) }
    var folder by remember { mutableStateOf(config.remoteFolder) }

    EinkInput("服务器地址", server, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)) { server = it }
    EinkInput("账号", username, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false)) { username = it }
    EinkInput(
        "第三方应用密码",
        password,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
    ) { password = it }
    EinkInput("远端目录", folder) { folder = it }
    error?.let { Text(it, fontSize = EinkType.Secondary, color = EinkPalette.Ink) }
    EinkBlockButton("保存同步配置", solid = true, enabled = !syncBusy) {
        onSave(WebDavConfig(server, username, password, folder))
    }
    EinkBlockButton("取消", onClick = onDismiss)
}

private fun stateLabel(enabled: Boolean) = if (enabled) "已开启" else "已关闭"
private fun limitLabel(limit: Int) = if (limit == 0) "不限" else "$limit 张"

@Preview(showBackground = true, widthDp = 350, heightDp = 584, name = "S4 设置页")
@Composable
private fun SettingsScreenPreview() {
    SettingsScreen(
        settings = InkMemoSettings(),
        webDavConfig = WebDavConfig(),
        statusMessage = null,
        onUpdateSettings = {},
        onSaveWebDavConfig = {},
        onSync = {},
        onImport = {},
        onExportBackup = {},
        onSelectTab = {},
    )
}
