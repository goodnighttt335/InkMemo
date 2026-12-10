package com.liangye.inkmemo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liangye.inkmemo.data.LibraryStore
import com.liangye.inkmemo.data.LibraryExport
import com.liangye.inkmemo.data.OfflineAudioPack
import com.liangye.inkmemo.data.SettingsStore
import com.liangye.inkmemo.data.WebDavAudioSync
import com.liangye.inkmemo.data.WebDavClient
import com.liangye.inkmemo.data.WebDavConfig
import com.liangye.inkmemo.data.WebDavConflict
import com.liangye.inkmemo.data.WebDavFailure
import com.liangye.inkmemo.data.WebDavSync
import com.liangye.inkmemo.data.exportLibraryBackup
import com.liangye.inkmemo.data.exportLibrarySelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal data class OperationStatus(val busy: Boolean = false, val message: String? = null)

internal class InkMemoViewModel(app: Application) : AndroidViewModel(app) {
    val libraryStore = LibraryStore(File(app.filesDir, "library.json"))
    val settingsStore = SettingsStore(app)
    private val audioPack = OfflineAudioPack(app.filesDir)
    private val cacheDir = app.cacheDir
    private val _syncStatus = MutableStateFlow(OperationStatus())
    val syncStatus = _syncStatus.asStateFlow()
    private val _backupStatus = MutableStateFlow(OperationStatus())
    val backupStatus = _backupStatus.asStateFlow()
    private val _exportStatus = MutableStateFlow(OperationStatus())
    val exportStatus = _exportStatus.asStateFlow()

    fun exportSelection(id: String, format: LibraryExport) {
        if (_exportStatus.value.busy) return
        val library = libraryStore.data.value
        _exportStatus.value = OperationStatus(busy = true, message = "正在导出…")
        viewModelScope.launch {
            try {
                val path = withContext(Dispatchers.IO) {
                    exportLibrarySelection(getApplication<Application>(), library, id, format)
                }
                _exportStatus.value = OperationStatus(message = "已保存至 $path")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _exportStatus.value = OperationStatus(message = "导出失败，请检查存储空间后重试。")
            } finally {
                if (_exportStatus.value.busy) _exportStatus.value = OperationStatus()
            }
        }
    }

    fun saveSyncConfig(config: WebDavConfig) {
        check(!_syncStatus.value.busy) { "请等待当前同步结束。" }
        settingsStore.saveWebDavConfig(config)
        _syncStatus.value = OperationStatus()
    }

    fun exportBackup() {
        if (_backupStatus.value.busy) return
        _backupStatus.value = OperationStatus(busy = true, message = "正在导出备份…")
        viewModelScope.launch {
            try {
                val path = withContext(Dispatchers.IO) {
                    exportLibraryBackup(getApplication<Application>(), libraryStore.data.value, audioPack)
                }
                _backupStatus.value = OperationStatus(message = "备份已保存至 $path")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _backupStatus.value = OperationStatus(message = "导出失败，请检查剩余存储空间后重试。")
            } finally {
                if (_backupStatus.value.busy) _backupStatus.value = OperationStatus()
            }
        }
    }

    fun clearSyncStatus() {
        if (!_syncStatus.value.busy) _syncStatus.value = OperationStatus()
    }

    fun clearExportStatus() {
        if (!_exportStatus.value.busy) _exportStatus.value = OperationStatus()
    }

    fun clearBackupStatus() {
        if (!_backupStatus.value.busy) _backupStatus.value = OperationStatus()
    }

    fun syncLibrary() {
        runWebDavSync("正在同步词库与学习进度…") { client, config ->
            val library = withContext(Dispatchers.IO) {
                WebDavSync(client).syncLibrary(libraryStore, settingsStore.catalogCheckpoint(config))
            }
            settingsStore.saveCatalogCheckpoint(config, library.checkpoint)
            "词库同步完成（${formatByteSize(library.transferredBytes)}）· 新增 ${library.addedCards} 张，更新 ${library.updatedCards} 张，共 ${library.totalCards} 张"
        }
    }

    fun syncAudio() {
        runWebDavSync("正在同步离线音频包…") { client, config ->
            val audio = withContext(Dispatchers.IO) {
                WebDavAudioSync(client, audioPack, cacheDir).sync(
                    checkpoint = settingsStore.audioCheckpoint(config),
                    syncedPacks = settingsStore.syncedAudioPacks(config),
                    onPackSynced = { packFile -> settingsStore.addSyncedAudioPack(config, packFile) },
                )
            }
            settingsStore.saveAudioCheckpoint(config, audio.checkpoint)
            "音频同步完成（${formatByteSize(audio.transferredBytes)}）· 下载 ${audio.downloaded} 条，上传 ${audio.uploaded} 条"
        }
    }

    private fun formatByteSize(bytes: Long): String = when {
        bytes < 1024L -> "${bytes} B"
        bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
        else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
    }

    private fun runWebDavSync(
        busyMessage: String,
        action: suspend (WebDavClient, com.liangye.inkmemo.data.WebDavConfig) -> String,
    ) {
        if (_syncStatus.value.busy) return
        val config = settingsStore.webDavConfig.value
        if (!config.isConfigured) {
            _syncStatus.value = OperationStatus(message = "请在设置页保存 WebDAV 配置。")
            return
        }
        _syncStatus.value = OperationStatus(busy = true, message = busyMessage)
        viewModelScope.launch {
            try {
                val client = WebDavClient(config)
                val summary = action(client, config)
                _syncStatus.value = OperationStatus(message = summary)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val detail = when (error) {
                    is WebDavConflict, is WebDavFailure, is IllegalArgumentException -> error.message
                    is SocketTimeoutException -> "连接超时"
                    is UnknownHostException -> "无法解析服务器地址"
                    is SSLException -> "无法验证服务器的 HTTPS 连接"
                    else -> "无法读取或保存同步文件，请检查网络和剩余存储空间。"
                }
                _syncStatus.value = OperationStatus(message = "同步失败 · ${detail ?: "请重试"}")
            } finally {
                if (_syncStatus.value.busy) _syncStatus.value = OperationStatus()
            }
        }
    }
}
