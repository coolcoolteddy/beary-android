package com.teddyhn.beary.crypto

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// 同步端到端加密：BEARYENC v1 密文容器、文件名加密与恢复码。
// 字节级规格见 docs/protocol/encryption.md，与 iOS
// BearySyncEncryptionContainer.swift / BearySyncEncryptionKey.swift 逐字节兼容。
// 主密钥存放（Keystore）不在本文件范围，后续切片接。

/**
 * 256 位同步主密钥。只在本机生成，永不上传明文；
 * 离线备份是恢复码（[BearySyncRecoveryCode]）。
 */
class BearySyncMasterKey private constructor(val data: ByteArray) {

    /** 密钥标识：SHA-256(主密钥) 前 8 字节，写进每个密文文件头。 */
    val keyID: ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data).copyOfRange(0, 8)

    val keyIDHex: String = keyID.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    internal fun secretKeySpec(): SecretKeySpec = SecretKeySpec(data, "AES")

    companion object {
        /** 不是 32 字节返回 null。 */
        fun of(data: ByteArray): BearySyncMasterKey? =
            if (data.size == 32) BearySyncMasterKey(data.copyOf()) else null

        /** 首次开启加密时在本机生成（系统安全随机源）。 */
        fun generate(): BearySyncMasterKey {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            return BearySyncMasterKey(bytes)
        }
    }
}

sealed class ContainerException(message: String) : Exception(message) {
    /** 没有 BEARYENC 魔数（双读判定下这就是旧明文）。 */
    class NotEncrypted : ContainerException("not encrypted")

    /** 魔数在但版本不是 1。 */
    class UnsupportedVersion(val version: Int) :
        ContainerException("unsupported version $version")

    /** 头不完整、标志位非法、块大小非法或记录长度非法。 */
    class Malformed : ContainerException("malformed container")

    /** 头里的 keyID 与手头主密钥对不上（这台设备没有对应的钥匙）。 */
    class KeyMismatch(val containerKeyIDHex: String) :
        ContainerException("key mismatch: $containerKeyIDHex")

    /** GCM 认证失败：密文/文件头被改、逻辑路径不对，或块被调换。 */
    class AuthenticationFailed : ContainerException("authentication failed")

    /** 分块载荷在末块之前就结束了（恰好截在块边界上则表现为
     *  [AuthenticationFailed]：末块标志进 AAD，截断后对不上）。 */
    class Truncated : ContainerException("truncated container")

    /** 文件名加密后超过 255 字符（云端文件名上限）。 */
    class FileNameTooLong : ContainerException("file name too long")
}

object BearyEncryptionContainer {

    /** 分块阈值与默认块大小：明文超过 8MB 才分块。 */
    const val DEFAULT_CHUNK_SIZE = 8 * 1024 * 1024

    /** 解密时接受的块大小上限，防损坏文件头诱导超大内存分配。 */
    const val MAX_CHUNK_SIZE = 64 * 1024 * 1024

    private val MAGIC = "BEARYENC".toByteArray(Charsets.US_ASCII)
    private const val VERSION = 1
    private const val FLAG_CHUNKED = 0x01
    private const val HEADER_SIZE = 8 + 1 + 1 + 8 + 12
    private const val TAG_SIZE = 16
    private const val FILE_NAME_DOMAIN = "beary-sync-filename-v1"

    /** 文件头解析结果（清单核对、迁移判定用，不解密也能读）。 */
    data class Header(
        val version: Int,
        val keyIDHex: String,
        val isChunked: Boolean,
        /** 分块时的明文块大小；非分块为 null。 */
        val chunkSize: Int?,
        /** 文件头总长（载荷起点）。 */
        val headerLength: Int,
    )

    // MARK: - 双读判定

