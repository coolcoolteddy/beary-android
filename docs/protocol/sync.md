# 同步协议盘点（安卓 P3 实现面）

盘点时点：2026-12-20。来源：iOS 仓 `coolcoolteddy/beary-ios` main（gh api 只读，未 clone）
的 `BearySyncTransport` / `BearyEntrySyncStore` / `BearyDraftSync` / `BearyBookSync` /
`BearySettingsSyncMerge` / `BearyProfileAssetsSync` / `BearyCloudKitMapping` /
`BearyLAN*`，及 `~/workspace/cloudkit-schema/SCHEMA.md`（2026-12-20 已部署生产 10 类型）。
未真机验；本文只定协议面，不证明 iOS 现行实现无 bug。

**状态标记**：`冻结`＝已在 main、安卓须逐字对齐才能互通；`在队`＝PR open 未合入，
安卓按其目标形态实现、但合入前不得宣称与 iOS 互通；`未定`＝需 Li 或后续协议决定。

## 0. 总口径

- 纯本地优先、单桶：日记不认账号，登录只管 Plus/设置/同步资格；游客可离线写。
  同步失败/401 不清本地、不回滚本地写（本地先行）。
- 同步路只有两条活路：iCloud（CloudKit，安卓进不去）与 LAN（配对设备直连）。
  服务器正文同步已删（休眠代码不选路），WebDAV/Dropbox 已删。
  **结论：安卓↔iOS 互通面 = LAN 一条路**；CloudKit 记录类型对安卓只是数据模型镜像
  （字段/墓碑语义对齐），不建 CloudKit 客户端。安卓↔安卓跨网同步无现行路（见 §9 未定）。
- 「只留在这台手机」（deviceOnly）与本地独有篇永不外发：日记、草稿、收藏、归属、
  附件、purge 墓碑（记 `purge-local`）全部过滤；暗格/上锁照常同步（进 LAN/iCloud），
  但不进通知/搜索/MCP（与同步协议无关，勿混）。
- 全路共用同一套合并逻辑，transport 只换底：LAN 回包与旧云 API 同形
  （snake_case JSON，`convertFromSnakeCase` 解码）。安卓应照此分层：
  本地 store → 合并/裁决（纯函数）→ transport，避免每条腿各写一份合并。
- 时间戳一律 epoch 毫秒 Int64；本地编辑 `updatedAt = max(nowMs, 旧值+1)` 防同毫秒自撞。
- 解码毒丸隔离（冻结语义）：远端逐条解码失败前 3 轮整轮失败、不进收尾（缺一条会被
  finalize 当对端已删）；第 4 轮起隔离该 id、保留本机副本、其余照常，远端修好自动解除。
  安卓全集交换腿必须实现等价保护，否则一条坏记录能删本机数据。

## 1. 同步腿清单（P3 要实现的全集）

transport 抽象（`BearySyncTransport`）共 9 条腿 + 媒体。LAN wire op 名冻结如下
（`BearyLANSync` 常量，proto=1）：

| 腿 | LAN op | 形态 | 备注 |
|---|---|---|---|
| 日记 | `fetchEntries` `fetchEntry` `publishEntry` `updateEntry` `deleteEntry` | 分页拉（50/页，`before`+`beforeId` 游标，createdAt DESC、id DESC）+ 逐篇推 | 推前先交换 purge 墓碑（§3） |
| 回收站 | `fetchTrash` `purgeTrash` `restoreTrash` | 分页（50，`before`=末条 deleted_at 毫秒字符串） | restore 只有 LAN 需要显式 op |
| purge 墓碑 | `syncPurges` | 全集交换 `{purges:[…]}` | 日记腿推之前先跑；旧对端回 unknown-op 不堵日记腿 |
| 收藏 | `syncBookmarks` | 全集 `{bookmarks:[…]}` | 含取消收藏墓碑 |
| 草稿 | `syncDrafts` | 全集 `{drafts:[…]}` | 只文字+payload 元数据，媒体字节不随草稿走 |
| 日记本+归属 | `syncBooks` | 全集 `{books:{books,assignments,coverDataByHash}}` | 封面字节按 sha256 内联（512px JPEG） |
| 设置 | `syncSettings` | 全集 `{settings:[…]}` | 白名单键（§2.7），其余双向过滤 |
| 头像+评论/批注 | `syncProfileAssets` `fetchProfileAsset` | 全集 + negotiate 两阶段（先算 wantHashes 再补字节） | 头像字节可内联 base64，评论图按 hash 拉 |
| 附件 | `syncAttachments` `fetchAttachmentBytes` | 全集 meta + 按 hash 拉字节 | 大附件进度只进同步条 |
| 媒体 | `media-init` `media-complete` `media-abort` + 媒体帧 + `media-part-ack` | 分片会话（§6） | 图片/视频/语音/附件字节共用 |
| 握手 | `hello`（op） | 见 §6 | proto 必须相等才接 |

