# 数据模型与备份包协议（对拍 iOS）

> 来源：iOS 仓 `coolcoolteddy/beary-ios` main（`3be75aa8c6e367012e09943ed81db47ce846cc78`，2026-12-20 经 gh api 只读）+ open PR #4007 `feat/true-backup-core-1220`（真备份包，**未合入**，head `4c0be63b`）。本文是安卓 P0 协议地基：字段以 iOS 现行代码为准，安卓 Room 对应为建议落法，未定项见 §11。只写协议，不含实现。

## 0. 通用约定

- **JSON 键名**：落盘/同步/备份一律 snake_case（iOS `BearyJSON`：`convertToSnakeCase`/`convertFromSnakeCase`）。下表「名」列给 Swift camelCase，JSON 键为其 snake_case（如 `createdAt`→`created_at`、`temperatureC`→`temperature_c`、`tzName`→`tz_name`），例外处单独标注。少数本地文件用裸 Codable（camelCase 原样）：日记本、草稿、模板、附件 meta、评论集合——见 §9 逐项标注，安卓读写这些格式时不可一刀切。
- **时间**：日记类时间戳一律**毫秒** Int64（`created_at` 等）；例外：日记本/模板 `createdAt/updatedAt` 与草稿 `updatedAt` 是**秒** Double（TimeInterval）。安卓 Room 统一存毫秒 Long，导入秒级字段时 ×1000，导出回 iOS 格式时 ÷1000——此转换只发生在协议边界。
- **可空**：iOS `Entry` 几乎全字段 Optional，缺键=nil=「无/未知」，判定一律 fail-closed（只认显式 1/true）。安卓 Room 对应列应可空或给等价默认（0/false/空串），但**协议层往返必须区分 nil 与空值**：如 `tags=nil`（旧数据无字段）与 `tags=[]`（无标签）语义相同可合并；`title=nil` 与 `title=""` 展示相同可合并；`face_locked=nil` 与 `0` 相同可合并。不可合并的：`updated_at=nil`（从未编辑）vs 有值；`published_at=nil`（从未公开）；`voice_key=nil` 在同步合并里是「对端已移除」信号（见 §1 注）。
- **id**：日记 id 是 String（服务端数字 id 也以字符串形态流转；回收站解码兼容数字 id 转字符串）。本地新建篇 id 形态未在本文核实（见 §11）。示例日记固定 id `sample-1/2/3`，默认本固定 id `default-book-life`/`default-book-work`，安卓播种必须用同 id 以便跨端去重。
- **单桶**：iOS 日记不认账号，本地桶恒为 `-1`（`beary_entry_sync_-1/` 等）；账号只管 Plus/设置/同步身份。安卓同理：Room 单库，不按账号分库。

## 1. 日记条目 Entry（`BearyAPIModels.swift`）

本地存档即 Entry 数组的 snake_case JSON（§9）。安卓建议实体 `diary_entries`，下表「Room」列：`列`=直接列，`JSON列`=序列化存一列，`子表`=独立表，`不存`=派生/瞬时不落盘。

