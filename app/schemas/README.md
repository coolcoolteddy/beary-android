# Room schema

`exportSchema = true`，Room 编译期把每个版本的 schema json 写到
`app/schemas/com.teddyhn.beary.data.local.BearyDatabase/<version>.json`，
应随仓库提交，迁移测试与审查靠它对拍。

本机 VM 无 JDK/Android SDK 跑不了 Gradle（见根 README 本机验证记录），
2.json 由 CI 构建生成（workflow 上传 `beary-room-schema` artifact），
首次 CI 绿后下载回提交到本目录。在此之前本文件为占位说明，
不代表 schema 已落仓。
