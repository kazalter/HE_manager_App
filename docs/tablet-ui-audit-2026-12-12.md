# 平板界面与播放器复测（2026-12-12）

本轮继续验证封面、列数和视频全屏修复，使用用户授权连接的小米 25032RP42C，Android 17 / API 37。物理分辨率 2136×3200、360dpi，测试时显示为横向 3200×2136，最小宽度 949dp。配对码不保存在仓库。

## 实际问题和修复

### 平板退出全屏后变成竖向窄窗口

设备 `dumpsys window displays` 显示 `ignoreOrientationRequest=true`。请求竖屏并不会旋转整个屏幕，但仍可能让应用进入居中的竖屏兼容窗口。旧代码还根据窗口方向决定全屏、返回和系统栏，因此退出全屏可能失效。

- `PlayerActivity` 用可观察的逻辑全屏状态统一控制界面、系统返回和系统栏，保存的手动目标可在 Activity 重建时恢复该状态。
- 当前窗口最小宽度 ≥600dp 时使用 `SCREEN_ORIENTATION_UNSPECIFIED`，在现有窗口内切换全屏；手机仍使用明确的横/竖屏目标和原有 300ms 稳定方向策略。
- `PlayerScreen` 的信息布局不再依赖窗口必须转成竖屏。嵌入视频高度不超过窗口的 55%，退出全屏后可以直接看到资料。
- 画中画继续只显示视频，退出后恢复原布局；没有修改漫画阅读器。

### 原生库兼容性提示

初次启动独立 Debug 测试包时，系统显示 16KB 兼容性提示。本地解析原包确认 `libgdx.so` 的 64 位 ELF LOAD 对齐为 4096；两个 AndroidX 库本来就是 16384，不能把系统的“未知错误”直接判为它们不合格。

GDX core、Android backend、全部 ABI natives 统一从 1.11.0 更新为 1.13.1，保留 Spine 4.1.0。维护者确认 [GDX 1.13.0 起支持 16KB](https://github.com/libgdx/libgdx/issues/7690)；相关要求见 [Android 官方指南](https://developer.android.com/guide/practices/page-sizes)。新增 `tests/check_apk_16k.py`，只读检查 64 位 ELF 和未压缩库的 ZIP 数据边界。新 Debug、Release 的全部 6 个 64 位库两层对齐均通过，重启新测试包后原提示不再出现。

## 验证记录

测试限定 `com.hemanager.mobile.uitest` 和本机内存 fixture，不读取真实账号、不修改真实媒体记录。实播只使用本机 FFmpeg 生成的无声 20 秒测试图视频，Spine 使用官方 4.1 分支的 spineboy 示例资产，均不提交二进制素材。

| 检查 | 结果 |
| --- | --- |
| JVM | 35/35 通过 |
| 封面 / 列数 | 3/3 通过：混合封面等尺寸与 3:4、3 列及详情返回/重建、平板 6 列实际同行及保存、图廊 7 列实际同行及保存 |
| 平板逻辑全屏 | 2/2 通过：全屏/退出按钮、返回先退出再关闭、两种布局重建保持 |
| 真实视频 | 1/1 通过：ExoPlayer 实际播放与时间推进，全屏/退出后实例和播放保持，Home 进入 PiP，再回到原播放器继续播放 |
| Spine 4.1 | 1/1 通过：原生 OpenGL 渲染、真实 walk / idle 动画列表与皮肤菜单，日志 `spine-final.log` |
| Debug / AndroidTest / Release | 构建通过 |
| 64 位 ELF / ZIP 16KB 对齐 | Debug、Release 各 6/6 通过 |

日志保留在忽略目录 `app/build/reports/tablet-2026-12-12/`。`tablet-complete.log` 中 6 项封面、布局和实播用例通过；Spine 初次素材传输不完整导致加载失败，改用 `adb push` 到临时目录后由 `run-as` 复制到应用私有文件，核对 SHA-256 后复测。其菜单短触摸也改为 150ms，最终独立用例通过，结果单列，未把早期失败写成通过。

早期测试还遇到系统兼容提示遮挡、MIUI 拒绝测试进程后台启动页面；测试改为正常从 shell 打开公开主界面，再由前台主界面进入私有播放器。未修改系统安全设置、后台启动权限或方向策略。平板默认 2 列大卡片超出视口，比例测量先选择可完整显示的 6 列，避免把裁切后的可见框当成封面真实尺寸。图片筛选使用已实测有效的 150ms 触摸，保留实际图廊出现和同行断言。

USB 手机重新连接后，安装被 OPPO 的开发者身份未验证页拦截。用户提出先处理身份验证，因此已取消等待中的安装；本轮新版本的手机回归未执行，上一轮手机通过记录不替代本轮验证。认证材料和所需本人操作另见 [开发者验证文档](developer-verification-2026-12-12.md)。

## 交付

Release：`app/build/outputs/apk/preview/HE-Manager-tablet-fullscreen-release.apk`。

SHA-256：`9E114C88E3041D7CDF82C27D51C6ADF96BEAEA4C90B5D46372856363B6D214F1`。

最新 Release 未覆盖手机，原应用和原登录保留。认证前停止重复安装，修复产物已可供后续安装与复验。验证完成后移除本轮新装的平板独立测试包、双方设备的本轮 18010 反向端口映射及测试临时文件，停止本机 fixture；ADB 配对连接保留用于后续开发。
