# Beary 同步端到端加密协议（BEARYENC v1）

字节级规格，与 iOS 实现逐字节兼容。权威来源（iOS 仓 `coolcoolteddy/beary-ios`）：

- `ios/App/App/BearySyncEncryptionContainer.swift`（容器 + 文件名加密）
- `ios/App/App/BearySyncEncryptionKey.swift`（主密钥、恢复码、CRC、Crockford Base32）
- `ios/App/BearyCoreTests/BearySyncEncryptionTests.swift`（固定向量）

安卓实现：`app/src/main/java/com/teddyhn/beary/crypto/BearyEncryptionContainer.kt`，
向量测试：`app/src/test/java/com/teddyhn/beary/crypto/BearyEncryptionContainerTest.kt`。

约定：多字节整数一律**大端**；位流一律**大端位序**（最高位先出）。
加密算法 AES-256-GCM，tag 16 字节，nonce 12 字节。主密钥 32 字节，
只在本机生成，永不上传明文；云端只存密文。

## 1. 主密钥与 keyID

- 主密钥：32 字节安全随机。
- `keyID = SHA-256(主密钥)[0..8)`，写进每个密文文件头，只用来核对
  多设备是不是同一把钥匙。十六进制表示为小写、16 字符。

## 2. 容器格式

### 2.1 文件头

| 偏移 | 长度 | 内容 |
|---|---|---|
| 0 | 8 | 魔数 ASCII `BEARYENC`（`42 45 41 52 59 45 4E 43`） |
| 8 | 1 | 版本 = `1` |
| 9 | 1 | 标志：bit0 = 分块；其余位保留、必须为 0 |
| 10 | 8 | keyID（见 §1） |
| 18 | 12 | nonce，每文件独立随机 |
| 30 | 4 | 仅分块时有：明文块大小（大端 UInt32） |

头长：非分块 30 字节，分块 34 字节。

### 2.2 载荷

- 非分块：`AES-256-GCM(明文)` 的密文 ‖ 16 字节 tag（nonce 已在头里，不重复存）。
- 分块：逐块记录 `[4 字节密文长（大端 UInt32）][密文 ‖ tag]`；
  密文长 = 该块明文长 + 16。除末块外每块明文恰为块大小；
  末块明文 1..块大小字节（明文恰为块大小整数倍时末块是满块，
  不产生空末块；空明文永不分块）。

分块判定：明文长度 **>** 块大小才分块（等于不分块）。
默认块大小 8 MiB（`8 * 1024 * 1024`）；解密接受的块大小上限
64 MiB，头里超出（或为 0）按损坏处理，防伪造头诱导超大内存分配。

### 2.3 分块 nonce 派生

第 `i` 块（从 0 起）的 nonce = 头 nonce 前 8 字节原样 ‖
（头 nonce 末 4 字节按大端 UInt32 与 `i` 异或）的大端 4 字节。
块序号上限 `2^32 - 1`（块数上限 2^32）。

非分块直接用头 nonce。

### 2.4 AAD（附加认证数据）

```
AAD = 文件头全部字节（30 或 34，含块大小字段）
    ‖ UInt32BE(逻辑路径 UTF-8 字节数)
    ‖ 逻辑路径 UTF-8（如 "entries/<id>.json"、"media/photo.heic"）
    ‖ [仅分块] UInt64BE(块序号) ‖ 1 字节是否末块（1 / 0）
```

逻辑路径进 AAD：云端把文件换位（路径不对）、截断末块、调换块序，
解密都认证失败。文件头本身也在 AAD 里，改 keyID/标志/块大小同样失败
（keyID 不符在进 GCM 前先单独报错，见 §2.6）。

### 2.5 双读判定（迁移期）

读文件先看前 8 字节：有魔数按 v1 解密，无魔数按旧明文原样读；
写一律写密文（由同步层开关决定，见 iOS `BearySyncEncryption.swift`：
开启但本机无密钥时写直接失败、绝不回落明文）。
明文本身恰好以 `BEARYENC` 开头会被当密文——JSON/媒体载荷不会撞上。

### 2.6 解密校验顺序与错误

