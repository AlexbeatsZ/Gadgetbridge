# 小米手表手机助手反馈

## 范围与入口

- 语音入口沿用 `XiaomiVoiceAssistantBridge` 和 `VoiceMicHub`，Google 进程内的 `VoiceMicHook` 继续将手表 SPP Opus 解码后的 PCM 交给助手。
- 手机助手的执行结果可能只有闹钟、计时器等功能卡片。旧实现只读取 `assistant_robin_text`，没有该控件时会一直等到超时并结束手表会话。
- 卡片转换成可读文字，通过现有 type14/subtype0 的 LLM ToastStream 和 FinishStream 发送。执行状态、确认要求和错误信息沿用卡片原文。

## 响应读取

- Xposed 观察 `assistant_robin_floaty_message_content` 与 `assistant_robin_message_content` 的附着事件。名称来自 K70 当前 Google APK 资源和此前真实天气回答的 UI 树。
- 以 500ms 间隔读取当前响应容器。遍历范围包含没有资源 ID 的后代 TextView，以及自定义 View 通过无障碍节点暴露的文字和描述。布局后的快照支持卡片复用、原地更新和初次绑定时尚未附着的子控件。TextView 重新绑定或无障碍描述更新会标记该容器，以支持相同内容的再次返回。
- 按树顺序合并文字并去重，跳过隐藏子树、反馈工具栏和生成过程的状态控件。输入区位于响应容器之外。
- 页面隐藏期间不发送空快照，避免浮窗与全屏页面切换时清除新页面已经上报的结果。可见容器被清空时取消尚未发送的旧内容。
- 读取最多 512 个 View 和 4000 个码点，手表输出最多 1000 个码点。文字稳定 1.5 秒后发送。
- 仅有绘制内容而没有可读 View 文字或无障碍标签的卡片仍可能无法提取。当前实现没有接入图片识别，也没有遍历虚拟无障碍子节点。

## 回调与失败反馈

- 卡片快照复用原有 `METHOD_ANSWER`、`VoiceMicHub.onAnswer` 和 Bridge 的回答等待流程。仅在内容变化或卡片重新绑定时上报。
- Google 进程的音频注入、录音启停、HFP 抢占保护与回调线程方式，以及 Bridge 的唤醒与收音均与 `ecdbbdbda2` 保持一致。
- 2026.11.10 曾将音频和卡片 IPC 共用串行队列，并增加反馈会话序号。这些超出回答显示范围的改动已撤回，最终版本保持原有音频与 IPC 实现。
- 唤醒故障的完整旧版对照也失败：S4 的 HFP 已连接但系统活动通话设备为空，Google VOICE_COMMAND 因没有蓝牙音频设备直接拒绝。临时将已连接 S4 恢复为活动通话设备后，用户确认自动唤醒恢复，日志确认原版拒绝 SCO 保护与 PCM 注入同时正常。活动设备变空的原因见下节「活动通话设备」，与卡片代码和用户临时启用的 GlassMic 无关。
- GlassMic 不再是依赖；它在成功对照中停用。系统活动通话设备与实际开启 SCO 录音是不同状态，不能通过移除原版 startVoiceRecognition 拦截解决唤醒。
- 没有可读内容时，等待 30 秒后显示“手机助手未返回可显示的内容，请在手机上查看操作结果。”再结束对话。
- Google 进程需要在 APK 更新后重新启动，才能加载更新后的 LSPosed hook。

## S4 系统语音键与回答排版（2026-12-19）

- K70 Android 16 / Google 17.84.16 实测，手表 HFP 活动时，第三方直接发送 VOICE_COMMAND 仍可能得到系统启动成功、Google HandsFreeActivity 随即拒绝的结果。日志出现 THIRD_PARTY / not authorized。普通 ASSIST 在此配置会打开搜索或键盘。
- S4 复用原有 su 串行队列，在按需激活 HFP 后通过固定的 KEYCODE_VOICE_ASSIST 请求系统处理语音键。系统负责锁屏策略。按键派发前检查会话编号、取消状态、收音状态和音频模式。其他设备保留原入口。
- 以助手打开 VoiceMicHub 音频管道为收音成功依据。手表启动 10 秒后仍未打开、或按键执行失败，结束收音，给表端发失败说明并释放播报等待与通话设备。仅对启动阶段计时。
- Google 进程中读取 Android BulletSpan 和独立加粗短行，保留列表、标题和段落。用可见的【标题】和短横列表兼容表端有限的 Markdown 解析。该路径不保证颜色或字体样式。升级后须让 Google 进程加载新模块。
- K70 锁屏实测，Gemini 的月球回答在每个标题前只留下换行和 U+200B，S4 上三点连成一段。自 code289 起，Bridge 在合并快照后、截取 1000 码点前，仅对 S4 识别这些占位符及显式列表标记。短标题与正文之间遇到中文冒号或英文冒号加空格时，输出独立的【1. 标题】和正文，段间留空行。无标题的占位符改为可见圆点。保留已有数字、时间及围栏内的代码。这里的序号是显示顺序，未改变手机原文和语音播报。

## 活动通话设备

