# HE Viewer Android 0.7.0（14）

以 HE Viewer iOS 0.7.0 的图鉴和播放器为参照。包名沿用 `com.hemanager.viewer`。覆盖安装要使用原证书，Mac 上普通的 debug 签名与这台小米平板的原签名不同。不要卸载旧版或清除数据。

## 功能对应

| 区域 | Android 操作 |
| --- | --- |
| 图鉴 | 顶部切换三个游戏，共用网格列数。按名称、角色或编号搜索，点星标收藏，点「最近」查看历史。支持下拉刷新和同步失败后重试。 |
| 交错战线 | 动态装束、静态插画、互动提示、场景、镜头、语音、背景和全屏。动态装束保留 Android 原有挑战面板。静态插画只调整取景。 |
| 碧蓝航线 | Cubism Native 在 OpenGL ES 上绘制。QuickJS 在本机解释随包发布的互动规则。支持命中、拖动、视线跟随、状态切换和可选的倾斜互动。 |
| 棕色尘埃 2 | 「有缘之客」使用 Spine 4.2。姿势和可用道具由场景配置决定。支持点击、长按、拖动、目标区域、计分、隐藏触点、倾斜与摇动。 |
| 互动播放 | 单指互动，双指平移或缩放。全屏双击空白处或双指轻点显示控制栏。可暂停、重置视角、重新开始或手动打开网页。 |
| 声音 | 根据资源显示静音、字幕与语言选项。棕色尘埃 2 按实际录音摘要匹配字幕，优先语言没有可用录音时尝试另一种语言。 |

收藏、最近观看、关联场景及棕色尘埃 2 的语言偏好沿用 HE Manager 同步接口。交错战线保留旧本地键，另外两个游戏使用 azur/ 和 bd2/ 前缀。缓存和设置按服务器地址、账号隔离。登录页按用户勾选项加密保存会话令牌。打开场景仍需联网读取授权与配置。手动打开网页时，默认 API 端口 8010 对应网页端口 8011，其他端口保持不变。浏览器单独登录。

## 构建

使用 JDK 17、Android SDK 35、NDK 27.2.12479018 和 CMake 3.22.1。将环境变量 `CUBISM_SDK` 指向已有授权的 Cubism SDK for Native 5-r.5 根目录。默认查找同级 iOS 工程的 `.cubism/CubismSdkForNative-5-r.5`。构建依赖 Core、Framework 及 StandardES 着色器。支持 arm64-v8a 和 x86_64，最低 Android 6。工程不附带 SDK、角色模型、服务端语音或账号。

```sh
./gradlew :viewer:assembleRelease :viewer:lintRelease :viewer:testDebugUnitTest :motion:testDebugUnitTest
```

CMake 按 SHA-256 校验 QuickJS 2025-09-13-2 源包。离线构建可用 `-PquickjsDir=/absolute/path/to/quickjs` 指向预先解压的同一版本。本次在 Mac 上使用离线缓存，临时 Gradle 初始化脚本把 com.android.library 映射到 com.android.tools.build:gradle:8.5.2。独立调试可加 `-PmotionQA` 生成带 .qa 后缀的测试包。

更新 iOS 互动规则后，应同步核对 Live2DInteractionEngine.js、Live2DInteractionHost.js、GuestRules.json 以及 Android 桥接逻辑。Cubism 强制使用带 mipmap 的纹理采样，需在真机上验证实际画面与提示点。Android 的 JSONObject 会把显式 JSON null 转为字符串，解析默认骨骼时须单独处理。场景开关同时接受布尔值和数字 0、1。

## 小米平板验收

2026 年 12 月 28 日，在小米 Pad 7 Ultra 上从 0.4.0（7）覆盖安装。包名、签名、应用 ID 10299、首次安装时间 2026-12-19 00:43:50 保持不变。正式包 SHA-256 与安装后的 base.apk 一致。

`1a14850ef815fa649e032e5d0afa59f0900e391e41b921a6cbe296f2992c7f8b`

- 在原 API 地址登录真实账号，图鉴加载出交错战线 514 项动态装束、碧蓝航线 250 项装束和棕色尘埃 2 共 23 个场景。保留原账号的收藏，实测产生了最近观看记录。
- 交错战线用「魔法演练」验证了可见画面、点击反应、字幕、暂停和恢复。暂停时两次采样一致，恢复后可返回图鉴。测试库另测了关联场景切换和静态插画。
- 碧蓝航线用 tiancheng_3 验证了角色渲染、触点随动作切换、恢复待机和横屏全屏。测试库另核对了 touch_head 对应的字幕。
- 棕色尘埃 2 的场景 18 验证了姿势 1 切换至姿势 2，切换时保留道具 14。最终包用场景 14 验证了数字开关和计分，点击后进度从 0 增至 10%。三个游戏的最近观看都能找到测试项。
- 额外读取 23 个场景的配置，检查了 72 组姿势的默认骨骼、动画名字段和 Spine 版本标识。配置检查不覆盖全部动作的实机表现。
- Viewer 和 Motion 共 60 项单元测试通过，1 项需要本地完整 skins 目录的 installedScenes 审计跳过。Release Lint 为 0 个错误、9 个警告，涉及固定方向、触摸监听、资源和文本等。未逐项验证全部装束、语音、传感器动作或跨设备双向同步。