| 名 | 类型 | 可空 | 语义 | 安卓 Room 对应 |
|---|---|---|---|---|
| id | String | 是* | 篇 id；*模型可空，落盘篇应非空 | `id TEXT PK`（非空） |
| authorId | Int | 是 | 作者账号 id（旧社交残留；本地篇为 -1 或缺失） | `author_id INTEGER?` |
| authorName | String | 是 | 作者显示名快照 | 列 TEXT? |
| authorAvatar | String | 是 | 作者头像 key/URL | 列 TEXT? |
| authorCover | String | 是 | 作者封面 | 列 TEXT? |
| authorHandle | String | 是 | 作者 handle（引用来源行） | 列 TEXT? |
| content | String | 是 | 正文（纯文本，含 `[mood:key]`/`[gif:rand]` 内联记号） | `body TEXT NOT NULL DEFAULT ''` |
| title | String | 是 | 标题 | `title TEXT NOT NULL DEFAULT ''` |
| snippet | String | 是 | 搜索命中片段（服务端下发，瞬时） | 不存 |
| images | [String] | 是 | 图片 key 列表（内容哈希或旧服务端 key），顺序即展示序 | 子表 `entry_images(entry_id, position, media_key)` 或 JSON 列；P0 建议 JSON 列、媒体切片再拆表 |
| liveVideos | [String:String] | 是 | 实况映射：静图 key→视频 key（视频 key=静图 key+`_live`） | JSON 列 `live_videos_json` |
| videoKey | String | 是 | 视频日记 key（单段，免费≤60s） | 列 TEXT? |
| videoPosterKey | String | 是 | 视频封面图 key | 列 TEXT? |
| videoDuration | Int | 是 | 视频秒数 | 列 INTEGER? |
| videoUrl | String | 是 | 视频签名链接（约 24h 有效，瞬时） | 不存（或缓存列，过期作废） |
| videoPosterUrl | String | 是 | 封面签名链接（瞬时） | 不存 |
| imgDims | [String:[Int]] | 是 | 图片 key→[宽,高] | JSON 列 |
| tags | [String] | 是 | 标签名列表（无独立标签实体，见 §3） | 子表 `entry_tags(entry_id, tag)` 建议；现骨架为分隔符拼接列，须迁移 |
| weather | String | 是 | 天气状况文本/key | 列 TEXT? |
| temperatureC | Int | 是 | 气温摄氏整数（JSON `temperature_c`） | 列 INTEGER? |
| locationName | String | 是 | 地点名 | 列 TEXT? |
| locationDistrict | String | 是 | 区/县 | 列 TEXT? |
| locationLatitude | Double | 是 | 纬度（JSON `location_latitude`；服务端列名曾为 location_lat，模型直解为全称） | 列 REAL? |
| locationLongitude | Double | 是 | 经度 | 列 REAL? |
| locationCountry/Region/City/Street | String | 是 | 地址精度分级四字段 | 各一列 TEXT? |
| quoteId | String | 是 | 被引用篇 id | 列 TEXT? |
| quote | Quote | 是 | 被引用篇快照（§1.1） | JSON 列 `quote_json` |
| createdAt | Int（ms） | 是 | 创建/日记时间（分组与排序主键，配合 tzName 计日） | `created_at INTEGER NOT NULL`（现 `createdAtEpochMillis`） |
| publishAt | Int（ms） | 是 | 发布时间（旧） | 列 INTEGER? |
| editDeadline | Int（ms） | 是 | 编辑截止（旧社交残留） | 列 INTEGER? |
| updatedAt | Int（ms） | 是 | 最后编辑时刻；nil=未编辑过。同步 LWW 与冲突判定用 | `updated_at INTEGER NOT NULL`（现列；nil 导入时回落 created_at，但协议导出须能还原 nil 与否——建议加 `has_edited` 或列可空，见 §11） |
| isPublic | Bool | 是 | 是否公开（旧可见性） | 列 INTEGER?（0/1） |
| publishedAt | Int（ms） | 是 | 最近公开时刻；nil=从未公开 | 列 INTEGER? |
| visibility | String | 是 | `private`/`friends`/`public` 三档（旧）；缺失按 isPublic 兜底 | 列 TEXT? |
| tzName | String | 是 | 写下时设备时区 IANA 标识；缺失回落 `Asia/Shanghai`；编辑不改 | `tz_name TEXT?` |
| mentionedUserId | Int | 是 | 被 @ 者 id（旧） | 列 INTEGER? |
| mentionedName | String | 是 | 被 @ 者显示名 | 列 TEXT? |
| isLocked | Bool | 是 | 服务端可见性锁标记（原篇未公开）；**与本地上锁无关，勿混** | 列 INTEGER? |
| isMine | Bool | 是 | 是否本人篇（服务端按 viewer 下发） | 不存（本地恒真）或列 |
| pinned | Int | 是 | 置顶 0/1，只认显式 1 | `is_pinned INTEGER NOT NULL DEFAULT 0`（现列） |
| pinnedAt | Int（ms） | 是 | 置顶时刻；nil=未置顶 | 列 INTEGER? |
| archived | Int | 是 | 暗格 0/1，只认显式 1 | `is_archived INTEGER NOT NULL DEFAULT 0` |
| archivedAt | Int（ms） | 是 | 进暗格时刻 | 列 INTEGER? |
| faceLocked | Int | 是 | 上锁（Face ID）0/1，纯本地+同步标记，服务端无此列 | `is_face_locked INTEGER NOT NULL DEFAULT 0` |
| faceLockedAt | Int（ms） | 是 | 上锁时刻 | 列 INTEGER? |
| deviceOnly | Bool | 是 | 只留在这台手机：不同步、不外发；本地值优先于服务端版 | `device_only INTEGER NOT NULL DEFAULT 0` |
| localOrigin | Bool | 是 | 本地独有（游客/导入）：随 iCloud/LAN 同步但不自动上传服务端；拉回同 id 时清除 | `local_origin INTEGER NOT NULL DEFAULT 0` |
| serverBaselineFingerprint | String | 是 | 冲突判定基线指纹（纯本地，内容指纹口径见 iOS `contentFingerprint`） | 列 TEXT?（同步切片再用，P0 预留） |
| placeholder | Bool | 是 | 私密占位（服务端对非作者只下发占位） | 不存 |
| message | String | 是 | 占位文案透传 | 不存 |
| recipientId | Int | 是 | 收信人 id（写给某人，旧） | 列 INTEGER? |
| recipientName | String | 是 | 收信人显示名 | 列 TEXT? |
| emotes | [EmoteCount] | 是 | 小熊回应计数（§1.1） | JSON 列 `emotes_json` |
| transcriptText | String | 是 | 语音转录文本（可编辑、进搜索、不计字数） | 列 TEXT? |
| voiceKey | String | 是 | 语音音频 sha256 内容哈希 | 列 TEXT? |
| voiceDuration | Int | 是 | 语音秒数 | 列 INTEGER? |
| voiceFileExtension | String | 是 | 语音源扩展名（m4a/mp3…） | 列 TEXT? |

