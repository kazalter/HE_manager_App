# HE Viewer 安卓性能原型

> 本文保留 0.1 原型的历史数据。当前登录、交互、测试与安装说明见 [HE Viewer 0.2 验收记录](viewer-0.2-2026-12-19.md)。

本轮保留独立观看器，HE Manager 的日常版本继续提供管理与 WebViewer。两个原生宿主在这台小米平板上都达到刷新率上限。独立进程可以单独升级、控制内存生命周期，代价是另一次登录、单独的文件缓存，以及管理端留在后台时的额外内存。首要性能收益来自加载方式。现阶段继续用 Spine 4.2 运行时，暂缓自制骨骼算法。

## 使用和边界

- 打开 HE Viewer，填写与 HE Manager 登录相同的 API 地址及账号，通常是 API 端口 8010。优先 HTTPS，明文 HTTP 只适用于可信局域网。服务地址在首次成功连接后保留，密码和令牌不落盘。退出登录或进程重启后需重新认证。
- 可搜索已安装的动态装束。进入场景后点击角色，或打开「热区」查看触发位置。蓝色代表点按，黄色代表手势，绿色代表切换。「场景」列出关联场景，「动作」用于检查动画剪辑，「重置」回到当前场景初始待机。阿图姆的手机区域长按 300 毫秒后可移动。
- 文件存到应用私有缓存，按服务器和账号隔离，复用时间一小时。每次加载新装束会取场景配置。原有 WebViewer 继续承担导入、静态插画、完整语音列表、专属游戏面板、未移植的道具交互等功能。原型支持动作语音与字幕，有网络延迟时语音可能晚于画面。
- 常规包名 `com.hemanager.viewer`，本地测试用的 Release 构建开启 R8 和资源压缩，使用本机 debug 签名。测试入口只在 `-PmotionQA` 构建中注册。Spine 运行时许可随 APK 的 `assets/licenses/spine-runtime.txt` 提供。仅作本地验证，未发布，分发前需核对运行时及素材授权。
- Android 工程基于 `04f2cbc`。服务端接口和 Web 播放器使用相邻 HE_manager 的 `487000a`。未修改服务器及正式 HE 入口。未实现 iOS 客户端。

## 模块边界

| 位置 | 职责 |
| --- | --- |
| `viewer/.../LibraryActivity.java` | 独立会话、目录、搜索、交给全屏播放器，旋转时保留已登录会话 |
| `motion/.../Library.java` | 同源鉴权、目录、场景和按需文件，拒绝重定向，校验资源 ID 与文件名 |
| `Rules.java`、`TouchPlan.java` | 坐标反旋转、触摸优先级、条件、轨道、停留和超时、拖动、顺序变体、事件、后续动作和跨场景映射 |
| `Rig.java`、`RigLoader.java` | 骨骼、网格、约束与混合交给 spine-libgdx。按 atlas 的 PMA 标记设置混合，后台读文件和预解码，每帧最多上传一页 |
| `MotionStage.java`、`PhoneLens.java` | 按场景相机投影，按配置过场时长在中点换角，长按透镜同步第二套骨骼，使用原始手机遮罩和边框 |
| `MotionActivity.java` | Android 全屏控件、MediaPlayer 和生命周期。退到后台停止声音、暂停绘制、清空非活动场景，退出播放时释放 GL 资源 |
| `motion/src/qa` | 同一播放模块的两个测试宿主与 Web 对照。测试端只访问反向映射的本机服务 |

只有 QA 管理端提供跨应用的测试按钮。它用显式 Intent 指定目标组件和 `com.hemanager.viewer.OPEN`，只发送 `skin`。观看器验证字符并在自己已登录的装束目录中二次匹配。没有传递服务器地址、路径或令牌。日常 HE 安装包继续使用原有网页入口。

iOS 后续可以复用 HE 的 catalog、scene 和 files 契约、同一组输入和验收数据。此版程序使用 Java、libGDX 和 Android 音频接口，Swift 端仍需移植播放调度或抽出跨平台核心。迁移时先固定 `rects`、`gesture`、`clicks`、`activation`、`switch` 和 `TriggerIndex` 的回放用例，再比较运行时。

## 测试条件

