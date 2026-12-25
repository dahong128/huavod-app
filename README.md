# 华视影院客户端 (Huavod App)

[华视影院 (huavod.com)](https://huavod.com/) 的**非官方原生多端客户端**仓库，采用 Monorepo 目录结构管理各平台客户端。

> [!IMPORTANT]
> 本项目为第三方开源学习项目，与 huavod.com 没有任何关联，也不存储、分发或提供任何视频资源。所有内容均实时解析自目标网站公开页面，仅供个人学习与技术交流使用。

## 平台支持

| 平台 | 目录 | 状态 | 说明 |
| --- | --- | --- | --- |
| **Android TV** | [`android-tv/`](android-tv/) | ✅ 已发布 `v1.2.2` | Jetpack Compose for TV + Media3 ExoPlayer |
| **Android 手机** | [`android/`](android/) | ✅ 已发布 `v1.2.2` | Jetpack Compose Material 3 + Media3 ExoPlayer |
| **Windows** | [`windows/`](windows/) | ✅ 已发布 `v1.2.0` | Rust + GPUI 0.3 + `libmpv`（D3D11VA 硬解） |
| **iOS / iPadOS** | [`ios/`](ios/) | ✅ 已发布 `v1.2.2` | SwiftUI + `AVPlayer` + `SwiftSoup`（SideStore / AltStore / 巨魔侧载） |

## Android TV 功能特性

- **原生 TV 海报墙**：首页展示「继续观看」、热门推荐宽图轮播、热映排行、豆瓣热播及最新电影/剧集/综艺/动漫等分区。
- **紧凑排行榜单**：自动识别网站无海报的纯文字榜单分区，渲染为带 `NO.1 / NO.2 / NO.3` 分色角标的横向排行卡片。
- **分类分页浏览**：支持电影、电视剧、综艺、动漫、短剧、纪录片、4K 影库等分类，滚动到底部自动加载下一页，切换标签保留状态。
- **关键词搜索**：支持片名、演员与关键词搜索，兼容遥控器软键盘 IME 搜索动作及分页加载。
- **详情与多线路选集**：展示海报、评分、演职员表、简介，支持多播放线路切换（如高性能 / 投屏版 / 超清 4K）及正/倒序选集。
- **ExoPlayer 原生播放**：支持 HLS（`.m3u8`）硬解播放，保留网站原有贴片广告倒计时流程，解析失败时按确认键自动重新获取凭证重试。
- **遥控器焦点优化**：顶部导航栏绑定显式左右焦点链，防止焦点在移动时误跳到下方内容；从内容区按上键返回导航栏时恢复到当前选中标签。
- **本地观看历史与断点续播**：自动记录最近观看影片（最多 30 条）与各集播放进度，播放完自动连播下一集。

## 界面预览

### Windows 桌面端（Rust + GPUI + libmpv）
![Windows 首页预览](docs/screenshots/win-home.png)

### Android 手机端（Material 3 触控）
<img src="docs/screenshots/android-home.png" width="320" alt="Android 手机端首页预览" />

### Android TV 端
| 首页与继续观看 | 排行榜单卡片 |
| :---: | :---: |
| ![首页预览](docs/screenshots/home.png) | ![榜单卡片预览](docs/screenshots/rank.png) |

| 影片详情与多线路选集 | 原生播放器 |
| :---: | :---: |
| ![详情页预览](docs/screenshots/detail.png) | ![播放器预览](docs/screenshots/player.png) |

## 遥控器操作（Android TV）

### 主界面 / 详情页
- **方向键（上下左右）**：移动焦点；在顶部导航栏左右滑动时严格锁定在标签栏内
- **确认键 / 回车**：打开影片详情、切换线路或开始播放
- **返回键 / Esc**：返回上一级页面

### 播放器内
- **贴片广告阶段**：屏蔽除返回外的按键，等待倒计时完成后自动进入正片
- **正片控制条隐藏时**：
  - **左 / 右**：快退 / 快进 10 秒（长按每次 30 秒）
  - **确认键**：暂停 / 继续播放并显示控制条
  - **上 / 下 / 菜单**：显示控制条和当前片名
  - **频道+ / 下一曲**：播放下一集
  - **频道- / 上一曲**：播放上一集
- **播放失败时**：按确认键重新发起完整解析流程

## 安装与编译

### 方式一：下载 Release 安装包（推荐）
前往 [Releases](https://github.com/dahong128/huavod-app/releases) 下载对应平台文件：
- **Windows**：下载 `huavod-windows-v1.2.0-x64.zip`，解压后直接运行 `huavod-win.exe`。
- **Android 手机**：下载 `huavod-android-v1.2.2-debug.apk` 直接安装（包名 `com.huavod.app`，可与 TV 端共存）。
- **Android TV**：下载 `huavod-tv-v1.2.2-debug.apk`，通过 U 盘拷贝到电视安装，或在电视开启 ADB 调试后执行：
  ```bash
  adb connect <电视IP>:5555
  adb install -r huavod-tv-v1.2.2-debug.apk
  ```
- **iOS / iPadOS**：下载 `huavod-ios-v1.2.2-unsigned.ipa` 通过 SideStore / AltStore / TrollStore 侧载，或在 AltStore / SideStore 中添加源地址一键安装：
  `https://raw.githubusercontent.com/dahong128/huavod-app/main/docs/altstore-source.json`

### 方式二：自行编译（Android TV）
环境要求：
- **JDK 17**
- **Android SDK 35**（`platform-tools`、`platforms;android-35`、`build-tools;35.0.0`）

```bash
git clone https://github.com/dahong128/huavod-app.git
cd huavod-app/android-tv

# 运行 HTML 解析单元测试并编译 Debug APK
./gradlew testDebugUnitTest assembleDebug --no-daemon
```

Windows PowerShell 下将 `./gradlew` 替换为 `.\gradlew.bat`。编译产物位于 `android-tv/app/build/outputs/apk/debug/app-debug.apk`。

### 方式三：自行编译（Windows）
详见 [`windows/README.md`](windows/README.md)：
```powershell
git clone https://github.com/dahong128/huavod-app.git
cd huavod-app/windows
powershell -ExecutionPolicy Bypass -File scripts/download-libmpv.ps1
cargo test
cargo build --release
Copy-Item -Force libs\libmpv-2.dll target\release\libmpv-2.dll
.\target\release\huavod-win.exe
```

### 方式四：Android 手机端与 iOS / iPadOS 端
- **Android 手机**：进入 `android/` 运行 `./gradlew testDebugUnitTest assembleDebug --no-daemon`，产物位于 `android/app/build/outputs/apk/debug/app-debug.apk`（包名 `com.huavod.app`，可与 TV 端共存）。
- **iOS / iPadOS**：免上架侧载教程（SideStore / AltStore / TrollStore）及本地编译详见 [`ios/README.md`](ios/README.md)；AltStore/SideStore 源地址：
  `https://raw.githubusercontent.com/dahong128/huavod-app/main/docs/altstore-source.json`

## 仓库结构

```text
huavod-app/
├── .github/workflows/
│   ├── android-tv.yml     # Android TV CI（按目录触发）
│   ├── android.yml        # Android 手机 CI（按目录触发）
│   ├── windows.yml        # Windows CI（按目录触发）
│   └── ios.yml            # iOS CI（macos-latest 编译未签名 .ipa）
├── android-tv/            # Android TV 客户端（Kotlin / Compose for TV / Media3）
├── android/               # Android 手机客户端（Kotlin / Material 3 / Media3）
├── windows/               # Windows 桌面客户端（Rust / GPUI 0.3 / libmpv）
├── ios/                   # iOS / iPadOS 客户端（SwiftUI / AVPlayer / SwiftSoup）
└── docs/
    ├── altstore-source.json  # AltStore / SideStore 源清单
    └── screenshots/          # 各平台预览截图
```

### Android TV 技术栈
- **语言与构建**：Kotlin 2.0.21、Gradle 8.11.1、AGP 8.7.3（`minSdk 21` / `targetSdk 35`）
- **UI**：Jetpack Compose BOM 2024.12.01、`androidx.tv:tv-material:1.0.0`、Navigation Compose、Coil
- **播放**：AndroidX Media3 ExoPlayer 1.5.1（含 HLS）
- **网络与解析**：OkHttp 4.12.0、Jsoup 1.18.3、Kotlin Coroutines

## 免责声明与说明

- 本项目仅供个人学习、研究和交流跨端客户端开发技术使用，请勿用于任何商业用途。
- 应用本身不包含、不存储、不上传任何音视频内容；所有元数据与播放链接均来自第三方网站公开页面，版权归原权利人所有。
- 播放前出现的贴片广告倒计时属于目标网站自身机制，客户端按原站流程运行，不提供绕过机制。
- 目标网站若启用 Cloudflare 人机验证或调整页面结构，可能导致解析失败，届时需更新解析器（Android TV 端位于 `android-tv/app/src/main/java/com/huavod/tv/data/HtmlParser.kt`）。

## 开源协议

基于 [MIT License](LICENSE) 开源。