注：
- **没有 bookId 字段**：归属日记本走独立指派表（§2），Entry 本体不动。安卓现骨架 `bookId` 列与 iOS 口径不一致，须改指派表（§10）。
- 排序口径：`created_at DESC, id DESC`（全量快照）；时间线置顶在前。安卓现 DAO 为置顶+创建时间倒序，缺 id 破平局，补上。
- 同步合并对 `transcript_text`/`voice_*` 有「入盘版为 nil 沿用旧盘、严格更新版 voice_key 为 nil 即移除」的特殊口径，同步切片实现时照 iOS `saveDay`，P0 只需字段在位。

### 1.1 嵌套结构

`Quote`（全字段可空）：`id, content, images:[String], imgDims:[String:[Int]], createdAt(ms), isPublic, gone（原篇已删）, locked（原篇未公开）, authorName, authorAvatar, authorId, isMine, authorHandle, publishedAt(ms), visibility, tzName`。安卓整体 JSON 列往返，不拆字段。

`EmoteCount`：`emote:String?, count:Int?, mine:Bool?`——小熊回应单选（点新替换、点同取消），mine 即本人当前回应。安卓 JSON 列；若要查询「我的回应」可派生列，不必拆表。

`EntryVideo`（新建/编辑载荷，非存档）：`key, posterKey, duration` 全非空。

## 2. 日记本与指派（`BearyDiaryBookStore.swift`）

`BearyDiaryBook`（本地文件裸 Codable，camelCase 键）：

| 名 | 类型 | 可空 | 语义 | Room |
|---|---|---|---|---|
| id | String | 否 | 本 id；默认本固定 `default-book-life/work`，自建为 UUID | `books.id TEXT PK` |
| name | String | 否 | 本名（同库唯一，冲突自动改名） | `name TEXT` |
| coverTheme | String | 否 | 封面主题 rawValue，16 档：`none,halloween,spring,china,usa,japan,germany,canada,korea,qixi,christmas,newyear,easter,lantern,midautumn,muertos` | `cover_theme TEXT` |
| customCoverImageFileName | String | 是 | 自定义封面本地文件名（`<bookId>.jpg`，512px） | 列 TEXT? |
| customCoverImageKey | String | 是 | 自定义封面媒体 key（随本同步） | 列 TEXT? |
| customCoverColorHex | String | 是 | 自定义纯色 `#RRGGBB` | 列 TEXT? |
| coverFont | String | 是 | 封面字体目录 id；nil=从未选过（封面不印本名） | 列 TEXT? |
| createdAt | Double（秒） | 否 | 建本时刻 | `created_at INTEGER`（ms，边界转换） |
| updatedAt | Double（秒） | 否（默认 0） | 最后改动；0=老文件无此字段，同步退回 createdAt；LWW 判定 | `updated_at INTEGER`（ms） |
| sortOrder | Int | 否（默认 0） | 本顺序 | `sort_order INTEGER` |

封面显示优先级：自定义图片 > 自定义纯色 > 主题 > 默认占位。

指派状态 `BearyDiaryBookStore.State`：`books:[BearyDiaryBook]`、`assignments:{entryId:bookId}`、`assignmentUpdatedAt:{entryId:Int64 ms}`（解绑也记一笔，同步推墓碑）、`defaultsSeeded:Bool`（默认两本已播种，删本不重播）。

安卓 Room：`book_assignments(entry_id TEXT PK, book_id TEXT?, updated_at INTEGER NOT NULL)`——`book_id` 为空行即解绑墓碑，不可直接删行（否则同步/备份无法传播解绑）；`defaultsSeeded` 进设置表（§8）或单行状态表。删本时指向它的指派一并清除、日记回未分类（本地口径；同步侧另有墓碑，见备份 §10.2 的 `book_assignments` 导出形态）。

