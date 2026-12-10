package com.liangye.inkmemo.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import com.liangye.inkmemo.data.LibraryImport
import com.liangye.inkmemo.data.LibraryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun rememberImportPicker(library: LibraryStore, onStatus: (String) -> Unit): (Boolean) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importer = remember(context, library) { LibraryImport(context.applicationContext, library) }
    var localPicker by rememberSaveable { mutableStateOf(false) }
    var legacyOnly by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<Pair<Uri, String>?>(null) }

    fun runImport(uri: Uri) {
        if (importing) return
        localPicker = false
        importing = true
        onStatus("正在导入…")
        val jsonOnly = legacyOnly
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { importer.import(uri, jsonOnly) }
                onStatus(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                onStatus("导入失败 · ${failure.localizedMessage ?: "无法读取文件"}")
            } finally {
                importing = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "所选文件"
            pendingImport = uri to name
        }
    }

    if (localPicker) {
        LocalImportPicker(
            legacyOnly = legacyOnly,
            onSelect = { file -> pendingImport = Uri.fromFile(file) to file.name },
            onDismiss = { localPicker = false },
        )
    }

    pendingImport?.let { (uri, name) ->
        EinkConfirmDialog(
            title = "确认导入文件",
            body = "确定要导入「$name」吗？导入后将合并或更新本地词库与进度。",
            confirmLabel = "确认导入",
            onConfirm = { runImport(uri) },
            onDismiss = { pendingImport = null },
        )
    }

    return { jsonOnly ->
        if (!importing) {
            legacyOnly = jsonOnly
            try {
                picker.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                localPicker = true
            }
        }
    }
}

@Composable
private fun LocalImportPicker(legacyOnly: Boolean, onSelect: (File) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    fun canBrowse(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
    var allowed by remember { mutableStateOf(canBrowse()) }
    var settingsMissing by remember { mutableStateOf(false) }
    val requestRead = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = canBrowse() }
    val requestAll = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { allowed = canBrowse() }

    val root = remember { Environment.getExternalStorageDirectory() }
    var directory by remember { mutableStateOf(File(root, Environment.DIRECTORY_DOWNLOADS)) }
    var entries by remember { mutableStateOf<List<File>?>(null) }
    var listedDirectory by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(directory, allowed, legacyOnly) {
        if (allowed) {
            entries = withContext(Dispatchers.IO) {
                directory.listFiles()?.filter { file ->
                    !file.isHidden && (file.isDirectory || file.isFile && LibraryImport.isImportable(file.name, legacyOnly))
                }?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            }
            listedDirectory = directory
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setWindowAnimations(0)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        val bg = EinkPalette.Paper
        val quickDirs = remember(root) {
            listOf(
                "Download" to File(root, Environment.DIRECTORY_DOWNLOADS),
                "Documents" to File(root, Environment.DIRECTORY_DOCUMENTS),
                "Cards" to File(root, "Cards"),
                "根目录" to root,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg),
        ) {
            EinkTopBar(
                title = "选择导入文件",
                bg = bg,
                left = {
                    Text(
                        text = "← 返回",
                        fontSize = EinkType.Secondary,
                        fontWeight = FontWeight.Bold,
                        color = EinkPalette.Ink,
                        modifier = Modifier.einkClickable(onClick = onDismiss),
                    )
                },
                right = {
                    if (directory != root) {
                        EinkActionChip(label = "↑ 上一级") {
                            directory = directory.parentFile ?: root
                        }
                    }
                },
            )

            if (!allowed) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        if (settingsMissing) "系统无法打开存储授权设置。"
                        else "授权后可浏览 Download 和其他共享目录。",
                        fontSize = EinkType.Body,
                        color = EinkPalette.InkSub,
                    )
                    EinkBlockButton("授权读取存储", solid = true) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            try {
                                requestAll.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                            } catch (_: ActivityNotFoundException) {
                                try {
                                    requestAll.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                } catch (_: ActivityNotFoundException) {
                                    settingsMissing = true
                                }
                            }
                        } else requestRead.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickDirs.forEach { (label, target) ->
                        val active = directory.absolutePath == target.absolutePath
                        EinkActionChip(label = label, solid = active) {
                            directory = if (target.exists() && target.isDirectory) target else root
                        }
                    }
                }

                Text(
                    text = directory.absolutePath,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = EinkPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(EinkShapes.Button)
                        .background(EinkPalette.PureWhite)
                        .border(1.5.dp, EinkPalette.Ink, EinkShapes.Button)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (listedDirectory != directory || entries.isNullOrEmpty()) {
                        item {
                            val message = when {
                                listedDirectory != directory -> "正在读取目录…"
                                entries == null -> "无法读取此目录"
                                legacyOnly -> "此目录没有 JSON 文件"
                                else -> "此目录没有可导入的文件"
                            }
                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                Text(message, fontSize = EinkType.Secondary, color = EinkPalette.InkSub)
                            }
                        }
                    } else {
                        items(entries.orEmpty(), key = { it.path }) { file ->
                            val isDirectory = file.isDirectory
                            val badge = if (isDirectory) "[DIR]" else when (file.extension.lowercase()) {
                                "apkg" -> "[APKG]"
                                "zip" -> "[ZIP]"
                                "json" -> "[JSON]"
                                "txt", "tsv", "csv" -> "[TXT]"
                                else -> "[FILE]"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(EinkShapes.SubCard)
                                    .background(EinkPalette.PureWhite)
                                    .border(1.5.dp, EinkPalette.Ink, EinkShapes.SubCard)
                                    .einkClickable {
                                        if (isDirectory) directory = file else onSelect(file)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = badge,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = EinkPalette.Ink,
                                )
                                Text(
                                    text = file.name,
                                    modifier = Modifier.weight(1f),
                                    fontSize = EinkType.Body,
                                    fontWeight = if (isDirectory) FontWeight.Bold else FontWeight.Medium,
                                    color = EinkPalette.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isDirectory) "→" else "导入",
                                    fontSize = EinkType.Secondary,
                                    fontWeight = FontWeight.Bold,
                                    color = EinkPalette.InkMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
