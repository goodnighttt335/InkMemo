package com.liangye.inkmemo.data

import app.kompakt.flashcards.core.AudioManifest
import app.kompakt.flashcards.core.AudioManifestCodec
import app.kompakt.flashcards.core.AudioPackEntry
import app.kompakt.flashcards.core.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID

internal data class AudioCheckpoint(val hash: String, val etag: String)
internal data class AudioSyncResult(
    val downloaded: Int,
    val uploaded: Int,
    val checkpoint: AudioCheckpoint? = null,
    val transferredBytes: Long = 0L,
)

internal class WebDavAudioSync(
    private val client: WebDavClient,
    private val local: OfflineAudioPack,
    private val cacheDir: File,
) {
    fun sync(
        checkpoint: AudioCheckpoint?,
        syncedPacks: Set<String> = emptySet(),
        onPackSynced: (String) -> Unit = {},
    ): AudioSyncResult {
        val manifest = client.get(MANIFEST) {
            val text = it.readGzipText()
            val root = Json.parse(text) as? Map<*, *>
            val records = root?.get("packs") as? List<*>
            require(root?.get("version") == 1L && records != null && records.all { record ->
                record is Map<*, *> && record["file"] is String && record["size"] is Number &&
                    (record["entries"] as? List<*>)?.all { entry -> entry is String } == true
            }) { "远端音频清单格式无效。" }
            AudioManifestCodec.decode(text).also { manifest ->
                require(manifest.packs.all { packName.matches(it.file) }) { "远端音频包文件名无效。" }
            }
        }
        val staging = Files.createTempDirectory(cacheDir.toPath(), "dav-audio-").toFile()
        try {
            val remote = OfflineAudioPack(staging)
            return if (manifest == null) syncFullPack(remote, checkpoint) else syncDeltas(remote, manifest, syncedPacks, onPackSynced)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun syncFullPack(remote: OfflineAudioPack, checkpoint: AudioCheckpoint?): AudioSyncResult {
        val cached = checkpoint?.takeIf { it.hash == entryHash(local.entryNames()) }?.let { it.etag to false }
        val downloaded = client.get(PACK, cached) { input -> input.savePack(remote.file) }
        if (downloaded?.value == false) return AudioSyncResult(0, 0, checkpoint)

        var transferredBytes = if (downloaded != null) remote.file.length() else 0L
        val pulled = local.mergeFrom(remote)
        // Merge in the opposite direction too, keeping the remote copy of any shared entry.
        val pushed = remote.mergeFrom(local)
        val version = if (pushed == 0) downloaded?.version
            else {
                transferredBytes += remote.file.length()
                client.put(PACK, remote.file.asRequestBody(zipType), downloaded?.version)
            }
        return AudioSyncResult(
            pulled,
            pushed,
            version?.etag?.let { AudioCheckpoint(entryHash(remote.entryNames()), it) },
            transferredBytes = transferredBytes,
        )
    }

    private fun syncDeltas(
        remote: OfflineAudioPack,
        manifest: RemoteFile<AudioManifest>,
        syncedPacks: Set<String>,
        onPackSynced: (String) -> Unit,
    ): AudioSyncResult {
        var pulled = 0
        var transferredBytes = 0L
        val known = local.entryNames().toMutableSet()
        for (pack in manifest.value.packs) {
            if (pack.file in syncedPacks || known.containsAll(pack.entries)) continue
            client.get("$PACKS_DIR/${pack.file}") { it.savePack(remote.file) }
                ?: throw WebDavFailure("远端音频清单中的 ${pack.file} 不存在。")
            transferredBytes += remote.file.length()
            val entries = remote.entryNames()
            if (entries.isEmpty() && pack.entries.isNotEmpty()) {
                throw IllegalArgumentException("远端音频包与清单不匹配。")
            }
            pulled += local.mergeFrom(remote)
            known += entries
            onPackSynced(pack.file)
        }

        val remoteEntries = manifest.value.packs.flatMap { it.entries }.toSet()
        val deltaEntries = local.writeDelta(remote.file, remoteEntries)
        if (deltaEntries.isEmpty()) return AudioSyncResult(pulled, 0, transferredBytes = transferredBytes)
        client.ensureFolder(PACKS_DIR)
        val name = "pack-${UUID.randomUUID()}.zip"
        transferredBytes += remote.file.length()
        client.put("$PACKS_DIR/$name", remote.file.asRequestBody(zipType), null)
        val next = AudioManifest(packs = manifest.value.packs + AudioPackEntry(name, remote.file.length(), deltaEntries))
        client.put(MANIFEST, gzipBody(AudioManifestCodec.encode(next)), manifest.version)
        return AudioSyncResult(pulled, deltaEntries.size, transferredBytes = transferredBytes)
    }

    private fun InputStream.savePack(file: File): Boolean {
        file.outputStream().buffered().use { copyLimitedTo(it, MAX_ARCHIVE_BYTES) }
        return true
    }

    private fun entryHash(entries: Set<String>): String =
        MessageDigest.getInstance("SHA-256").digest(entries.sorted().joinToString("\n").toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val PACK = "word-audio.zip"
        const val MANIFEST = "audio-manifest.json.gz"
        const val PACKS_DIR = "audio-packs"
        val packName = Regex("[A-Za-z0-9_-]+\\.zip")
        val zipType = "application/zip".toMediaType()
    }
}