## 3. 标签

**无独立标签实体/表**：标签就是 Entry.tags 的字符串列表（服务端关联表下发，本地随篇存）。标签统计（名+篇数）为派生查询（`BearyTagStats`/`BearyTag{tag,count}` 仅接口回包）。安卓：`entry_tags(entry_id, tag, position)` 子表或 JSON 列；要做标签页计数与按标签查篇，子表更省。标签名规范化（去 #、空白、大小写）口径未在本文核实，见 §11。

## 4. 评论与批注（`BearyProfileAssetsSync.swift`）

评论本体不进 Entry，走独立集合（profile-assets 腿）。`BearyCommentSyncRecord`（裸 Codable）：

| 名 | 类型 | 可空 | 语义 | Room |
|---|---|---|---|---|
| uuid | String | 否 | 评论 id（并集键） | `comments.uuid TEXT PK` |
| entryId | String | 否 | 所属篇 | `entry_id TEXT`（索引） |
| content | String | 否 | 正文（≤5000 字口径；墓碑为空串） | `content TEXT` |
| imageHash | String | 是 | 评论图字节 sha256 | `image_hash TEXT?` |
| createdAt | Int64（ms） | 否 | 创建时刻；列表按 createdAt、uuid 升序 | `created_at INTEGER` |
| deleted | Bool | 否 | 墓碑：恒胜、先到压制后到正文、长留不回收；墓碑剥离正文/图/锚点 | `deleted INTEGER` |
| anchor | BearyAnnotationAnchor | 是 | nil=文末评论；非 nil=段下批注 | JSON 列 `anchor_json` |

`BearyAnnotationAnchor`（全非空）：`paragraphFingerprint:String`（归一空白后 FNV-1a 64 十六进制）、`paragraphIndex:Int`、`startOffset:Int`（段内偏移，UTF-16 口径——安卓 String 同为 UTF-16，可直用）、`selectedText:String`、`prefix:String`、`suffix:String`（前后文各 24 字）。找回算法四级（指纹段直达→搜选中文本打分→全篇打分→前后文夹逼），安卓批注切片照搬，P0 只需原样往返。

同集合还有头像记录 `BearyAvatarSyncRecord{hash:String?, updatedAt:Int64 ms, deviceId:String}`（LWW+deviceId 破平局，hash=nil 且时间为当前=移除墓碑）。安卓进设置/状态表一行。

收藏 `BearyBookmarkSyncRecord{entryId:String, bookmarkedAt:Int64 ms, deleted:Int}`（0=活、1=取消墓碑；LWW，同毫秒墓碑胜）。Room：`bookmarks(entry_id TEXT PK, bookmarked_at INTEGER, deleted INTEGER)`，墓碑行保留。

## 5. 快照（`BearySnapshot.swift`）

`BearyEntrySnapshot`（snake_case）：`id:Int?`（服务端 id；本地新快照为负 id）、`entryId:String?`、`content:String?`、`title:String?`、`createdAt:Int? ms`、`starred:Int?`（只认显式 1）。保留口径：30 天，星标永久。快照不随 iCloud/LAN 同步（现行口径），但进导出/备份集合。

本地缓存记录 `BearySnapshotCache.Record`：`savedAt:TimeInterval 秒, snapshots:[...], pendingStarred:{快照id串:Bool}?, pendingClear:Bool?`（离线星标/清空待重放账）。

安卓 Room：`snapshots(id INTEGER PK, entry_id TEXT, content TEXT?, title TEXT?, created_at INTEGER?, starred INTEGER)` + 待账两列/小表（`pending_starred` 可并入快照行加 `pending_starred INTEGER?`，`pending_clear` 进状态表按 entry_id）。快照 id 是 Int 而非 UUID，安卓本地新建负 id 分配口径见 §11。

## 6. 附件（`BearyDiaryAttachments.swift`）

`BearyDiaryAttachment`（裸 Codable，草稿 JSON 与篇 meta.json 共用）：

| 名 | 类型 | 可空 | 语义 | Room |
|---|---|---|---|---|
| id | String | 否 | 附件 id（去重/删除键） | `attachments.id TEXT PK` |
| fileName | String | 否 | 原始显示名 | `file_name TEXT` |
| storedName | String | 否 | 磁盘文件名（UUID+小写扩展名） | `stored_name TEXT` |
| size | Int | 否 | 字节数（入库实测） | `size INTEGER` |
| mimeType | String | 是 | MIME；nil 按扩展名回落 | `mime_type TEXT?` |
| contentHash | String | 是（默认 nil） | 字节 sha256（同步内容寻址） | `content_hash TEXT?` |
| updatedAt | Int64（ms） | 是（默认 nil） | 最后改动，同步 LWW | `updated_at INTEGER?` |

