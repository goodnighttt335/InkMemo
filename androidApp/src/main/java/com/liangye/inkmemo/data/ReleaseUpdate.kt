package com.liangye.inkmemo.data

import android.content.Context
import android.content.pm.PackageManager
import app.kompakt.flashcards.core.Json
import com.liangye.inkmemo.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val releases = "https://github.com/goodnighttt335/InkMemo/releases"
private val checkHttp by lazy {
    OkHttpClient.Builder()
        .followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()
}
private val downloadHttp by lazy {
    OkHttpClient.Builder()
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()
}

internal data class ReleaseUpdate(val code: Int, val minimum: Int, val tag: String, val hash: String, val notes: String = "") {
    fun required(current: Int) = current < minimum

    fun shouldShow(manual: Boolean, currentCode: Int, dismissedCode: Int): Boolean {
        if (code <= currentCode) return false
        if (required(currentCode)) return true
        return manual || code > dismissedCode
    }

    companion object {
        fun parse(text: String): ReleaseUpdate {
            val obj = Json.parse(text.trim()) as? Map<*, *> ?: throw IllegalArgumentException("Invalid version.json")
            val codeLong = (obj["versionCode"] as? Number)?.toLong() ?: throw IllegalArgumentException("Missing versionCode")
            val minLong = (obj["minVersionCode"] as? Number)?.toLong() ?: throw IllegalArgumentException("Missing minVersionCode")
            val tag = obj["tag"] as? String ?: throw IllegalArgumentException("Missing tag")
            val hash = obj["sha256"] as? String ?: throw IllegalArgumentException("Missing sha256")
            val notes = (obj["notes"] as? String)?.trim().orEmpty()
            require(codeLong in 1L..Int.MAX_VALUE)
            require(tag.matches(Regex("v[0-9]+[.][0-9]+[.][0-9]+")))
            require(hash.matches(Regex("[0-9a-f]{64}")))
            require(minLong in 1L..codeLong)
            return ReleaseUpdate(codeLong.toInt(), minLong.toInt(), tag, hash, notes)
        }

        fun latest(): String = java.io.ByteArrayOutputStream().use {
            fetch(checkHttp, "$releases/latest/download/version.json", 16 * 1024, it)
            it.toString("UTF-8")
        }

        private fun fetch(
            client: OkHttpClient,
            url: String,
            limit: Int,
            output: OutputStream,
            onProgress: (Long, Long?) -> Unit = { _, _ -> },
        ) {
            val request = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
            client.newCall(request).execute().use { response ->
                check(response.code == 200)
                val total = response.body.contentLength().takeIf { it > 0L }
                val input = response.body.byteStream()
                val buffer = ByteArray(32768)
                var remaining = limit
                var downloaded = 0L
                onProgress(0L, total)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    remaining -= n
                    check(remaining >= 0)
                    output.write(buffer, 0, n)
                    downloaded += n
                    onProgress(downloaded, total)
                }
            }
        }
    }

    fun download(context: Context, onProgress: (Long, Long?) -> Unit = { _, _ -> }): File {
        require(code > BuildConfig.VERSION_CODE)
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apk = File(dir, "inkmemo.apk")
        val tmp = File.createTempFile("new", ".apk", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            java.security.DigestOutputStream(tmp.outputStream(), digest).use {
                fetch(downloadHttp, "$releases/download/$tag/InkMemo-$tag-android.apk", 150 * 1024 * 1024, it, onProgress)
            }
            check(digest.digest().joinToString("") { "%02x".format(it) } == hash)
            val pm = context.packageManager
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            val info = checkNotNull(pm.getPackageArchiveInfo(tmp.path, flags))
            check(info.packageName == context.packageName && info.longVersionCode == code.toLong())
            val installed = pm.getPackageInfo(context.packageName, flags)
            check(info.signingInfo!!.apkContentsSigners.toSet() == installed.signingInfo!!.apkContentsSigners.toSet()) {
                "签名不一致，请保留现有安装并联系开发者。"
            }
            check(tmp.renameTo(apk))
            return apk
        } finally {
            tmp.delete()
        }
    }
}