不进同步腿（冻结）：快照、搜索索引、MCP 收件箱（队列在打开时处理）、Plus 状态
（服务器只同步 Plus）、草稿图片字节（靠既有媒体腿先行上传、payload 只带 key）。
批注随评论记录走（anchor 字段），不是独立腿。

一轮顺序要点：purge 墓碑先行 → 日记拉取合并 → 推本地改动 → 其余全集腿；
草稿/本腿内部「先推墓碑 → 拉取合并 → 推本地」。失败静默、下轮 kick 重试，不弹 toast；
触发点：回前台、本地改动后 3 秒防抖合批、手动下拉。

## 2. 记录格式（冻结，字段名逐字）

### 2.1 日记 Entry
id（字符串，LAN 新建为 `lan-<uuid>` 待对账，见 §9）、content、title、createdAt、
updatedAt（毫秒）、tags、weather、temperatureC、locationName/District/Latitude/
Longitude/Country/Region/City/Street、quoteId、tzName（分天靠它，必同步）、
images（key 列表）、imageDims/liveVideos（JSON 字符串）、videoKey/videoPosterHash/
videoDuration、voiceKey/voiceDuration/voiceFileExtension、archived/archivedAt（暗格）、
faceLocked/faceLockedAt（上锁）、originalPending。置顶 isPinned 随篇走（元标记）。
本地字段不外发：deviceOnly、localOrigin、serverBaselineFingerprint（§4 基线）、
entrySnapshot。图片上限口径：CloudKit asset 槽 image0…11/live0…11，导入 attach/read
封顶前 12 张——安卓媒体清单按 ≤12 对齐，超限行为未定（§9）。

### 2.2 回收站 TrashItem
id、content、title、createdAt、publishAt、deletedAt（毫秒）、daysLeft（快照，显示现算）、
imageKeys、tzName、isVaulted、isFaceLocked、isDeviceOnly、isLocalOrigin、
entrySnapshot（只留本机/本地独有才带，且编码前剥离不进同步腿）。
保留期免费 30 天/Plus 90 天，到期自动 purge（写 purge 墓碑）。

### 2.3 草稿 `BearyDraftSyncRecord`
`{draftId, title?, content, payload(JSON字符串), updatedAt, deleted}`。
payload 内：images（只 serverKey/liveVideoKey/state/uploadMode/originalBytes/
originalOversize，本机文件名绝不进）、video（同理只 key）、weather、temperature、
location*、visibilitySegmentIndex、tags、quote* 快照、tzName、clientReq、
voice/attachments/diaryDate（老 payload 缺键按 nil 解）。墓碑形态：
`title=nil, content="", payload="{}", deleted=1, updatedAt=删除毫秒`。

### 2.4 日记本 + 归属
本：`{bookId, name, coverTheme, coverImageKey?, coverColorHex?, coverFont?,
coverHash?(sha256), sortOrder, updatedAt, deleted}`；墓碑 name/coverTheme 空串、deleted=1。
归属：`{entryId, bookId?(null=解绑墓碑), updatedAt, deleted}`。
删本时该本全部归属写解绑墓碑，日记回未分类、日记本身不删。默认本生活/工作。

### 2.5 收藏 `BearyBookmarkSyncRecord`
`{entryId, bookmarkedAt(毫秒), deleted}`。取消收藏写墓碑（deleted=1、bookmarkedAt=取消时刻），
再收藏清墓碑。只带 id+时间，无正文；对端没有该篇也照存。

