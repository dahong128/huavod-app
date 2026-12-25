# AGENTS.md

面向所有编码 Agent（Codex / Cursor / Claude Code / Copilot / WorkBuddy 等）的仓库协作约定。

## 项目概览

`huavod.com` 的非官方多端原生客户端 Monorepo，四个平台各自独立构建、统一版本号发布：

| 目录 | 平台 | 技术栈 | 版本号位置 |
| --- | --- | --- | --- |
| `android-tv/` | Android TV | Kotlin 2.0.21 + Compose for TV + Media3 | `android-tv/app/build.gradle.kts`（`versionCode` / `versionName`） |
| `android/` | Android 手机 | Kotlin + Material 3 + Media3 | `android/app/build.gradle.kts`（`versionCode` / `versionName`） |
| `windows/` | Windows 桌面 | Rust + GPUI 0.3 + libmpv | `windows/Cargo.toml`（同步 `windows/Cargo.lock`） |
| `ios/` | iOS / iPadOS | SwiftUI + AVPlayer + SwiftSoup | `ios/project.yml`（`MARKETING_VERSION` / `CURRENT_PROJECT_VERSION`） |

其他关键文件：`README.md`（平台状态表与下载文件名）、`docs/altstore-source.json`（AltStore / SideStore 源清单）。

## 构建与测试

```bash
# Android TV
cd android-tv && ./gradlew testDebugUnitTest assembleDebug --no-daemon

# Android 手机
cd android && ./gradlew testDebugUnitTest assembleDebug --no-daemon

# Windows（PowerShell / Git Bash）
cd windows
powershell -ExecutionPolicy Bypass -File scripts/download-libmpv.ps1
cargo test
cargo build --release
```

- iOS 无本地 Swift 工具链时必须依赖 CI（`.github/workflows/ios.yml`：先 `xcodegen generate`，再跑模拟器单测与未签名 IPA 打包），改动需推送后看 iOS CI 结果。
- Windows 在本机重新编译前，需先关闭正在运行的 `target/release/huavod-win.exe`（文件占用会报 os error 5）。
- CI 均为路径过滤触发：只改对应子目录（或对应 workflow）才会触发该平台 CI；只改 `README.md` / `docs/` 不触发构建。

## 版本与发布约定

- 四端版本号保持一致（如 `1.2.2`）；Android 两端共用同一 `versionCode`（每次发布 +1），iOS 的 Build 号单独递增。
- 版本提交信息格式：`chore: bump windows to vX.Y.Z` / `chore: bump mobile platforms to vX.Y.Z` / `chore: bump all platforms to vX.Y.Z`。
- README 中平台状态表与「下载与安装」小节的文件名必须同步新版本号。
- Release 资产命名（GitHub Release tag `vX.Y.Z`）：
  - `huavod-windows-vX.Y.Z-x64.zip`（CI 产物 `huavod-windows-x64.zip` 重命名，内含 `huavod-win.exe` + `libmpv-2.dll`）
  - `huavod-tv-vX.Y.Z-debug.apk`（CI 产物 `huavod-tv-debug-apk`，解压后为 `app-debug.apk`，需重命名）
  - `huavod-android-vX.Y.Z-debug.apk`（CI 产物 `huavod-android-debug-apk`，解压后为 `huavod-android-debug.apk`）
  - `huavod-ios-vX.Y.Z-unsigned.ipa`（CI 产物 `huavod-ios-unsigned-ipa`，解压后为 `huavod-ios-unsigned.ipa`）
- `docs/altstore-source.json` 发布后需在 `versions` 数组头部插入新版本：`version`、`buildVersion`（iOS Build 号）、`minOSVersion`、`date`（UTC ISO8601）、`localizedDescription`、`downloadURL`（指向该 Release tag）、`size`（ipa 实际字节数）。
- 发布后可用 `gh release view vX.Y.Z` 与下载链接 HTTP 200 验证。

## 代码与交互约定

- **Android TV**：`tv-material3` 中没有 `LocalContentColor`，不要 import `androidx.compose.material3`，否则编译失败。
- **Windows**：mpv 画面承载在独立原生子窗口（`HuavodMpvHost`）上，GPUI 通过收缩 mpv 边界露顶栏/控制条；全屏交互遵循 YouTube / VLC / mpv OSC 惯例（静止 3 秒隐藏鼠标与控制条，移动/点击/滚轮/快捷键唤醒，暂停与贴片广告时控制条保持可见）。
- **选集展示**：各端统一用 `EpisodeDisplay` 规则把 `YYYYMMDD(第X期/版本)` 拆为「日期 + 版本」两行展示，原始 `ep.name` 仍用于存储与播放。
- 不提供任何绕过站点贴片广告倒计时或人机验证的逻辑；解析器改动保持在正常页面解析范围内。

## 本地文件

- `.workbuddy/` 是 WorkBuddy 本地的项目记忆目录，已加入 `.gitignore`，**不提交**；跨 Agent 共享的约定写在本文件。
- 不提交任何 token、Cookie、账号凭据或本机绝对路径。