    /** 数据是否以 BEARYENC 魔数开头。只看魔数，不验版本与完整性。 */
    fun isEncrypted(data: ByteArray): Boolean =
        data.size >= MAGIC.size &&
            data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    /** 解析文件头；无魔数返回 null（旧明文），魔数在但头坏了抛错。 */
    fun inspectHeader(data: ByteArray): Header? {
        if (!isEncrypted(data)) return null
        return parseHeader(data.copyOfRange(0, minOf(data.size, HEADER_SIZE + 4))).first
    }

    // MARK: - ByteArray 加解密（小载荷；大媒体走下面的流式版）

    fun encrypt(
        plaintext: ByteArray,
        key: BearySyncMasterKey,
        logicalPath: String,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
    ): ByteArray = encrypt(plaintext, key, logicalPath, chunkSize, nonce = null)

    /** nonce 注入只给单测向量用，生产路径恒为随机。 */
    fun encrypt(
        plaintext: ByteArray,
        key: BearySyncMasterKey,
        logicalPath: String,
        chunkSize: Int,
        nonce: ByteArray?,
    ): ByteArray {
        require(chunkSize in 1..MAX_CHUNK_SIZE)
        require(nonce == null || nonce.size == 12)
        val baseNonce = nonce?.copyOf() ?: ByteArray(12).also { SecureRandom().nextBytes(it) }
        val chunked = plaintext.size > chunkSize
        val header = makeHeader(key, baseNonce, chunked, chunkSize)
        val output = ByteArrayOutputStream()
        output.write(header)
        if (!chunked) {
            output.write(
                seal(plaintext, key, baseNonce, aad(header, logicalPath, null, false))
            )
            return output.toByteArray()
        }
        var offset = 0
        var index = 0L
        while (offset < plaintext.size) {
            val end = minOf(offset + chunkSize, plaintext.size)
            val isLast = end == plaintext.size
            val sealed = seal(
                plaintext.copyOfRange(offset, end), key,
                chunkNonce(baseNonce, index),
                aad(header, logicalPath, index, isLast),
            )
            output.write(bigEndian32(sealed.size))
            output.write(sealed)
            offset = end
            index++
        }
        return output.toByteArray()
    }

    fun decrypt(
        container: ByteArray,
        key: BearySyncMasterKey,
        logicalPath: String,
    ): ByteArray {
        val (header, baseNonce) = parseHeader(container)
        checkKeyID(header, key)
        val headerBytes = container.copyOfRange(0, header.headerLength)
        if (!header.isChunked) {
            val payload = container.copyOfRange(header.headerLength, container.size)
            return open(payload, key, baseNonce, aad(headerBytes, logicalPath, null, false))
        }
        val chunkSize = header.chunkSize!!
        val plaintext = ByteArrayOutputStream()
        var offset = header.headerLength
        var index = 0L
        while (true) {
            if (container.size - offset < 4) throw ContainerException.Truncated()
            val recordLength = readBigEndian32(container, offset)
            offset += 4
            if (recordLength < TAG_SIZE || recordLength > chunkSize + TAG_SIZE) {
                throw ContainerException.Malformed()
            }
            if (container.size - offset < recordLength) {
                throw ContainerException.Truncated()
            }
            val isLast = offset + recordLength == container.size
            if (!isLast && recordLength != chunkSize + TAG_SIZE) {
                throw ContainerException.Malformed()
            }
            plaintext.write(
                open(
                    container.copyOfRange(offset, offset + recordLength), key,
                    chunkNonce(baseNonce, index),
                    aad(headerBytes, logicalPath, index, isLast),
                )
            )
            offset += recordLength
            index++
            if (isLast) return plaintext.toByteArray()
        }
    }

    /** 迁移期双读：有魔数解密、无魔数原样返回旧明文。 */
    fun decryptOrPlaintext(
        data: ByteArray,
        key: BearySyncMasterKey,
        logicalPath: String,
    ): ByteArray =
        if (!isEncrypted(data)) data else decrypt(data, key, logicalPath)