另需 `entry_id` 列（iOS 靠目录 `beary_entry_attachments_-1/<entryId>/meta.json` 归属，安卓显式列+索引）。允许扩展名：`pdf,txt,rtf,md,doc,docx,xls,xlsx,ppt,pptx,pages,numbers,keynote,csv`。免费单份 ≤10MB（编辑器门）、store 硬顶 100MB、Plus 不限、无合计上限。

同步记录 `BearyAttachmentSyncRecord`：`attachmentId, entryId, contentHash（非空）, fileName, storedName, size:Int64, mimeType:String?, updatedAt:Int64 ms, deleted:Int`（1=墓碑，长留）。安卓可与 attachments 表合一：加 `deleted INTEGER DEFAULT 0`，墓碑行保留、字节可删。

## 7. 草稿（`BearyDraftModels.swift`）

`BearyDraft`（裸 Codable，文件为草稿数组）：

| 名 | 类型 | 可空/默认 | 语义 |
|---|---|---|---|
| draftId | String | 否 | 草稿 id |
| content | String | 否 | 正文 |
| title | String | 是 | 标题 |
| images | [BearyDraftImageItem] | 否 | 图片项（下） |
| video | BearyDraftVideoItem | 是 | 视频项（单段） |
| voice | BearyDraftVoiceItem | 是 | 语音项（单段） |
| attachments | [BearyDiaryAttachment] | 是 | 文件附件（§6 结构） |
| clientReq | String | 否 | 幂等请求 id |
| updatedAt | TimeInterval（秒） | 否 | 最后改动 |
| weather / temperature | String / Int | 是 | 天气/气温（注意键名 `temperature`，非 temperature_c） |
| locationName/District/Latitude/Longitude/Country/Region/City/Street | 同 Entry | 是 | 位置八字段 |
| visibilitySegmentIndex | Int | 默认 0 | 历史字段，新草稿恒 0 |
| tags | [String] | 是 | 选中标签 |
| recipientId/Name/Avatar | Int/String/String | 是 | 收信人快照 |
| quoteId/quoteAuthorName/quoteAuthorAvatar/quoteCreatedAt/quoteContent/quoteImages/quoteIsPublic/quoteVisibility/quoteDeleted | 混合 | quoteImages:[String]、quoteDeleted:Bool 非空，余可空 | 引用快照（扁平字段，非 Quote 对象） |
| lastPublishFailure | String | 是 | 最近发布失败文案 |
| sourcePublished | Bool | 默认 false | 失败时原篇是否已公开（部分成功态） |
| tzName | String | 是 | 创建草稿时时区，发布不改 |
| deviceOnly | Bool | 默认 false | 只留本机 |
| diaryDate | String | 是 | 选定日记日期 `yyyy-MM-dd`（按 tzName 计日）；nil=发布当天 |

子结构：
- `BearyDraftImageItem`：`localFile:String?, serverKey:String?, state:enum(pending/uploaded/failed/unreadable；unreadable 不落盘、写回 failed), liveVideoKey:String?, liveVideoFile:String?, uploadMode:String?(original/compressed), originalFile:String?, originalBytes:Int?, originalOversize:Bool=false`。
- `BearyDraftVideoItem`：`localFile, serverKey, posterKey, posterFile` 皆 String?；`duration/width/height:Int?`；`state` 默认 pending；`isOriginal:Bool=false`；分片续传 `uploadId:String?, nextPartIndex:Int=0, partSize:Int=0, totalParts:Int=0, partEtags:{Int:String}={}, fileSize:Int?, mimeType:String?`。
- `BearyDraftVoiceItem`：`voiceId:String, duration:Int, fileExtension:String="m4a", transcriptText:String?, transcriptState:String?(none/transcribing/failed/done), transcriptInserted:Bool=false`。

安卓 Room：`drafts(draft_id TEXT PK, payload_json TEXT, updated_at INTEGER)` 整包 JSON 列最稳（草稿结构演进快、查询需求只有列表排序与计数）；或拆列到 content/title/updated_at + 其余 JSON。P0 建议后者。草稿本地文件（图/实况/原图/视频/封面/附件/语音）存应用私有目录，文件名即引用，备份按 kind+name 收集（§10.2）。

## 8. 回收站、模板、设置

`TrashItem`（snake_case，`imageKeys` 的 JSON 键为 `images`）：

