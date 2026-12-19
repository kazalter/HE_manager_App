# HE Viewer 0.3.2 画廊与预览接口

2026-12-19。接续 [0.3.1 面板与资源](viewer-0.3.1-2026-12-19.md)。本轮 Android 提交 d4d1a25、e825e77，HE_manager 9b4498a。未推送。正式后端处于原状，安装在平板上的常规 Viewer 仍为 0.3.1。

## 交付

常规包位于本机 build/motion-v32/HE-Viewer-0.3.2-android-release.apk，com.hemanager.viewer，versionCode 5，1,209,963 字节。SHA-256 为 DEF2E470924C419231E105FFA2342669B036C7833AAE1F759549FB2956331B9E。沿用项目原有的本机调试签名配置，与 0.3.1 同证书。最新隔离包为同目录 qa32b.apk。两者均为 Release 构建，不含私有图片和原始资源。

原版会把请求失败和没有封面一起记到缺图列表。新版本对服务器声明且当前仍可见的缺图延迟 1.5 秒补试一次。下载仍校验摘要和图片尺寸，保留本地导入包及已看过的装束封面作为回退。目录刷新一次性发布新的封面版本表，避免工作线程看到半张表。索引有效、图片损坏时仍需从“缓存”清理后重拉，零字节文件会自动重取。

画廊顶部增加“刷新”。手动成功后显示服务器提供的封面数。经过五分钟后回到画廊会重新检查目录，临时网络错误保留原列表。会话失效时返回登录。画廊隐藏时释放内存位图引用并忽略过期回调，保留磁盘文件。未更改原始画质、渲染器或 WebViewer。

## 核验结果

- 正式后端容器以既有用户读取独立预览包。在线原目录有 602 条展示记录，其中 514 个已安装动态装束 ID 和封面键完全一致。514 张封面和 2 张背景逐文件 SHA-256 通过，正式预览开关尚未启用。后端直连与网页代理对未登录目录和背景请求均返回 401。
- 本地副本和服务器原库除心跳外均为 30,511 个文件，24,972,099,658 字节。路径、大小相同，抽查 10 个文件摘要一致。未再次复制资源。
- 本地环回服务使用临时数据库、普通用户、真实 HE 登录、鉴权中间件和服务器上的预览目录。模拟 514 张封面各自首次返回 503，电脑端检查程序各重试一次。516 张图片最终均返回私有 JPEG 且摘要正确。另测旧目录、开启、临时 503、恢复、模拟 401、恢复、场景及图集。启用前后的 602 条原有记录在剔除新增预览字段后相同。
- 隔离进程直接用 HE 应用验证了登录前拒绝、全部图片、退出后拒绝。常规后端测试覆盖 CrossCore、鉴权、L2D 选取和导入，27 项通过。
- Android motion 48 项和 app 59 项通过。未配置素材目录的首次构建跳过 CatalogTest，随后设置 HE_MOTION_AUDIT 重跑 motion，确认零跳过和 514 张本地包封面。全库 547 套、2,878 个剪辑、1,624 个初始热区，本轮 frames.csv 与上轮字节相同。这是替身 GL 姿势和坐标检查。实际平板 GPU 样本及触摸覆盖见 [0.3 审查](viewer-0.3-audit.md)，性能与内存见 [0.3 对比](viewer-0.3-2026-12-19.md)，未对 0.3.2 重测帧率或内存。
- 两个常规 APK 的 64 位 ELF 及 ZIP 对齐检查通过。motion lint 无问题，viewer lint 保留 targetSdk 35 警告。
- 平板型号和代号已核对。设备锁屏时第一次安装隔离包返回 INSTALL_FAILED_USER_RESTRICTED。仍处于系统锁屏，未安装 QA 或 0.3.2，未验证新界面、刷新位置、自动补图、手动导入或实机前后台表现。复查保留常规 Viewer 0.3.1 和日常 HE，自动旋转 0、横屏方向 1，无本轮映射或安装残留。临时服务已停止。
- 本地和服务器既有归档仍不含 [33 个菜单背景源包清单](../build/motion-v31/menu-audit.csv) 中的文件。已有的街景和木桶庭院来自互动面板。需用户提供可读的原始背景副本后再用 tests/motion-menu.py 核对。未操作模拟器或其他设备。

## 隔离复验

在 HE_manager_App 用已具备后端依赖的 Python 执行。以下第一条只在进程内访问临时数据库和本地文件。其余命令打开设备复验服务，仅监听环回地址。

```powershell
python tests/motion-preview-fixture.py build/motion-next/source build/motion-v3/previews-v1 --verify
$control = 'build/motion-v32/qa-mode.txt'
Set-Content -LiteralPath $control -Value legacy -Encoding utf8NoBOM
python tests/motion-preview-fixture.py build/motion-next/source build/motion-v3/previews-v1 $control --fail-first-cover
```

另一终端在相同目录通过 Set-Content 改写控制文件。仅在核对小米设备、包名、签名和端口后安装隔离版与之前的仪器包，使用 18732 的 ADB reverse 与仪器的 fixture 模式登录。先确认 legacy 没有远程预览，再改为 online，点击刷新并检查可见封面请求从 503 到 200。随后验证搜索、滚动位置、切换背景、进入播放器再返回、offline 刷新保留原目录、online 恢复、expired 返回登录。写入 stop 正常关闭服务并释放临时数据库。结束后清理本轮 QA 和端口映射。使用最新常规 APK 保留数据安装前，重新检查安装包和设备上的旧包签名。

## 正式服务准备

生产机有独立提交，三个目标文件的 Git 对象与 487000a 相同。本机 build/motion-v32/preview-backend.patch 仅含 crosscore.py、对应测试与 docker-compose.yml，来自 HE_manager 487000a 到 9b4498a。在隔离副本对 Linux 原始字节验证应用及反向应用，分别与目标和原文件完全相符。尚未在部署机应用。

取得本次正式更新许可后重新核对运行镜像、三个文件、媒体挂载和工作区。先备份对应文件、环境设置与原镜像。沿用现有主 Compose 文件和助手覆盖文件，仅单独更新 backend，保留其他服务和单独提交。HE_CROSSCORE_PREVIEWS 指向既有媒体挂载内的 <媒体挂载目录>/.he-manager/crosscore-viewer-previews-v1。上线检查健康状态、原网页代理、鉴权、动态目录与预览摘要。若服务异常则恢复原文件、配置和镜像并复验。真实账号登录另需用户授权，不能以读取容器文件代替登录验证。
