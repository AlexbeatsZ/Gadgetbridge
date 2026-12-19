# Gadgetbridge (local fork workspace)

本文件和 `docs/` 随个人分支提交到 GitHub `personal`,不进入给上游的 PR。

## Goal
- 让 K70 上的复旦大学联名交通卡通过 S4 使用：用户最新决定优先蓝牙代理（S4 NFC主机前端→Classic SPP→手机），A真实迁移暂停。2026-11-28 已在复旦校内门禁首次真实刷过全部 5 条加密认证指令（`00A404`→`00B095`→`00B096`→`0084`→`0088` 全部 `9000`），并针对连续贴卡首包冷启耗时（`eSE1` 131–198 ms + BT Sniff ~200 ms）升级至**后台常驻直连 SPP v4 双预唤醒架构**：K70 `local.meta.esenfc` `0.6.2/code9`（空闲零占用保证手机一直可刷，新增 `RELAY_PREWARM` 提前开通道 1.2s 自动释放）+ Gadgetbridge `2026.11.28/code283`（已无损合入 `2026.11.27` 保持清醒睡眠文件探测，支持 `S4CTL:RF` 转发预热、持久化 `s4-nfc-relay.log` 与暂存 `.face` 免重启热升级）+ Watch S4 `host-daemon-relay.elf` v4 表盘 `362991121`（`61 07 01 01` / 首次 `61 05` 触发 `S4CTL:RF` 提前唤醒蓝牙与手机 eSE，并修复 `41 06` 非停机误摘除 HAL 钩子）。保护原卡、余额、校园绑定和配对，白名单限制交通联合/上海/PPSE/PSE AID 与 Gadgetbridge 证书。
- 在上游 Gadgetbridge(codeberg.org/Freeyourgadget/Gadgetbridge)基础上做个人定制功能.
- 已做: 设置中可指定 app 使用的时区,并同步到手表.
- 已做: 小米设备配对时可用 Root 从同一手机上的小米运动健康导入密钥。
- 已做: 自动导出数据库后通过 Tailscale 自动上传到 ROG(取代 Syncthing)。
- 进行中: 在小米手表 S4 上运行自定义快应用并替换语音助手。任务日志 `~/.agents/xiaomi-watch-s4--custom-apps-voice-assistant/AGENTS.md`,探测快应用项目 `/Users/meta/Developer/S4-Vela-Probe`。