- 小米平板 25032RP42C，jinghu，O1，Android 17，API 37。横屏 3200 × 2136，Web canvas 3200 × 2135。三个页面都请求 60 Hz，系统实际选择约 120 Hz，实测基本周期约 8.31 ms。没有强改系统刷新率。
- 原生用 spine-libgdx 4.2.12 与 libGDX 1.14.0。测试从本机既有的 HE 资源副本读入，通过 ADB reverse 访问仅监听回环地址的夹具。夹具调用同一后端的场景、素材和目录解析函数。实际测试没有传输个人登录凭证，未测真实 HE 网络的延迟。
- Android SurfaceFlinger 的 `--latency` 按具体 SurfaceView 或 WebView 所在窗口查询，每约 480 ms 在设备轮询一次。第二列有效呈现时间去重排序，检查相邻采样覆盖、时间跨度和帧数。Web 数据代表窗口提交，无法保证每一帧的角色像素都变化。分位数按帧间隔，PSS 是测量末次宿主进程值，不含独立浏览器子进程，不是峰值。温度取系统电池读数，不等同于芯片温度。
- 资源版本按 `character.json` 的 SHA-256 前 12 位核对。赤溟 B 为 `ADF098404C09`，拉 ra05 为 `B177DF1F8AFE`，拉拖动样本为 `D48644FA9748`，绯瞳 A / B / C 为 `E646BFD197AD`、`82D29176346E`、`B235E29A9C46`，阿图姆主层和叠层为 `E1ED92661FEE`、`741067C3413E`。骨骼导出版本为 4.2.38，拉拖动和阿图姆叠层为 4.2.20。

## 赤溟 B 待机对比

每组 3 次，每轮设为 60 秒，有效采样约 59.6～60.7 秒。依次为 HE / 网页 / 独立、网页 / 独立 / HE、独立 / HE / 网页。表格给出 3 次中位数，最长一列取所有轮次的最大值。原生先在同一基础播放模块下测待机，HE 直达测试 Activity，未预载媒体库。Web 对照使用 HE 实际的 CrossCoreStage.vue 生产构建，窗口仅包含舞台。这里不能推断日常管理任务并发时的表现。

| 宿主 | FPS | P50 ms | P95 ms | P99 ms | 最长 ms | > 12 ms | > 16.67 ms | PSS MiB |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 独立原生 | 120.37 | 8.307 | 8.385 | 8.539 | 10.23 | 0% | 0% | 281.5 |
| HE 内嵌原生 | 120.37 | 8.307 | 8.379 | 8.509 | 10.40 | 0% | 0% | 295.5 |
| Web 舞台 | 116.87 | 8.307 | 8.398 | 16.623 | 33.23 | 2.936% | 0.302% | 456.9 |

12 ms 约为 1.5 个屏幕周期，用于识别错过一次刷新。16.67 ms 对应 60 FPS 帧预算。三组都没有超过 50 ms 的待机帧。独立和内嵌在这一负载下的差异主要是进程内存。加入互动和异步加载后另做约 11 秒冒烟，两者仍为 120.36～120.37 FPS，PSS 分别 281.4 与 294.6 MiB。

原生启动记录的区间为 Activity 初始化播放器到第一次提交绘制指令。进程每轮重启，第一次请求文件时独立和内嵌分别为 1298 和 1483 ms，之后命中文件缓存为 325～334 和 476～484 ms。这组数据仅说明本机夹具下的观测值。Web 首帧计时和系统实际亮屏时间未得到同口径的数据。

## 互动与负载拆分

- 赤溟 B 在 20 秒回放中触发 `13 → TriggerIndex_10`，随后独立轨道 20 与 11 生效，11 到达第 1、2 段，P99 8.445 ms。拉 ra05 的动作 5 切到 idle2，7 触发 click4，11 回到 idle，动作 2 顺序选择 click1_1 与 click1_2。测试服务收到对应语音请求。拉的另一套装束上，定向拖动 3 次均到达配置的 0.14 分界。回放调用同一套命中和手势逻辑，未对所有装束逐一验收。
- 赤溟 B 的 75% 渲染实测为 2400 × 1602，PSS 234.1 MiB，Graphics 181.3 MiB。原分辨率 Graphics 约 230 MiB。原图集未缩小。冻结骨骼继续绘制与仅做更新两组均约 120.37 FPS，渲染线程分别约 390 µs 提交绘制、94 µs 求值。正常情况下约 122 次批次提交，设备仍可达到刷新上限。CPU 侧计时含驱动等待，GPU 实际耗时另需工具确认。未引入每帧全槽位重置或正则扫描，边界识别仅在建立骨骼时进行。

- 阿图姆的两次测试都预载第二套骨骼，分别关闭和打开透镜，第二次使用原手机遮罩与边框。两组均为 120.36 FPS，P99 分别为 8.475 与 8.420 ms。渲染线程绘制提交中位约 206 与 336 µs。两层已驻留，不能用这个对比估算加载第二层需要的额外内存。

## 绯瞳 A / B 与过场 C

第一次按顺序跑约 32 秒时，同步方案 12 次超过 50 ms，最长 432.0 ms，优化方案为 0 次，最长 16.6 ms。由于第一次启动仍需取文件，以下改用磁盘缓存已命中的三轮轮换。每次重启应用进程，约每 4 秒发起一次有过场的往返切换，每轮约 20 秒。表中最长值与大停顿总数覆盖三轮，其余为中位数。

