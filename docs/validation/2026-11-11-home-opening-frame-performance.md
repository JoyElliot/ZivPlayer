# 首页视频框展开与帧性能验证

日期：2026-11-11；分支：`home-media-previews`；设备：Xiaomi marble，1080×2400。

## 开场呈现

- 首页预览维持固定 48 dp。点击视频后只扩大黑色框，缩略图保留原尺寸及裁切，进度 0.18 前淡出。
- 380 ms、贝塞尔 `(0.4, 0, 0.2, 1)`，包含起步加速与收尾减速；不自动转屏。12 dp 预览圆角逐渐过渡到系统报告的四个屏幕圆角，并映射逻辑画布方向。该设备报告圆角半径 70 px。
- 黑框独立绘制，图片只更新图层平移和透明度。隐藏视频保持最终几何，继续准备同一输出；实际首帧仍须当前请求及 Surface 租约匹配。
- 开场固定底栏和队列的播放信息及玻璃高光，避免新媒体改变首页布局或进度。原有迷你展开和拖动沿用弹簧；取消黑框退场前阻止首页点击穿透。
- 尝试过整页 Offscreen 层；trace 显示额外的全屏层仍逐帧绘制，并未减少七个玻璃层，已撤销。最终代码没有保留这项实验，也不声称玻璃 GPU 工作已被完全缓存。

## 验证

- `HomeVideoOpeningStageTest` 两项像素测试通过：原尺寸图片快速淡出、黑框持续不透明、框外首页可见、动画不重画兄弟首页 Canvas、RTL 实际位置、四角不同半径。
- 其余 24 项 UI 设备测试通过：首页打开/取消/旧首帧拒绝、音乐封面、原有迷你入口/方向、Surface 连续性、导航及首页返回；总计 26 项 UI 验证。
- 应用 64 项 JVM 测试通过；Debug、测试 APK、优化 preview 构建成功。
- 早先 RTL 断言读取了图层变换外侧的语义 bounds，误报位置；改为检查实际绘制像素后通过。通过计数不包含该失败尝试。

完整证据保存在忽略目录 `build/frame-opening-validation/`。真实媒体名称、路径、录屏和系统 trace 不纳入仓库。

## 换片释放的主线程停顿

初次改为简单黑框后，真机仍可见不连续。`atrace` 抓到主线程在旧 Media3 playback 线程释放 codec 时睡眠 28.758 ms。原来 `load()` 在 Main 上先同步 `release()`，然后构造新实例；Media3 1.11.1 的内部 release 会等待 playback Handler 收尾。

保留应用 Main Looper 和同步 Surface 契约，先排队 STOP，再挂起协程等待同一 playback Handler 的无定位消息屏障，最后执行 release。等待和清理有 500 ms 屏障超时及不可取消收尾。退役实例仍可被同步 Surface 操作访问；普通后端命令互斥，防配置重建、core 自主 repeat/seek、取消及关闭在挂起窗口交错。

最终同机 trace（`retired-trace.txt`）与旧 trace（`opening-trace.txt`）均按第二次触摸事件对齐：

| 观察 | 旧实现 | 最终实现 |
| --- | --- | --- |
| 主线程等待旧 playback 线程唤醒 | 28.758 ms | 1.526 ms |
| 旧 codec 清理期间 | 主线程等待 | 主线程连续完成四个 `doFrame` |
| 本次 RT 最长帧 | 27.277 ms | 10.305 ms |

旧等待见 trace 行 22901、28148；新动画帧见 21360–28440，新短等待见 28796、29298。结合调用顺序，新短等待对应最终同步 release 尾段；trace 没有 Java 方法栈。原生 codec 线程稍后仍有异步清理，不能将屏障等同于所有线程退出。

这是单次路径证据，不是稳定全程 120 fps 的承诺。最终前 450 ms 记录到主线程和 RT 各 49 帧；仍有个别长帧和 buffer/fence 等待。玻璃七层仍可在 RT 中出现，不能把主线程绘制隔离或 tilt 冻结说成消除了全部 GPU 成本。`gfxinfo` 的首次安装与后续热运行结果分别保留，未挑选热运行结果冒充首次启动。

## 最终回归与交付

- 141 项 JVM 测试通过：应用 64、playback 平台 52、Exo 平台 25。
- 30 项真机测试通过：上述 26 项 UI；新增 `PlaybackRetirementDeviceTest` 验证退役中同步解绑/重新绑定、旧租约拒绝、重建与 play 串行、取消 load 和并发 close；真实文件启动、反复 seek、显式启用的持续播放测试共三项。
- 最终运行日志：`complete-device-tests.txt`（27 项）及 `final-real-playback.txt`（3 项）。中途 USB 断开的一次命令没有执行测试；重新连接后完整执行通过。
- Debug、测试 APK、R8 preview 构建成功；`verify-android-artifact.py --engine exo` 通过，8 个 native 库及 16-KiB ZIP 对齐。
- 最终 preview 已覆盖安装，保存 `opening-final.mp4` 及逐帧图，核对框展开、图片快速淡出、圆角和保持竖屏；结束时暂停并返回首页。

preview SHA-256：`8fe04f669d9901c1b5fdb0f22492a72efa8f647a15c2cdd941bc0acd54419d2f`。