## Current State
- 2026-12-19（K70 日期）个人分支 2026.12.19.3/code289。S4 长按改走系统 KEYCODE_VOICE_ASSIST，10 秒未开麦返回提示。Google 17.84.16 在 HFP 已活动时仍拒绝第三方 VOICE_COMMAND，不能以 startActivity 成功判断唤醒。用户已确认锁屏唤醒和手表播报恢复。S4 回答发送前将 Gemini 的零宽列表标记转成可见编号标题与分段。查找手机在播放前拉满闹钟音量且停止还原，实测 5→15→5。已选铃声旧地址读取失败时使用内置音。设备页/仪表板采用 MD3 填充卡片。改 Google 端回答解析后需重启对应进程。
- 2026-11-27 保持清醒改用S4原生提醒：纯振动=原生手机闹钟ALERT（立即），响铃=`XiaomiWakeGuardClock`复用一个表内本地闹钟（下一个整分钟，预置铃声；S4官方不支持自定义铃声，手机铃声蓝牙播放已放弃）。确认仍在睡按间隔重复请求，不自动停止/删除。Dayweave试振桥已删除。K70已从干净提交388bf84c9a重建并原位装2026.11.23/code278（首次安装时间保留），GitHub personal v2026.11.23预发布已附APK；用户规则每天07:00–23:00响铃保留。**2026-11-28实测自然睡眠未触发**（S4不回78/不推79，引擎永远stale）。**2026-11-29 第二晚仍未响**：只读探测不ACK，S4清单每次TODAY/PAST各≤10个且每次列表新增日常碎片，凌晨起清单被旧碎片占满、睡眠文件排不进来；2026.11.29/code284（合入NFC v4）改为探测后常规同步清掉非睡眠文件，已装K70；但清空后确认睡眠文件醒后才封存，睡眠文件路线不可行，下一步心率+静止方案待用户决定。此前已改为只读探测手表睡眠文件（2026.11.27/code282，未ACK不入库；已合入inject的2026.11.25 NFC后台直连），“睡眠中能否读到推后的记录”待一晚真机验证：读手机`files/wake-guard-probe/probe.log`与`.bin`。设计见`docs/design/xiaomi-wake-guard.md`。
- 2026-11-26 保持清醒修复已部署（振动路径已被上条替代）：入口补主题太阳图标；S4 3.201.79实机拒绝原System/59试振（status=1），改走Dayweave Watch本机vibrator并新增两阶段握手/去重/取消/执行确认。手表0.2.3/code5修复onopen前过早发送，已装入，手机2026.11.22/code277已原位安装；用户已有每天07:00–23:00响铃规则保留，最终正式路径试振收到ready→executed、设备偏好vibration_status=ok，原规则/主题与首次安装时间保留；API调用3次，手腕实际振感待用户确认。证据docs/evidence/xiaomi-wake-guard-vibration-2026-11-26.json。GitHub personal v2026.11.22预发布已附最终APK（58,070,946字节），Dayweave watch-v0.2.3已附36817字节RPK。
- 2026-11-26 用户授权部署：K70已原位更新2026.11.21/code276（Pixel保持清醒），沿用原debug证书cbde4ad4…，首次安装时间2026-11-10、dynamic主题、设备消息偏好保留，S4恢复连接。GitHub personal v2026.11.21预发布已附APK（47,076,208字节，源码bfd1fbcc68）；已包含inject分支v2026.11.19/code274的NFC转发。Dayweave手表0.2.1/code3圆形图标已装S4并收到安装完成通知，GitHub watch-v0.2.1预发布附RPK；真实睡眠/振动/响铃和手表图标肉眼效果仍待验收。
- 分支 `feat/app-timezone`(基于上游 master 8976702fc3)。2026-11-25 已合入 `feat/xiaomi-voice-inject`(手机助手、S4 活动通话设备、Gemini 播报、公交卡研究工具与快应用前台直发)，版本 2026.11.18/code273。合并后 Xiaomi、设置外观和主题迁移回归 418 项、0 失败、2 跳过；APK `app/build/outputs/apk/mainline/debug/app-mainline-debug.apk` 已用原 debug 证书 cbde4ad4… 签名。合并前 K70 运行的是 inject 分支的 2026.11.16/code272；2026-11-26 01:02(K70 时间)已覆盖安装 K70(`adb install -r --user current`，首次安装时间 2026-11-10 保留)，S4 原绑定重新认证、手表通话设备恢复 ACTIVE、手表消息开关仍为 true；GitHub 预发布 v2026.11.18 已附 APK。快应用前台回包尚未实机复测(用户暂时不能测试)。`origin` 是 Codeberg 上游，个人发布仓库为 GitHub `AlexbeatsZ/Gadgetbridge`，只推送 `personal`。
- mainline 名称为「手环」，使用用户提供的新图标及 Google Settings 风格原生设置行。默认动态取色，偏好迁移 73 将旧 system 一次性迁到 dynamic，保留 light/dark 与迁移后手动选择。旧 checkbox 显式布局别名复用新圆角行。设计见 `docs/design/pixel-settings.md`。
- 2026-11-15 已提交并推送 `610827c031`，个人 fork prerelease `v2026.11.5` 已发布。APK 为 `app/build/outputs/apk/mainline/debug/app-mainline-debug.apk`，沿用原 debug 签名，干净提交重建，项目仅保留当前 APK。
- 2026-11-15 主聊天已在 K70 覆盖安装 2026.11.5/code261。后台进程自动启动后只读确认 `pref_key_theme=dynamic`、`shared_preferences_version=73`，旧 system 自动迁移实机成立。安装后立即读取曾仍为 system，迁移在进程启动时执行。
- 自定义时区: 设置 → 日期和时间 → 时区(pref key `datetime_timezone`,空字符串=系统时区).
  - `util/AppTimeZone.java`: `apply()` 用 `TimeZone.setDefault()` 覆盖整个进程的默认时区;`setOverride()` 保存 + 应用 + 重排 DST 闹钟 + `onSetTime()` 同步手表.
  - 应用时机: `GBApplication.onCreate`(prefs 初始化后),`TimeChangeReceiver` 收到 `ACTION_TIMEZONE_CHANGED`,`DeviceActionHandler` 处理 `ACTION_SETTIME` 前.
  - 时区选择对话框抽成 `activities/TimeZonePickerDialog.java`,世界时钟页也改用它.

