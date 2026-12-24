# Huavod App for iOS / iPadOS

**华视影院 (huavod.com)** 的非官方原生 iOS / iPadOS 客户端，基于 **SwiftUI + AVPlayer + SwiftSoup** 构建。

## 特性
- **原生 `AVPlayer` 硬解**：原生支持 HLS（`.m3u8`）和 4K HEVC 硬解，安装包极小，低功耗
- **画中画与投屏**：原生支持画中画（PiP）、AirPlay 无线投屏与后台音频播放
- **低内存海报墙**：`NSCache` + `ImageIO` 缩略图下采样，列表滑动流畅省内存
- **完整功能**：首页推荐与继续观看、紧凑排行榜单（`NO.1 / NO.2 / NO.3`）、分类分页、关键词搜索、多线路选集、贴片广告倒计时、自动续播与连播下一集
- 通用适配 **iPhone 与 iPad**（iOS 16.0+）

## 安装方式（免上架侧载）

由于第三方影视解析客户端无法通过 App Store 审核，本项目通过 GitHub Actions 云端编译发布**未签名 `.ipa`**（`huavod-ios-unsigned.ipa`）：

1. **SideStore / AltStore**（免费 Apple ID，Wi-Fi 自动续签）
   - 下载最新 `huavod-ios-unsigned.ipa` 并导入 SideStore / AltStore 安装
   - 也可在 SideStore / AltStore 中添加本仓库的源地址：`https://raw.githubusercontent.com/dahong128/huavod-app/main/docs/altstore-source.json`
2. **TrollStore（巨魔）**（支持系统版本的设备永久免签）
   - 下载 `.ipa` 后通过巨魔直接安装
3. **个人开发者证书 / 自签工具**（如 Sideloadly / 爱思助手）
   - 使用自己的 Apple ID 或证书签名安装

## 本地编译（需 macOS + Xcode）

```bash
brew install xcodegen
cd ios
xcodegen generate
open HuavodIOS.xcodeproj
```

命令行跑测试与编译未签名 `.ipa`：
```bash
xcodebuild test -project HuavodIOS.xcodeproj -scheme HuavodIOS -sdk iphonesimulator -destination 'platform=iOS Simulator,name=iPhone 16' CODE_SIGNING_ALLOWED=NO
```