### 2.6 头像 + 评论/批注（ProfileAssets 全集）
头像：`{hash?(nil=无头像/移除墓碑), updatedAt, deviceId}`；新设备空记录
hash=nil、updatedAt=0、deviceId="" 恒输，主动移除才写当前时间的空墓碑。
评论：`{uuid, entryId, content, imageHash?, createdAt, deleted(Bool), anchor?}`；
不可编辑，新增并集；墓碑剥离 content/imageHash/anchor（已删内容不留同步载荷）。
anchor：`{paragraphFingerprint(FNV-1a64 hex), paragraphIndex, startOffset,
selectedText, prefix, suffix}`（前后文各 24 字）。旧记录缺 anchor 按文末评论解。

### 2.7 设置 `BearySettingsSyncEntry`
`{key, value(字符串;bool 存 "true"/"false"), updatedAtMs}`。白名单 11 键冻结：
`beary_upload_quality`、`beary_live_photo_autoplay_enabled`、
`beary_auto_fetch_location_enabled`、`beary_app_language`、
`beary.localNotifications.dailyReminder`、`.pastDay`、`.pastSelfDelivery`、
`beary_sound_enabled`、`beary_image_layout`、`beary_theme_mode`、
`beary.localNotifications.trashExpiry`。
设备绑定/设备安全键（生物识别锁、隐私遮罩、push token、设备 id 等）永不进腿。

### 2.8 附件 `BearyAttachmentSyncRecord`
`{attachmentId, entryId, contentHash(字节 sha256), fileName, storedName, size,
mimeType?, updatedAt, deleted}`。字节内容寻址走媒体腿；墓碑 deleted=1 长留。

## 3. 墓碑与删胜规则（冻结）

| 墓碑 | 格式 | 删胜语义 | 清理 |
|---|---|---|---|
| purge（彻底删除） | `{entryId, purgedAt, deviceId}`，本地表值 `purge\|<毫秒>\|<设备id>` / `purge-local\|…`（只留本机不外发） | **绝对恒胜**：不比时间戳，遇墓碑删本机副本（含回收站桶）、永不推回；离线编辑也输。合并取并集、同 id 留最早 purgedAt；deviceId 只诊断不裁决 | **永不清理** |
| 回收站条目（软删） | TrashItem 进桶 + 本地 delete 待办 | 本地墓碑拦复活：已进桶/purge 的 id，远端旧副本拉回整篇跳过；恢复先清桶再落盘。delete/restore 待办同篇只记一种、后意图覆盖先前，purge 覆盖一切且不被覆盖 | 保留期到期转 purge；delete/restore 待办传播确认后清 |
| 草稿 | deleted=1（§2.3） | LWW：墓碑 updatedAt ≥ 本地才删；本地更新则 forcePush 复活（upsert 清墓碑） | 不清理（全集含墓碑） |
| 日记本/归属 | deleted=1 / bookId=null | 同草稿 LWW；删本不删日记 | 不清理 |
| 收藏 | deleted=1 | LWW on bookmarkedAt，同毫秒墓碑胜 | 长留双表（live/removed） |
| 附件 | deleted=1 | LWW on updatedAt，同毫秒墓碑胜 | 长留 |
| 评论 | deleted=true，剥正文 | **墓碑恒胜**（不比时间，先到压制后到正文） | 长留不回收 |
| 头像 | hash=nil + 当前时间 | LWW，同毫秒 deviceId 字典序大者胜，再同则墓碑胜、再同 hash 大者胜 | 随全集 |

要点：只有 purge 与评论是「不比时间恒胜」；其余墓碑都是 LWW 的一种记录，
更新的活记录可以复活。安卓本地墓碑表须区分 delete/restore/purge 三态待办
（purge 不可被后来的 delete/restore 覆盖），且损坏表绝不整表覆盖（隔离+last-good）。

## 4. 冲突裁决（日记）

- 基线指纹：本地副本记 `serverBaselineFingerprint` = 上次同步版内容指纹
  （SHA-256 hex；字段序冻结：content,title,images,liveVideos,videoKey,
  videoPosterKey,videoDuration,tags(排序),weather,temperatureC,locationName,
  locationDistrict,lat/lng(%.7f),locationCountry/Region/City/Street,quoteId,
  visibility,isPublic；每字段 `<字符数>:<值>` 以 `|` 拼）。安卓须逐字复刻，
  否则双改判定与 iOS 不一致。注意指纹不含暗格/上锁/置顶等元标记。