| 模式 | FPS | P50 ms | P95 ms | P99 ms | 最长 ms | > 16.67 ms | > 50 ms 次数 | PSS MiB |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| GL 线程同步解码和上传 | 109.67 | 8.308 | 8.344 | 8.481 | 423.73 | 0.363% | 21 | 416.7 |
| 后台准备，逐页上传 | 119.54 | 8.307 | 8.356 | 8.502 | 49.87 | 0.163% | 0 | 416.7 |
| 再加会话内复用 | 120.31 | 8.308 | 8.354 | 8.487 | 16.62 | 0% | 0 | 519.1 |

同步方案除首次进场外共记录 24 次构建，GL 线程加载耗时中位 222 ms。后台方案中，图集解码与 JSON 预解析中位 201 ms，单页上传调用中位 22.16 ms，骨骼创建中位 8 ms。加入复用后，三轮切换期间只需再构建 6 次。渲染线程不再反复解码 PNG。少数几帧的集中停顿能让用户感到明显卡顿，但 99 分位几乎不变。

复用模式的进程 PSS 中位增加约 102 MiB，包含采样时过场和当前画面是否同时驻留的影响。只对非活动图集按 RGBA8 估算保留最多 128 MiB，离开播放或切到后台清理，系统标记低内存设备时关闭。这个值不包含当前画面、目标、过场、透镜、解码副本、驱动分配与其他堆内存，不能作为总内存上限。

## 长测与完整操作路径

独立 QA 的赤溟 B 待机持续 601.29 秒，72,367 个有效帧间隔，平均 120.35 FPS。P50 / P95 / P99 为 8.308 / 8.402 / 8.544 ms，最长 16.632 ms，超过 12 ms 占 0.010%，没有超过 16.67 ms。首分钟 120.365 FPS，最后一个整分钟 120.331 FPS。初始 PSS 418.3 MiB，30 秒后的每次采样位于 282.5～283.0 MiB，结束时 283.0 MiB。电池读数从 14.9 到 14.4 °C。本次没有观察到随时间推移的明显衰减，不能外推到高室温或其他设备。

长测后使用带完整控件的测试包，通过 HE 测试 Activity 传入装束 ID，独立端使用临时夹具账号登录，从已安装目录匹配后打开拉的 ra05。测试时发现并修复两处自动回放未覆盖的问题。

- 系统事件记录后台目录页因 low-mem 被回收。现在客户端和已解析目录留在进程内，保存的界面状态只记录待打开的 ID、搜索与滚动位置。回归中能返回含 8 套样本的目录并打开另一套装束。未强制制造相同的系统内存回收事件。
- ra05 待机动画含画外网格，全量顶点范围曾让角色缩到约 60 像素宽。现在优先用有效遮罩窗口或配置的关联场景范围，普通装束使用导出的画幅。ra05 为 4833.56 × 2497.24。实测点按屏幕 (1465, 561) 触发 click1_1，(1987, 1007) 触发 guochang 并切换到 idle2。拖动样本从 (2405, 1577) 上划到 (2405, 1380) 命中 click5 并到达 0.14 分界。热区、暂停、恢复、重置与返回路径也完成了真机测试。

在拉的完整播放路径中，观看器 PSS 451.4 MiB，原生 HE QA 在后台约 134.3 MiB，合计 585.8 MiB。回到目录后分别约 189.3 和 135.2 MiB。这个比较含已暂停的 HE QA 播放页，不能和上面单进程赤溟待机直接比较。Graphics 从 214.4 降到 120.4 MiB，仍包含目录窗口。未证明所有 GPU 分配已经归还系统。

本机交付文件位于 `build/motion-audit/HE-Viewer-android-release.apk`，SHA-256 为 `37BEC97E90BC28B43986C02AE98B9EA36652FB06627E339D2D150B366023249D`。38 轮数据和时间戳文件名见同目录 `HE-Viewer-results.csv`。这两个文件和原始记录均不入库。

## 验证范围

