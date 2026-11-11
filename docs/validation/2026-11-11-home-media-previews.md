# 首页媒体预览与封面展开验证

- 日期：2026-11-11
- 分支：`home-media-previews`，基于 `a7252ac`
- 设备：USB 连接的 Xiaomi marble；原应用数据保留，最终安装优化后的 preview APK。

## 行为

- 视频、音乐的首页媒体行，以及最近播放，统一使用固定 48 dp 方形预览，分别显示视频缩略帧和音频内嵌封面；没有可读取图片时使用占位。文件夹入口保留目录图标。
- 仅当前可交互页面排队加载；IO 解码串行，最长边 512 px、内存缓存 12 MiB、磁盘缓存 48 MiB。源 URI、类型、修改时间和大小区分缓存；缺少修改时间的缓存重新请求时最多复用十分钟。取消的排队任务不会继续解码，已经进入原生解码的任务完成后跳过写盘。
- 点击时固定逻辑画布内的封面矩形，视频的黑色框立即展开到全屏，图片保持原尺寸快速淡出，不等待尺寸或首帧，也不自动转屏。首帧到达后显示视频，仍然只有一个视频 Stage。音乐在完整播放器和迷你栏沿用封面。下文原录屏对应早先图片随框放大的版本；后续框展开优化单独记录。
- 首帧包含媒体、请求序号、队列索引及 Surface 租约。取消、返回、加载失败、队列替换不会因移除动画层而放行旧视频；PiP 入口也要求本次视频已可见。

## 自动验证

环境：JDK 21、Android SDK 37、离线 Gradle 缓存。

```powershell
.\gradlew.bat :apps:android:testDebugUnitTest :platform:playback-android:testDebugUnitTest :apps:android:assembleDebug :apps:android:assembleDebugAndroidTest :apps:android:assemblePreview --offline --no-daemon --console=plain
python3 tools/verify-android-artifact.py apps/android/build/outputs/apk/preview/android-preview.apk --engine exo --report build/home-preview-validation/apk-audit.json
```

- 116 项 JVM 测试通过；Debug、测试 APK、R8 preview 构建通过。
- 首轮 30 项设备测试通过：`HomeCoverOpeningInteractionTest`、`MediaPreviewDeviceTest`、`PlayerOpeningInteractionTest`、`LibraryHomeUiTest`、`PlayerPresentationContinuityTest`、`PlayerHomeInteractionTest`。用户要求缩小预览、取消自动转屏后，重跑并通过了其中 21 项相关转场测试（首页 6 项、原有迷你/方向/连续性 15 项）。
- 新测试验证：视频抽帧、音频嵌入图片实际解码及像素、缓存复用、不可读源占位、旧请求首帧拒绝、无元数据和首帧时封面已淡出、晚到横视频尺寸不转屏、等待中返回、显式取消、下一项替换、音乐展开和收起。解码夹具每次使用新缓存修订，避免把上次磁盘命中误判为本次成功解码。
- `PlaybackRegressionDeviceTest` 两项真实文件测试通过：库行打开时没有 audio-only 闪现；缩略图存在、封面层交接后当前首帧存在且时间继续前进；多次 seek 完成并继续播放。
- 单独开启 `continuousDeviceValidation=true` 的 `ContinuousPlaybackDeviceTest` 通过，验证真实视频帧、播放器展开/收起/旋转的 Surface 连续性、进度操作及暂停后的 Activity 重建。第一次合并调用未提供该开关，不能计为执行该测试；以上结论来自随后独立运行。
- 初轮界面运行遇到手机锁屏、无 Compose hierarchy；解锁后重新完整执行。短动画的新测试还修正了过早冻结首页切页时钟的问题，首页 6 项及真实文件启动随后一同重跑通过；以上通过计数不包含失败尝试。

## 初版优化现场检查（34c9546）

覆盖安装最终 preview APK 后，实际文件列表可见固定小尺寸的视频缩略帧。录屏逐帧确认第四条媒体从自己的预览位置放大、淡出到黑色，随后出现真实视频；整个过程保持竖屏，双语 ASS 字幕正常显示。该录屏是视觉交接验证，不作为启动性能基准。

最终 Debug 单次真实文件记录：700 ms 观察到视频几何，798 ms 完整控件出现，2209 ms 完成本次首帧及继续前进确认（含显式 600 ms 的前进观察窗口）。不将其等同于优化版首帧耗时或统计性能结论。

APK 检查通过：8 个 native 库及 16-KiB ZIP 对齐。preview SHA-256：

`8dd8ff68c9c8f18ef570489a816a1b5f6f0120fc4c03939105f0ef7e487fc004`

本地证据位于忽略目录 `build/home-preview-validation/`：`final-interaction.txt`、`live-playback.txt`、`continuous-playback.txt`、`fade-home-and-real-video.txt`、`fade-apk-audit.json`、`compact-home.png`、`fade-opening.mp4`、`fade-contact.png`、`fade-playing.png`。真实媒体路径、文件名和截图不纳入仓库。

边界：音乐封面依赖源文件包含系统可解码的内嵌图片；无封面或授权失效时保留占位。本轮没有覆盖全部第三方文档提供器及音频格式；未声称重新完成全部 ASS 动画格式验收。

随后按用户反馈将图片放大改为黑框展开，补充缓动与屏幕圆角，并进一步定位和修复换片释放的主线程停顿，见 [开场帧性能验证](2026-11-11-home-opening-frame-performance.md)。