| 名 | 类型 | 可空 | 语义 |
|---|---|---|---|
| id | String | 否 | 原篇 id（解码兼容数字） |
| content / title | String | 是 | 正文/标题快照 |
| createdAt / publishAt | Int ms | 是 | 原篇时间 |
| published | Int | 是 | 原可见性 0/1 |
| visibility | String | 是 | 原可见性三档 |
| deletedAt | Int ms | 是 | 删除时刻（保留期起算） |
| daysLeft | Int | 是 | 进桶时保留天数快照（免费 30/Plus 90） |
| tzName | String | 是 | 原篇时区 |
| imageKeys | [String] | 是 | 原篇图片 keys（只取数量） |
| isVaulted / isFaceLocked / isDeviceOnly / isLocalOrigin | Bool | 默认 false | 遮罩与本地标记（纯本地，服务端不带） |
| entrySnapshot | Entry | 是 | 只留本机篇的完整快照，本地恢复靠它；永不进同步腿 |

安卓 Room：`trash(id TEXT PK, …上表列…, entry_snapshot_json TEXT?)`。删除墓碑（彻底删除后防复活的同步墓碑）是另一集合，未在本文展开，同步切片对拍。

`BearyDiaryTemplate`（裸 Codable）：`id:String, name:String, body:String, createdAt:Double 秒, updatedAt:Double 秒=0`。Room：`templates(id, name, body, created_at, updated_at)`（ms）。

设置：iOS 为分桶键值（备份里 `settings:[{key,value:String}]`）。安卓 `settings(key TEXT PK, value TEXT)`，键名清单待设置切片对拍（§11）；`defaultsSeeded` 等状态标记可先进此表。

## 9. iOS 本地存档布局（导入/迁移对拍用）

均在 Application Support，单桶 `-1`：

| 路径 | 内容 | 键名口径 |
|---|---|---|
| `beary_entry_sync_-1/<YYYY-MM-DD>.json` | 当日 Entry 数组（按北京日归档；空数组=已同步该日为空，文件缺失=从未同步） | snake_case |
| `beary_entry_sync_-1.bak/`、`.staging/` | 上一份完整版/换盘暂存 | 同上 |
| `beary_entry_sync_-1_state.json` | 同步状态记录 | — |
| `beary_trash_-1/trash.json`（+`.bak`） | TrashItem 数组 | snake_case |
| `beary_diary_books_-1.json` | `{books, assignments, assignmentUpdatedAt, defaultsSeeded}` | camelCase |
| `beary_diary_book_covers_-1/<bookId>.jpg` | 本封面图 | — |
| `beary_draft_v3_-1.json` | BearyDraft 数组 | camelCase |
| `beary_diary_templates_-1.json` | `{templates:[...]}` | camelCase |
| `beary_entry_attachments_-1/<entryId>/meta.json` + 文件 | 附件元数据+字节 | camelCase |
| `beary_draft_attachments_-1/` | 草稿附件字节 | — |
| `beary_snapshot_cache_-1_<entryId>.json` | 快照缓存 Record | snake_case |
| `beary_voice_-1/` | 语音字节 | — |
| UserDefaults 分桶键 | 评论集合/收藏/头像记录/设置等 | 裸 Codable |

安卓不复制此布局（Room 为准），此表仅供将来「从 iOS 备份/文件导入」与协议往返测试对拍。注：#4004（open）拟给本地 store 加 `schemaVersion`、高版本只读，未合入，安卓 Room version 与迁移策略自定，但**禁止 destructive migration**（骨架注释已定）。

## 10. 备份包与分享格式

三档，职责分明：**真备份包**（可恢复，#4007 未合入）／**JSON 分享**（main 现行）／**Markdown 分享**（main 现行）。安卓导入须三档都认（至少真备份+JSON），导出以真备份为准、分享格式按产品切片。

### 10.1 main 现行：JSON 分享（`BearySettingsViewControllerExport`）

单文件 `teddyhn-data-<yyyy-MM-dd-HHmmss>-<uuid8>.json`，UTF-8 BOM + prettyPrinted + sortedKeys。顶层：`exported_at`(ISO8601)、`format_version:2`、`site:"teddyhn.com"`、`profile{...}`、`guest:true?`、`sessions:[...]?`、`complete:Bool`、`counts{diaries,sessions?,comments,snapshots,books,bookmarks}`、`truncated_scopes/truncation_reason?`、`diaries:[...]`，及集合段平铺顶层（`comments, comment_image_data, snapshots, books, book_cover_image_data, book_assignments, defaults_seeded, bookmarks`，键名 snake_case，结构见 §10.3；不带 `entry_files`）。

