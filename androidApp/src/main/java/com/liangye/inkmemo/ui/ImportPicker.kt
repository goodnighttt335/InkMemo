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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
    fun select(uri: Uri) {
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
        if (uri != null) select(uri)
    }

    if (localPicker) {
        LocalImportPicker(legacyOnly = legacyOnly, onSelect = { select(Uri.fromFile(it)) }, onDismiss = { localPicker = false })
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
    Dialog(onDismissRequest = onDismiss) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setWindowAnimations(0)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        Column(
            Modifier.fillMaxWidth().background(EinkPalette.PureWhite).border(2.dp, EinkPalette.Ink).padding(12.dp),
        ) {
            Text("选择导入文件", fontWeight = FontWeight.ExtraBold, color = EinkPalette.Ink)
            if (!allowed) {
                Text(
                    if (settingsMissing) "系统无法打开存储授权设置。"
                    else "授权后可浏览 Download 和其他共享目录。",
                    modifier = Modifier.padding(vertical = 12.dp),
                    fontSize = EinkType.Secondary,
                    color = EinkPalette.InkSub,
                )
                EinkBlockButton("授权读取存储") {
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
            } else {
                Text(directory.absolutePath, fontSize = EinkType.Secondary, color = EinkPalette.InkSub, modifier = Modifier.padding(vertical = 8.dp))
                if (directory != root) {
                    EinkBlockButton("← 上级目录") { directory = directory.parentFile ?: root }
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    if (listedDirectory != directory || entries.isNullOrEmpty()) {
                        item {
                            val message = when {
                                listedDirectory != directory -> "正在读取目录…"
                                entries == null -> "无法读取此目录"
                                legacyOnly -> "此目录没有 JSON 文件"
                                else -> "此目录没有可导入的文件"
                            }
                            Text(message, fontSize = EinkType.Secondary, color = EinkPalette.InkSub, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    } else {
                        items(entries.orEmpty(), key = { it.path }) { file ->
                            val isDirectory = file.isDirectory
                            EinkBlockButton(file.name, trailing = if (isDirectory) "→" else null) {
                                if (isDirectory) directory = file else onSelect(file)
                            }
                            HorizontalDivider(color = EinkPalette.LineLight)
                        }
                    }
                }
            }
            EinkBlockButton("取消", onClick = onDismiss)
        }
    }
}
