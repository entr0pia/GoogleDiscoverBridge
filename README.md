# Google Discover Bridge

A lightweight, headless LSPosed module that restores the swipe-right Google Discover feed on third-party Android launchers broken by Google App v17.83+.

[English](#english) | [中文](#中文)

---

## English

### What It Does

Google App v17.83+ blocks non-system Discover companion bridges on regular Android builds, breaking the leftmost Google Discover page in third-party launchers such as Nova Launcher, Lawnchair, Smart Launcher, and Hyperion.

**Google Discover Bridge** restores access by allowing existing Discover companion bridges and third-party home launchers to bind to Google App's Discover overlay service again.

### Requirements

- Android 11+
- LSPosed 2.x or Vector (`libxposed` API 101+)

### Usage

1. Install the APK from [Releases](../../releases).
2. Enable **Google Discover Bridge** in LSPosed Manager and make sure **Google** is checked in scope.
3. Force-stop Google App and your companion app, then swipe right on your launcher.

### License

[MIT](LICENSE)

---

## 中文

### 简介

Google App v17.83+ 收紧了负一屏服务校验，导致 Nova Launcher、Lawnchair、Smart Launcher、Hyperion 等第三方桌面的 Google Discover 负一屏失效。

**Google Discover Bridge** 是一个无界面轻量 LSPosed 模块，用于在量产系统上重新放行第三方桌面及现有 Discover 桥接应用，恢复桌面右滑负一屏。

### 环境要求

- Android 11 及以上
- LSPosed 2.x 或 Vector，需支持 `libxposed` API 101+

### 使用方法

1. 从 [Releases](../../releases) 下载并安装 APK。
2. 在 LSPosed 管理器中启用 **Google Discover Bridge**，并确认作用域已勾选 **Google**。
3. 强制停止 Google App 与对应桥接应用，返回桌面右滑即可生效。

### 开源协议

[MIT](LICENSE)