`diaries[]` 是**手写字典而非 Entry 原样**：时间字段为 ISO8601 字符串（`created_at/publish_at/updated_at/published_at/edit_deadline/archived_at/face_locked_at/pinned_at`），`archived/face_locked/pinned` 为 Bool，`images` 为完整 URL 数组，`live_videos` 为 `[{image,video}]` URL 对，`video:{key,url?,poster_key?,poster_url?,duration?}`，`attachments:[{file_name,size,mime_type?}]`（只有元数据、无字节），`quote:{...}` 子字典，余字段同 Entry snake_case 名。**不含**：媒体字节、草稿、回收站、模板、设置。main 现行含暗格/上锁篇（整库口径，导出前 Face ID）；#4007 合入后改为滤暗格并写 `share_format`+`excludes=[vault,media_bytes,drafts,trash,templates,settings]`——安卓导入两种都要吃（有无 `share_format` 区分），导出跟 #4007 后口径。

### 10.2 #4007 真备份包（未合入，安卓以此为恢复协议目标）

zip（STORED 不压缩，流式写；条目/单文件超非 ZIP64 上限整包失败）：

```
manifest.json          清单（不自列入 files）
data.json              全部结构化数据（Payload，snake_case，sortedKeys）
media/<n>              媒体字节原样（图片/实况/视频/封面/评论图等按 key 引用）
attachments/<n>        附件字节
voice/<n>              语音字节
draft-files/<n>        草稿本地文件字节
```
（`<n>` 为序号名，具体编号规则以合入版为准，引用一律走 data.json 里的 path，不靠文件名猜。）

`manifest.json`（snake_case）：`format:"beary-backup"`、`format_version:1`、`exported_at`(ISO8601)、`encryption:"none"`（预留；读到非 none 整包拒绝，可选密码另支）、`excludes:["vault"]`、`missing_media:Int`（取不到字节的媒体数，明记不冒充完整）、`counts{diaries,media_files,comments,snapshots,books,bookmarks,drafts,trash,templates,settings,attachments}`、`files:[{path,bytes,sha256}]`（逐文件字节数+SHA-256 小写十六进制，含 data.json）。

`data.json` Payload：`diaries:[Entry 原样 snake_case]`、`collections:{...}`（§10.3）、`drafts:[BearyDraft]`、`trash:[TrashItem]`、`templates:[BearyDiaryTemplate]`、`settings:[{key,value}]`、`media:[{key,path}]`（原媒体 key→包内路径）、`attachments:[{entry_id,item:BearyDiaryAttachment,path}]`、`voice:[{entry_id,file_extension,path}]`、`draft_files:[{kind,name,path}]`（kind=`draft-image|draft-attachment|draft-voice`，name=原文件名）、`attachment_tombstones:[{entry_id,item}]`。

口径：**不含暗格**（篇、回收站条目、其集合记录、评论图字节一律不进包）；上锁篇明文进包，导出前生物识别验证；媒体本机无字节先尝试下载原图/原视频，仍缺计入 `missing_media` 并在分享前明说确认。

恢复：先逐文件校验（清单外夹带、路径穿越 `..`/绝对路径、重复 path、版本太新、已加密、字节/哈希不符→整包拒绝不部分恢复）；确认后合并：媒体进内容寻址缓存并重映射旧 key，日记按原 id 合并（本机更新的保留并计数），草稿/回收站/模板 LWW，集合按既有合并口径（评论墓碑恒胜、收藏 LWW 等），设置走 apply 入口；结果明说恢复/保留/缺媒体/失败数。

安卓实现要点：zip 读用 `java.util.zip`（STORED/DEFLATED 都要能读，iOS 写 STORED、第三方包可能压缩）；写包可 DEFLATED，但清单校验口径不变；SHA-256 流式算，大视频不整份进内存；解压防 Zip Slip（规范化路径须在目标目录内）与解压炸弹（总字节/条目数上限，iOS 集合导入上限：每段 20000 条、本 1000、评论图单张 16MB、封面 4MB，可沿用）。

### 10.3 集合段 `BearyExportCollections.Payload`（JSON 分享/真备份/Markdown 侧车共用）

snake_case，容缺解码（缺段=空）：`comments:[BearyCommentSyncRecord]`（含墓碑）、`comment_image_data:{imageHash:base64}`（仅活评论图）、`snapshots:[{entry_id,snapshots:[BearyEntrySnapshot],pending_starred?,pending_clear?}]`、`books:[BearyDiaryBook]`、`book_cover_image_data:{bookId:base64}`、`book_assignments:[{entry_id,book_id:String?（nil=解绑墓碑）,updated_at:Int64 ms}]`、`defaults_seeded:Bool`、`bookmarks:[BearyBookmarkSyncRecord]`（含墓碑）、`entry_files:[{entry_id,file_name}]`（仅 Markdown 侧车）。