## Active Work
- 2026-11-26 已实现 S4「保持清醒」原生设置与每周规则：多时段/跨午夜/振动或寻找手表响铃、连续固件睡眠状态确认、数据过期与佩戴/充电门控；默认关闭。22项新测试、合并后共91项定向回归通过。全量lint仍有21处原有错误，本功能无新错误。设计 `docs/design/xiaomi-wake-guard.md`，2026-11-26用户授权部署并要求Pixel统一主题：列表/编辑已改用共用设置Activity/Fragment、Material对话框与时间选择器，删除旧网页示意；2026.11.21/code276已装K70，真机列表/编辑/时间选择器截图在app/build/reports/wake-guard-*-device.png；新建规则默认星期摘要问题已复现并修复，最终包已再次原位安装；40项回归通过（主题启动2项独立执行）。最后只读总开关true、规则未设置；手机正在使用，未继续操作屏幕。Dayweave圆形图标0.2.1/code3已装S4并收到安装完成。已合入inject分支v2026.11.19/code274的NFC转发功能。
- 手机助手分支 `Gadgetbridge-inject` / `feat/xiaomi-voice-inject` 的 2026.11.14/code270 已安装 K70 并在 personal 预发布。用户已验收 S4 播放 Gemini 原声，以及停留在助手界面黑屏后点亮退出时同步关闭手机 Gemini。K70 已开启播报。两种原生闹钟样卡均未出现，按用户决定保留现有 Markdown；样卡探针已撤下。
- 手机闹钟联动已补充 Xiaomi 原生 type17/subtype16 与 Google 时钟正在响铃通知入口。用户明确只需手机响铃时手表提醒，实机测试因用户上课而暂停。临时测试闹钟已取消并确认无遗留。当时K70为2026.11.13/code269；真实响铃/停止/稍后提醒验收仍未完成。
- S4 天气闹钟与手机语音助手两个分支已合并，2026.11.8/code264 已发布 personal prerelease 并覆盖安装 K70，merge 提交 956f07c668。S4 已用原密钥认证并初始化，启动无致命异常。合并后 295 项回归中 293 通过、2 跳过。用户已要求部署，覆盖此前保留手机语音实验构建的阶段性选择。Google 天气开关默认关闭，K70 已有手机助手交接开关为 true。
- S4 官方 App 音频静态研究已完成。com.mi.health 3.59.2 的蓝牙语音为 channel3/type103，AIVS START/DATA/END/QUIT，80字节 Opus 帧、16kHz 单声道；停止收音和回答走 type14/subtype0，TTS PCM 走 HFP/SCO。已验证真实帧解码、助手应答和播报，详见 `docs/design/xiaomi-s4-official-audio.md`。用户要求先静态分析并保留绑定，仅必要时考虑重绑。
- 2026.11.6: 手表快应用 interconnect 已在 S4 实测双向中的手表→手机方向；手机→手表和广播开关路径未实测。下一步是 AIVS(命令类型 14)语音协议。
- 2026.11.5 的 K70 页面视觉验收仍待完成。14 项主题迁移/启动/设置入口回归通过，覆盖安装及主题偏好迁移已有实机证据。完整 lint 的 12 个现存错误见 2026-11 日志。
- Dayweave 手表快应用(设计 `~/Developer/dayweave/docs/design/watch.md`):前台直发与定向广播已随合并进入主线(e975dc29ae)。code273 已装 K70，待用户能测试时再用 `~/Developer/S4-Vela-Probe` 1.1.0 + `tools/channel_responder.py` 复测回包×10 与下行大小。2026-11-26本次用户已授权部署，K70已更新code276；未来安装仍需注意与NFC实验共用GB进程。
- 自定义时区尚未在真机上验证。
- 真实 S4 已进入 Gadgetbridge 认证页。旧版在 APatch 下报数据库缺失，修复后已在 K70 上复现挂载隔离并验证只读重试返回唯一有效密钥，待验收新版认证页和蓝牙握手。
- 数据外传(2026-11-12 起):K70 上自动导出数据库每小时一次，不设导出位置，导出后上传到 `http://100.106.169.46:8789/gadgetbridge`(ROG webhook 接收端，令牌只在手机 prefs 和 ROG 私有目录里)。Syncthing 已从 ROG 删除，手机上也已没有 Syncthing-Fork。整点自动上传还没观察到。设计见 `docs/design/auto-export-upload.md`,运维记录见 `~/.agents/gadgetbridge--rog-syncthing/AGENTS.md`。

