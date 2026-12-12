package com.liangye.inkmemo.data

import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** S3 path-style, HTTPS only. All object keys are built from decoded segments. */
internal object S3Signer {
    private val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US).withZone(ZoneOffset.UTC)
    private const val payload = "UNSIGNED-PAYLOAD"
    private const val headers = "host;x-amz-content-sha256;x-amz-date"

    fun sign(request: Request, config: WebDavConfig, now: Instant = Instant.now()): Request {
        val url = request.url
        require(url.isHttps && url.query == null)
        val host = url.host + if (url.port == 443) "" else ":${url.port}"
        val time = timestamp.format(now)
        val date = time.take(8)
        val scope = "$date/${config.region}/s3/aws4_request"
        val canonical = listOf(
            request.method, url.encodedPath, "", "host:$host",
            "x-amz-content-sha256:$payload", "x-amz-date:$time", "", headers, payload,
        ).joinToString("\n")
        val message = "AWS4-HMAC-SHA256\n$time\n$scope\n${canonical.encodeUtf8().sha256().hex()}"
        val key = scope.split('/').fold(("AWS4" + config.password).encodeUtf8()) { key, part ->
            part.encodeUtf8().hmacSha256(key)
        }
        val signature = message.encodeUtf8().hmacSha256(key).hex()
        return request.newBuilder()
            .header("x-amz-date", time)
            .header("x-amz-content-sha256", payload)
            .header("Authorization", "AWS4-HMAC-SHA256 Credential=${config.username}/$scope, SignedHeaders=$headers, Signature=$signature")
            .build()
    }

    fun segment(value: String) = buildString {
        for (byte in value.toByteArray()) {
            val n = byte.toInt() and 255
            if (n.toChar() in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~") append(n.toChar())
            else append("%" + n.toString(16).uppercase().padStart(2, '0'))
        }
    }
}