- 根因：AOSP `ActiveDeviceManager` 在 HFP 连接时跳过 `WEARABLE_WRIST_WATCH` 类设备，不把手表设为活动设备。S4 的设备类为 `0x280704`（腕表）。如果 S4 一直处于 Connected 但 Active=null，手表唤醒时发起的 Google `ACTION_VOICE_COMMAND` 会报没有蓝牙耳机并拒绝，且手表播报的 `startVoiceRecognition(S4)` 也要求 S4 是活动 HFP 设备。
- **长期激活的副作用（2026-12-18 实机复现）**：早期 `2026.11.15/code271` 在重连/空闲时把 S4 永久设为活动通话设备后，Android `AudioPolicy` 会把 `BT SCO Headset Mic (C4:57:81:3B:DE:6F)` 持续暴露为系统可用输入设备。用户在手机上直接唤醒 Google 助手时，系统刚打开内置麦克风（`PAL_DEVICE_IN_HANDSET_MIC`）约 33 ms 后，Google 进程就会调用 `HeadsetService.startVoiceRecognition(S4)`，并在约 0.7 s 后关闭手机麦克风切到 S4 的 `bt-sco-mic`——而 S4 语音识别 SCO 上行全为零（-120 dBFS），虚拟通话模式又会被手表远端断开，导致手机麦克风不可靠（尤其是语音助手）。
- **按需激活、用完即撤（2026.12.18/code285）**：
  - 检测无需特权：只有活动 HFP 设备会进入音频策略的 `TYPE_BLUETOOTH_SCO` 输出。`XiaomiHeadsetActivator.state()` 读 `AudioManager.getDevices(OUTPUTS)`，区分本表活动、其它耳机活动和无活动设备三种状态。
  - 特权操作：`BluetoothActiveDeviceTool` 支持 `<MAC>`（`setActiveDevice(..., ACTIVE_DEVICE_PHONE_CALL)`）和 `clear <MAC>`（先经 `getActiveDevices(HEADSET)` 核对当前活动设备确为本表、不含其它耳机后再调 `removeActiveDevice(ACTIVE_DEVICE_PHONE_CALL)`）。app_process 中没有 ActivityThread，Android 13+ 须先 `Looper.prepareMainLooper()` 并反射调用 `BluetoothFrameworkInitializer.setBluetoothServiceManager`。release 构建的 proguard 规则保留该入口。
  - 触发与释放时机：
    - 平时不再监听 HFP 重连去自动抢占活动通话设备；`attach()` 后延迟 2 秒清理旧版/异常退出残留的手表活动状态。
    - 仅在手表发起语音会话（`onVoiceStart`）时，若无其它耳机活动且 `MODE_NORMAL`，按需将 S4 设为活动通话设备，随后请求系统语音键（code285 直接拉起 `ACTION_VOICE_COMMAND`，现已替换）（期间 SPP 音频已在 `VoiceMicHub` 缓冲，不丢字）。
    - 未开启手表播报时，在停麦进入 `awaitAnswer` 后延迟 300 ms 释放；开启手表播报时，保持到 `XiaomiAssistantPlayback` 路由关闭后再延迟 300 ms 释放；`QUIT` 取消、`launchAssistant` 失败与 `dispose()` 均触发释放，且与激活共用单线程 `EXECUTOR` 并由 `needsWatchCallDevice()` 门控，防止连续唤醒竞态。
  - 不抢占/不误伤：其它耳机为活动通话设备或 `audio.getMode() != MODE_NORMAL`（通话中）时不激活也不释放。
  - Google 进程侧兜底：`attach()` 将 S4 地址注册到 `VoiceMicHub.mutedHfpAddress` 并随 `METHOD_IS_ACTIVE` 返回；`VoiceMicHook` 拦截 `BluetoothHeadset.startVoiceRecognition` 时，除手表语音会话期间外，对托管的静音 HFP 手表也一律拒绝，防止播报窗口或手动激活时手机端 Google 助手录到静音麦。

## 取消会话

- 手表的 `AUDIO_END` 仅结束音频输入，继续等待手机答复。活跃对话收到 `QUIT` 则关闭手表音频管道并清除待发送的回答。`AUDIO_END` 已使解码器丢弃会话 ID 时，无 ID 的 `QUIT` 仍可取消正在等待结果的对话。
- 手机浮窗使用独立的请求编号。Gemini 浮窗创建或接到新 Intent 时认领最近一次尚未打开的手表请求，绑定持续到浮窗销毁、被其它请求复用、手表断开或下一轮唤醒。手表文字发完、语音播完均不解除手机浮窗的取消绑定。
- 取消通过签名权限广播和 provider 中的取消状态传递。已绑定浮窗只处理编号一致的退出。浮窗打开得较慢时，只在发起唤醒后的 12 秒内允许认领且取消后最长等待 5 秒。已取消的浮窗打开后会检查状态并随即关闭。新请求生成的新编号使旧取消失效。
- 范围为 Google Gemini 浮窗及手表通过 AIVS 发出的 QUIT。如果固件退出时未发送 QUIT，手机端没有该退出事件。
- 2026.11.14 用户确认手表停在助手界面黑屏，重新点亮后退出，也能关闭手机 Gemini。