- 本地构建普通版、隔离 QA、HE Debug 和 Release。常规 HE 的清单、APK 内没有测试 Activity、MotionActivity 或 libgdx.so。观看器 Release 的 arm64-v8a 和 x86_64 均通过 16 KB ELF LOAD 与 ZIP 对齐检查。7 项规则测试及 59 项 HE 单元测试通过。常规独立包在小米平板安装并启动到登录页。两个 QA 宿主和用于输入夹具账号的临时测试工具已卸载，反向端口和测试服务已关闭。motion Lint 无问题，viewer Lint 提示目标 SDK 35，保持与原工程一致。
- 待机对比与长测使用开发过程中的不同 QA 构建。长测后修订目录状态、普通装束取景和暂停操作，另用最终播放器短测。CSV 的 ra 与 drag 使用修复前画幅，仅作状态机回放记录，最终样本看 verify。两次测量之间不做逐帧画质相同的假设。最终画幅下拉 ra05 的 P99 为 8.446 ms，拖动样本 8.350 ms，赤溟 B 待机 8.429 ms。绯瞳实际经历 A → B → A → B，最长帧间隔 16.613 ms，阿图姆透镜 P99 为 8.346 ms。
- 尚缺 GPU 独立计时、系统输入至可见变化的精确延迟、连续内存峰值、完整 GC 与透明过绘追踪、后台复杂管理任务开关对照、生产服务器登录下载、全库逐套灰圈和遮罩肉眼比对、音画同步听测与全套游戏逻辑一致性验收。当前数据不足以决定更换骨骼引擎。

## 复现

在 HE_manager_App 根目录运行。需要 Android SDK、JDK、已安装相邻 HE_manager 后端依赖的 Python、前端项目依赖，以及已授权的本地资源目录。以下以 PowerShell 7 为例。将 `$root` 指向含 catalog.json 和 skins 的文件夹，`$python` 指向可导入后端的解释器，`$serial` 取自核对过的无线调试设备。本次测试程序限定机型 25032RP42C。保留自有包和账号，测试包不得对外分发。

```powershell
adb devices -l
adb -s $serial shell getprop ro.product.model
adb -s $serial shell pm list packages com.hemanager
# If the local Gradle mirror conflicts, append -I build/ui-audit-init.gradle.
./gradlew.bat -PmotionQA :motion:testReleaseUnitTest :viewer:assembleRelease :app:assembleRelease
New-Item -ItemType Directory -Force build/motion-audit
Copy-Item viewer/build/outputs/apk/release/viewer-release.apk build/motion-audit/viewer-qa.apk
Copy-Item app/build/outputs/apk/release/app-release.apk build/motion-audit/app-qa.apk
adb -s $serial install -r build/motion-audit/viewer-qa.apk
adb -s $serial install -r build/motion-audit/app-qa.apk
node tests/motion-web.mjs
adb -s $serial reverse --no-rebind tcp:18732 tcp:18732
$maree = 'prefabs_spine_30490_skin_mareerouge06b_spine'
$ra = 'prefabs_spine_70360_skin_ra05_spine'
$drag = 'textures_bigs_character_7036_skin131_ra_draw'
$atum = 'textures_bigs_character_7031_skin114_atum_draw'
$eyes = 'prefabs_spine_78030_skin_crimsoneyes03a_spine'
& $python tests/motion-fixture.py $root $maree $ra $drag $atum $eyes prefabs_spine_70310_skin_atum03b_spine prefabs_spine_78030_skin_crimsoneyes03b_spine prefabs_spine_78030_skin_crimsoneyes03c_spine
```

另开终端，设置相同的设备、解释器和样本变量。每次启动会重启隔离的 QA 进程。测试期间保持平板前台，不要切换应用。先用 `swap` 预热文件，再做 `pool`，确保三种模式都命中磁盘缓存。

```powershell
& $python tests/motion-bench.py $serial he web viewer web viewer he viewer he web --output trio
& $python tests/motion-bench.py $serial sync cycle --seconds 32 --skin $eyes --output swap
& $python tests/motion-bench.py $serial sync async cycle async cycle sync cycle sync async --seconds 20 --skin $eyes --output pool
& $python tests/motion-bench.py $serial viewer lens --seconds 14 --skin $atum --output mask
& $python tests/motion-bench.py $serial script --skin $ra --seconds 16 --output ra
& $python tests/motion-bench.py $serial script --skin $drag --seconds 11 --output drag
& $python tests/motion-bench.py $serial script --seconds 20 --output tap
& $python tests/motion-bench.py $serial low freeze update --seconds 12 --output split
& $python tests/motion-bench.py $serial viewer --seconds 600 --output soak
```

测试汇总和原始时间戳均在本机忽略目录 `build/motion-audit/`。每组的 `.jsonl` 为追加写入，单次 JSON 有时间戳及进程日志。长测另外每约 30 秒记录内存与电池温度。早期试采的 `first.pftrace` 没能可靠区分两个 Surface，不参与结果统计。结束后停止夹具，移除本次建立的 18732 反向映射与专用 QA 包。常规构建不传 `-PmotionQA`，输出路径和 QA 共用，安装前核对包名。

```powershell
adb -s $serial reverse --remove tcp:18732
./gradlew.bat :viewer:assembleRelease :motion:testReleaseUnitTest :app:testDebugUnitTest :app:assembleRelease
& $python tests/check_apk_16k.py viewer/build/outputs/apk/release/viewer-release.apk
```
