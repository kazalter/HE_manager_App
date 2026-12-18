# HE Viewer 0.3 开发与小米平板交接

2026-12-19。本轮从 Android 196a528 和 HE_manager 487000a 继续开发。沿用 Android viewer、motion、app 三模块和 spine-libgdx 4.2.12、libGDX 1.14.0。只在本地提交，常规 HE Manager 与 WebViewer 入口保留。

- [全库画面、混合、互动与声音证据](viewer-0.3-audit.md)
- [跨平台规则和预览协议 v1.1](viewer-port-v1.1.md)
- [下一轮提示词](viewer-next-prompt.md)
- [0.2 数据及基线](viewer-0.2-2026-12-19.md)

## 已交付版本

在小米 25032RP42C，jinghu，3200 × 2136，Android 17 上先拉取旧包，核对新旧包名 com.hemanager.viewer、签名证书 SHA-256 相同，版本由 2 更新到 3。使用 adb install -r 后系统报告 0.3，常规 LibraryActivity 已在前台，设备 base.apk 哈希与交付包相同。保留应用数据，没有登录真实账号或验证生产资源。

| 本机文件，位于忽略目录 build/motion-v3 | 内容 |
|---|---|
| HE-Viewer-0.3-android-release.apk | 常规安装包，1,209,449 字节。SHA-256 为 CEB6CA13381FCE3FDE2C3C05F552CF4DFD374BB5EEA27C4CAE0E84205A749CD5 |
| previews-v1.zip | 20,260,724 字节，SHA-256 为 0A0DCF01C58F98084A9C85E08EE3AD0FAF669A90DE15F1AAA751FD8247F8CD25 |
| previews-v1/ | 本地服务可读目录，含 index.json、covers/、backgrounds/。ZIP 与目录逐文件比对，516 张 JPEG 均通过摘要、尺寸和完整解码 |
| final-visual/index.html | 可搜索的 1,362 帧索引，附调整前对照、联系表和 frames.csv。自动提示 157 帧，排除单色对照。数据来自全量采样和 29 套补抓 |
| coverage.json、actions.json、alpha-regions.csv | 配置、实机证据与透明边缘样本。性能时间序列及触摸日志见 build/motion-audit/v3-* |

正式 APK 无 QA 启动组件、私人图片、音频或骨骼。独立测试包 com.hemanager.viewer.qa 和 com.hemanager.motionaudit 已卸载。临时夹具已退出，18732 映射已移除。原横屏锁定 lock 1、自动旋转 0、user_rotation 1，结束时一致。常规 Viewer 和 com.hemanager.mobile.qa 均保留。

## 从选图到观看

1. 画廊按装束 ID 取真实待机姿势，角色名和装束名作说明。514 张 480 × 300 封面覆盖当前全部动态装束，保持一套一图，不同变体可能构图接近。可按角色、互动数、最近观看排序，按语音、多场景、ASMR、缓存等筛选。长按查看同角色的装束、直接打开指定场景或管理该套缓存。
2. 已登录的本地 QA 画廊首屏观察到 24 次缩略图请求，点开前没有下载骨骼和图集。三个后台工作线程，位图缓存上限 16 MiB。进入全屏后清除画廊位图引用，取消迟到结果，返回时从磁盘读取。实机用编号 30490 搜索到 6 项，点开一生之契·场景2 后返回，原查询和 6 张图恢复。没有将服务端缩略图当作可离线播放的资源。
3. 生产服务未启用新接口。使用现有服务时，可把私有 ZIP 放到平板上受信任的文件位置，登录对应媒体库，选择“缓存 → 导入封面包”，并在系统选择器中选择原 ZIP。只导入当前目录允许的动态 ID。封面包保存在当前服务与账号的缓存里，清理缓存后需要重新导入。最终 ZIP 在 JVM 测试中读到 514 张授权封面，另有合成错误摘要与无效图片测试，未在平板走完整系统选择器。没有自动复制到平板公共下载目录。未导入且旧服务不提供图片时，只能用本地已看场景的预览，尚无来源的卡片不会显示文字冒充图像。
4. 从既有支持资源中提取 spineui_1 和 spineui_2 的 bg_01_01 与 bg_01_02。第一张直接用作街景，第二张以前景叠加街景生成木桶庭院，输出 1600 × 667。来源是游戏互动面板。MenuView.SetBG 指向 CfgMenuBg，表中 33 项主菜单背景对应的完整图包未在当前支持资源找到。没有运行或解包模拟器。
5. 播放页“更多 → 观看背景”可选街景、木桶庭院、柔光渐变和深色。可用时默认街景，缺图时默认柔光。背景保持长宽比，压暗后画在场景后方，原有不透明背景会遮住它。真实切换及重开后读取木桶庭院已在平板 QA 验证。
6. 模式按钮切换互动、纯观看与镜头调整。更多菜单支持适应画面、填充屏幕和原始构图。播放设置增加按装束记住镜头、恢复上次场景、字幕大小、自动隐藏工具栏，沿用画质、帧率、音量和倍速。ASMR 增加快进、快退和定位。以横屏为主，只处理了顺带可修正的竖向留白和手势坐标。

