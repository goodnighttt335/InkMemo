package com.liangye.inkmemo.data

import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

enum class SyncProvider { WebDAV, S3 }

data class WebDavConfig(
    val serverUrl: String = "https://dav.jianguoyun.com/dav/",
    val username: String = "",
    val password: String = "",
    val remoteFolder: String = "InkMemoSync",
    val provider: SyncProvider = SyncProvider.WebDAV,
    val bucket: String = "",
    val region: String = "us-east-1",
) {
    val isConfigured: Boolean get() = username.isNotBlank() && password.isNotEmpty()

    internal fun validated(): WebDavConfig {
        val url = serverUrl.trim().toHttpUrlOrNull()
        require(url != null && url.isHttps && url.query == null && url.fragment == null &&
            url.username.isEmpty() && url.password.isEmpty()) { "请输入不含账号、查询参数和片段的 HTTPS 服务器地址。" }
        val account = username.trim()
        if (provider == SyncProvider.S3) {
            require(url.encodedPath == "/" && ':' !in url.host) { "请填写 HTTPS 服务端点，桶名请单独填写。" }
            require(bucket.matches(Regex("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")) && ".." !in bucket) { "请检查桶名。" }
            require(region.matches(Regex("[a-zA-Z0-9-]+"))) { "请检查签名区域。" }
            require(account.matches(Regex("[A-Za-z0-9_-]+")) && password.isNotBlank()) { "请填写 Access Key 和 Secret Key。" }
        }
        require(account.isNotEmpty() && ':' !in account && password.isNotEmpty()) { "请填写账号和第三方应用密码。" }
        val segments = remoteFolder.split('/').map(String::trim).filter(String::isNotEmpty)
        require(segments.none { it == "." || it == ".." || '\\' in it }) { "远端目录不能包含 .、.. 或反斜线。" }
        return copy(serverUrl = url.toString().trimEnd('/') + "/", username = account, remoteFolder = segments.joinToString("/"))
    }

    override fun toString(): String = "WebDavConfig(serverUrl=$serverUrl, remoteFolder=$remoteFolder)"
}

internal data class RemoteVersion(val etag: String?, val lastModified: String?)
internal data class RemoteFile<T>(val value: T, val version: RemoteVersion)
internal class WebDavFailure(message: String) : IOException(message)
internal class WebDavConflict : IOException("远端文件在同步期间发生变化，请重试。")

internal class WebDavClient(config: WebDavConfig, private val http: OkHttpClient = defaultHttp) {
    private val config = config.validated()
    private val auth = Credentials.basic(this.config.username, this.config.password, Charsets.UTF_8)
    private val server = this.config.serverUrl.toHttpUrlOrNull()!!
    private val folders = this.config.remoteFolder.split('/').filter(String::isNotEmpty)

    fun ensureFolder(subfolder: String? = null) {
        if (config.provider == SyncProvider.S3) return
        val url = server.newBuilder().removePathSegment(server.pathSegments.lastIndex)
        for (segment in folders + listOfNotNull(subfolder)) {
            url.addPathSegment(segment).addPathSegment("")
            val request = Request.Builder().url(url.build()).header("Authorization", auth).method("MKCOL", null).build()
            http.newCall(request).execute().use { response ->
                if (response.code != 405) response.requireSuccess("创建 WebDAV 目录")
            }
            url.removePathSegment(url.build().pathSegments.lastIndex)
        }
    }

    fun <T> get(name: String, cached: Pair<String, T>? = null, read: (InputStream) -> T): RemoteFile<T>? {
        val request = request(name)
        if (cached != null) request.header("If-None-Match", cached.first)
        return http.newCall(authorize(request.build())).execute().use { response ->
            when (response.code) {
                404 -> null
                304 -> {
                    checkNotNull(cached) { "服务器返回了意外的 HTTP 304。" }
                    RemoteFile(cached.second, response.version(cached.first))
                }
                else -> {
                    response.requireSuccess("下载 $name")
                    RemoteFile(response.body.byteStream().use(read), response.version())
                }
            }
        }
    }

    fun put(name: String, body: RequestBody, previous: RemoteVersion?): RemoteVersion {
        val request = request(name).put(body)
        when {
            previous == null -> request.header("If-None-Match", "*")
            previous.etag != null && !previous.etag.startsWith("W/") -> request.header("If-Match", previous.etag)
            previous.lastModified != null -> request.header("If-Unmodified-Since", previous.lastModified)
            else -> throw WebDavFailure("服务器未提供可用于安全更新 $name 的版本信息。")
        }
        return http.newCall(authorize(request.build())).execute().use { response ->
            response.requireSuccess("上传 $name")
            response.version()
        }
    }

    private fun authorize(request: Request) = when (config.provider) {
        SyncProvider.S3 -> S3Signer.sign(request, config)
        SyncProvider.WebDAV -> request.newBuilder().header("Authorization", auth).build()
    }

    private fun request(name: String): Request.Builder {
        val url = server.newBuilder().removePathSegment(server.pathSegments.lastIndex)
        val parts = folders + name.split('/')
        require(parts.none { it.isEmpty() || it == "." || it == ".." || '\\' in it })
        if (config.provider == SyncProvider.S3) {
            url.addPathSegment(config.bucket)
            parts.forEach { url.addEncodedPathSegment(S3Signer.segment(it)) }
        } else parts.forEach { url.addPathSegment(it) }
        return Request.Builder().url(url.build()).header("Accept-Encoding", "identity")
    }

    private fun Response.version(fallbackEtag: String? = null) =
        RemoteVersion(header("ETag")?.trim()?.ifEmpty { null } ?: fallbackEtag, header("Last-Modified"))

    private fun Response.requireSuccess(action: String) {
        if (isSuccessful) return
        when (code) {
            401, 403 -> throw WebDavFailure("${config.provider} 认证或权限错误（HTTP $code），请检查凭据、权限、区域与设备时间。")
            409, 412 -> throw WebDavConflict()
            else -> throw WebDavFailure("$action 失败（HTTP $code）。")
        }
    }

    private companion object {
        val defaultHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}