    // MARK: - 流式加解密（大媒体不整文件进内存）
    //
    // 原子落盘（临时文件 + 成功替换）由调用方负责：先写同目录临时文件，
    // 成功才替换目标，失败不留半成品、原目标不动（与 iOS encryptFile 同语义）。

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        key: BearySyncMasterKey,
        logicalPath: String,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
    ) {
        require(chunkSize in 1..MAX_CHUNK_SIZE)
        // 多读 1 字节判定是否超过块大小（决定分块与否）。
        var pending = readFully(input, chunkSize + 1)
        val chunked = pending.size > chunkSize
        val baseNonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val header = makeHeader(key, baseNonce, chunked, chunkSize)
        output.write(header)
        if (!chunked) {
            output.write(seal(pending, key, baseNonce, aad(header, logicalPath, null, false)))
            return
        }
        var index = 0L
        while (true) {
            // pending 里至多 chunkSize+1 字节；补读到能判定末块为止。
            while (pending.size <= chunkSize) {
                val more = readFully(input, chunkSize + 1 - pending.size)
                if (more.isEmpty()) break
                pending += more
            }
            val isLast = pending.size <= chunkSize
            val take = if (isLast) pending.size else chunkSize
            val sealed = seal(
                pending.copyOfRange(0, take), key,
                chunkNonce(baseNonce, index),
                aad(header, logicalPath, index, isLast),
            )
            output.write(bigEndian32(sealed.size))
            output.write(sealed)
            if (isLast) return
            pending = pending.copyOfRange(take, pending.size)
            index++
        }
    }

    /** 旧明文（无魔数）抛 [ContainerException.NotEncrypted]，双读判定由调用方先做。 */
    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        key: BearySyncMasterKey,
        logicalPath: String,
    ) {
        val head = readFully(input, HEADER_SIZE + 4)
        val (header, baseNonce) = parseHeader(head)
        checkKeyID(header, key)
        val headerBytes = head.copyOfRange(0, header.headerLength)
        var pending = head.copyOfRange(header.headerLength, head.size)
        if (!header.isChunked) {
            while (true) {
                val more = readFully(input, DEFAULT_CHUNK_SIZE)
                if (more.isEmpty()) break
                pending += more
                // 非分块载荷本应不超过块大小量级，超限按损坏处理，
                // 防伪造文件把整文件读进内存。
                if (pending.size > MAX_CHUNK_SIZE + TAG_SIZE) {
                    throw ContainerException.Malformed()
                }
            }
            output.write(
                open(pending, key, baseNonce, aad(headerBytes, logicalPath, null, false))
            )
            return
        }
        val chunkSize = header.chunkSize!!
        var index = 0L
        while (true) {
            while (pending.size < 4) {
                val more = readFully(input, 4 - pending.size)
                if (more.isEmpty()) throw ContainerException.Truncated()
                pending += more
            }
            val recordLength = readBigEndian32(pending, 0)
            if (recordLength < TAG_SIZE || recordLength > chunkSize + TAG_SIZE) {
                throw ContainerException.Malformed()
            }
            while (pending.size < 4 + recordLength) {
                val more = readFully(input, 4 + recordLength - pending.size)
                if (more.isEmpty()) throw ContainerException.Truncated()
                pending += more
            }
            val record = pending.copyOfRange(4, 4 + recordLength)
            pending = pending.copyOfRange(4 + recordLength, pending.size)
            if (pending.isEmpty()) {
                pending += readFully(input, 1)
            }
            val isLast = pending.isEmpty()
            if (!isLast && recordLength != chunkSize + TAG_SIZE) {
                throw ContainerException.Malformed()
            }
            output.write(
                open(
                    record, key, chunkNonce(baseNonce, index),
                    aad(headerBytes, logicalPath, index, isLast),
                )
            )
            if (isLast) return
            index++
        }
    }

    // MARK: - 文件名加密

    /**
     * 云端文件名加密：原名 AES-256-GCM 后 Crockford Base32。
     * 目录只保留粗粒度分桶（entries/media/meta），bucket 进 AAD，
     * 密文名被挪到别的分桶解不开。
     *
     * nonce 由 HMAC(主密钥, 域分隔 + bucket + 原名) 派生、确定性：
     * 同一原名在同一分桶永远得到同一密文名，增量同步不用靠清单
     * 做名字映射。不同原名 nonce 不同，不存在 GCM nonce 复用问题。
     */
    fun encryptFileName(name: String, bucket: String, key: BearySyncMasterKey): String {
        if (name.isEmpty()) throw ContainerException.Malformed()
        val nonce = fileNameNonce(name, bucket, key)
        val sealed = seal(
            name.toByteArray(Charsets.UTF_8), key, nonce, fileNameAAD(bucket)
        )
        val encoded = BearyCrockfordBase32.encode(nonce + sealed)
        if (encoded.length > 255) throw ContainerException.FileNameTooLong()
        return encoded
    }

    fun decryptFileName(encoded: String, bucket: String, key: BearySyncMasterKey): String {
        val payload = BearyCrockfordBase32.decode(encoded)
        if (payload == null || payload.size <= 12 + TAG_SIZE) {
            throw ContainerException.Malformed()
        }
        val plaintext = open(
            payload.copyOfRange(12, payload.size), key,
            payload.copyOfRange(0, 12), fileNameAAD(bucket),
        )
        return try {
            // 严格 UTF-8：非法序列报错而不是替换字符。
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(plaintext)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            throw ContainerException.Malformed()
        }
    }

    private fun fileNameNonce(name: String, bucket: String, key: BearySyncMasterKey): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.data, "HmacSHA256"))
        mac.update(FILE_NAME_DOMAIN.toByteArray(Charsets.UTF_8))
        mac.update(0)
        mac.update(bucket.toByteArray(Charsets.UTF_8))
        mac.update(0)
        return mac.doFinal(name.toByteArray(Charsets.UTF_8)).copyOfRange(0, 12)
    }

    private fun fileNameAAD(bucket: String): ByteArray =
        FILE_NAME_DOMAIN.toByteArray(Charsets.UTF_8) + byteArrayOf(0) +
            bucket.toByteArray(Charsets.UTF_8)

    // MARK: - 头与 AAD

    private fun makeHeader(
        key: BearySyncMasterKey,
        nonce: ByteArray,
        chunked: Boolean,
        chunkSize: Int,
    ): ByteArray {
        val header = ByteArrayOutputStream()
        header.write(MAGIC)
        header.write(VERSION)
        header.write(if (chunked) FLAG_CHUNKED else 0)
        header.write(key.keyID)
        header.write(nonce)
        if (chunked) header.write(bigEndian32(chunkSize))
        return header.toByteArray()
    }

    private fun parseHeader(bytes: ByteArray): Pair<Header, ByteArray> {
        if (bytes.size < MAGIC.size ||
            !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)
        ) {
            throw ContainerException.NotEncrypted()
        }
        if (bytes.size < HEADER_SIZE) throw ContainerException.Malformed()
        val version = bytes[8].toInt() and 0xFF
        if (version != VERSION) throw ContainerException.UnsupportedVersion(version)
        val flags = bytes[9].toInt() and 0xFF
        if (flags and FLAG_CHUNKED.inv() != 0) throw ContainerException.Malformed()
        val chunked = flags and FLAG_CHUNKED != 0
        val keyIDHex = bytes.copyOfRange(10, 18).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val nonce = bytes.copyOfRange(18, 30)
        var chunkSize: Int? = null
        var headerLength = HEADER_SIZE
        if (chunked) {
            if (bytes.size < HEADER_SIZE + 4) throw ContainerException.Malformed()
            val size = readBigEndian32(bytes, HEADER_SIZE)
            if (size <= 0 || size > MAX_CHUNK_SIZE) throw ContainerException.Malformed()
            chunkSize = size
            headerLength = HEADER_SIZE + 4
        }
        return Header(version, keyIDHex, chunked, chunkSize, headerLength) to nonce
    }

    private fun checkKeyID(header: Header, key: BearySyncMasterKey) {
        if (header.keyIDHex != key.keyIDHex) {
            throw ContainerException.KeyMismatch(header.keyIDHex)
        }
    }

    private fun aad(
        header: ByteArray,
        logicalPath: String,
        chunkIndex: Long?,
        isLast: Boolean,
    ): ByteArray {
        val path = logicalPath.toByteArray(Charsets.UTF_8)
        val aad = ByteArrayOutputStream()
        aad.write(header)
        aad.write(bigEndian32(path.size))
        aad.write(path)
        if (chunkIndex != null) {
            aad.write(bigEndian64(chunkIndex))
            aad.write(if (isLast) 1 else 0)
        }
        return aad.toByteArray()
    }

    private fun chunkNonce(base: ByteArray, index: Long): ByteArray {
        require(index in 0..0xFFFF_FFFFL)
        val bytes = base.copyOf()
        val mixed = readBigEndian32(bytes, 8) xor index.toInt()
        System.arraycopy(bigEndian32(mixed), 0, bytes, 8, 4)
        return bytes
    }

    // MARK: - GCM 与字节工具

    /** 返回密文 + tag（nonce 不重复存，已在文件头或由原名派生）。 */
    private fun seal(
        plaintext: ByteArray,
        key: BearySyncMasterKey,
        nonce: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key.secretKeySpec(), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    private fun open(
        sealed: ByteArray,
        key: BearySyncMasterKey,
        nonce: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        if (sealed.size < TAG_SIZE) throw ContainerException.Malformed()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key.secretKeySpec(), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return try {
            cipher.doFinal(sealed)
        } catch (e: AEADBadTagException) {
            throw ContainerException.AuthenticationFailed()
        }
    }

    private fun bigEndian32(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

    private fun bigEndian64(value: Long): ByteArray =
        ByteArray(8) { i -> (value ushr (56 - 8 * i)).toByte() }

    private fun readBigEndian32(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    /** InputStream.read 可能短读，循环补满或到 EOF。 */
    private fun readFully(input: InputStream, upTo: Int): ByteArray {
        val buffer = ByteArray(upTo)
        var read = 0
        while (read < upTo) {
            val n = input.read(buffer, read, upTo - read)
            if (n < 0) break
            read += n
        }
        return buffer.copyOfRange(0, read)
    }
}

/**
 * 恢复码即主密钥本身的离线备份：24 组 × 4 位 Crockford Base32
 * （字母表去掉易混 I/L/O/U），组间用连字符连接，共 96 字符。
 * 位布局与解码容错见 docs/protocol/encryption.md §4。
 */
object BearySyncRecoveryCode {

    sealed class DecodeException(message: String) : Exception(message) {
        /** 去掉分隔符后不是 96 字符。 */
        class InvalidLength : DecodeException("invalid length")

        /** 某组里有字母表外的字符（组号从 1 起，与展示一致）。 */
        class InvalidCharacter(val group: Int) :
            DecodeException("invalid character in group $group")

        /** 这些组的组内校验对不上（组号从 1 起、升序）——输错就在这几组。 */
        class GroupChecksumMismatch(val groups: List<Int>) :
            DecodeException("checksum mismatch in groups $groups")

        /** 组内校验全过但末组 CRC-16 与解出的密钥对不上。 */
        class CrcMismatch : DecodeException("crc mismatch")
    }

    const val GROUP_COUNT = 24
    const val GROUP_LENGTH = 4

    fun encode(key: BearySyncMasterKey): String {
        val chunks = keyChunks(key.data)
        val groups = ArrayList<String>(GROUP_COUNT)
        for (index in 0 until 23) {
            val chunk = chunks[index]
            val check = BearySyncChecksum.crc8(
                byteArrayOf(index.toByte(), (chunk ushr 8).toByte(), chunk.toByte())
            )
            groups.add(groupString((chunk shl 8) or check))
        }
        val crc = BearySyncChecksum.crc16(key.data)
        val check4 = BearySyncChecksum.crc8(
            byteArrayOf(23, (crc ushr 8).toByte(), crc.toByte())
        ) and 0x0F
        groups.add(groupString((crc shl 4) or check4))
        return groups.joinToString("-")
    }

    fun decode(code: String): BearySyncMasterKey {
        val normalized = normalize(code)
        if (normalized.length != GROUP_COUNT * GROUP_LENGTH) {
            throw DecodeException.InvalidLength()
        }
        val values = IntArray(GROUP_COUNT)
        for (group in 0 until GROUP_COUNT) {
            var value = 0
            for (offset in 0 until GROUP_LENGTH) {
                val digit = BearyCrockfordBase32.valueOf(
                    normalized[group * GROUP_LENGTH + offset]
                ) ?: throw DecodeException.InvalidCharacter(group + 1)
                value = (value shl 5) or digit
            }
            values[group] = value
        }

        val mismatched = ArrayList<Int>()
        val chunks = IntArray(23)
        for (index in 0 until 23) {
            val chunk = values[index] ushr 8
            val storedCheck = values[index] and 0xFF
            val expected = BearySyncChecksum.crc8(
                byteArrayOf(index.toByte(), (chunk ushr 8).toByte(), chunk.toByte())
            )
            if (storedCheck != expected) mismatched.add(index + 1)
            chunks[index] = chunk
        }
        val storedCRC = values[23] ushr 4
        val storedCheck4 = values[23] and 0x0F
        val expectedCheck4 = BearySyncChecksum.crc8(
            byteArrayOf(23, (storedCRC ushr 8).toByte(), storedCRC.toByte())
        ) and 0x0F
        if (storedCheck4 != expectedCheck4) mismatched.add(GROUP_COUNT)
        if (mismatched.isNotEmpty()) {
            throw DecodeException.GroupChecksumMismatch(mismatched)
        }

        val (keyData, paddingIsZero) = keyDataFromChunks(chunks)
        if (!paddingIsZero) {
            // 填充位非零只可能来自骗过组校验的输错；填充位落在第 22、23 组。
            throw DecodeException.GroupChecksumMismatch(listOf(22, 23))
        }
        if (BearySyncChecksum.crc16(keyData) != storedCRC) {
            throw DecodeException.CrcMismatch()
        }
        return BearySyncMasterKey.of(keyData)!!
    }

    /** 主密钥位流切成 23 片 12 位（大端位序），末尾补 20 位零。 */
    private fun keyChunks(data: ByteArray): IntArray {
        val chunks = ArrayList<Int>(23)
        var accumulator = 0
        var accumulatedBits = 0
        for (byte in data) {
            accumulator = (accumulator shl 8) or (byte.toInt() and 0xFF)
            accumulatedBits += 8
            while (accumulatedBits >= 12) {
                accumulatedBits -= 12
                chunks.add((accumulator ushr accumulatedBits) and 0xFFF)
            }
        }
        // 256 位切完剩 4 位，补零凑满最后一片；再补一片全零到 23 片。
        if (accumulatedBits > 0) {
            chunks.add((accumulator shl (12 - accumulatedBits)) and 0xFFF)
        }
        while (chunks.size < 23) chunks.add(0)
        return chunks.toIntArray()
    }

    private fun keyDataFromChunks(chunks: IntArray): Pair<ByteArray, Boolean> {
        val bytes = ByteArrayOutputStream(32)
        var accumulator = 0
        var accumulatedBits = 0
        for (chunk in chunks) {
            accumulator = (accumulator shl 12) or chunk
            accumulatedBits += 12
            while (accumulatedBits >= 8 && bytes.size() < 32) {
                accumulatedBits -= 8
                bytes.write((accumulator ushr accumulatedBits) and 0xFF)
            }
        }
        // 32 字节取完后剩下的 20 位是编码时补的零填充。
        val paddingMask = if (accumulatedBits >= 32) -1 else (1 shl accumulatedBits) - 1
        return bytes.toByteArray() to ((accumulator and paddingMask) == 0)
    }

    private fun groupString(value: Int): String {
        val chars = CharArray(4)
        for ((i, shift) in listOf(15, 10, 5, 0).withIndex()) {
            chars[i] = BearyCrockfordBase32.ALPHABET[(value ushr shift) and 31]
        }
        return String(chars)
    }

    private fun normalize(code: String): String {
        val result = StringBuilder(GROUP_COUNT * GROUP_LENGTH)
        for (char in code.uppercase()) {
            when (char) {
                '-', ' ', '\t', '\n', '\r' -> Unit
                'O' -> result.append('0')
                'I', 'L' -> result.append('1')
                else -> result.append(char)
            }
        }
        return result.toString()
    }
}

/** CRC-8/SMBUS（poly 0x07、init 0x00）与 CRC-16/CCITT-FALSE
 *  （poly 0x1021、init 0xFFFF）。只做输错检测，不做安全用途。 */
object BearySyncChecksum {
    fun crc8(bytes: ByteArray): Int {
        var crc = 0
        for (byte in bytes) {
            crc = crc xor (byte.toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 0x80 != 0) ((crc shl 1) xor 0x07) and 0xFF
                else (crc shl 1) and 0xFF
            }
        }
        return crc
    }

    fun crc16(bytes: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in bytes) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) ((crc shl 1) xor 0x1021) and 0xFFFF
                else (crc shl 1) and 0xFFFF
            }
        }
        return crc
    }
}

