package com.liangye.inkmemo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liangye.inkmemo.data.InkMemoSettings
import com.liangye.inkmemo.data.FontSizeOption
import com.liangye.inkmemo.data.WebDavConfig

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
    onImportLegacyJson: () -> Unit,
    onSelectTab: (MainTab) -> Unit,
) {
    val bg = EinkPalette.background(settings.pureWhiteBg)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        EinkTopBar(
            title = "设置",
            bg = bg,
            right = {
                Text("S4 E-Ink Edition", fontSize = EinkType.Secondary, color = EinkPalette.InkMuted)
            },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            SectionTitle("墨水屏显示与交互")
            SettingSwitchRow(
                title = "纯白高对比底色",
                subtitle = if (settings.pureWhiteBg) "当前：纯白 #FFFFFF" else "当前：纸感 #F6F5F0",
                checked = settings.pureWhiteBg,
                onToggle = { onUpdateSettings { it.copy(pureWhiteBg = !it.pureWhiteBg) } },
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("字号大小", fontSize = EinkType.Body, color = EinkPalette.Ink, modifier = Modifier.weight(1f))
                FontSizeOption.entries.forEach { option ->
                    EinkActionChip(label = option.label, solid = settings.fontScale == option.scale) {
                        onUpdateSettings { it.copy(fontScale = option.scale) }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)
            SettingSwitchRow(
                title = "音量键翻面 / 评分",
                subtitle = "音量下键翻面或评「记得」，音量上键评「重来」",
                checked = settings.volumeKeyStudy,
                onToggle = { onUpdateSettings { it.copy(volumeKeyStudy = !it.volumeKeyStudy) } },
            )

            SectionTitle("学习与队列")
            SettingSwitchRow(
                title = "翻面/拼对后自动朗读",
                subtitle = "关闭后仍可在学习页手动朗读",
                checked = settings.autoPronounce,
                onToggle = { onUpdateSettings { it.copy(autoPronounce = !it.autoPronounce) } },
            )
            SettingSwitchRow(
                title = "打乱学习顺序",
                subtitle = "先复习到期旧词再学新词；开启后在各阶段内打乱顺序，并从全部未学新词中随机抽取今日额度。",
                checked = settings.shuffle,
                onToggle = { onUpdateSettings { it.copy(shuffle = !it.shuffle) } },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("默认每日新卡目标", fontSize = EinkType.Body, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    EinkActionChip(label = "−5", onClick = {
                        onUpdateSettings { it.copy(dailyNewLimit = (it.dailyNewLimit - 5).coerceAtLeast(0)) }
                    })
                    Text(if (settings.dailyNewLimit == 0) "不限" else "${settings.dailyNewLimit} 张", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                    EinkActionChip(label = "+5", onClick = {
                        onUpdateSettings { it.copy(dailyNewLimit = it.dailyNewLimit + 5) }
                    })
                }
            }
            HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)

            SectionTitle("坚果云 WebDAV")
            WebDavSettingsForm(webDavConfig, onSaveWebDavConfig, onSync, syncBusy, syncMessage)
            HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)

            SectionTitle("数据迁移")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .einkClickable { onImportLegacyJson() }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("从旧版 Cards 导入 library.json", fontSize = EinkType.Body, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
                    Text("完整保留认词与默写复习进度", fontSize = EinkType.Secondary, color = EinkPalette.InkMuted, modifier = Modifier.padding(top = 2.dp))
                }
                Text("选择文件 →", fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
            }
            HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)

            if (statusMessage != null) {
                Text(
                    text = statusMessage,
                    fontSize = EinkType.Secondary,
                    color = EinkPalette.Ink,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        EinkBottomNav(current = MainTab.SETTINGS, bg = bg, onSelect = onSelectTab)
    }
}

@Composable
private fun WebDavSettingsForm(
    config: WebDavConfig,
    onSave: (WebDavConfig) -> Unit,
    onSync: () -> Unit,
    syncBusy: Boolean,
    syncMessage: String?,
) {
    var server by remember(config.serverUrl) { mutableStateOf(config.serverUrl) }
    var username by remember(config.username) { mutableStateOf(config.username) }
    var password by remember(config) { mutableStateOf(config.password) }
    var folder by remember(config.remoteFolder) { mutableStateOf(config.remoteFolder) }
    var message by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (config.isConfigured) {
            EinkBlockButton(if (syncBusy) "同步中…" else "立即同步", enabled = !syncBusy, onClick = onSync)
        }
        syncMessage?.let { Text(it, fontSize = EinkType.Secondary, color = EinkPalette.Ink) }
        WebDavField("服务器地址", server, KeyboardType.Uri) { server = it }
        WebDavField("账号", username, KeyboardType.Email) { username = it }
        WebDavField("第三方应用密码", password, KeyboardType.Password) { password = it }
        WebDavField("远端目录", folder, KeyboardType.Text) { folder = it }
        EinkBlockButton("保存同步配置", enabled = !syncBusy) {
            message = runCatching { onSave(WebDavConfig(server, username, password, folder)) }.fold(
                onSuccess = { "同步配置已保存" },
                onFailure = { it.message ?: "无法保存同步配置" },
            )
        }
        message?.let { Text(it, fontSize = EinkType.Secondary, color = EinkPalette.Ink) }
    }
}

@Composable
private fun WebDavField(label: String, value: String, keyboard: KeyboardType, onValueChange: (String) -> Unit) {
    Column {
        Text(label, fontSize = EinkType.Secondary, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = EinkPalette.Ink, fontSize = EinkType.Body),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
            cursorBrush = SolidColor(EinkPalette.Ink),
            visualTransformation = if (keyboard == KeyboardType.Password) PasswordVisualTransformation()
                else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).border(1.dp, EinkPalette.Ink).padding(10.dp),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = EinkType.Secondary,
        fontWeight = FontWeight.ExtraBold,
        color = EinkPalette.InkMuted,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
    HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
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
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = EinkType.Body, fontWeight = FontWeight.Bold, color = EinkPalette.Ink)
            Text(subtitle, fontSize = EinkType.Secondary, color = EinkPalette.InkMuted, modifier = Modifier.padding(top = 2.dp))
        }
        EinkActionChip(label = if (checked) "已开启" else "已关闭", solid = checked, onClick = onToggle)
    }
    HorizontalDivider(thickness = 1.dp, color = EinkPalette.LineLight)
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "设置页")
@Composable
private fun SettingsScreenPreview() {
    SettingsScreen(
        settings = InkMemoSettings(),
        webDavConfig = WebDavConfig(),
        statusMessage = null,
        onUpdateSettings = {},
        onSaveWebDavConfig = {},
        onSync = {},
        onImportLegacyJson = {},
        onSelectTab = {},
    )
}
