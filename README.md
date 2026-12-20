# Beary Android

Beary 安卓端骨架：Kotlin + Jetpack Compose，纯本地日记方向（无社交、无服务器正文同步）。
时间线 / 编辑器 / 回顾空态三屏，Room 本地落盘。

把日子留在这里。

## 结构

```
beary-android/
├── settings.gradle.kts / build.gradle.kts / gradle.properties
├── gradle/
│   ├── libs.versions.toml          # 版本目录（AGP / Kotlin / Compose BOM）
│   └── wrapper/                    # Gradle 8.9 wrapper
├── gradlew / gradlew.bat
└── app/
    ├── build.gradle.kts            # com.teddyhn.beary，minSdk 26，target/compileSdk 35
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/teddyhn/beary/
        │   ├── MainActivity.kt     # 入口，edge-to-edge + BearyTheme
        │   ├── ui/
        │   │   ├── BearyApp.kt     # 两屏状态切换（未引 Navigation 库）
        │   │   ├── timeline/TimelineScreen.kt   # 时间线空屏，右下 + 写入口
        │   │   ├── editor/EditorScreen.kt       # 编辑器空屏（标题 + 正文）
        │   │   └── theme/Theme.kt               # 暖纸底 + 橙色点缀（色值待定版）
        │   └── data/
        │       ├── model/DiaryEntry.kt          # 本地条目占位模型
        │       └── local/DiaryRepository.kt     # 仓储接口 + 内存占位实现
        └── res/                    # strings / themes / backup rules / 官方图标 / 启动图标
```

## 现状与占位说明

- 时间线：官方 logo 顶栏 + 搜索（标题/正文/标签），日期分组卡片只显时间，
  点卡片进编辑；空态「翻开第一页，等你落笔」。写入口只有右下橙色加号。
- 编辑器：新建/编辑同一屏，保存落盘后回时间线；编辑已有篇可删除（确认后真删，
  回收站后续切片）。元信息行只显日期，天气/地点/标签入口未接不假装。
- 回顾：空态「写下第一篇，这里慢慢长出来。」，热力图/月历后续切片。
- 数据：Room 落盘（`beary.db`，version 2，exportSchema 打开、schema 生成到
  `app/schemas/`；迁移只许写 Migration，不许 destructive migration）。
  数据模型与 iOS 对齐（`docs/protocol/data-model.md`）：diary_entries 补齐
  暗格/上锁/只留本机/时区/位置/天气/引用等字段，归属本走 books +
  book_assignments 指派表，另有 entry_tags/comments/bookmarks/snapshots/
  attachments/drafts/trash/templates/settings 表（DAO 基础 CRUD，UI 未接）。
  时间线置顶在前、创建时间倒序、id 破平局，暗格篇不进时间线，Flow 自动刷新。
- 图标：iOS 官方手绘原图（logo 大写 Beary、home/history/plus/back/search/calendar/trash），
  启动图标为官方 AppIcon 缩放的各密度 mipmap。不自画、不矢量化。
- 未做：附件、暗格、上锁、快照、评论、批注、同步、Plus、导航库、深色图标变体。

## 版本

| 项 | 版本 |
|---|---|
| Gradle | 8.9（wrapper） |
| Android Gradle Plugin | 8.7.3 |
| Kotlin | 2.0.21（含 Compose 编译器插件） |
| Compose BOM | 2024.12.01 |
| Room | 2.6.1（KSP 2.0.21-1.0.28） |
| JDK | 17 |
| compileSdk / targetSdk / minSdk | 35 / 35 / 26 |

## 构建

需要 JDK 17 和 Android SDK（platform android-35、build-tools 35.0.0）：

```bash
export ANDROID_HOME=$HOME/Android/Sdk   # 按本机 SDK 路径改
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

也可以直接用 Android Studio 打开本目录。

CI：`.github/workflows/android.yml`，ubuntu 单 job 跑 `:app:assembleDebug` 并上传 debug APK artifact。

## 本机验证记录（2026-12-20，Room 切片追加）

Room + 闭环 + 图标切片仍未能在本机编译：wrapper 拉 Gradle 报 SSL 错，
本地 Gradle 8.9 `--no-daemon` 仍报 `Could not receive a message from the daemon`
（沙箱拦 Java 本地 TCP，与骨架时同一环境问题）。已做静态核对：
XML/TOML 可解析、Kotlin 花括号平衡、R.drawable 引用与资源一一对应、
图标拼图亲眼核形义、logo 为大写 Beary。Ember/DeepSeek 复核均撞 503 待补。未真机验。

## 本机验证记录（2026-12-20，骨架）

骨架在本机 VM 里**未能完成编译**，原因在环境不在工程：

- VM 原无 JDK / Android SDK；已装 OpenJDK 17，SDK platform-35 + build-tools 35.0.0
  手工解到 `~/Android/Sdk`（sdkmanager 走不了代理：Java 默认禁用 Basic 代理隧道认证），
  Gradle 8.9 解到 `~/.tooling/`（均在仓库外）。
- Gradle daemon 与客户端走 127.0.0.1 TCP 通信，在本 VM 里连不上
  （`Could not receive a message from the daemon`）；最小 Java server/client
  回环测试同样挂起，Python 回环正常，判断为沙箱拦截 Java 本地连接。
- 已做静态核对：全部 XML 可解析、`libs.versions.toml` 可解析、文件结构齐全。
- 在正常开发机（装好 JDK 17 + SDK）上跑上面的命令即可验证；首次构建需联网拉依赖。
