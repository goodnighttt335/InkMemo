
package app.kompakt.flashcards.core

internal class ZipBytes {
    private var bytes = ByteArray(256)
    var size = 0
        private set

    private fun reserve(count: Int) {
        require(count <= Int.MAX_VALUE - size) { "ZIP 过大" }
        val required = size + count
        if (required > bytes.size) bytes = bytes.copyOf(maxOf(required, (bytes.size.toLong() * 2).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()))
    }

    fun append(source: ByteArray, count: Int = source.size) {
        reserve(count)
        source.copyInto(bytes, size, endIndex = count)
        size += count
    }

    fun number(value: Int, width: Int) {
        reserve(width)
        repeat(width) { bytes[size++] = (value ushr (8 * it)).toByte() }
    }

    fun toByteArray(): ByteArray = bytes.copyOf(size)
}

private const val LOCAL = 0x04034b50
private const val CENTRAL = 0x02014b50
private const val END = 0x06054b50
private const val UTF8 = 0x800

internal fun writeIosZip(
    entries: List<Pair<String, ByteArray?>>,
    compress: (ByteArray) -> ByteArray,
    checksum: (ByteArray) -> Int,
): ByteArray {
    require(entries.size < 65535) { "ZIP 条目过多" }
    val file = ZipBytes()
    val directory = ZipBytes()
    for ((path, payload) in entries) {
        val name = path.encodeToByteArray()
        require(name.isNotEmpty() && name.size <= 65535) { "ZIP 条目名称无效" }
        val plain = payload ?: ByteArray(0)
        val encoded = if (plain.isEmpty()) plain else compress(plain)
        val method = if (encoded.size < plain.size) 8 else 0
        val body = if (method == 8) encoded else plain
        val crc = checksum(plain)
        val offset = file.size
        fun ZipBytes.fields() {
            number(20, 2)
            number(UTF8, 2)
            number(method, 2)
            number(0, 2)
            number(33, 2) // 1980-01-01
            number(crc, 4)
            number(body.size, 4)
            number(plain.size, 4)
            number(name.size, 2)
            number(0, 2)
        }
        file.number(LOCAL, 4)
        file.fields()
        file.append(name)
        file.append(body)
        directory.number(CENTRAL, 4)
        directory.number(20, 2)
        directory.fields()
        repeat(3) { directory.number(0, 2) }
        directory.number(if (path.endsWith('/')) 16 else 0, 4)
        directory.number(offset, 4)
        directory.append(name)
    }
    val start = file.size
    file.append(directory.toByteArray())
    file.number(END, 4)
    file.number(0, 4)
    repeat(2) { file.number(entries.size, 2) }
    file.number(directory.size, 4)
    file.number(start, 4)
    file.number(0, 2)
    return file.toByteArray()
}

internal fun readIosZip(
    bytes: ByteArray,
    maxEntryBytes: Int,
    inflate: (ByteArray, Int) -> ByteArray,
    checksum: (ByteArray) -> Int,
): List<Pair<String, ByteArray>> {
    fun fits(at: Int, length: Int, end: Int = bytes.size) = at in 0..end && length in 0..(end - at)
    fun number(at: Int, width: Int): Int {
        require(fits(at, width)) { "ZIP 已截断" }
        var value = 0
        repeat(width) { value = value or ((bytes[at + it].toInt() and 255) shl (8 * it)) }
        return value
    }
    val end = (bytes.size - 22 downTo maxOf(0, bytes.size - 22 - 65535)).firstOrNull {
        number(it, 4) == END && number(it + 20, 2) == bytes.size - it - 22
    } ?: error("找不到 ZIP 中央目录")
    val count = number(end + 10, 2)
    require(number(end + 4, 4) == 0 && count == number(end + 8, 2) && count < 65535) { "不支持分卷或 ZIP64" }
    var cursor = number(end + 16, 4)
    val directoryStart = cursor
    val directoryLength = number(end + 12, 4)
    require(fits(cursor, directoryLength, end)) { "ZIP 中央目录无效" }
    val directoryEnd = cursor + directoryLength
    var total = 0L
    return buildList {
        repeat(count) {
            require(fits(cursor, 46, directoryEnd) && number(cursor, 4) == CENTRAL) { "ZIP 目录项无效" }
            val flags = number(cursor + 8, 2)
            val method = number(cursor + 10, 2)
            val crc = number(cursor + 16, 4)
            val packed = number(cursor + 20, 4)
            val size = number(cursor + 24, 4)
            val nameSize = number(cursor + 28, 2)
            val variable = nameSize + number(cursor + 30, 2) + number(cursor + 32, 2)
            val local = number(cursor + 42, 4)
            require(fits(cursor + 46, variable, directoryEnd) && number(cursor + 34, 2) == 0 && size >= 0) { "ZIP 目录项无效" }
            val name = bytes.decodeToString(cursor + 46, cursor + 46 + nameSize)
            cursor += 46 + variable
            if (name.endsWith('/') || size > maxEntryBytes) return@repeat
            require(flags and 1 == 0 && fits(local, 30, directoryStart) && number(local, 4) == LOCAL) { "ZIP 条目无效或已加密" }
            val header = 30 + number(local + 26, 2) + number(local + 28, 2)
            require(fits(local, header, directoryStart)) { "ZIP 本地头无效" }
            val body = local + header
            require(fits(body, packed, directoryStart)) { "ZIP 条目已截断" }
            total += size
            require(total <= 512L * 1024 * 1024) { "ZIP 解压内容超过大小限制" }
            val compressed = bytes.copyOfRange(body, body + packed)
            val plain = when (method) {
                0 -> compressed
                8 -> inflate(compressed, size)
                else -> error("不支持的 ZIP 压缩方法：$method")
            }
            require(plain.size == size && checksum(plain) == crc) { "ZIP 条目校验失败" }
            add(name to plain)
        }
    }
}