按此顺序，错误种类与 iOS `ContainerError` 一一对应：

1. 无魔数 → `notEncrypted`（双读判定下即旧明文）。
2. 头不足 30 字节（分块不足 34）→ `malformed`。
3. 版本 ≠ 1 → `unsupportedVersion(version)`。
4. 标志保留位非 0 → `malformed`。
5. 分块块大小为 0 或 > 64 MiB → `malformed`。
6. 头 keyID ≠ 本机主密钥 keyID → `keyMismatch(containerKeyIDHex)`
   （不进 GCM）。
7. 非分块：载荷 < 16 字节 → `malformed`；GCM 认证失败 →
   `authenticationFailed`。
8. 分块逐块：
   - 记录头（4 字节长）读不满、或记录体读不满 → `truncated`；
   - 记录长 < 16 或 > 块大小 + 16 → `malformed`；
   - 非末块记录长 ≠ 块大小 + 16 → `malformed`；
   - GCM 认证失败 → `authenticationFailed`。
   - 末块判定：该记录恰好结束于文件尾。整块截掉末块时，
     新的「末块」在 AAD 里末块标志对不上 → `authenticationFailed`
     （不是 truncated）；截在记录中间才是 `truncated`。
   - 末尾多塞字节：原末块变非末块（长度不合规或认证失败），必报错。

流式文件版语义同上（大媒体不整文件进内存）：先写同目录临时文件、
成功才原子替换目标，失败不留半成品、原目标不动；非分块载荷超过
64 MiB + 16 按损坏处理（`malformed`），防伪造文件把整文件读进内存。

## 3. 文件名加密

云端目录只保留粗粒度分桶（`entries` / `media` / `meta`），文件名加密：

```
域分隔串 D = "beary-sync-filename-v1"（ASCII）
nonce  = HMAC-SHA256(主密钥, D ‖ 0x00 ‖ bucket UTF-8 ‖ 0x00 ‖ 原名 UTF-8)[0..12)
AAD    = D ‖ 0x00 ‖ bucket UTF-8
载荷   = nonce ‖ AES-256-GCM(原名 UTF-8) 密文 ‖ tag
密文名 = CrockfordBase32(载荷)（§5，无填充）
```

- nonce 确定性派生：同一原名在同一分桶永远同一密文名，增量同步
  不用靠清单做名字映射；不同原名 nonce 不同，无 GCM nonce 复用。
  代价是服务商能看出「还是同一个文件」——稳定文件名本来就暴露这一点。
- bucket 进 nonce 派生与 AAD：密文名挪到别的分桶解不开。
- 原名为空 → `malformed`；密文名超过 255 字符 → `fileNameTooLong`。
- 解码：Base32 解码失败、或载荷 ≤ 12 + 16 字节 → `malformed`；
  认证失败 → `authenticationFailed`；明文非 UTF-8 → `malformed`。
  解码大小写不敏感（服务端可能改文件名大小写）。

## 4. 恢复码

恢复码即主密钥本身的离线备份：24 组 × 4 位 Crockford Base32（§5），
组间连字符，共 96 字符（不含连字符）。

位布局（每组 4 字符 = 20 位，大端）：

- 第 1–23 组：高 12 位是主密钥位流的连续分片
  （23 × 12 = 276 位 = 256 位密钥 + 20 位零填充），
  低 8 位是组内校验 `CRC-8(组序号字节 ‖ 分片大端 2 字节)`，
  组序号从 0 起。输错任何一组当场能指出是哪一组。
- 第 24 组：高 16 位是 `CRC-16(主密钥 32 字节)`，
  低 4 位是 `CRC-8(23 ‖ CRC-16 大端 2 字节)` 的低半字节。

CRC 参数：

- CRC-8/SMBUS：poly `0x07`，init `0x00`，无反射、无异或输出。
  校验值：`CRC-8("123456789") = 0xF4`。
- CRC-16/CCITT-FALSE：poly `0x1021`，init `0xFFFF`，无反射、无异或输出。
  校验值：`CRC-16("123456789") = 0x29B1`。

解码容错：大小写不敏感；连字符/空格/Tab/换行可有可无；
`O` 按 `0`、`I`/`L` 按 `1` 认；`U` 不在字母表内、报错定位。