### 服务端状态和联动

HE_manager 的 bda63b1 提供可选只读预览。由同一服务的登录态访问，目录下发摘要，按需取图。没有设置 HE_CROSSCORE_PREVIEWS 时维持旧行为。该变量只能指向服务进程可读的绝对目录，不能指向 ZIP。夹具运行时使用本机 previews-v1 文件夹，验证未登录 401、合法图片 200、未知键 404。后端 test_crosscore.py 共 13 项通过。未修改 Z 盘原始库，未向远端发送私人图片，未更改生产配置。

HE 入口仍只在隔离测试版本存在。上一轮验证过合法指定装束、场景和 Web 回退。本轮复核接收端和会话，ADB shell 直接发 OPEN 后仍停留在原 QA 画廊。常规 HE 未增加默认方式选择或自动跳转。后续先用隔离 HE 验证调用签名、场景归属、401 和返回路径，再考虑绑定接收包及资源范围的短时一次性票据。须在服务内完成兑换，深链只携带可验证 ID，禁止携带密码、长期令牌、文件路径和任意地址。尚无跨应用共享缓存、SSO 或完整离线库。

## 实际呈现与资源占用

同一台平板，原分辨率 3200 × 2136、120 Hz。用 QA Release 上实际 SurfaceFlinger 呈现时间去重计算，PSS 取末次进程采样。开发中分批测量，长测发生在新增私有预览、游戏背景和最后一轮镜头修正之前。短测“画廊”包含登录态、目录、图片和木桶庭院。普通 play 与 cycle 由隔离入口启动。各行是单次结果。

| 版本与负载 | 秒 | FPS | P95 ms | P99 ms | 最长 ms | PSS MiB |
|---|---:|---:|---:|---:|---:|---:|
| 0.2 赤溟 B 操作栏 | 21.64 | 120.37 | 8.366 | 8.461 | 10.339 | 314.1 |
| 0.2 赤溟 B 长测 | 601.34 | 120.35 | 8.387 | 8.525 | 16.630 | 316.5 |
| 0.3 QA9 赤溟 B 操作栏自动隐藏 | 601.11 | 120.36 | 8.397 | 8.543 | 16.732 | 312.6 |
| 0.2 绯瞳 A、B 经 C 往返 | 31.44 | 120.34 | 8.364 | 8.496 | 16.616 | 498.1 |
| 0.3 QA5 绯瞳往返 | 601.26 | 120.37 | 8.424 | 8.541 | 16.624 | 419.0 |
| 0.3 QA13 阿图姆双层透镜 | 29.61 | 120.38 | 8.375 | 8.531 | 10.423 | 333.4 |
| 0.3 QA14 画廊进入赤溟 B | 36.59 | 120.30 | 8.394 | 8.502 | 16.629 | 389.4 |
| 0.3 QA15 退到后台清位图后 | 36.55 | 120.28 | 8.393 | 8.519 | 16.647 | 393.9 |

长测赤溟 72,348 个呈现间隔、绯瞳 72,375 个间隔，绯瞳记录 91 条 A/B 场景日志，含初始场景。两轮均没有超过 50 ms 的呈现间隔。电池温度分别从 15.5 到 14.9 °C、15.2 到 14.1 °C。阿图姆从 14.9 到 14.5 °C，两次画廊均为 14.5 °C。这是系统电池读数，不能据此判断芯片核心温度。

| 场景 | 采样最高 PSS MiB | 末次 Java / Native / Graphics MiB | 图集像素估算 MiB |
|---|---:|---|---|
| 赤溟 B | 432.3 | 9.6 / 23.7 / 257.2 | 活动 32，无切场缓存 |
| 绯瞳往返 | 494.4 | 17.3 / 23.7 / 356.3 | A 64、B 16、过场 C 64，三套合计 144 |
| 阿图姆 | 459.2 | 8.7 / 23.8 / 279.4 | 主 64、副 32 |
| 画廊 QA14 | 471.3 | 11.2 / 59.6 / 293.2 | 活动 32，另有背景 |
| 画廊 QA15 | 470.1 | 11.1 / 40.2 / 316.5 | 活动 32，另有背景 |