## Build / Run / Test
- 使用现有 `JAVA_HOME=/Users/meta/.local/share/mise/installs/java/zulu-21` 与 `ANDROID_HOME=/Users/meta/Library/Android/sdk`，Gradle toolchain 要求 JDK 21。
  `JAVA_HOME=/Users/meta/.local/share/mise/installs/java/zulu-21 ANDROID_HOME=/Users/meta/Library/Android/sdk ./gradlew <task> -Porg.gradle.java.installations.paths=/Users/meta/.local/share/mise/installs/java/zulu-21 -Porg.gradle.java.installations.auto-detect=false`
- zsh 开启了 noclobber,重定向覆盖已有日志要用 `>|`.
- 编译检查: `./gradlew :app:compileMainlineDebugJavaWithJavac`
- 打包: `./gradlew :app:assembleMainlineDebug`
- 设置外观改动运行 `:app:testMainlineDebugUnitTest --tests nodomain.freeyourgadget.gadgetbridge.activities.SettingsAppearanceTest` 与 `:app:lintMainlineDebug`。沿用已有 debug 签名，不生成新签名。
- 主题升级改动另测 `--tests nodomain.freeyourgadget.gadgetbridge.prefs.ThemePreferenceMigrationTest --tests nodomain.freeyourgadget.gadgetbridge.ThemeUpgradeStartupTest`，覆盖生产启动迁移与真实设置 Activity。
- 提交后发版需先单独运行 `:app:buildGitChangelog --rerun-tasks` 再 `:app:assembleMainlineDebug`。现有 changelog task 仅跟踪 `.git/HEAD`，同分支新提交可能继续判为 UP-TO-DATE。

## Durable Lessons
- S4 3.201.79 睡眠文件（health type8 subtype8）醒后约1.5小时才封存并推送（11-29 睡眠02:20–08:00，09:40才出现），睡眠进行中不存在，不能用于实时判断。每次 FETCH_TODAY 会封存并主动推送最新 ACTIVITY_DAILY 分钟碎片（心率约10分钟一点/步数，RAW_KIND 恒0）；列表 TODAY/PAST 各≤10个，只删已ACK文件，不ACK会堵住清单。
- S4 3.201.79 不回应 System/78 设备状态查询（仅传输层ACK），佩戴/充电/睡眠变化也不推送 System/79；上游这两条只适用于部分手环。依赖实时睡眠/佩戴状态的功能必须先在真机抓到回包再设计。
- mainline 渐变 launcher foreground 不能交给 API 23 原生矢量加载器，欢迎/启动资源在 API 23 复用密度位图，API 24+ 用矢量别名；回归测试覆盖 API 23/35。
- 设备时间同步代码(100+ 处)都通过 `TimeZone.getDefault()` / `Calendar.getInstance()` / `ZoneId.systemDefault()` 取时区,所以覆盖进程默认时区即可让所有设备生效,不要逐个设备改.
- Android 在系统时区变化时会对 app 进程调用 `TimeZone.setDefault(null)` 重置覆盖,因此必须在时区变更广播和每次同步时间前重新 `AppTimeZone.apply()`.