解码错误（与 iOS `DecodeError` 对应）：

1. 去分隔符后不是 96 字符 → `invalidLength`。
2. 某组有字母表外字符 → `invalidCharacter(group)`，组号从 1 起。
3. 组内校验对不上 → `groupChecksumMismatch(groups)`，
   组号从 1 起、升序，含第 24 组的低 4 位校验。
4. 20 位零填充非零（骗过组校验的输错，填充落在第 22、23 组）
   → `groupChecksumMismatch([22, 23])`。
5. 组校验全过但 CRC-16 与解出密钥对不上 → `crcMismatch`。

## 5. Crockford Base32

- 字母表（32 字符）：`0123456789ABCDEFGHJKMNPQRSTVWXYZ`
  （0-9 A-Z 去掉易混的 I/L/O/U）。
- 编码：大端位序，每 5 位一字符，无填充；末尾不足 5 位的位
  左移补零到 5 位。空输入 → 空串；`[0x00]` → `"00"`。
- 解码：大小写不敏感。失败（返回空/null）情形：字母表外字符；
  末尾剩余位 ≥ 5（长度本身不可能，如单字符 `"0"`）；
  末尾填充位非零（如 `"01"`）。空串 → 空字节。

## 6. 固定测试向量

来源：iOS `BearySyncEncryptionTests`（其注释称由独立参考实现
Python + AES-GCM 按格式说明算出）；安卓移植时已用 Python
`cryptography` 按本文规格独立复算，全部逐字节一致。

公共输入：主密钥 = `00 01 02 … 1F`（0..31），
固定 nonce = `A0 A1 … AB`，keyID hex = `630dcd2966c43366`。

### 6.1 非分块容器

明文 `{"id":"abc","body":"hello"}`，逻辑路径 `entries/abc.json`，
默认块大小。容器共 73 字节（头 30 + 密文 27 + tag 16），hex：

```
4245415259454e430100630dcd2966c43366
a0a1a2a3a4a5a6a7a8a9aaab
9d3a154967f120de0006a5ff2518afba098e6332fad22e00f32c5b
f7d50b66ec5c661b228f195786b9ff68
```

### 6.2 分块容器

明文 2500 字节，`byte[i] = (i * 7 + 3) % 256`；逻辑路径
`media/photo.heic`，块大小 1024。容器 2594 字节
（头 34 + 记录 (4+1024+16) × 2 + (4+452+16)），
SHA-256 = `ca9a6aa2f49a45a506c5a3eae00f0b02dab848cd7a147d61302435d541139f3f`。

### 6.3 文件名

- `abc-123.json` @ `entries` →
  `6YP6X7RNXSZMH9MKCNXHEFT9FT5A6PDHH0BHXJV14EEKF30PTKBXJC9N1WMTJ9KT`
- `IMG_0001.HEIC` @ `media` →
  `7F3QNQW7HZ82YKZG4QVRTN9KM8QDQ8DWN6BSNTVNE0D0XS53875YD4FEH71MMEZ24C`

### 6.4 恢复码

主密钥 `00..1F`：

```
0000-20KG-0C26-81FJ-0R4C-E24K-1444-M2X5-1G0Z-T3QS-1WAY-04CV-
2888-6562-2MC9-C5TW-309S-J6HJ-3CBZ-R7DG-3RDN-Y051-006Z-4ESN
```

全零主密钥：

```
0000-003B-006P-005X-005B-0060-003X-000P-002H-001T-0047-007C-
007T-004H-001C-0027-0052-0069-003M-000Z-0009-0032-006Z-Y566
```

## 7. 安卓侧注记

- 实现只用 `javax.crypto`（`AES/GCM/NoPadding`，tag 128 位）+
  `java.security.MessageDigest` / `javax.crypto.Mac`（HmacSHA256），
  无第三方依赖，minSdk 26 可用。
- 主密钥存放（Keystore / 恢复码导入流程）不在本文件范围，
  后续切片接；本文件只管格式与加解密原语。
- nonce 注入参数只给单测向量用，生产路径恒为 `SecureRandom`。