- 每轮长测有 58 个约十秒间隔的内存样本。绯瞳初始高点 Java 109.6、Native 60.8、Graphics 304.1 MiB，30 秒后 PSS 在 416.5–419.0 MiB。赤溟初始高点分别为 129.3、26.0、257.0 MiB，30 秒后为 312.4–313.0 MiB。初始解析、上传期和稳定期的内存构成不同。旧版 498.1 MiB 是短测末值，不能据此宣称峰值降低 79.1 MiB。采样间还可能有更高的瞬时峰值。
- 纹理按解码后的实际像素估算，已包含在进程图形开销中，不能与 Graphics 再相加。三套都驻留时，绯瞳 B 为主时 A 和 C 共 128 MiB，A 为主时另两套共 80 MiB。图集非活动预算在创建加载器时计算，超过系统阈值的余量取八分之一，最多 128 MiB。低内存、低 RAM 或余量低于 256 MiB 时取消非活动缓存。活动资源继续使用，后台或内存警告时可释放非活动缓存。
- 后台串行准备场景，GL 每帧最多上传一页。取消有中断和代号检查，未上传像素与已上传纹理分开释放。估算 1600 × 667 RGBA 背景约 4.07 MiB，384 × 240 单次封面颜色缓冲约 0.35 MiB。播放器无需持续截图。音频按 512 KiB 范围分块。网络、解码暂存、驱动、系统图层和音频实际分配尚未单独精确归因。
- 清画廊引用后 Native 末值下降 19.4 MiB，Graphics 升 23.3 MiB，PSS 高 4.5 MiB。两次查询筛选数量不同。没有证据表明总量下降，也无法从一轮长测判断不存在泄漏。应在相同搜索、缓存和滑动条件下反复进出，区分可复用分配与持续增长。

## 复现

在 HE_manager_App 的 PowerShell 7 中运行。使用项目解释器准备后端依赖、Pillow、NumPy。打包带游戏背景时还需 UnityPy。默认输出在忽略的 build/ 下。不要清理历史数据。HE_MOTION_AUDIT 指向经核对的本地资源副本，运行 motion-catalog 前核对脚本写入的测试目录。

```powershell
$root = (Resolve-Path build/motion-next/source).Path
$env:HE_MOTION_AUDIT = $root
python tests/motion-catalog.py $root
python tests/motion-alpha.py $root
./gradlew.bat -PmotionQA :viewer:assembleRelease
adb devices -l
```

先核对指定串号、型号和代号，所有后续设备命令带 -s $serial。安装前确认包名 com.hemanager.viewer.qa 和签名。extended 的双指用例另需用 tests/motion-probe/build.ps1 构建并本地签署测试仪器包。绑定 127.0.0.1 的夹具单独运行，需要已有预览时仅在该进程设置 HE_CROSSCORE_PREVIEWS 为本地 previews-v1 绝对路径。夹具启动命令为 python tests/motion-fixture.py $root --all。

```powershell
adb -s $serial reverse tcp:18732 tcp:18732
$run = "audit-" + (Get-Date -Format yyyyMMdd-HHmmss)
python tests/motion-sweep.py $serial $root --visual --output $run
python tests/motion-sweep.py $serial $root --visual --bridge forward --output $run
python tests/motion-visual.py $run
python tests/motion-touch.py $serial --extended --output $run
python tests/motion-coverage.py $root --replay "build/motion-audit/$run.jsonl"
python tests/motion-bench.py $serial play --seconds 600 --output "$run-play"
python tests/motion-bench.py $serial cycle --skin prefabs_spine_78030_skin_crimsoneyes03a_spine --seconds 600 --output "$run-cycle"
# 在 QA 画廊打开目标装束并等背景加载后再附加采样
python tests/motion-bench.py $serial gallery --seconds 35 --output "$run-gallery"
```

采样用新名称，重复名称会续跑或追加。视觉模式的 --bridge forward 一次抓两个方向。回放使用默认镜头和交互设置。重建本轮索引及私有包的命令如下。$support 指向已有、获授权的 Unity 支持资源目录，带两个 textures_bigs_uis_spineui 文件。图像和包禁止提交、公开上传或放进 APK。

```powershell
python tests/motion-visual.py final --base fixed --compare fixed
python tests/motion-previews.py build/motion-v3/final-visual --support $support
```

收尾时只移除本次创建的映射、仪器及 QA 包，终止本次启动的夹具，检查原设备方向。常规与 QA 构建共用输出目录，常规版不带 -PmotionQA。本机使用离线缓存和项目内临时镜像配置 -I build/ui-audit-init.gradle。

```powershell
./gradlew.bat :motion:testReleaseUnitTest :motion:lintRelease :viewer:lintRelease :viewer:assembleRelease :app:testDebugUnitTest :app:assembleRelease
python tests/check_apk_16k.py viewer/build/outputs/apk/release/viewer-release.apk app/build/outputs/apk/release/app-release.apk
```

最终 Android 测试 motion 41、app 59，失败、错误、跳过均为零。motion lint 无问题，viewer lint 保留目标 SDK 35 的一项警告。两个 APK 的 arm64-v8a 和 x86_64 ELF 与 ZIP 16 KiB 对齐检查通过。未安装或覆盖 HE Manager。后端从 HE_manager/backend 执行 python -m pytest tests/test_crosscore.py。

## 继续工作

先逐项看 157 帧提示和不同背景的半透明边缘，再在同一版本上补充七面板胜负、重试、声音、遮罩和暂停恢复的实机路径。继续追踪两处缺失动作，保留缺失状态。补做蓝牙、断网、音频中断、系统文件选择器、低内存、多窗口和最终画廊版本长测。再以受支持的方式接入私有图片服务及 HE 默认入口。详见下一轮提示词。

本轮 Android 阶段提交包括 98ffd72、0ff947e、5686b51、657939a、8ebb990、033b082、50f08a5、14ef750，后端为 bda63b1。