- 手表类蓝牙设备不会被 Android 自动设为活动通话设备，且**严禁在空闲期长期将 S4 设为活动 HFP 设备**（会向 AudioPolicy 暴露 S4 静音 `bt-sco-mic`，导致手机端语音助手与通话类 App 在约 0.7 s 内切走内置麦到静音手表麦或被远端断开）。仅在手表发起语音会话期间按需 `setActiveDevice(..., ACTIVE_DEVICE_PHONE_CALL)`，并在会话与手表播报结束后调用 `removeActiveDevice(ACTIVE_DEVICE_PHONE_CALL)` 释放；root 下 `app_process` 调蓝牙 API 前须 `prepareMainLooper` 并反射 `BluetoothFrameworkInitializer.setBluetoothServiceManager`。
- K70 的 logcat 被 clash 通知每秒刷屏，GB 语音日志几分钟就被冲掉；排查时实时 `adb logcat --pid` 抓取。
- K70 + S4 上 HFP 语音识别模式接通但麦克风上行全零，模拟通话模式被远端断开。此前 SCO 在小爱开始录音后接通还中断过 SPP 收音。手机助手使用 SPP PCM 注入，2026.11.14 已支持停止收音后经 SCO 播报 Gemini 原声。
- 不使用 `uiautomator dump` 抓 K70 界面，它会使已启用的 Switch Access 服务重连并弹出设置向导。UI 验收使用截图或现有 hook。
- 卡片后代经常没有资源 ID，读取响应容器整体才能覆盖只有功能卡片的结果。
- 3.201.79 Lua表盘可执行shell；首次装入ready未就绪会return，不能靠点亮保证重跑；同ID直接覆盖可能code5，先准备companion目录再恢复原表盘/删除旧测试项/重装同ID。快应用私有目录是`/data/quickapp/files/<package>/`。此固件shell不接受`2>&1`。表盘上传完成后的即时列表可能早于安装；必须等type4/subtype5结果并重新查询，code3表示已安装启用，不能当错误码。
- S4 上 `CMD_WATCHFACE_SET` 切表盘不会关闭前台快应用，且 `main.lua` 在切表盘响应前同步执行；从快应用触发 Lua 表盘必须先由快应用 `terminate()`（`yield-for-face`）让出前台，切表盘并等待后台脚本启动后再 `CMD_RPK_LAUNCH` 重开。
- 含异步 NFA 回调的模块（`get-routing-status.elf`、`relay-route-*.elf`）必须 `sleep 1` 后再 `rmmod`，过早卸载会引发回调 UAF 重启；NuttX 系统 tick 为 10 ms，1 秒切片需按 `100 x 10 ms` 计。
- Watch S4 `SN100` 路由表使用 NXP 专有 `power_state` 位（`0x01` SwitchedOn | `0x20` OnUnlocked | `0x40` ScreenOff | `0x80` ScreenLocked），DH 息屏/锁屏必须写 `0xE1`（原生 eSE 为 `0xE3`），写标准 NCI 2.0 的 `0x39` 在息屏时会漏配落回手表自有 eSE。
- NuttX 扁平构建下 `.bss` 信号量全局可见但 fd 表按任务组隔离，从 `nfc_readerTask` 跨任务组唤醒 `g_data_proxy_loop` 需走 `sem_post -> 同任务组 worker pthread -> uv_async_send`；同时 `nfc_readerTask` 可能在 `nfc_task` 更新 `DM+0x4c=5` 前即收到 `61 05` 后紧邻的 `SELECT`，捕获守卫不得同步卡死 `DM+0x4c==5`，只在回发 `0x10c` 时校验。
- 手机端 OMAPI 适配器空闲时严禁长期持有 `eSE1` `BasicChannel`/`Session`（会阻断手机自身的非接触射频刷卡）；同时由于 K70 `logcat` 会被 clash 刷屏冲掉，蓝牙刷卡必须持久化写入仅含元数据（CLA/INS/P1/P2/SELECT AID/SW/耗时）的 `s4-nfc-relay.log` 以便事后精确定位读卡器交互。

## Docs Index
- `docs/design/xiaomi-wake-guard.md`。S4非睡眠时段、实时睡眠确认与振动/响铃所有权。
- `docs/design/xiaomi-assistant-feedback.md`。手机助手回答与功能卡片反馈到 S4。
- `docs/design/xiaomi-s4-nfc-host.md`。公交卡路线 B:S4 NFC 主机前端经蓝牙代理到手机 SE 的研究。
- `docs/design/xiaomi-transit-migration.md`。公交卡路线 A:官方迁移状态机与身份连续性。
- `docs/design/xiaomi-tsm-auth.md`。独立 TSM 授权与只读移卡资格核验。
- `docs/design/xiaomi-s4-transit-card.md`。国区小米运动健康官方开卡与移卡、复旦大学联名卡支持名单、表端 Vela NFC 探测结果。
- `docs/design/xiaomi-s4-daily-features.md`。天气来源、Google Root 缓存字段、城市同步、闹钟与提醒协议和验收状态。
- `docs/design/xiaomi-s4-official-audio.md`。官方音频接收、Opus 参数、AIVS 会话控制、文字应答与 HFP/SCO 播报链路。
- `docs/design/mi-fitness-auth-key.md`。Root 导入、数据库字段、设备匹配和验收条件。
- `docs/design/auto-export-upload.md`。自动导出后上传：设置项、Worker 流程、线协议、ROG 接收端和 INTERNET 权限。
- `docs/design/xiaomi-wear-app-interconnect.md`。手表快应用 interconnect 子命令对照、连接应答、消息广播开关和 S4 限制。
- `docs/design/pixel-settings.md`。手环品牌、动态取色、Google Settings 原生设置布局和资源复用。
