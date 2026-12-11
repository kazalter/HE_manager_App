# 封面与视频全屏修复（2026-12-12）

## 封面和列数

- 主媒体网格中，视频、漫画、图片和音频封面统一使用 3:4 显示框，居中裁剪，不拉伸；标题区固定两行，行内卡片对齐。
- 详细列表缩略图也使用 3:4；保留详细列表布局。
- 顶部直接显示“2列”等当前列数。手机可选 1–4 列，宽屏最多 6 列，选择保存到本机偏好。
- 图片专用图廊使用实际的 3–7 列菜单，与双指缩放和底部列数控制共用状态，切换时保持附近的浏览位置。

## 视频反转原因与处理

旧播放器有两套方向控制：按钮直接请求横屏/竖屏，而 `OrientationEventListener` 检测到物理角度处于横向或竖向区间后，立即把请求改为 `SCREEN_ORIENTATION_USER`。这次交接没有等待稳定方向，也没有协调系统仍保留的上一次方向，存在回弹窗口。`USER` 将方向选择交回用户/系统偏好，相关模式见 [Android screenOrientation 文档](https://developer.android.com/guide/topics/manifest/activity-element#screen)。

现在按钮、退出全屏、返回键与传感器共用 `PlayerOrientationController`：

- 手动目标保持优先，手机方向稳定匹配 300ms 后再跟随物理方向；交接时继续使用明确横/竖屏请求。
- 退出全屏时，手机还横放也不会立即重新进入横屏；需要先匹配竖向，再按后续转动跟随。
- 遵守系统自动旋转关闭状态，处理快速连点、未知角度、对角抖动和自然横屏设备。
- 方向监听在暂停、后台或画中画时停止，重建时保存手动目标；横竖切换不重建播放 Activity。

本轮按用户明确提出的播放器修复要求修改 `PlayerActivity`，未调整媒体播放、解码或进度保存逻辑。

## 验证

设备为 USB `f94c0b0`，PGP110 / Android 15。测试限定独立 `.uitest` 包与本机内存 fixture。

| 检查 | 结果 |
| --- | --- |
| JVM 测试 | 35/35，通过，其中新增 11 项方向策略用例 |
| 封面、列数专项 | 2/2，通过：混合媒体等尺寸和 3:4、3 列实际同行、详情返回/重建保存、图廊 7 列实际同行及重建保存 |
| 播放器方向专项 | 2/2，通过：真实全屏按钮、横放方向输入后保持横屏、转回竖向、手动退出等待、系统旋转锁、系统返回键、Activity 实例保留 |
| 原有宿主交互回归 | 3/3，通过：边缘返回区、双指回调保持、切页收起搜索键盘 |
| Debug / AndroidTest / Release | 构建通过 |

方向专项在真机上关闭测试 Activity 的硬件监听，将 0°/90° 等受控角度送入与硬件共用的回调，并检查真实 Handler、`requestedOrientation` 和窗口 Configuration；没有声称机械转动了手机。空媒体 ID 不绑定视频，也不写真实播放进度。测试结束恢复原系统自动旋转值。

初次封面用例的列数文字与描述在系统无障碍树中是分离节点；修正测试定位后，尺寸、实际同行、持久化和重建断言均通过。日志在 `app/build/reports/cover-rotation-2026-12-12/`：`instrumentation.log`、`cover-confirmation.log`、`player-confirmation.log`。

Release 安装包：`app/build/outputs/apk/preview/HE-Manager-cover-rotation-release.apk`。

SHA-256：`825DE2714908B2FEE2C364F348203EE432602B36FFCB1F7D181ADF4BD2301DF6`。

修复版已覆盖安装到原 `com.hemanager.mobile.qa`，保留原登录与连接配置；真实媒体库仅做只读启动检查。构建沿用上一轮的临时 init 和独立 Release 输出目录，未修改全局 Gradle 配置。