- mergeDecision：deviceOnly 本地恒胜；非 localOrigin 普通副本服务端（对端）版为准；
  指纹相同取对端版；无基线老分叉默认本地胜（合并时补记基线）；
  只有一边偏离基线 → 改的那边胜；真双改 → updatedAt 大者胜，
  输家存冲突快照（正文+标题，按指纹去重，幂等），绝不静默丢。
- 冲突快照豁免：暗格/上锁/只留本机篇不存快照副本（隐私内容不另存）。
  元标记（上锁/暗格/置顶）与正文同时不同也存快照（防对端只改标记带旧正文整篇冲掉）。
- mergeDayPage（拉取合并）：本地 updatedAt 严格更大整篇留本地；相等/对端更新以拉回版为准
  （main 现行）；墓碑 id 整篇跳过；收尾 finalize 按拉到集合清旧篇，保留篇
  （deviceOnly/localOrigin）不在集合也不删。
- 元标记叠加：对端版胜时本地上锁标记叠回；暗格仅本地不旧于对端时叠回。

## 5. 同毫秒 tie-break：main 现行 vs 在队统一

main 现行四路不一致（已知缺陷，勿照抄）：日记 mergeDecision 真双改同毫秒本地恒胜、
mergeDayPage 同毫秒拉回版恒胜；草稿/日记本同毫秒不动（永久分叉、无冲突副本）；
设置同毫秒远端恒胜（互换视角翻转）。已确定性、无需改的：收藏/附件/头像/评论
同毫秒规则（§3）、回收站 deletedAt 同戳目标胜（单机合并）、媒体叠加同毫秒本地胜、
读侧去重 createdAt+id 序。

在队 #4074（open，未合入）统一规则，安卓按此实现：
1. 时间戳大者胜；2. 同戳墓碑胜活记录；3. 同戳同生死按内容键字典序大者胜
（日记=内容指纹，草稿=标题/正文/payload，日记本=名/封面字段——sortOrder 与
coverHash 不入键，归属=bookId，设置=value）；4. 内容键相同即同版不动。
裁决只看两版自身、不看本地/远端位置，互换视角必选同一版；日记同毫秒对端指纹胜时
冲突快照判定照常走。**冻结条件：#4074 合入后此节才算与 iOS 互通冻结**；
合入前安卓与现行 iOS 同毫秒双改仍可能分叉（概率低、后果为各留一版）。

时钟钳制在队 #4045（open）：入库时间戳超本机+24h 钳到本机+24h、粘性
（同原始值回首次钳后值）、原始值记本机侧表不进载荷；保留期对未来 deletedAt 按现在计。
不改合并算法。安卓 P3 应一并实现，否则快时钟设备永久压过本机编辑。

## 6. LAN 传输（冻结）

- 发现：Bonjour `_beary-sync._tcp`，双向广播+浏览，TXT 只带 `peer-id`/`device-name`/
  `proto`（永不带账号/内容）；iOS 开 includePeerToPeer（AWDL）。安卓用 NSD/mDNS
  对齐服务类型与 TXT 键；AWDL 等价物无，属平台差异（§9）。
- 连接：TLS 1.2 + PSK，唯一套件 `TLS_PSK_WITH_AES_128_GCM_SHA256`，PSK 32 字节，
  identity = 对端 peerDeviceId 的 UTF-8。监听方注册全部已配对 PSK，连接方逐个试；
  身份在握手后 hello 里确认：`{peerDeviceId, peerDeviceName, accountId, proto}`，
  proto≠1 或配对无效回 error `failed` 并断开；单活连接，第二对端答 hello 后关闭。
  安卓须选支持 TLS-PSK 的栈（Conscrypt/BoringSSL 路径需 P3 前验证，见 §9）。
