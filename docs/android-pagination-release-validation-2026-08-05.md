# Android 服务端分页与 Release 验收（2026-08-05）

## 构建与测试

- `:app:testDebugUnitTest`：7 tests，0 failures，0 errors，0 skipped。
- `:app:assembleRelease -x lintVitalRelease`：通过。
- Release APK：`app/build/outputs/apk/release/app-release.apk`
- APK 大小：27,314,182 bytes。
- SHA-256：`8F5F23D39BEB9B0F0A079C45DBBADBB7FF4D2357B3B71620336B936D2D17F55D`
- APK 内包含 `assets/dexopt/baseline.prof` 和 `assets/dexopt/baseline.profm`。

## 脱敏分页请求日志

测试环境为本机只读 mock API，经 ADB reverse 接入 release App。mock 共 120 项。

```text
GET /mobile/media?limit=48&offset=0&sort=date Authorization=Bearer <redacted>
page ok offset=0 limit=48 count=48 total=120

# 连续滚动接近页尾后
GET /mobile/media?limit=48&offset=48&sort=date Authorization=Bearer <redacted>
page ok offset=48 limit=48 count=48 total=120
GET /mobile/media?limit=48&offset=96&sort=date Authorization=Bearer <redacted>
page ok offset=96 limit=48 count=24 total=120

# 快速输入 Mock，400ms debounce 后只发出最终搜索请求并从 0 开始
GET /mobile/media?limit=48&offset=0&search=Mock&sort=date Authorization=Bearer <redacted>
page ok offset=0 limit=48 count=48 total=120
```

对应的 mock 请求记录位于 `app/build/reports/media-paging-requests.log`。检查结果：不含 token 值，不含 `token=` 查询参数；缩略图请求的 query 为空，Authorization 记录为 `Bearer <redacted>`。

## Release 前后对比

同一台 `127.0.0.1:16384` 模拟器、同一份 120 项 mock 数据、同一组 36 次连续上滑手势：

| 指标 | 原版 release | 分页版 release |
| --- | ---: | ---: |
| 冷启动列表请求 | `GET /mobile/media?sort=date`，一次返回 120 项 | `limit=48&offset=0`，首次 48 项 |
| 冷启动 `am start -W` | 510 ms | 477–509 ms（多次样本） |
| 总帧数 | 542 | 651 |
| Modern jank | 0.00% | 0.00% |
| Legacy jank | 0.92% | 2.61% |
| P50 | 5 ms | 5 ms |
| P90 | 8 ms | 8 ms |
| P95 | 17 ms | 13 ms |
| P99 | 17 ms | 23 ms |
| Missed Vsync | 0 | 0 |

结论：冷启动媒体响应从 120 项降至 48 项，mock 数据下减少 60%；P95 从 17ms 降至 13ms。Modern jank 与 missed-vsync 均为 0。Legacy jank 和 P99 在分页网络插入帧的这次单样本中有波动，因此不据此宣称全面帧性能提升；结果只作为本轮同机 release 冒烟对比，不替代 Macrobenchmark 多轮统计。

## 验收覆盖

- 冷启动仅请求第一页：release 设备通过。
- 第一页、下一页、最后一页与 `X-Total-Count`：设备日志和单元测试通过。
- 搜索/媒体类型/排序查询重置、旧请求取消：分页控制器单元测试通过；搜索 release 日志确认 `offset=0`。
- 401、网络失败、空列表、保留内容后重试：单元测试通过。
- 跨页去重：单元测试通过。
- 搜索 400ms debounce：实现并通过快速输入 release 冒烟。
- 缩略图 Bearer header、无 token URL、按卡片尺寸 decode、缓存与回收取消：代码检查和 mock 请求日志通过。
- 筛选/搜索/排序状态与 Compose 列表滚动状态：使用 saveable state；原生图片网格保存首个可见位置与偏移。
- Baseline Profile：release 构建任务执行，APK 内产物存在。
- 连续滚动：Modern jank 0%、missed-vsync 0 的单轮 release 冒烟通过。

播放器与漫画阅读器按任务边界未修改。视频 Range/416、网络切换恢复和漫画协议未在本轮 mock 验收中复测。