注：集合内嵌结构（评论/书/收藏/快照）的键名随外层 snake_case 编码（如 `entry_id`、`image_hash`、`cover_theme`），与它们本地裸 Codable 的 camelCase 不同——安卓编解码器须按场景切命名策略，这是最易踩的往返坑，须有往返单测覆盖。

### 10.4 main 现行：Markdown 分享（`BearyMarkdownExport`）

zip：每篇一个 `<yyyy-MM-dd>[-标题|-id前8位][-序号].md`（按篇 tzName 计日），`images/NNN.<ext>`、`videos/NNN.<ext>`、`audio/NNN-<entryId前8位>.<ext>`、`attachments/NNN-<原名>.<ext>`，加侧车 `beary-collections.json`（§10.3 + `format_version:1`，只收包内已含篇的集合、本只收被指派的本）。.md 结构：`# 标题`（无标题用日期行）、日期行 `yyyy-MM-dd HH:mm`（篇时区）、正文（`[mood:key]`→key、`[gif:rand]`→图片引用或占位文案）、图片引用行、媒体链接行（视频/实况/语音/附件）、标签行 `#tag #tag`；无 front matter。默认剥照片 GPS EXIF（剥失败计缺图不进包），原图导出才原样。暗格篇不进包，上锁篇经 Face ID 才进。缺图/缺视频/缺附件计数回报不静默。安卓导出 Markdown 照此；导入 Markdown 以侧车 `entry_files` 对回原 id，无侧车时按文件名日期+正文新建（导入识别口径另行对拍）。

## 11. 安卓模型缺字段清单（对现骨架）

现骨架：`DiaryEntry(id,title,body,createdAtEpochMillis,updatedAtEpochMillis,bookId,tags,isPinned)` + 单表 `diary_entries`（tags 分隔符拼接），`BearyDatabase` version 1、exportSchema=false。

**DiaryEntry 缺**（按 §1 表）：tzName、weather、temperatureC、位置八字段、images、liveVideos、videoKey/posterKey/duration、imgDims、quoteId+quote、emotes、transcriptText、voiceKey/duration/fileExtension、pinnedAt、archived/archivedAt（暗格）、faceLocked/faceLockedAt（上锁）、deviceOnly、localOrigin、author* 四字段+authorHandle、recipientId/Name、isPublic/publishedAt/visibility/isLocked、publishAt/editDeadline、serverBaselineFingerprint。`bookId` 列**应删除**改指派表。`updatedAt` 须可空或加 hasEdited 以还原 nil。

**整表缺**：`books`、`book_assignments`（含解绑墓碑）、`entry_tags`（或 tags 改 JSON 列）、`comments`（含墓碑+anchor）、`bookmarks`（含墓碑）、`snapshots`（+pending 账）、`attachments`（含墓碑）、`drafts`、`trash`、`templates`、`settings`（含 defaultsSeeded、头像记录）。媒体字节落盘目录与内容寻址缓存（sha256 命名）尚无。

**DAO 缺**：排序补 id 破平局；按日/按本/按标签/暗格/收藏查询；回收站/草稿等各表 DAO 随切片加。`exportSchema` 正式版前打开并写迁移（骨架注释已定），P0 定版时一并开。

## 12. 未定项

1. #4007 未合入：真备份包字段/编号/恢复口径以合入版复核一遍再冻结安卓实现；可选密码（`encryption:"password"`）另支，安卓届时跟进，P0 读到非 none 拒绝。
2. 本地新建篇/草稿/评论 id 生成形态（UUID 版本、大小写、前缀）未核实，同步与备份按不透明字符串处理即可，但播种固定 id 必须照 §0。
3. 快照本地负 id 分配口径（递减序列从何起、跨设备冲突如何）未核实。
4. 标签规范化口径（去 #、首尾空白、大小写、长度/数量上限）未核实。
5. 设置分桶键清单未对拍（备份 `settings` 的 key 集合），设置切片时补表。
6. `updated_at` nil 还原方案（列可空 vs hasEdited 标记）待安卓定版时二选一，协议层要求可往返。
7. 删除墓碑（篇级）与冲突快照集合未展开，属同步切片对拍范围；备份包亦未含篇级墓碑，恢复合并对「包里没有、本机已删」的篇如何处理以 #4007 合入版为准。
8. Entry 中旧社交字段（author*/recipient*/visibility/isPublic 等）在纯本地安卓是否全量落列，还是只在协议层透传（JSON 列兜底未知字段）——建议：已知字段落列、未知字段进 `extra_json` 兜底往返，避免 iOS 新增字段时安卓导入丢数据。此为建议，未定版。