## 手表播报

- S4 在 Android 10 及以上提供「用手表播放助手回答」开关，默认关闭，依赖「使用手机语音助手」及 Google 作用域的 LSPosed 模块。
- 录音停止并通过原有 1.5 秒去抖后，发送 STOP_CAPTURE。再等 450ms，通过 HFP 的 `startVoiceRecognition` 建立 S4 SCO。沿用原版的手表收音期间 SCO 保护。保持 Android 音频模式，已有通话或 SCO 时跳过。
- K70 的 Android 音频策略在 SCO 接通后把 Google 助手语音 AudioTrack 路由到 S4。直接播放 Gemini 原声。Google 钩子通过受调用方校验的旧 provider 报告 `USAGE_ASSISTANT` / `CONTENT_TYPE_SPEECH` 音轨启停；这些事件使用独立队列。
- 语音播放结束后预留 800ms 等待下一条音轨。没有语音的等待限于 10 秒，整段最多 90 秒。取消、下一次手表唤醒或设备断开时关闭本次打开的 SCO。文字及卡片发送仍独立完成。通道短暂开放期间，系统也可能把其它声音路由到手表。
- 暂缓起播（2026.11.16）：只有手表发起且开启播报的会话，GB 才在 START 时向 Google 包发 `ACTION_PLAYBACK_HOLD`（60 秒窗口，与取消广播同一 signature 权限）。Hook 在每个 Google 进程的 `Instrumentation.callApplicationOnCreate` 后注册接收器，接收器跑在独立 HandlerThread 上，避免与被暂缓的线程互锁。`AudioTrack.play()` 前，助手语音音轨在暂缓期内等待放行，每条音轨最多 4 秒。HEADSET `ACTION_AUDIO_STATE_CHANGED` 报告 S4 音频已连接后再等 200ms，GB 发 0 放行；`stop()`、取消、未建路由或超时也会放行。手机上直接使用 Gemini 时没有暂缓广播，`play()` 不等待，也没有额外 IPC。
- 提前建路由：Gemini 播报在 `:search` 进程，收音在 `:interactor` 进程。2026-11-19 18:49 实测，录音停止后约 50ms 就开始播报，而 GB 要先等 1.5 秒去抖、再等 450ms 才请求 SCO，约 0.9 秒后才接通，因此前 2.8 秒走手机外放。现在 Hook 开始暂缓时调用 `METHOD_SPEECH_HELD`，Hub 收到任一语音音轨开始也通知 Bridge，Bridge 随即跳过去抖进入停止收音与建路由。Hub 记录正在播放的音轨，播报路由晚于音轨开始时补发开始事件。补发要在挂上 10 秒无语音定时器之后进行，否则长回答会在 10 秒时被切断（单元测试覆盖）。
- 2026.11.16 实测：用户确认手表发起的回答从第一个字起就在手表播放，手机上直接使用 Gemini 也正常。用户这几轮的 Gemini 都在收音结束 3–4 秒后才开口，那时 SCO 已接通，所以没有触发暂缓。另用 root 手动发暂缓并在手机上提问，`:search` 等待 4002ms 后放行，并通知了 GB。
- K70 + S4 真机在 2026.11.14/code270 验证用户问时间后，Google 原声音轨实际路由到 S4，用户确认从手表听到回答，音轨停止后 SCO 自动关闭。长回答、通话期间与其他手机 ROM 未实测。

## 卡片与 Markdown 实机对照

- Redmi K70 + S4 上，在完整语音会话中发送只读闹钟样例。分别尝试 `Template.General2`（258，instruction 字段 5）和 `Template.General`（257，字段 4），沿用最终识别结果和 STOP_CAPTURE，跳过 LLM 加载卡。用户两轮均未看到对应的时间或样卡。此结果适用于本次指令和会话顺序。
- 现有 `LLM.ToastStream`（292）的 Markdown 样卡包含标题、粗体、斜体、无序与有序列表、代码和表格。用户只确认了 `-` 和 `1.` 列表样式，其他样式未确认。
- 保留 2026.11.14 现有 Markdown 卡片和纯文字回传。样卡探针已撤下。闹钟样例只展示，不发送会设置闹钟的 `Alerts.SetAlert`（263）。

## 验证

- `AssistantResponseReaderTest` 在 API23/35 上覆盖纯卡片、无 ID 后代、叙述与卡片合并、无障碍标签、隐藏卡片、复用更新、失败和确认原文、响应范围。
- `XiaomiVoiceAssistantFeedbackTest` 覆盖音频停止后的卡片、稳定等待、空内容兜底、清空旧卡片、提前返回、连续重复结果和码点截断。
- `XiaomiVoiceAssistantBridgeTest` 保留 AIVS 字段号与线格式检查，`XiaomiVoiceHandlerTest` 保留 Opus 解码检查。
- 2026.11.13/code269 在 K70 + S4 上实测长按自动打开 Gemini，手表退出时手机随即关闭浮窗并停止录音，再次长按可开启新会话。用户确认手表显示了实际闹钟时间或执行结果。