- 帧：大端 `[UInt32 totalLength][UInt8 kind][payload]`，totalLength 含 kind 不含自身；
  kind 0=JSON 信封，kind 1=媒体 `[UInt32 headerLength][header JSON][raw bytes]`；
  单帧上限 16 MiB，超限/坏 kind 断连接。信封 `{id, kind, op?, payload?, error?}`，
  kind ∈ request/response/hello/pair-*；媒体 ack 以 `<uploadId>:<partNumber>` 为 id。
  错误码：`not-found`/`unknown-upload`/`unknown-op`/`mismatch`/`failed`。
- 媒体分片：5 MiB/片，partNumber 从 1，header `{uploadId, partNumber, offset,
  length, sha256}`；init→part(ack)→complete/abort，断点按 offset 续传，
  每片网络错误重试 ≤3、ack 超时 300s；控制请求超时 30s、连接超时 10s。
- 前台限定（iOS）：后台收尾在途请求（~25s grace）后暂停，回前台按 offset 续。
  安卓后台策略可不同，但不得改变 wire 语义。

## 7. LAN 配对：main 现行（弱）vs 在队 SPAKE2

main 现行（冻结但已知弱，安卓不要新实现这一版）：6 位码（5 分钟、一次性、
失败 5 次作废、退避 1/2/4/8/16s、并发握手 ≤2、握手超时 30s）→
HKDF-SHA256（salt=`lan-pairing`，info=`lan-pairing-v1`，32 字节）派生临时 TLS-PSK
（固定 identity）→ `_beary-pair._tcp` 上 `pair-hello{peerDeviceId,peerDeviceName,
accountId}` / `pair-key{pskBase64,peerDeviceId,peerDeviceName,accountId}` 交换长期
256 位 PSK。弱点：固定盐无慢哈希，同 Wi-Fi 抓包可离线枚举 100 万码解出长期 PSK。
二维码 `beary-pair://v1?code=NNNNNN&name=<设备名>`，扫码=手输同一码。

在队 #4073（open，未合入，Li 已批准 PAKE）：SPAKE2（RFC 9382，
P256-SHA256-HKDF-HMAC）over plain TCP，6 位码/扫码体验与二维码内容不变；
确认（HMAC，AAD 绑协议版本）通过后才经 Ke 派生 AES-GCM 密封通道传长期 PSK 与
identity（方向绑定 key+AAD）；服务类型改 `_beary-pair2._tcp`，新旧互不可见、
无降级路径；失败计数/退避/并发/超时约束不变。安卓按 SPAKE2 版实现
（可用成熟库，勿手写群运算除非无库）；**冻结条件同 §5：#4073 合入后才互通**，
合入前安卓配对无法与现行 iOS 配对——P3 排期须等它合入或接受先安卓↔安卓联调。
配对后不自动全量同步：须用户确认首次同步（awaitingSyncConfirmation）。
配对记录按 peerDeviceId 存（不认账号，游客可配），解绑删本机 PSK；
安卓 PSK 存 Keystore，peerId 本机稳定 UUID。

同账号发现配对（main 已有，独立路）：登录后向服务器取短期 32 字节发现钥匙
（`GET /api/account/lan-discovery`，epoch 轮换、只存内存），Bonjour 实例名带
HMAC-SHA256(key,`beary-lan-disc-tag-v1:<10分钟窗口>`) 匿名标签，
TLS-PSK 由 HKDF 派生（原始钥匙不直接做传输钥匙），`pair-disc-hello/challenge/
accept/reject` 逐步确认。安卓 P3 可后置此路（需账号+服务器端点对齐），
先做 6 位码/扫码路；后置不影响已配对同步。

## 8. CloudKit 记录类型（镜像参考，安卓不直连）

容器 `iCloud.com.teddyhn.beary` 私有库、zone `BearySync`、无索引、无 GRANT。
10 类型/120 字段（2026-12-20 生产部署回读核实），recordName 确定性幂等：

