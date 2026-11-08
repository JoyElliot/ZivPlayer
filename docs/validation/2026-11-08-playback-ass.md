# 2026-11-08 播放启动、定位与 ASS 回归

## 现场与修复范围

- 基线为 `165a4f3`；修复位于 `playback-ass-fixes`，按问题分别提交。保留此前 UI、旋转和单播放器视频输出设计。
- 设备为 23049RAD8C / marble / Android 15。修改安装前保存截图、MediaSession、资源管理器、音频与日志快照，并备份原 APK 和应用数据。
- 现场会话在 287444 ms 保持 BUFFERING，位置和缓冲位置相同、速度为 0，复查超过两分钟仍未推进；进程同时使用硬件 HEVC 与 `c2.android.flac.decoder`。截图可见中日字幕重叠。当前日志不能单独证明该次 MediaCodec flush 的内部阻塞点，修复还依据旧实验已验证而迁移遗漏的 FLAC decoder 重建策略。
- 库队列登记复用扫描标题/MIME，批量事务复用稳定媒体身份；保留授权检查、历史隔离与临时会话降级，兼容空白 MIME。消除逐项 Provider 查询和逐项事务阻挡点击的路径。
- 提前投影同加载代次的轨道及真实视频几何。未知类型不显示音乐占位；真实视频尺寸到达前仍遵守方向选择，未假设所有视频都是横屏。
- 自动播放改用同 UID 请求命令，避免 SimpleBasePlayer 等待 Play future 时屏蔽所有轨道更新。服务固定请求身份、等待轨道恢复后才开播，回复确认实际 Play 完成；待播放意图仍允许暂停，尚未实际开播保持 BUFFERING。单视频 MKV 在原生 ASS 建轨前发布经当前解码器确认支持的尺寸；多视频/DRM 不提前猜选轨。
- FLAC seek 定向释放重建 codec；核心对异步定位完成设置 10 秒、按媒体与定位代次匹配的期限。超时进入可重建错误并停止旧后端，迟到回调不能续播旧项。
- ASS/SSA 交给 libass 原生渲染，保留作者布局和动画；覆盖内嵌/外挂、初始定位、正负偏移、暂停重绘、禁用与切换到尚未加载的 ASS。普通字幕继续使用 Media3 Cue，显式定位不被统一强推到同一行。
- 延迟字幕的加载边界不能拖长音视频片尾。libass native 建轨监视器的就绪轮询移到后台，避免该轮询阻塞界面主线程；未宣称取消全部 native 初始化或解封装成本。
- 优化版安装验收时，额外创建的第二 MainActivity 暴露了多页面回调抢占：未拥有可用纹理的旧页面也会覆盖共享字幕时钟回调。单页面同一 APK 渲染正常，已排除该现象为 R8/JNI 丢失；改为仅绑定已就绪纹理并在交接时恢复上一有效所有者。

## 可复跑检查

主机命令使用 JDK 21、Android SDK 37、Media3 1.11.1、Gradle 9.8.2，离线运行：

```powershell
.\gradlew.bat :core:media-api:test :data:media-android:testDebugUnitTest `
  :core:player-runtime:test :platform:exoplayer-android:testDebugUnitTest `
  :platform:playback-android:testDebugUnitTest :apps:android:testDebugUnitTest `
  :apps:android:lintDebug :apps:android:assembleDebug :apps:android:assemblePreview `
  :apps:android:assembleDebugAndroidTest :platform:exoplayer-android:assembleDebugAndroidTest `
  :platform:playback-android:assembleDebugAndroidTest `
  --offline --no-daemon --console=plain
```

设备用例：

- `AssPipelineDeviceTest`：native 像素断言双语 MarginV 不重叠、移动动画位置变化；内嵌/外挂 ASS 的 -1000/0/+1000 ms 偏移、初始末条中段定位、反向暂停 seek、时钟和禁用；A → 尚未加载 B → B → A 选轨。
- `TimingPlaybackTest`：PCM 正负偏移、暂停/seek/倍速；普通内嵌/外挂 SRT 正负偏移；+60 秒字幕不拖长 12 秒视频；禁用/未选失效外挂保持懒加载。
- `PlaybackRegressionDeviceTest`：显式传入已有授权的 `regressionUri` 和 `regressionPositionMs`。真实文件五次前后跳转须 READY 且继续播放至少 750 ms；库列表行点击记录目标源状态与完整展开控件时间，不把乐观目标位置当成解码成功。
- `NativePlaybackSmokeTest#sourceNativePlaybackTracksSubtitlesReplayAndSurfaceRecreation`：真实服务的内嵌/外挂选轨、停播重播和 Activity/Surface 重建。
- `PlaybackStartDeviceTest`：真实 Android SimpleBasePlayer 配合可控后端，验证准备中尺寸可见、后端 Play 未完成时不提前回复或显示 isPlaying、Pause/Stop/同媒体新队列项取消旧请求，以及总等待超时后不会迟到开播且操作锁仍可用。

设备片源、授权 URI、应用数据和截图保留在本地忽略目录 `build/playback-incident-20261108/`，不提交私人片源或路径。测试的合成素材来自 `native/out/device-fixtures/`。

## 本轮结果

- 主机 206 项测试通过（media-api 10、player-runtime 38、media-android 26、exoplayer-android 25、playback-android 51、android app 56）。最终 Debug/Preview 构建成功；Lint 0 错误、10 警告。
- `AssPipelineDeviceTest` + `TimingPlaybackTest` 共 8 项真机测试通过，包含单/多视频尺寸保护、native 渲染先后顺序与动画像素断言。真实片源列表启动与连续 seek 各一项再次通过；此前 native service smoke 通过。
- `PlaybackStartDeviceTest` 最终 3 项通过，包括 20 秒准备总期限、迟到 Prepared 不开播、超时后的再次手动播放和操作锁恢复。
- 回调归属修复后再次通过 native service smoke（字幕选轨、重播、Activity/Surface 重建）。最终优化版在同任务双 MainActivity 的原复现场景恢复双语显示，并完成实际播放和暂停；不是只验证未混淆调试版。
- 最后一次 Debug 列表点击：目标 BUFFERING 状态在 188 ms 出现，视频几何在 1217 ms 出现，完整展开控件在 2280 ms 出现，PLAYING 在 2848 ms 出现；全程未报告 audioOnly。该记录来自 instrumentation 单次样本，包含 Compose/旋转动画与调试开销，不等同严格启动基准或首帧测量，也不表示所有片源均可瞬开。
- 同一故障片源直接服务测试：发现视频轨 680 ms，持续播放超过 500 ms 的检查在 2083 ms 完成。五次前后 seek 的 READY 加实际继续播放至少 750 ms 总耗时为 979–1111 ms，原故障点 287444 ms 可暂停定位并恢复播放。不能把这组短时结果等同于永不再现。
- Preview APK：`apps/android/build/outputs/apk/preview/android-preview.apk`，SHA-256 `cb658846b34d19c057975827d60bac41a096657c3a6aeec2b0bb7f7a134fe1a6`。产物审计通过，8 个 native 库、JNI 表和 16 KiB 对齐均校验；收据在本地 `build/playback-final-apk-audit.json`。该 APK 已安装到手机，保留原应用数据。

## 验证边界

真实片源的短时回归不等于全部封装、编码和长时间播放均无故障。动画像素测试覆盖移动效果，未穷举 ASS 的所有脚本标签。没有重启功耗实验；HDR、Dolby Vision 和物理音画同步仍需各自验收。