/** Crockford Base32：字母表 0-9 A-Z 去掉 I/L/O/U，大端位序、无填充。
 *  恢复码与加密文件名共用这一套编解码。 */
object BearyCrockfordBase32 {
    const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    fun valueOf(char: Char): Int? = ALPHABET.indexOf(char).takeIf { it >= 0 }

    fun encode(data: ByteArray): String {
        val result = StringBuilder((data.size * 8 + 4) / 5)
        var accumulator = 0
        var accumulatedBits = 0
        for (byte in data) {
            accumulator = (accumulator shl 8) or (byte.toInt() and 0xFF)
            accumulatedBits += 8
            while (accumulatedBits >= 5) {
                accumulatedBits -= 5
                result.append(ALPHABET[(accumulator ushr accumulatedBits) and 31])
            }
        }
        if (accumulatedBits > 0) {
            result.append(ALPHABET[(accumulator shl (5 - accumulatedBits)) and 31])
        }
        return result.toString()
    }

    /** 解码失败返回 null：字母表外字符、长度不可能、末尾填充位非零都算失败。
     *  大小写不敏感（云端文件名可能被服务端改大小写）。 */
    fun decode(string: String): ByteArray? {
        val bytes = ByteArrayOutputStream(string.length * 5 / 8)
        var accumulator = 0
        var accumulatedBits = 0
        for (char in string.uppercase()) {
            val digit = valueOf(char) ?: return null
            accumulator = (accumulator shl 5) or digit
            accumulatedBits += 5
            if (accumulatedBits >= 8) {
                accumulatedBits -= 8
                bytes.write((accumulator ushr accumulatedBits) and 0xFF)
            }
        }
        // 合法编码末尾只剩 0–4 位零填充；剩 5 位以上说明长度本身不可能。
        if (accumulatedBits >= 5) return null
        val paddingMask = if (accumulatedBits == 0) 0 else (1 shl accumulatedBits) - 1
        if ((accumulator and paddingMask) != 0) return null
        return bytes.toByteArray()
    }
}