| 类型 | recordName | 身份/时间明文字段 | 其余 |
|---|---|---|---|
| DiaryEntry | `entry-<id>` | entryId, createdAt, updatedAt | §2.1 全字段 + image0…11/live0…11/video0/poster0/voice0 ASSET |
| Draft | `draft-<draftId>` | draftId, updatedAt, deleted | content/payload/title |
| DiaryBook | `book-<bookId>` | bookId, updatedAt, deleted, coverHash | name/coverTheme/coverFont/sortOrder/coverImageKey/coverColorHex + coverAsset |
| BookAssignment | `assign-<entryId>` | entryId, updatedAt, deleted | bookId（解绑省略） |
| Setting | `setting-<key>` | key, updatedAtMs | value |
| Bookmark | `bookmark-<entryId>` | entryId, bookmarkedAt, deleted | — |
| TrashEntry | `trash-<entryId>` | entryId, deletedAt | payload（TrashItem JSON） |
| ProfileAssets | `profile-assets`（单例） | avatarHash, avatarUpdatedAt, commentHashes | payload（全集 JSON）、emojiHashes + avatarAsset/emojiAssets/commentAssets |
| EntryPurge | `purge-<entryId>` | entryId, purgedAt | deviceId |
| EntryAttachment | `attach-<attachmentId>` | attachmentId, entryId, contentHash, size, updatedAt, deleted | fileName/storedName/mimeType + asset |

E2E（默认关、非 Plus 门）：开启后敏感字段整包 JSON 加密进每类型都有的
`encPayload BYTES`（AES-256-GCM，主密钥 Keychain+恢复码，AAD 绑
`icloud/<recordName>/encPayload`），明文只留上表身份字段（白名单回落，防塞明文冒充）；
读侧双读（有 encPayload 先解密，解不开按坏条目不回落明文）；开启但无密钥绝不回落明文写。
LAN 路不叠 E2E（配对 PSK TLS 已加密）。安卓若做跨网同步路，须复刻容器格式与恢复码
流程才能与 iOS 共享同一加密集——容器字节格式本文未展开，立项时另盘
`BearySyncEncryptionContainer`。

## 9. 未定项（P3 开工前要定）

1. **安卓跨网同步路**：iCloud 进不去、WebDAV 已删（Li 2026-12-20 待定安卓单边
   WebDAV，iOS 已删则两端不对齐）。不定则安卓只有 LAN 同步 + 导入/导出搬运。
2. #4073 SPAKE2、#4074 tie-break、#4045 时钟钳制合入时点——决定 P3 互通联调起点；
   三支均未真机验。
3. 安卓 TLS-PSK 栈选型验证（Conscrypt 是否暴露 PSK 套件/identity 回调），
   不行则需 BoringSSL/自带 TLS，工作量差一个量级。
4. LAN 新建篇 id 对账：iOS 注释自认 `lan-<uuid>` 与云端 canonical id 对账未解
   （云路休眠后实际靠 id 本身收敛）；安卓新建篇 id 生成规则（UUID 形态/前缀）须定，
   避免两端同篇双 id。
5. 图片 >12 张的同步上限行为（CloudKit 槽位 12，LAN 无此限）：截断、拒绝还是分腿。
6. 同账号发现配对是否进 P3（需服务器端点+账号态），还是只做 6 位码/扫码。
7. E2E 恢复码跨端流程（安卓输恢复码解 iOS 加密集）是否随跨网路一起做；
   只做 LAN 则不需要。
8. 安卓后台同步策略（WorkManager/前台服务）与 iOS 前台限定不对称时的
   首同步确认、进度条口径。
9. 设置白名单中 iOS 专有键（`beary_app_language` 等）在安卓的映射/忽略清单，
   避免安卓把 iOS 键写回时改值或丢戳。

## 10. P3 实现清单（按依赖序）

1. 记录模型 + 墓碑表（§2/§3）落 Room，含 deviceOnly 过滤与损坏表隔离。
2. 纯合并层：指纹/mergeDecision/各腿 mergedSet/tie-break（#4074 形态）+ 冲突快照，
   单元测试照 iOS 测试的互换视角收敛断言复刻。
3. 时钟钳制（#4045 形态）入库口统一。
4. LAN 帧/信封/hello/全集腿/媒体分片（§6），先与安卓自对端联调。
5. SPAKE2 配对（§7 在队形态）+ PSK Keystore + 首次同步确认。
6. 与 iOS 真机互通验收：配对（手输/扫码/错码作废）、首同步、双改冲突、
   purge 恒胜、离线编辑遇墓碑、媒体断点续传。未过此步不宣称互通。
