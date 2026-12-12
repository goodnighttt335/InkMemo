package com.liangye.inkmemo.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class InkMemoSettings(
    val pureWhiteBg: Boolean = false,
    val shuffle: Boolean = true,
    val dailyNewLimit: Int = 20,
    val dailyNewLimitsByDeck: Map<String, Int> = emptyMap(),
    val volumeKeyStudy: Boolean = true,
    val autoPronounce: Boolean = true,
    val fontScale: Float = 1f,
) {
    fun dailyNewLimitFor(deckId: String): Int = dailyNewLimitsByDeck[deckId] ?: dailyNewLimit
}

internal enum class FontSizeOption(val scale: Float, val label: String) {
    STANDARD(1f, "标准"),
    LARGE(1.15f, "偏大"),
    EXTRA_LARGE(1.3f, "超大");

    companion object {
        fun fromScale(scale: Float) = entries.firstOrNull { it.scale == scale } ?: STANDARD
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("inkmemo_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<InkMemoSettings> = _settings
    private val davPrefs = context.getSharedPreferences("inkmemo_webdav", Context.MODE_PRIVATE)
    private val s3Prefs = context.getSharedPreferences("inkmemo_s3", Context.MODE_PRIVATE)
    private fun storage(provider: SyncProvider) = if (provider == SyncProvider.S3) s3Prefs else davPrefs

    fun profile(provider: SyncProvider): WebDavConfig = with(storage(provider)) {
        WebDavConfig(
            serverUrl = getString("server_url", null) ?: if (provider == SyncProvider.S3) "" else WebDavConfig().serverUrl,
            username = getString("username", null).orEmpty(),
            password = getString("password", null).orEmpty(),
            remoteFolder = getString("remote_folder", null) ?: "InkMemoSync",
            provider = provider,
            bucket = getString("bucket", null).orEmpty(),
            region = getString("region", null) ?: "us-east-1",
        )
    }

    private val _webDavConfig = MutableStateFlow(profile(
        if (prefs.getBoolean("active_s3", false)) SyncProvider.S3 else SyncProvider.WebDAV
    ))
    val webDavConfig: StateFlow<WebDavConfig> = _webDavConfig

    @Synchronized
    fun saveWebDavConfig(config: WebDavConfig) {
        val validated = config.validated()
        if (validated == _webDavConfig.value) return
        if (validated != profile(config.provider)) storage(config.provider).edit().clear()
            .putString("bucket", validated.bucket)
            .putString("region", validated.region)
            .putString("server_url", validated.serverUrl)
            .putString("username", validated.username)
            .putString("password", validated.password)
            .putString("remote_folder", validated.remoteFolder)
            .apply()
        prefs.edit().putBoolean("active_s3", validated.provider == SyncProvider.S3).apply()
        _webDavConfig.value = validated
    }

    @Synchronized
    internal fun catalogCheckpoint(config: WebDavConfig): CatalogCheckpoint? {
        if (config != _webDavConfig.value) return null
        val hash = storage(config.provider).getString("catalog_hash", null) ?: return null
        val etag = storage(config.provider).getString("last_etag", null) ?: return null
        return CatalogCheckpoint(hash, etag)
    }

    @Synchronized
    internal fun saveCatalogCheckpoint(config: WebDavConfig, checkpoint: CatalogCheckpoint?) {
        if (config != _webDavConfig.value) return
        storage(config.provider).edit()
            .putString("catalog_hash", checkpoint?.hash)
            .putString("last_etag", checkpoint?.lastEtag)
            .apply()
    }

    @Synchronized
    internal fun audioCheckpoint(config: WebDavConfig): AudioCheckpoint? {
        if (config != _webDavConfig.value) return null
        val hash = storage(config.provider).getString("audio_hash", null) ?: return null
        val etag = storage(config.provider).getString("audio_etag", null) ?: return null
        return AudioCheckpoint(hash, etag)
    }

    @Synchronized
    internal fun saveAudioCheckpoint(config: WebDavConfig, checkpoint: AudioCheckpoint?) {
        if (config != _webDavConfig.value) return
        storage(config.provider).edit()
            .putString("audio_hash", checkpoint?.hash)
            .putString("audio_etag", checkpoint?.etag)
            .apply()
    }

    @Synchronized
    internal fun syncedAudioPacks(config: WebDavConfig): Set<String> {
        if (config != _webDavConfig.value) return emptySet()
        return storage(config.provider).getStringSet("synced_audio_packs", emptySet())?.toSet() ?: emptySet()
    }

    @Synchronized
    internal fun addSyncedAudioPack(config: WebDavConfig, packFile: String) {
        if (config != _webDavConfig.value) return
        val current = syncedAudioPacks(config)
        if (packFile in current) return
        storage(config.provider).edit()
            .putStringSet("synced_audio_packs", current + packFile)
            .apply()
    }

    fun update(transform: (InkMemoSettings) -> InkMemoSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        write(next)
    }

    private fun read(): InkMemoSettings {
        val rawOverrides = prefs.getString(KEY_DECK_LIMITS, "").orEmpty()
        val overrides = rawOverrides.split(';')
            .mapNotNull { entry ->
                val parts = entry.split('=')
                if (parts.size == 2) parts[0] to (parts[1].toIntOrNull() ?: return@mapNotNull null) else null
            }.toMap()
        return InkMemoSettings(
            pureWhiteBg = prefs.getBoolean(KEY_PURE_WHITE, false),
            shuffle = prefs.getBoolean(KEY_SHUFFLE, true),
            dailyNewLimit = prefs.getInt(KEY_DAILY_NEW_LIMIT, 20),
            dailyNewLimitsByDeck = overrides,
            volumeKeyStudy = prefs.getBoolean(KEY_VOLUME_KEY_STUDY, true),
            autoPronounce = prefs.getBoolean(KEY_AUTO_PRONOUNCE, true),
            fontScale = FontSizeOption.fromScale(prefs.getFloat(KEY_FONT_SCALE, 1f)).scale,
        )
    }

    private fun write(s: InkMemoSettings) {
        val serialized = s.dailyNewLimitsByDeck.entries.joinToString(";") { "${it.key}=${it.value}" }
        prefs.edit()
            .putBoolean(KEY_PURE_WHITE, s.pureWhiteBg)
            .putBoolean(KEY_SHUFFLE, s.shuffle)
            .putInt(KEY_DAILY_NEW_LIMIT, s.dailyNewLimit)
            .putString(KEY_DECK_LIMITS, serialized)
            .putBoolean(KEY_VOLUME_KEY_STUDY, s.volumeKeyStudy)
            .putBoolean(KEY_AUTO_PRONOUNCE, s.autoPronounce)
            .putFloat(KEY_FONT_SCALE, s.fontScale)
            .apply()
    }

    private companion object {
        const val KEY_PURE_WHITE = "pure_white_bg"
        const val KEY_SHUFFLE = "shuffle"
        const val KEY_DAILY_NEW_LIMIT = "daily_new_limit"
        const val KEY_DECK_LIMITS = "daily_new_limits_by_deck"
        const val KEY_VOLUME_KEY_STUDY = "volume_key_study"
        const val KEY_AUTO_PRONOUNCE = "auto_pronounce"
        const val KEY_FONT_SCALE = "font_scale"
    }
}
