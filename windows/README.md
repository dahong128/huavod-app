# Huavod App for Windows

**华视影院 (huavod.com)** 的非官方原生 Windows 桌面客户端，基于 **Rust + GPUI 0.3 + gpui-component 1.1 + libmpv** 构建。

![Windows 首页预览](../docs/screenshots/win-home.png)

## 特性
- **GPUI 原生 GPU 渲染**：DirectX 11 硬件加速界面，深色影院海报墙与高分屏清晰排版
- **libmpv D3D11VA 硬解播放**：通过 Win32 子窗口零拷贝嵌入视频，原生支持 4K / H.265 / HLS（无需系统付费 HEVC 扩展）
- **全屏沉浸交互**：全屏播放时顶栏 / 底部控制条与系统鼠标指针在 3 秒无操作后自动隐藏；移动鼠标、左键点击、滚轮或任意播放快捷键立即唤醒。指针悬停在控制条区域时不会隐藏，暂停、贴片广告与错误提示阶段控制条保持可见（交互惯例对齐 YouTube / VLC / mpv OSC）
- **低开销海报缓存**：后台并发下载并按显示尺寸缩放，内存 LRU（180 张）+ 本地磁盘缓存
- **完整功能**：首页推荐与继续观看、紧凑排行榜单卡片（`NO.1 / NO.2 / NO.3`）、分类分页、关键词搜索（支持中文输入法）、多线路选集、贴片广告倒计时、自动续播与连播下一集

## 快捷键（播放页）
- `Space` / 左键单击：播放 / 暂停
- `Left` / `Right`：快退 / 快进 10 秒
- `Up` / `Down` / 滚轮：调整音量
- `M`：静音 / 取消静音
- `F` / `F11` / 双击画面：切换全屏（进入全屏先显示控制条与鼠标，静止 3 秒自动隐藏；移动鼠标 / 按键唤醒）
- `Esc`：退出全屏或返回详情页

## 运行与编译

环境要求：
- Rust stable（MSVC 工具链）
- Visual Studio C++ Build Tools + Windows SDK

```powershell
cd windows

# 1. 下载 libmpv-2.dll（自动提取到 windows/libs/libmpv-2.dll）
powershell -ExecutionPolicy Bypass -File scripts/download-libmpv.ps1

# 2. 运行 HTML 解析单元测试（复用 android-tv 测试样例）
cargo test

# 3. 编译 Release 版本并拷贝 libmpv-2.dll
cargo build --release
Copy-Item -Force libs\libmpv-2.dll target\release\libmpv-2.dll

# 4. 启动
.\target\release\huavod-win.exe
```

## 说明
- `libmpv-2.dll` 通过 `libloading` 运行时动态加载，编译期无需 `clang` 或 C 头文件。
- 本地观看历史与海报缓存保存在 `%LOCALAPPDATA%\HuavodApp\`。
- 播放前贴片广告为目标网站原有机制，倒计时结束后自动播放正片。
