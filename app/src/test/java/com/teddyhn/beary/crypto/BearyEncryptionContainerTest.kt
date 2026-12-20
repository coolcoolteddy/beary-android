package com.teddyhn.beary.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// 同步端到端加密单测：密钥/恢复码/BEARYENC v1 容器/文件名。
// 固定向量取自 iOS BearySyncEncryptionTests（其注释称由独立参考实现
// Python + AES-GCM 按格式说明算出）；移植时已用 Python cryptography
// 按 docs/protocol/encryption.md 独立复算，全部逐字节一致。
class BearyEncryptionContainerTest {

    private val key = BearySyncMasterKey.of(ByteArray(32) { it.toByte() })!!
    private val otherKey = BearySyncMasterKey.of(ByteArray(32) { (it + 32).toByte() })!!
    private val fixedNonce = ByteArray(12) { (0xA0 + it).toByte() }

    private fun dataFromHex(hex: String): ByteArray =
        ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun patternedData(count: Int): ByteArray =
        ByteArray(count) { ((it * 7 + 3) % 256).toByte() }

    private inline fun <reified T : Exception> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Exception) {
            if (e is T) return e
            throw AssertionError("expected ${T::class.simpleName}, got $e")
        }
        fail("expected ${T::class.simpleName}, nothing thrown")
        throw AssertionError("unreachable")
    }

    // MARK: - 校验与密钥标识

    @Test
    fun checksumStandardVectors() {
        val digits = "123456789".toByteArray(Charsets.US_ASCII)
        assertEquals(0xF4, BearySyncChecksum.crc8(digits))
        assertEquals(0x29B1, BearySyncChecksum.crc16(digits))
    }

    @Test
    fun keyIDVector() {
        assertEquals("630dcd2966c43366", key.keyIDHex)
        assertEquals(8, key.keyID.size)
    }

    @Test
    fun generateProducesDistinct256BitKeys() {
        val first = BearySyncMasterKey.generate()
        val second = BearySyncMasterKey.generate()
        assertEquals(32, first.data.size)
        assertFalse(first.data.contentEquals(second.data))
        assertEquals(16, first.keyIDHex.length)
    }

    @Test
    fun keyRejectsWrongLength() {
        assertNull(BearySyncMasterKey.of(ByteArray(31)))
        assertNull(BearySyncMasterKey.of(ByteArray(33)))
        assertNull(BearySyncMasterKey.of(ByteArray(0)))
    }

    // MARK: - 恢复码

    @Test
    fun recoveryCodeVector() {
        val expected = "0000-20KG-0C26-81FJ-0R4C-E24K-1444-M2X5-1G0Z-T3QS-" +
            "1WAY-04CV-2888-6562-2MC9-C5TW-309S-J6HJ-3CBZ-R7DG-3RDN-" +
            "Y051-006Z-4ESN"
        assertEquals(expected, BearySyncRecoveryCode.encode(key))
        assertArrayEquals(key.data, BearySyncRecoveryCode.decode(expected).data)

        val zeroKey = BearySyncMasterKey.of(ByteArray(32))!!
        val zeroExpected = "0000-003B-006P-005X-005B-0060-003X-000P-002H-" +
            "001T-0047-007C-007T-004H-001C-0027-0052-0069-003M-000Z-" +
            "0009-0032-006Z-Y566"
        assertEquals(zeroExpected, BearySyncRecoveryCode.encode(zeroKey))
        assertArrayEquals(zeroKey.data, BearySyncRecoveryCode.decode(zeroExpected).data)
    }

    @Test
    fun recoveryCodeRoundTripRandomKeys() {
        repeat(50) {
            val random = BearySyncMasterKey.generate()
            val code = BearySyncRecoveryCode.encode(random)
            assertEquals(24, code.split("-").size)
            assertArrayEquals(random.data, BearySyncRecoveryCode.decode(code).data)
        }
    }

    @Test
    fun recoveryCodeNormalization() {
        val code = BearySyncRecoveryCode.encode(key)
        // 小写 + 空格分隔
        val spaced = code.lowercase().replace('-', ' ')
        assertArrayEquals(key.data, BearySyncRecoveryCode.decode(spaced).data)
        // 无分隔符
        val joined = code.replace("-", "")
        assertArrayEquals(key.data, BearySyncRecoveryCode.decode(joined).data)
        // 手抄混淆：0 写成 O、1 写成 L
        val confused = code.replace('0', 'O').replace('1', 'L')
        assertArrayEquals(key.data, BearySyncRecoveryCode.decode(confused).data)
    }

    @Test
    fun recoveryCodeTypoLocatesGroup() {
        val code = BearySyncRecoveryCode.encode(key)
        // 第 3 组首字符 0 -> 1（数据位输错）
        val groups = code.split("-").toMutableList()
        groups[2] = "1C26"
        val e1 = assertThrows<BearySyncRecoveryCode.DecodeException.GroupChecksumMismatch> {
            BearySyncRecoveryCode.decode(groups.joinToString("-"))
        }
        assertEquals(listOf(3), e1.groups)
        // 第 3、10 组同时输错，两个组号都报出来
        groups[9] = "T8QS"
        val e2 = assertThrows<BearySyncRecoveryCode.DecodeException.GroupChecksumMismatch> {
            BearySyncRecoveryCode.decode(groups.joinToString("-"))
        }
        assertEquals(listOf(3, 10), e2.groups)
        // 末组（CRC-16 组）末字符输错，定位到第 24 组
        val lastGroups = code.split("-").toMutableList()
        lastGroups[23] = "4ESP"
        val e3 = assertThrows<BearySyncRecoveryCode.DecodeException.GroupChecksumMismatch> {
            BearySyncRecoveryCode.decode(lastGroups.joinToString("-"))
        }
        assertEquals(listOf(24), e3.groups)
    }

    @Test
    fun recoveryCodeInvalidCharacterAndLength() {
        val code = BearySyncRecoveryCode.encode(key)
        val groups = code.split("-").toMutableList()
        groups[4] = "0U4C"
        val e = assertThrows<BearySyncRecoveryCode.DecodeException.InvalidCharacter> {
            BearySyncRecoveryCode.decode(groups.joinToString("-"))
        }
        assertEquals(5, e.group)
        assertThrows<BearySyncRecoveryCode.DecodeException.InvalidLength> {
            BearySyncRecoveryCode.decode("0000-20KG")
        }
        assertThrows<BearySyncRecoveryCode.DecodeException.InvalidLength> {
            BearySyncRecoveryCode.decode("")
        }
    }

    // MARK: - 容器：固定向量与往返

    @Test
    fun containerVector() {
        val plaintext = "{\"id\":\"abc\",\"body\":\"hello\"}".toByteArray(Charsets.UTF_8)
        val expectedHex = "4245415259454e430100630dcd2966c43366" +
            "a0a1a2a3a4a5a6a7a8a9aaab" +
            "9d3a154967f120de0006a5ff2518afba098e6332fad22e00f32c5b" +
            "f7d50b66ec5c661b228f195786b9ff68"
        val container = BearyEncryptionContainer.encrypt(
            plaintext, key, "entries/abc.json",
            BearyEncryptionContainer.DEFAULT_CHUNK_SIZE, fixedNonce,
        )
        assertArrayEquals(dataFromHex(expectedHex), container)
        assertArrayEquals(
            plaintext,
            BearyEncryptionContainer.decrypt(
                dataFromHex(expectedHex), key, "entries/abc.json"
            ),
        )
    }

    @Test
    fun containerRoundTripAndRandomNonce() {
        for (plaintext in listOf(ByteArray(0), "x".toByteArray(), ByteArray(100_000))) {
            val container = BearyEncryptionContainer.encrypt(
                plaintext, key, "entries/a.json"
            )
            assertTrue(BearyEncryptionContainer.isEncrypted(container))
            assertArrayEquals(
                plaintext,
                BearyEncryptionContainer.decrypt(container, key, "entries/a.json"),
            )
        }
        val plaintext = "same".toByteArray()
        val first = BearyEncryptionContainer.encrypt(plaintext, key, "entries/a.json")
        val second = BearyEncryptionContainer.encrypt(plaintext, key, "entries/a.json")
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun containerTamperAndWrongKeyAndWrongPath() {
        val plaintext = "{\"id\":\"abc\"}".toByteArray(Charsets.UTF_8)
        val container = BearyEncryptionContainer.encrypt(
            plaintext, key, "entries/abc.json",
            BearyEncryptionContainer.DEFAULT_CHUNK_SIZE, fixedNonce,
        )

        // 密文翻一位
        var tampered = container.copyOf()
        tampered[tampered.size - 20] = (tampered[tampered.size - 20].toInt() xor 0x01).toByte()
        assertThrows<ContainerException.AuthenticationFailed> {
            BearyEncryptionContainer.decrypt(tampered, key, "entries/abc.json")
        }
        // tag 翻一位
        tampered = container.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0x01).toByte()
        assertThrows<ContainerException.AuthenticationFailed> {
            BearyEncryptionContainer.decrypt(tampered, key, "entries/abc.json")
        }
        // 版本改成 2
        tampered = container.copyOf()
        tampered[8] = 2
        val versionError = assertThrows<ContainerException.UnsupportedVersion> {
            BearyEncryptionContainer.decrypt(tampered, key, "entries/abc.json")
        }
        assertEquals(2, versionError.version)
        // 标志保留位被置上
        tampered = container.copyOf()
        tampered[9] = 0x02
        assertThrows<ContainerException.Malformed> {
            BearyEncryptionContainer.decrypt(tampered, key, "entries/abc.json")
        }
        // keyID 被改：先报钥匙对不上，不进 GCM
        tampered = container.copyOf()
        tampered[10] = (tampered[10].toInt() xor 0xFF).toByte()
        assertThrows<ContainerException.KeyMismatch> {
            BearyEncryptionContainer.decrypt(tampered, key, "entries/abc.json")
        }
        // 错钥匙
        val mismatch = assertThrows<ContainerException.KeyMismatch> {
            BearyEncryptionContainer.decrypt(container, otherKey, "entries/abc.json")
        }
        assertEquals(key.keyIDHex, mismatch.containerKeyIDHex)
        // 逻辑路径不对（云端换位）：AAD 对不上
        assertThrows<ContainerException.AuthenticationFailed> {
            BearyEncryptionContainer.decrypt(container, key, "entries/other.json")
        }
        // 魔数被改：按旧明文判定，decrypt 明确报 NotEncrypted
        tampered = container.copyOf()
        tampered[0] = 'X'.code.toByte()
        assertFalse(BearyEncryptionContainer.isEncrypted(tampered))
        assertThrows<ContainerException.NotEncrypted> {
            BearyEncryptionContainer.decrypt(tampered, key, "entries/abc.json")
        }
    }

    // MARK: - 容器：分块

    @Test
    fun chunkedContainerVector() {
        val plaintext = patternedData(2500)
        val container = BearyEncryptionContainer.encrypt(
            plaintext, key, "media/photo.heic", chunkSize = 1024, nonce = fixedNonce,
        )
        assertEquals(2594, container.size)
        val sha256Hex = MessageDigest.getInstance("SHA-256").digest(container)
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        assertEquals(
            "ca9a6aa2f49a45a506c5a3eae00f0b02dab848cd7a147d61302435d541139f3f",
            sha256Hex,
        )
        val header = BearyEncryptionContainer.inspectHeader(container)
        assertEquals(true, header?.isChunked)
        assertEquals(1024, header?.chunkSize)
        assertEquals(key.keyIDHex, header?.keyIDHex)
        assertArrayEquals(
            plaintext,
            BearyEncryptionContainer.decrypt(container, key, "media/photo.heic"),
        )
    }

    @Test
    fun chunkThresholdBoundary() {
        val atThreshold = BearyEncryptionContainer.encrypt(
            patternedData(1024), key, "media/a.bin", chunkSize = 1024, nonce = fixedNonce,
        )
        assertEquals(false, BearyEncryptionContainer.inspectHeader(atThreshold)?.isChunked)
        val overThreshold = BearyEncryptionContainer.encrypt(
            patternedData(1025), key, "media/a.bin", chunkSize = 1024, nonce = fixedNonce,
        )
        assertEquals(true, BearyEncryptionContainer.inspectHeader(overThreshold)?.isChunked)
        assertArrayEquals(
            patternedData(1025),
            BearyEncryptionContainer.decrypt(overThreshold, key, "media/a.bin"),
        )
    }

    @Test
    fun chunkedTamperReorderTruncate() {
        val plaintext = patternedData(2500)
        val container = BearyEncryptionContainer.encrypt(
            plaintext, key, "media/photo.heic", chunkSize = 1024, nonce = fixedNonce,
        )
        val headerLength = 34
        val recordLength = 4 + 1024 + 16

        // 第二块密文翻一位
        val tampered = container.copyOf()
        val flipAt = headerLength + recordLength + 10
        tampered[flipAt] = (tampered[flipAt].toInt() xor 0x01).toByte()
        assertThrows<ContainerException.AuthenticationFailed> {
            BearyEncryptionContainer.decrypt(tampered, key, "media/photo.heic")
        }
        // 前两块调换顺序（块序号进 AAD + nonce 派生，调换必失败）
        val reordered = container.copyOfRange(0, headerLength) +
            container.copyOfRange(
                headerLength + recordLength, headerLength + 2 * recordLength
            ) +
            container.copyOfRange(headerLength, headerLength + recordLength) +
            container.copyOfRange(headerLength + 2 * recordLength, container.size)
        assertThrows<ContainerException.AuthenticationFailed> {
            BearyEncryptionContainer.decrypt(reordered, key, "media/photo.heic")
        }
        // 截断在记录中间
        assertThrows<ContainerException.Truncated> {
            BearyEncryptionContainer.decrypt(
                container.copyOfRange(0, container.size - 10), key, "media/photo.heic"
            )
        }
        // 整块截掉末块：末块标志进 AAD，认证失败
        assertThrows<ContainerException.AuthenticationFailed> {
            BearyEncryptionContainer.decrypt(
                container.copyOfRange(0, headerLength + 2 * recordLength),
                key, "media/photo.heic",
            )
        }
        // 末尾多塞一字节
        assertThrows<ContainerException> {
            BearyEncryptionContainer.decrypt(container + byteArrayOf(0), key, "media/photo.heic")
        }
    }

    // MARK: - 双读判定

    @Test
    fun dualReadPlaintextPassthrough() {
        val plaintext = "{\"id\":\"old\"}".toByteArray(Charsets.UTF_8)
        assertFalse(BearyEncryptionContainer.isEncrypted(plaintext))
        assertNull(BearyEncryptionContainer.inspectHeader(plaintext))
        assertArrayEquals(
            plaintext,
            BearyEncryptionContainer.decryptOrPlaintext(plaintext, key, "entries/old.json"),
        )
        assertFalse(BearyEncryptionContainer.isEncrypted(ByteArray(0)))
        assertFalse(BearyEncryptionContainer.isEncrypted("BEARY".toByteArray()))
    }

    // MARK: - 流式版

    @Test
    fun streamingRoundTrip() {
        val plaintext = patternedData(2500)
        val encrypted = ByteArrayOutputStream()
        BearyEncryptionContainer.encryptStream(
            ByteArrayInputStream(plaintext), encrypted, key, "media/photo.heic",
            chunkSize = 1024,
        )
        assertTrue(BearyEncryptionContainer.isEncrypted(encrypted.toByteArray()))
        assertFalse(BearyEncryptionContainer.isEncrypted(plaintext))
        val restored = ByteArrayOutputStream()
        BearyEncryptionContainer.decryptStream(
            ByteArrayInputStream(encrypted.toByteArray()), restored, key, "media/photo.heic",
        )
        assertArrayEquals(plaintext, restored.toByteArray())

        // 小文件不分块
        val small = "{\"id\":\"s\"}".toByteArray(Charsets.UTF_8)
        val smallEncrypted = ByteArrayOutputStream()
        BearyEncryptionContainer.encryptStream(
            ByteArrayInputStream(small), smallEncrypted, key, "entries/s.json",
            chunkSize = 1024,
        )
        assertEquals(
            false,
            BearyEncryptionContainer.inspectHeader(smallEncrypted.toByteArray())?.isChunked,
        )
        val smallRestored = ByteArrayOutputStream()
        BearyEncryptionContainer.decryptStream(
            ByteArrayInputStream(smallEncrypted.toByteArray()), smallRestored, key,
            "entries/s.json",
        )
        assertArrayEquals(small, smallRestored.toByteArray())

        // 篡改后解密失败
        val tampered = encrypted.toByteArray()
        tampered[tampered.size - 5] = (tampered[tampered.size - 5].toInt() xor 0x01).toByte()
        assertThrows<ContainerException.AuthenticationFailed> {
            BearyEncryptionContainer.decryptStream(
                ByteArrayInputStream(tampered), ByteArrayOutputStream(), key,
                "media/photo.heic",
            )
        }
        // 明文走 decryptStream 明确报 NotEncrypted
        assertThrows<ContainerException.NotEncrypted> {
            BearyEncryptionContainer.decryptStream(
                ByteArrayInputStream(plaintext), ByteArrayOutputStream(), key,
                "media/photo.heic",
            )
        }
    }

    // MARK: - 文件名加密

    @Test
    fun fileNameVectorAndRoundTrip() {
        val encoded = BearyEncryptionContainer.encryptFileName("abc-123.json", "entries", key)
        assertEquals(
            "6YP6X7RNXSZMH9MKCNXHEFT9FT5A6PDHH0BHXJV14EEKF30PTKBXJC9N1WMTJ9KT",
            encoded,
        )
        assertEquals(
            "abc-123.json",
            BearyEncryptionContainer.decryptFileName(encoded, "entries", key),
        )
        // 确定性：同一原名同一分桶永远同一密文名（增量同步靠这个）
        assertEquals(
            encoded,
            BearyEncryptionContainer.encryptFileName("abc-123.json", "entries", key),
        )
        // 服务端把文件名改成小写也能解
        assertEquals(
            "abc-123.json",
            BearyEncryptionContainer.decryptFileName(encoded.lowercase(), "entries", key),
        )
        // 中文名往返
        val chineseName = "日记-2026.json"
        val chineseEncoded =
            BearyEncryptionContainer.encryptFileName(chineseName, "entries", key)
        assertEquals(
            chineseName,
            BearyEncryptionContainer.decryptFileName(chineseEncoded, "entries", key),
        )
    }

    @Test
    fun fileNameBucketBindingAndTamper() {
        val encoded = BearyEncryptionContainer.encryptFileName("IMG_0001.HEIC", "media", key)
        assertEquals(
            "7F3QNQW7HZ82YKZG4QVRTN9KM8QDQ8DWN6BSNTVNE0D0XS53875YD4FEH71MMEZ24C",
            encoded,
        )
        // 挪到别的分桶解不开；同名在别的分桶密文名也不同
        assertThrows<ContainerException> {
            BearyEncryptionContainer.decryptFileName(encoded, "entries", key)
        }
        assertFalse(
            BearyEncryptionContainer.encryptFileName("IMG_0001.HEIC", "entries", key) == encoded
        )
        // 错钥匙解不开
        assertThrows<ContainerException> {
            BearyEncryptionContainer.decryptFileName(encoded, "media", otherKey)
        }
        // 篡改一位
        val tampered = encoded.toCharArray()
        tampered[10] = if (tampered[10] == '0') '1' else '0'
        assertThrows<ContainerException> {
            BearyEncryptionContainer.decryptFileName(String(tampered), "media", key)
        }
        // 超长原名明确报错，不产出超 255 字符的云端文件名
        assertThrows<ContainerException.FileNameTooLong> {
            BearyEncryptionContainer.encryptFileName("a".repeat(200), "media", key)
        }
    }

    // MARK: - Base32

    @Test
    fun base32RoundTripAndInvalid() {
        for (count in 0..64) {
            val data = patternedData(count)
            assertArrayEquals(
                data,
                BearyCrockfordBase32.decode(BearyCrockfordBase32.encode(data)),
            )
        }
        assertEquals("00", BearyCrockfordBase32.encode(byteArrayOf(0)))
        assertNull(BearyCrockfordBase32.decode("01"))
        assertNull(BearyCrockfordBase32.decode("0"))
        assertNull(BearyCrockfordBase32.decode("0U"))
        assertArrayEquals(ByteArray(0), BearyCrockfordBase32.decode(""))
    }
}
