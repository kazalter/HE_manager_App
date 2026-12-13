# HE Manager Android

这是 HE Manager 的原生 Android 客户端。按当前任务选择需要改动的文件，优先遵循用户最新要求和现有模块的职责。架构以当前源码为准。

## 开发导航

- 在 Windows PowerShell 7 中从本目录运行 Gradle Wrapper。Android 源码位于 `app/src/main/java/com/hemanager/mobile`。
- `MainActivity` 负责登录会话、顶层导航和主题，`feature/library` 负责媒体库，`feature/tools` 包含发现、外部收藏和管理工具，`ui/theme` 管理主题。
- 界面改动兼顾手机、平板分栏、横竖屏、深浅色、大字体、返回路径和状态恢复。涉及播放或阅读时，检查窗口、手势、音频和生命周期。

## 构建和验证

- 日常检查用 `./gradlew.bat :app:assembleDebug :app:testDebugUnitTest`。性能和发布检查使用 Release。遇到本机 Gradle 镜像冲突时可参考 `docs/android-ui-audit-2026-12-11.md`，优先项目内临时配置。
- 先用 `adb devices -l` 确认实际设备和目标包。指定设备安装，覆盖时保留已有数据。QA 包使用 `-I tests/qa-package.gradle`。带写入的仪器测试使用 `-PisolatedUiTest` 和 `tests/tools_fixture.py`，避免修改真实媒体库或登录信息。
- 客户端改动通常只需构建客户端。服务端、部署和发布按任务需要处理。

## 协作

开始和交付前检查 Git 状态。保留用户已有改动，避免无关的还原、清理和提交。提交时检查暂存差异。说明实际验证范围和未验证项，日志和截图避免泄露账号、令牌或私人媒体。
