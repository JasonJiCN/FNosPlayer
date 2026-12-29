# 验证记录

验证时间：2026-12-28（Asia/Shanghai）
工作目录：`.`

## v1.9.0（当前版本：播放页亮度/音量手势与退出自动恢复）

### 1. 构建产物与版本区分

- **Release 签名 APK（优先交付）**：`./app/build/outputs/apk/release/app-release.apk`
  - 大小：`7,525,822` 字节（约 7.18 MiB）
  - SHA-256：`5225de3eaf8aa9fc6a1e480848ab7f6e5bf59dbd208094ed3f865f84191ab280`
  - 签名：`apksigner` `Verifies`，v2 签名通过；证书 `DN: CN=Feiniu Player, OU=Personal, O=Feiniu, L=Beijing, ST=Beijing, C=CN`，SHA-256 `ab5c04f8b275fcce9ca150f43dd5c1c96a89affe920751d46f0d1133ec29e3d1`（沿用现有 `keystore.properties` + `release.jks`）
- **Debug 测试 APK（同源码，模拟器实测）**：`./app/build/outputs/apk/debug/app-debug.apk`
  - 大小：`9,351,712` 字节；SHA-256：`b4099e9892b820da3595e0d8bd6139da3acddf6f78fe9b68ef8648232090faff`；`CN=Android Debug`
- 包名：`com.feiniu.player`
- 版本：`versionName=1.9.0`，`versionCode=10`（前次 `1.8.0` / `versionCode=9`，更早 `1.7.0` / `8`、`1.6.0` / `7`、`1.5.0` / `6`）
- 构建：`./gradlew --no-daemon clean` 后执行 `./gradlew --no-daemon :app:assembleRelease :app:assembleDebug :app:testDebugUnitTest`；`BUILD SUCCESSFUL in 2m 24s`，`82 actionable tasks: 81 executed, 1 up-to-date`
- 单元测试：4 个测试类共 **13 项全部通过**：`ApiClientTest 3`、`GesturePolicyTest 3`、`PlaybackPolicyTest 4`、`PlaybackRecoveryPolicyTest 3`（`failures="0" errors="0"`）
- 日志与元数据：`docs/build_output.txt`、`docs/unit_test_output.txt`、`docs/apk_info.txt`、`docs/v1.9_gesture_timing.txt`

`aapt dump badging`（release）：

```text
package: name='com.feiniu.player' versionCode='10' versionName='1.9.0' platformBuildVersionName='17' platformBuildVersionCode='37' compileSdkVersion='37' compileSdkVersionCodename='17'
sdkVersion:'24'
targetSdkVersion:'36'
application-label:'飞牛播放器'
launchable-activity: name='com.feiniu.player.LoginActivity'
```

### 2. 手势调节与退出恢复实现

- 新增 `GesturePolicy`（纯逻辑，已单测）：
  - `detectMode(dx, dy, touchSlop, downX, viewWidth)`：位移在 touchSlop 内返回 `MODE_NONE`；水平位移 `|dx| >= |dy|` 返回 `MODE_HORIZONTAL`（忽略，不调亮度/音量也不切换控制栏）；否则按按下起点 `downX < viewWidth/2` 返回 `MODE_BRIGHTNESS`（左半区），右半区返回 `MODE_VOLUME`。
  - `adjustBrightness(start, dy, viewHeight)`：`-dy / (viewHeight * 0.6)` 映射全程，上滑增亮、下滑变暗，结果钳制 0..1。
  - `adjustVolume(start, maxVolume, dy, viewHeight)`：按 0.6 视口高度映射 `maxVolume` 步长，四舍五入并钳制 0..max；`brightnessPercent/volumePercent` 计算提示百分比。
- `PlayerActivity.setupGestureTouchLayer()` 替换原 `playerTouchLayer` 点击监听：
  - `ACTION_DOWN` 记录起点；移动超过 touchSlop 后判定方向；垂直手势按起点左右半区分别调整窗口亮度或 `AudioManager.STREAM_MUSIC` 音量；横向手势吞掉不处理；
  - 未移动的单击在 `ACTION_UP` 继续执行原有“切换底部控制区显示/隐藏”逻辑；
  - 亮度通过 `WindowManager.LayoutParams.screenBrightness` 作用于当前窗口，不写系统亮度；起始亮度若窗口未覆盖则读取 `Settings.System.SCREEN_BRIGHTNESS / 255f`；
  - 音量通过 `AudioManager.setStreamVolume(STREAM_MUSIC, target, 0)` 修改；
  - 滑动期间显示居中 `tvGestureHint` 胶囊（「亮度 82%」/「音量 73%」），松手后 800ms 由 `gestureHintHandler` 自动隐藏；锁屏时 `lockOverlay` 在触摸最上层拦截全部触摸，手势层同时检查 `locked` 并隐藏提示，因此锁屏状态手势调节不可用。
- 退出恢复：
  - `captureOriginalSystemState()` 在 `setContentView` 后立即保存：`originalWindowBrightness`（窗口亮度 override，通常 -1）、`originalStreamVolume`/`originalStreamVolumeMax`、`originalSystemBrightness`（`Settings.System.SCREEN_BRIGHTNESS`）、`originalSystemBrightnessMode`（`SCREEN_BRIGHTNESS_MODE`）；
  - `restoreOriginalSystemState()` 为幂等操作，在 **`onPause`、`onStop`、`onDestroy`** 均调用：恢复窗口亮度 override、把 `STREAM_MUSIC` 恢复到进入前音量、并读取校验系统亮度值与亮度模式是否仍等于快照（若被外部改动则尝试 `Settings.System.putInt` 恢复；无 `WRITE_SETTINGS` 权限时捕获 `SecurityException`，因应用本身只改窗口亮度，系统设置保持未改）。`onResume` 重置 `systemStateRestored` 以便下一次离开/销毁再次执行恢复；
  - 覆盖返回、finish、HOME 退后台、异常销毁等路径；窗口亮度恢复 + 窗口销毁双重保证系统亮度不被永久修改。
- 布局：`activity_player.xml` 新增 `tvGestureHint`（居中、圆角深色胶囊 `bg_gesture_hint`、`clickable=false/focusable=false`、`elevation=8dp`，位于 `bottomBar` 之上且在 `lockOverlay` 之下），不拦截触摸；`lockPlayer()` 锁定瞬间调用 `hideGestureHint()`。

### 3. 实测证据（模拟器 Medium_Phone_API_37.0，1080×2400）

基线：进入播放页前 `screen_brightness=102`（约 40%）、`screen_brightness_mode=0`、`cmd media_session volume --stream 3 --get` → `volume is 5 in range [0..15]`。

- **亮度手势（左半区）**：
  - 输入 `motionevent DOWN (270,1400) -> MOVE (270,800)`（dy=-600，视口高 2400）；
  - uiautomator：`text="亮度 82%"`，`resource-id=com.feiniu.player:id/tvGestureHint`，`bounds=[382,1143][697,1257]`；
  - `dumpsys window`：PlayerActivity 窗口 `mAttrs` 含 `sbrt=0.81666666`（计算 0.4 + 600/1440 = 0.8167）；
  - 系统亮度仍为 `102`、模式仍 `0`（未写系统亮度）；松手 UP 后 1.1s `tvGestureHint=GONE`；
  - 截图：[56-v1.9-brightness-hint.png](screenshots/56-v1.9-brightness-hint.png)。
- **音量手势（右半区）**：
  - 输入 `motionevent DOWN (810,1400) -> MOVE (810,800)`；
  - 提示 `text="音量 73%"`；`cmd media_session volume --stream 3 --get` 从 `5` 变为 `volume is 11 in range [0..15]`（11/15≈73%）；系统亮度仍 `102`；
  - 松手后 1.1s `tvGestureHint=GONE`，播放页内音量保持 11；
  - 截图：[57-v1.9-volume-hint.png](screenshots/57-v1.9-volume-hint.png)。
- **横向滑动/点击/锁屏**：
  - 水平滑动 `(300,1200)->(800,1210)`：`tvGestureHint=GONE`，音量仍 11、系统亮度仍 102，无提示/无调节；
  - 单击：`bottomBar` GFE→VFE→GFE（原点击切换控制区行为保持）；
  - 锁屏后 `lockOverlay=VFE`、`btnUnlock=GFED`；在锁定遮罩上执行左/右半区上滑：`tvGestureHint=GONE`、音量仍 11、系统亮度仍 102；点击解锁流程与 2 秒规则正常。
- **返回退出恢复**：
  - 播放页内音量 11 时按系统返回：`topResumedActivity=com.feiniu.player/.BrowseActivity`；
  - 退出后：`cmd media_session volume --stream 3 --get` → `volume is 5 in range [0..15]`（恢复进入前 5/15）；`screen_brightness=102`、`screen_brightness_mode=0`（与进入前一致）；
  - 下拉系统通知/音量面板（`cmd statusbar expand-settings`）截图显示媒体音量滑块回到 5/15 原位置：[58-v1.9-restored-system-volume.png](screenshots/58-v1.9-restored-system-volume.png)；退出后页面：[59-v1.9-after-exit-list.png](screenshots/59-v1.9-after-exit-list.png)。
- **HOME 退后台恢复（onPause/onStop）**：
  - 重新进入播放页，右半区上滑把音量从 5 调到 10（实测 `volume is 10 in range [0..15]`）；
  - 按 HOME 后 `topResumedActivity=NexusLauncherActivity`，音量立即恢复为 `5/15`，`screen_brightness=102`；
  - 返回应用仍在 `PlayerActivity`，音量保持 5；再按返回退出到 `BrowseActivity`，音量仍 5。
- **最终 clean build 冒烟（debug APK）**：
  - 安装最终 debug APK 后重开 H2：亮度手势提示 `text="亮度 82%"`、松手 `tvGestureHint=GONE`；音量手势提示 `text="音量 73%"`、音量 5→11、松手提示 GONE；返回退出 `volume=5`、`screen_brightness=102`、`mode=0`。
- **单元测试**：`GesturePolicyTest` 3 项（方向/半区判定、亮度 0..1 钳制与百分比、音量 0..max 钳制与百分比）通过；连同原 10 项共 13 项全部通过（`docs/v1.9_gesture_timing.txt` 记录完整数据）。

### 4. 回归验证

- 锁屏：初始纯视频（无锁图标/文字/标题栏/控制区/进度条/系统栏），单击只显示居中解锁按钮并约 2 秒隐藏，两步解锁、锁定期间返回键拦截与手势禁用均通过（`lockOverlay` 拦截全部触摸，锁屏上滑无提示/无亮度音量变化）。
- 控制栏：竖屏/横屏进度条置底、按钮排在上、底部安全区；单击显示/再次单击隐藏/2 秒自动隐藏/操作重置计时逻辑未改动，单击回归 GFE→VFE→GFE。
- 上一个/下一个队列、进度续播/已播标记、收藏同步/取消确认、全屏、横竖屏、记住密码、播放链接过期静默恢复等既有代码未改动；模拟器上播放、退出返回、锁屏解锁与手势测试过程中均正常，无 FATAL。
- 已知非本轮改动项的验证范围不变（详见 v1.8.0 历史记录）。

### 5. 最终安装与未完成项（如实记录）

- **模拟器**：最终 clean build 的 debug 测试 APK 覆盖安装成功，`versionName=1.9.0` / `versionCode=10`，手势、退出恢复与回归实测均基于最终构建完成。
- **一加 13（`3B15C7000RA00000`）**：
  - 首次尝试安装时 USB 曾断开（`adb: device '3B15C7000RA00000' not found`）；后续重试时 `adb devices -l` 恢复显示 `3B15C7000RA00000 device usb:3-4 product:PJZ110 model:PJZ110 device:OP5D0DL1`，`lsusb` 可见 `22d9:2765 OPPO Electronics Corp. Oppo N1`；
  - 执行 `adb -s 3B15C7000RA00000 install -r ./app/build/outputs/apk/release/app-release.apk` 输出 `Performing Streamed Install` → **`Success`**；
  - 安装后核对：`dumpsys package com.feiniu.player` → **`versionCode=10`、`versionName=1.9.0`**，`lastUpdateTime=2026-12-29 16:06:39`（由机内同 release 证书的 v1.8.0 直接覆盖升级）；
  - 冷启动验证：`am force-stop` 后 `am start -W -n com.feiniu.player/.LoginActivity` → `Status: ok`、`LaunchState: COLD`、`Activity: com.feiniu.player/.MainActivity`、`TotalTime: 134`、`WaitTime: 136`；`topResumedActivity=com.feiniu.player/.MainActivity`，进程 `pid=31040`；logcat 检查 `FATAL EXCEPTION|Process: com.feiniu.player` 无输出；
  - 说明：一加 13 上完成的是 release APK 覆盖安装、版本核对与冷启动验证；手势亮度/音量与退出恢复的交互实测在 API 37 模拟器的同源码 debug 构建上完成（真机触屏手势灵敏度仍建议后续实际操作确认）。
- 未完成/风险：系统亮度恢复采用“只改窗口亮度 + 退出恢复窗口 override + 校验系统亮度值/模式”的方案，若设备无 `WRITE_SETTINGS` 且系统亮度被其它应用改动，应用无法强制写回（但自身不会永久改系统亮度）；手势在真实触屏上的灵敏度仍待真机复测（模拟器使用 motionevent/swipe 已验证功能逻辑）。

## v1.8.0（历史记录：包含 v1.7.0 四项功能 + 播放「重新连接」修复）

### 1. 构建产物与版本区分

- APK：`./app/build/outputs/apk/debug/app-debug.apk`
- 大小：`9,347,838` 字节（约 8.92 MiB）
- SHA-256：`2ad3e282f9d3116efe56ff2e98e679e923c2a88cfe40732d606fb57218d84fc0`
- 包名：`com.feiniu.player`
- 版本：`versionName=1.8.0`，`versionCode=9`（前次 v1.7.0 功能构建为 `1.7.0` / `versionCode=8`，更早 `1.6.0` / `versionCode=7`、`1.5.0` / `versionCode=6`、`1.4.0` / `versionCode=5`）
- 构建：`./gradlew --no-daemon clean` 后执行 `bash scripts/build.sh`；`BUILD SUCCESSFUL in 15s`，`33 actionable tasks: 33 executed`
- 单元测试：3 个测试类共 `10` 项全部通过：`ApiClientTest 3`、`PlaybackPolicyTest 4`、`PlaybackRecoveryPolicyTest 3`（`failures="0" errors="0"`）
- 签名校验：`apksigner` 显示 `Verifies`，v2 签名通过；证书 `CN=Android Debug`
- 日志：`docs/build_output.txt`、`docs/unit_test_output.txt`、`docs/apk_info.txt`；v1.7 时序：`docs/v1.7_timing.txt`；v1.8 恢复：`docs/v1.8_playback_recovery.txt`、`docs/v1.8_baseline_playback.log`、`docs/v1.8_outage_4s.txt`、`docs/v1.8_outage_12s.txt`、`docs/v1.8_outage_45s_410.txt`、`docs/v1.8_logcat_410_evidence.txt`

`aapt dump badging`：

```text
package: name='com.feiniu.player' versionCode='9' versionName='1.8.0' platformBuildVersionName='17' platformBuildVersionCode='37' compileSdkVersion='37' compileSdkVersionCodename='17'
sdkVersion:'24'
targetSdkVersion:'36'
application-label:'飞牛播放器'
launchable-activity: name='com.feiniu.player.LoginActivity'
```

安装与冷启动：见本节第 4 小节（构建后安装记录）。

### 2. 播放「重新连接」问题排查与修复（v1.8.0）

#### 根因定位
- App 源码中原本没有「重新连接」字样；用户看到的提示来自播放器错误/重试流程：
  - 旧版 `tryAutoRecover()` 对 410/403/404 链接过期会弹 Toast「播放地址已刷新，正在续播…」（最多 3 次），可用户感知为“重新连接/重连提示”；
  - 旧版只把 `ERROR_CODE_IO_BAD_HTTP_STATUS` 且响应码 410/403/404 当作可恢复错误；网络超时、连接重置、HTTP 5xx、JSON 鉴权/清单解析错误会直接进入 `onPlayerError` 并显示错误遮罩（“网络连接失败，请检查网络后重试”/“播放地址已过期或服务器拒绝访问（HTTP 错误）”）中断观看；
  - 旧版 `onPositionDiscontinuity` 在每次 seek 时若链接解析已超过 30 秒（`STALE_LINK_MS`）就主动 `player.stop()` 并重载链接，造成正常拖动进度条也被中断重连；
  - 旧版 `DefaultHttpDataSource` 在启动时固定写入初始 token，token 过期后无法续期；播放链接 API 返回会话失效时直接 `SessionManager.expire` 跳登录；
  - 旧版 `onStart` 在后台期间出现播放错误后会停留在错误遮罩，不会自动恢复。
- 服务端实测：`POST /v/api/v1/play/play` 返回 HLS 链接 `/v/media/<32位会话hash>/preset.m3u8`，每次调用生成新 hash；链接/转码会话运行一段时间后返回 HTTP 410（本次原始链接创建后约 5 分 31 秒出现 410）。
- logcat 证据（`docs/v1.8_logcat_410_evidence.txt`）：
  - `14:48:37.765 ExoPlayerImplInternal: Playback error ... Caused by: HttpDataSource$InvalidResponseCodeException: Response code: 410 ... HlsMediaChunk.prepareExtraction`
  - `14:49:40.564` 再次出现 410；两次事件期间 `errorBox` 始终 `GONE`，logcat 无「播放地址已刷新」「自动重连失败」「网络连接失败」等提示，保存进度继续从 485427ms 增长到 508943ms。
- 结论：正常播放几分钟后 HLS 转码链接过期（HTTP 410）是「播放一会就出现重新连接」的直接根因；网络抖动/切网导致的超时/连接重置是次要原因，旧版会直接弹错误遮罩中断。新版对这些场景均静默刷新播放地址并从原进度续播。

#### 改动点
- 新增 `PlaybackRecoveryPolicy`：自动重试 5 次，延迟 400/1000/2000/4000/6000ms；连续正常播放 5 秒后重置重试预算；新增 3 项单元测试覆盖退避序列、次数上限、重置阈值。
- `PlayerActivity.onPlayerError()`：除解码类错误外，统一进入 `scheduleAutoRecover()` 静默恢复（覆盖 HTTP 4xx/5xx、410/403/404 链接过期、网络超时/连接重置、返回 JSON 的鉴权/清单解析失败等）。
- 自动恢复期间只显示加载进度圈，不弹 Toast、不显示错误遮罩；`loadPlayback()` 刷新播放链接成功后从错误前位置 `recoveryPositionMs` 续播；若刷新链接 API 也失败，`continueAutoRecoverAfterApiFailure()` 在剩余次数内继续退避重试；仅全部重试耗尽后才显示 `errorBox`（文案含「自动重连失败，可点击下方重试图标重试。」，`btnRetry` contentDescription 改为「重新连接」）并允许手动重试。
- 删除 `onPositionDiscontinuity` 中按 30 秒链接年龄主动重载的逻辑，正常 seek 不再触发无意义重连；仅在真正播放器错误时刷新。
- `DefaultHttpDataSource.Factory` 超时提升为 connect 20s / read 45s，并通过 `updateHttpHeaders()` 在 token 刷新后更新 Authorization 请求头。
- 新增 `trySilentRelogin()`：若用户开启了“记住密码”（`CredentialStore` Keystore AES-256-GCM 密文），播放链接请求遇到会话失效（code -2 / Auth Failed）时在后台静默重新登录、保存新 token、更新播放请求头并重试取链；未保存密码时沿用原有重新登录流程。
- 后台/息屏返回：`onStart()` 发现 `resumeOnStart` 且 `errorBox` 可见或播放器 `STATE_IDLE` 时，调用 `startSilentRecoveryOnResume()` 从当前/本地保存进度静默恢复播放；`onStop()` 清理待执行重试回调。

#### 实测证据（模拟器 Medium_Phone_API_37.0，1080×2400）
- **3 分钟连续播放基线**（`docs/v1.8_baseline_playback.log`）：14:43:20–14:46:24 每 3 秒采样 58 次，`errorBox` 始终 `GONE`、`progressPlayer` 始终 `GONE`，保存进度 `pos_46729...` 从 153375ms 稳定增长到 333288ms，无提示、无中断。
- **阻断本应用网络 4 秒**（`cmd connectivity set-chain3-enabled true` + `set-package-networking-enabled false com.feiniu.player`，`docs/v1.8_outage_4s.txt`）：14:47:14 阻断、14:47:19 恢复；缓冲期间播放继续，`errorBox` 始终 `GONE`，随后短暂进度圈后自动续播，pos 从 383044 继续增长到 395992，全程无 Toast/错误遮罩/重新连接文字。
- **阻断本应用网络 12 秒**（`docs/v1.8_outage_12s.txt`）：14:48:20 阻断、14:48:32 恢复；约 10 秒后缓冲耗尽，14:48:30–14:48:41 仅显示加载进度圈，`errorBox` 始终 `GONE`；14:48:42 自动恢复，pos 从 453278 续播到 454366。
- **长时阻断触发 HTTP 410 过期**（`docs/v1.8_outage_45s_410.txt` + `docs/v1.8_logcat_410_evidence.txt`）：14:48:53 阻断至 14:49:40；期间加载进度圈显示，`errorBox` 始终 `GONE`；14:48:37 与 14:49:40 logcat 记录到 HTTP 410，均由自动恢复静默刷新链接并续播（pos 从 485427 继续增长到 508943）；logcat 中无任何提示文本。
- **自动恢复失败才提示**：`loadPlayback` 失败时仅当 `continueAutoRecoverAfterApiFailure()` 返回 false（5 次重试耗尽）才显示 `errorBox`；自动恢复期间 `errorBox=GONE`（上述采样）。`btnRetry` 可点击重新取链续播（原有重试流程 + 恢复计数重置）。
- **单元测试**：新增 `PlaybackRecoveryPolicyTest` 3 项、`PlaybackPolicyTest` 4 项，连同 `ApiClientTest` 3 项共 10 项全部通过。

### 3. v1.7.0 四项功能实现与实测（已包含在 v1.8.0）

#### 需求 1：播放页控制区布局调整
- 实现：`activity_player.xml` 的 `bottomBar` 改为纵向容器：上排 `controlRow` 包含 7 个 evenly-weighted 48dp ImageButton（`btnPrev`、`btnPlayPause`、`btnNext`、`btnFavorite`、`btnRotate`、`btnFullscreen`、`btnLock`）；下排 `progressRow` 包含整宽 `SeekBar` 与右侧 `tvTime`。`setupBottomBarInsets()` 给 `bottomBar` 应用底部手势/导航安全区内边距。横竖屏使用同一布局，`bottomBar` `layout_gravity=bottom`。
- 实测 bounds（`docs/v1.7_timing.txt`）：
  - 竖屏：`bottomBar [0,2085][1080,2400]`、`controlRow [16,2090][1064,2216]`、`progressRow [16,2216][1064,2311]`、`seekBar [16,2216][905,2311]`、`tvTime [916,2245][1059,2281]`；底部安全区约 89px，进度条位于最下方一行、按钮在其上方，未被系统导航栏遮挡。
  - 横屏（2400×1080）：`bottomBar [0,765][2400,1080]`、`controlRow y 770..896`、`progressRow y 896..991`、`seekBar x 16..2225 y 896..991`、`tvTime x≈2236..2380 y 925..961`；同样保持进度条在最下、按钮在上，底部安全区约 89px。
- 截图：[46-v1.7-player-portrait-controls.png](screenshots/46-v1.7-player-portrait-controls.png)、[48-v1.7-player-landscape-controls.png](screenshots/48-v1.7-player-landscape-controls.png)、[47-v1.7-player-portrait-hidden.png](screenshots/47-v1.7-player-portrait-hidden.png)。

#### 需求 2：单击显示/再次单击隐藏 + 2 秒自动隐藏 + 锁屏不回归
- 实现：`playerTouchLayer` 单击在显示/隐藏间切换（隐藏 -> `showControls()`；显示 -> `hideControls()` 立即隐藏并取消计时）；`hideControls()` 清空 `controlsHandler` 回调并将 `bottomBar` 置为 `GONE`，按钮排与进度条整体不绘制；`showControls()` 重置 2 秒计时；点击控制按钮、按住/点按进度条（`onStartTrackingTouch` 暂停计时、`onStopTrackingTouch` 重置计时）、旋转、全屏、解锁均重置计时。`showControls()` 在 `locked` 时强制隐藏并返回；锁屏逻辑保持 v1.6 的无图标/无文字/无控制区/居中解锁按钮 2 秒隐藏/两步解锁。
- 实测：
  - idle `bottomBar=GFE`；tap1 `VFE`；tap2 `GFE`（再次单击立即隐藏）；tap3 `VFE` 后在 `t=1.67s` 仍 `VFE`、`t=1.93s` 变 `GFE`（约 2 秒自动隐藏）。
  - 点击暂停按钮重新计时：`tap at 14:29:29.964`，`t=1.98s` 仍 `VFE`、`t=2.19s` `GFE`；暂停后 `btnPlayPause content-desc="播放"`、`tvTime="02:01/1:47:15"`。
  - 按住进度条约 2 秒期间控制区保持可见；松手重置 2 秒并保存进度。
  - 锁屏回归：横屏/竖屏锁屏后 `topBar=G bottomBar=GFE lockOverlay=VFE btnUnlock=GFED`，uiautomator 查不到任何控制区/进度条/标题节点；单击只显示 `btnUnlock=VFED`，约 2 秒后 `GFED`；期间 `bottomBar` 全程 `GFE`；2 秒内再次点击解锁恢复 `topBar=V bottomBar=VFE`，约 2 秒后 `bottomBar=GFE`。截图：[49-v1.7-locked-initial-clean-video.png](screenshots/49-v1.7-locked-initial-clean-video.png)、[50-v1.7-locked-unlock-button.png](screenshots/50-v1.7-locked-unlock-button.png)。

#### 需求 3：上一个 / 下一个按钮与队列切换
- 实现：新增矢量图标 `ic_skip_previous` / `ic_skip_next` 与 `PlayQueueItem`；`PlayerActivity.createQueueIntent()` 传递队列与选中索引；`BrowseActivity.openPlayer()` 用当前已加载目录中的非浏览类可播放条目构建队列（跳过文件夹/剧集/季），`FavoritesActivity` 用当前收藏列表构建队列；`switchRelative()/switchToIndex()` 切换时保存旧条目进度、更新标题、重置并重新读取新条目收藏状态（`playbackGeneration`/`favoriteGeneration` 防止旧异步结果覆盖）、加载新条目本地进度并更新 `btnPrev/btnNext` 状态；首条 `enabled=false` alpha 0.35 contentDescription「没有上一个」，末条「没有下一个」；同时 `applyLockState()` 在锁定时继续禁用所有导航按钮。
- 实测：
  - 电影目录混合列表（文件夹/剧集/电影）打开“庇护之地”（队列只含可播放电影）：第 1 条 `btnPrev desc="没有上一个" enabled=false`、`btnNext enabled=true`；点击下一个 -> 标题 `H2`，`btnPrev enabled=true`、`btnFavorite desc="收藏"`、新视频从 0 开始（约 `00:05/1:50:42`）；点击上一个 -> 返回 `庇护之地` 并从本地保存位置续播（`02:14/1:47:15`）。
  - 剧集列表（8 集）打开最后一条“愤怒的德柱”：`btnNext desc="没有下一个" enabled=false`、`btnPrev enabled=true`；点击禁用的下一个不切换、不崩溃，仍在 `PlayerActivity` 且标题不变；点击上一个切换到“五毒教传说”，两个按钮均启用。
  - 收藏列表（当前账号 24 项）打开 `1267688.mp4`：`btnPrev desc="没有上一个" enabled=false`、`btnNext enabled=true`、`btnFavorite desc="取消收藏"`；点击下一个切换到 `1268139.mp4`，标题与收藏状态同步。
- 说明：队列以进入播放页时已加载的目录/收藏列表为准；若目录采用分页，末条边界为当前已加载的最后一条。

#### 需求 4：播放进度记忆与已播标记
- 规则（`PlaybackPolicy`）：
  - **已播阈值**：保存的播放位置达到 **5 秒**（`WATCHED_THRESHOLD_MS=5000`）才标记 `watched_<guid>=true`；仅打开视频/播放不足 5 秒不标记。
  - **续播与结尾**：保存位置 `>0` 且在时长范围内，若剩余时间 `<=10 秒` 或进度 `>=95%` 或已播完，则下次从头播放；否则从保存位置续播。播放结束 `STATE_ENDED` 时调用 `markFinished()` 将位置清零并保留已播标记。
  - **保存时机**：暂停、`onPause/onStop/onDestroy`、切换上/下一个、拖动进度条松手、应用退后台（HOME）、播放中约每 1 秒定时保存；`PlaybackStore` 使用私有 `SharedPreferences("feiniu_playback")` + `commit()` 持久化。
- 列表标记：`MediaAdapter`（目录/剧集/电影条目 `item_media.xml`）与 `FavoriteAdapter`（收藏列表 `item_favorite.xml`）均增加绿色 `tvWatchedBadge`「✓ 已播放」；`BrowseActivity.onResume()` 与 `FavoritesActivity.onResume()` 触发刷新；`PlaybackStore.isWatched()` 读取本地持久化状态，重启保留。
- 实测：
  - 新视频 H2 从 0 开始播放，数秒后 `pos_f9e817...=5124`；本地保存位置优先于服务端续播点：庇护之地本地保存约 2:02（服务端返回 01:49），重新打开显示 `02:05/1:47:15`；切到 H2 后切回庇护之地显示 `02:14/1:47:15`。
  - 切换保存：切到 H2 前保存 `pos_46729...=130760`；H2 本地进度独立保存。
  - 近结尾重置：五毒教传说 `dur=1545925ms`，拖到接近结尾保存 `pos_dfefa...=1544379`（剩余约 1.5 秒）；退出再打开从 0 开始，约 4.5 秒后 `pos_dfefa...=6171`，已播标记保持。
  - 5 秒阈值实测：打开“鹊刀门中计”约 2.5 秒退出，prefs 写入 `pos_de5c...=2558`/`dur=1590125`，但没有 `watched_de5c...` 键，列表无“✓ 已播放”；重新打开播放到 `6391ms` 后写入 `watched_de5c...=true`，列表出现“✓ 已播放”。
  - 后台保存：播放中 HOME 后 `pos_f9e817...` 从 49299 增至 51661；返回应用继续播放。
  - 强杀重启持久化：`am force-stop` 后重启，电影列表“庇护之地”“H2”仍显示“✓ 已播放”；打开 H2 后从保存的 9086ms 继续，4.5 秒后 `pos_f9e817...=11051`。
  - 收藏列表：播放 `1267688.mp4` 与 `1268139.mp4` 后返回收藏列表，两项均显示“✓ 已播放”，重启保留。
- 截图：[51-v1.7-list-watched-badges.png](screenshots/51-v1.7-list-watched-badges.png)、[52-v1.7-favorites-watched-badges.png](screenshots/52-v1.7-favorites-watched-badges.png)、[53-v1.7-episodes-watched-badges.png](screenshots/53-v1.7-episodes-watched-badges.png)、[54-v1.7-progress-resumed.png](screenshots/54-v1.7-progress-resumed.png)。

#### 回归验证（v1.7.0 实测）
- 全屏切换：竖屏进入全屏 `topBar=G`，退出 `topBar=V`；横竖屏布局/安全区正常。
- 收藏取消确认：收藏列表点击取消收藏弹出「取消收藏 / 确定取消收藏「1267688.mp4」吗？/ 取消 / 确定」，点击取消后仍为 24 项；收藏列表/目录浏览/登录态正常。
- 锁屏/解锁、2 秒自动隐藏、横竖屏切换保持正常（见上）。

### 4. 最终安装与冷启动

- 模拟器（`emulator-5556`）：最终 clean build APK 覆盖安装 `Success`，`dumpsys package` 显示 `versionCode=9` / `versionName=1.8.0`；冷启动 `am start -W -n com.feiniu.player/.LoginActivity` 返回 `Status: ok`、`LaunchState: COLD`、`Activity: com.feiniu.player/.MainActivity`、`TotalTime: 835`；进程存活 `pid=7434`，logcat 无 FATAL。安装后再次进入 `庇护之地`/`H2` 播放冒烟：`errorBox=G`、`progressPlayer=G`，`bottomBar` 约 2 秒后 `GFE`，`H2` 本地进度 62040ms→68095ms 持续推进，说明最终构建可正常播放；截图 [55-v1.8-final-playback.png](screenshots/55-v1.8-final-playback.png)。
- 一加 13（`3B15C7000RA00000`）：本轮构建/验证期间多次执行 `adb devices -l` 仅列出模拟器 `emulator-5556`，一加 13 未通过 USB 连接（不在 `device` 状态），因此**未能在本轮对一加 13 覆盖安装和实测 v1.8.0**；上一轮 v1.7.0 的安装命令也因会话中断未完成。此项作为未完成/风险明确记录，未声称一加 13 已通过 v1.8.0 验证。
- 风险/限制：
  - 模拟器使用防火墙阻断本应用网络模拟了 4s/12s/45s 断网及真实 HTTP 410 链接过期；真机弱网/切网/后台息屏场景尚未在本轮真机复测；
  - 未开启“记住密码”时 token 失效仍会按既有逻辑要求重新登录（无法静默续期）；开启后才会静默重登录；
  - 自动恢复全部失败后的错误遮罩+重试按钮代码路径已实现并保留，但本次网络阻断下 ExoPlayer 多次超时/重试期间均在恢复成功前未走到 5 次耗尽提示（仅通过单元测试与代码路径确认），未观察到最终失败提示的真实设备截图。

## v1.6.0（历史记录）

> 本次调整：锁屏初始画面不再显示锁图标/遮罩/文字，仅保留纯视频画面（同时隐藏标题栏、底部控制栏与系统栏）；仅单击锁屏画面时显示中央解锁按钮，2 秒无操作自动隐藏回初始状态。v1.5.0 及更早的两步解锁、命令无文字、锁屏不显示控制栏、控制栏 2 秒自动隐藏等功能保持不变。

### 1. 构建产物与版本区分

- APK：`./app/build/outputs/apk/debug/app-debug.apk`
- 大小：`9,339,173` 字节（约 8.91 MiB）
- SHA-256：`65eef9ab050eeacbbd4f5e4b381245a4e755eae4d1123283356fb94a4825a5d0`
- 包名：`com.feiniu.player`
- 版本：`versionName=1.6.0`，`versionCode=7`（前次为 `1.5.0` / `versionCode=6`，更早 `1.4.0` / `versionCode=5`、`1.3.0` / `versionCode=4`、`1.2.0` / `versionCode=3`、`1.1.0` / `versionCode=2`）
- 构建：`./gradlew --no-daemon clean` 后执行 `bash scripts/build.sh`；`BUILD SUCCESSFUL in 15s`，`33 actionable tasks: 33 executed`
- 单元测试：`tests="3" skipped="0" failures="0" errors="0"`（`BUILD SUCCESSFUL`）
- 签名校验：`apksigner` 显示 `Verifies`，v2 签名通过；证书 `CN=Android Debug`
- 完整日志：`docs/build_output.txt`、`docs/unit_test_output.txt`、`docs/apk_info.txt`；时序日志：`docs/v1.6_timing.txt`

`aapt dump badging`：

```text
package: name='com.feiniu.player' versionCode='7' versionName='1.6.0' platformBuildVersionName='17' platformBuildVersionCode='37' compileSdkVersion='37' compileSdkVersionCodename='17'
sdkVersion:'24'
targetSdkVersion:'36'
application-label:'飞牛播放器'
launchable-activity: name='com.feiniu.player.LoginActivity'
```

安装与冷启动：
- 模拟器：覆盖安装 `Success`，`versionCode=7` / `versionName=1.6.0`；冷启动 `LoginActivity` `Status: ok`、`LaunchState: COLD`、`TotalTime: 717`，进入 `MainActivity`，pid `4604`，logcat 无 FATAL。
- 一加 13（`3B15C7000RA00000`，USB 为 `device`）：覆盖安装 `Success`，`versionCode=7` / `versionName=1.6.0`，`lastUpdateTime=2026-12-28 17:36:54`；冷启动 `am start -W -n com.feiniu.player/.LoginActivity` 返回 `Status: ok`、`LaunchState: COLD`、`Activity: com.feiniu.player/.MainActivity`、`TotalTime: 416`，pid `29073`，logcat 无 FATAL。

### 2. 锁屏初始完全干净（无锁图标/无遮罩/无文字/无控制栏）

实现位置：
- `activity_player.xml` 的 `lockOverlay`：移除 `#66000000` 半透明背景、移除 `LinearLayout` 与其中白色锁图标 `ImageView`，改为全屏透明可点击的 `FrameLayout`，唯一子视图是初始 `visibility="gone"`、居中 `layout_gravity="center"` 的粉色圆形解锁按钮 `btnUnlock`（`ic_lock_open` 白色图标、`contentDescription="解锁"`）。
- `PlayerActivity.java`：
  - 锁定时 `lockPlayer()` 调用 `applyPlayerUi()`（`locked` 为真时隐藏 `topBar` 与系统状态栏/导航栏）和 `applyLockState()`（`lockOverlay` 显示、`topBar`/`bottomBar` 隐藏）；因此竖屏/横屏锁屏初始都只显示视频画面。
  - 解锁时 `unlockPlayer()` 先调用 `applyPlayerUi()` 按全屏/横竖屏状态恢复 `topBar` 与系统栏，再 `showControls()` 恢复底部控制栏并开始 2 秒计时。
  - 锁屏期间无任何提示文字；`bottomBar` 始终 `GONE`；遮罩拦截全部触摸，返回键仍被拦截并显示解锁按钮。

实测（最终构建）：
- 点击锁屏后 flags：`topBar=G`、`bottomBar=GFE`、`lockOverlay=VFE`、`btnUnlock=GFED`。
- 锁定后 `uiautomator dump` 的 `text="..."` 节点数量为 **0**；`lockOverlay` 视图树下只有 `btnUnlock`（初始 `GFED`、`0,0-0,0`），没有锁图标或文字子视图。
- 截屏 [44-v1.6-locked-initial-clean-video.png](screenshots/44-v1.6-locked-initial-clean-video.png)：仅视频画面，无锁图标、无文字、无状态栏/导航栏、无标题栏、无底部控制栏。

### 3. 单击显示解锁按钮，2 秒无操作自动隐藏

实现位置：
- `revealUnlock()`：仅显示居中的 `btnUnlock` 并调用 `resetUnlockHideTimer()` 启动 2 秒计时；不显示任何其它图标或文字，也不显示底部控制栏。
- `resetUnlockButtonAfterTimeout()`：`UNLOCK_AUTO_HIDE_MS=2000L` 到时后再次隐藏 `btnUnlock`，回到完全干净的初始锁屏画面；再次单击屏幕可重新显示。
- 两步解锁保持不变：第一次单击只显示解锁按钮；2 秒内再次点击解锁按钮才调用 `unlockPlayer()`。

实测（`docs/v1.6_timing.txt`）：
- 单击锁屏（`tap_reveal at 17:35:46.225`）后：`topBar=G bottomBar=GFE` 全程不变，`btnUnlock` 在 `t=0.55…1.93s` 为 `VFED`（可见），`t=2.12s` 起变为 `GFED`（约 2 秒自动隐藏）；超时后恢复 `topBar=G bottomBar=GFE lockOverlay=VFE btnUnlock=GFED` 的纯视频初始状态。
- 截屏 [45-v1.6-locked-unlock-button.png](screenshots/45-v1.6-locked-unlock-button.png)：仅视频画面 + 中央粉色圆形解锁按钮（白色开锁图标），无锁图标、无文字、无底部控制栏、无系统栏。
- 超时后再次单击屏幕可重新显示（`btnUnlock=VFED`）；在 2 秒内再次点击屏幕中央解锁按钮：解锁后立即 `topBar=V`、`bottomBar=VFE`、`lockOverlay=GFE`、`btnUnlock=GFED`（标题栏/系统栏/底部控制栏恢复）；2.5 秒后 `bottomBar=GFE`（恢复后按 2 秒计时自动隐藏）。
- 锁屏期间返回键仍停留在 `PlayerActivity`，不会退出；锁屏期间触摸仍被遮罩拦截、播放器控件不可操作、视频继续播放（沿用 v1.3.0–v1.5.0 已验证逻辑）。

### 4. 控制栏 2 秒自动隐藏回归

- `CONTROLS_AUTO_HIDE_MS=2000L` 保持不变；单击屏幕只显示控制栏不触发播放/暂停；点击控制栏按钮/拖动进度条/横竖屏切换/全屏切换/解锁后重新计时 2 秒；锁屏时强制隐藏且 `showControls()` 在锁定时直接返回。
- v1.6.0 复测（`tap_show_controls at 17:35:57.539`）：`bottomBar` 在 `t=0.21…2.01s` 为 `VFE`，`t=2.21s` 为 `GFE`（约 2 秒自动隐藏）。
- 锁屏激活瞬间控制栏 `GFE`、整个锁屏期间保持不变，解锁后才恢复 `VFE` 并按 2 秒计时隐藏。
- 既有全屏、横竖屏切换、收藏同步（19 项）、取消收藏确认、记住密码等逻辑本次未修改，保持既有行为。

---

## v1.5.0（历史记录）

> 本次调整：移除锁屏遮罩全部提示文字；锁屏激活瞬间立即隐藏底部控制栏且锁屏期间不再显示；控制栏与解锁按钮倒计时统一改为 2 秒。v1.4.0 及更早的其余功能保持不变。

### 1. 构建产物与版本区分

- APK：`./app/build/outputs/apk/debug/app-debug.apk`
- 大小：`9,339,233` 字节（约 8.91 MiB）
- SHA-256：`b635d0ab2ac4a702a74c564abc5437dd8d587999b887df537790e349e66c5cc9`
- 包名：`com.feiniu.player`
- 版本：`versionName=1.5.0`，`versionCode=6`（前次为 `1.4.0` / `versionCode=5`，更早 `1.3.0` / `versionCode=4`、`1.2.0` / `versionCode=3`、`1.1.0` / `versionCode=2`）
- 构建：`./gradlew --no-daemon clean` 后执行 `bash scripts/build.sh`；`BUILD SUCCESSFUL in 16s`，`33 actionable tasks: 33 executed`
- 单元测试：`tests="3" skipped="0" failures="0" errors="0"`（`BUILD SUCCESSFUL`）
- 签名校验：`apksigner` 显示 `Verifies`，v2 签名通过；证书 `CN=Android Debug`
- 完整日志：`docs/build_output.txt`、`docs/unit_test_output.txt`、`docs/apk_info.txt`；时序日志：`docs/v1.5_timing.txt`

`aapt dump badging`：

```text
package: name='com.feiniu.player' versionCode='6' versionName='1.5.0' platformBuildVersionName='17' platformBuildVersionCode='37' compileSdkVersion='37' compileSdkVersionCodename='17'
sdkVersion:'24'
targetSdkVersion:'36'
application-label:'飞牛播放器'
launchable-activity: name='com.feiniu.player.LoginActivity'
```

安装与冷启动：
- 模拟器：覆盖安装 `Success`，`versionCode=6` / `versionName=1.5.0`；冷启动 `LoginActivity` `Status: ok`、`LaunchState: COLD`、`TotalTime: 770`，进入 `MainActivity`，pid `4788`，logcat 无 FATAL。
- 一加 13（`3B15C7000RA00000`，当时 USB 为 `device`）：覆盖安装 `Success`，`versionCode=6` / `versionName=1.5.0`，`lastUpdateTime=2026-12-28 17:30:46`；冷启动 `am start -W -n com.feiniu.player/.LoginActivity` 返回 `Status: ok`、`LaunchState: COLD`、`Activity: com.feiniu.player/.MainActivity`、`TotalTime: 310`，pid `24442`，logcat 无 FATAL（随后用户操作进入 `BrowseActivity`）。

### 2. 移除锁屏提示文字

实现位置：
- `activity_player.xml` 的 `lockOverlay`：删除「屏幕已锁定」与 `tvLockSubtitle`（「点击屏幕显示解锁按钮」/「再次点击解锁按钮」）两个 `TextView`，仅保留居中的白色锁图标与初始隐藏的粉色圆形解锁按钮 `btnUnlock`（`contentDescription="解锁"`，图标白色开锁、粉色圆底）。
- `PlayerActivity.java`：删除 `tvLockSubtitle` 字段及相关 `setText` 调用；`lockPlayer()`、`revealUnlock()`、`resetUnlockButtonAfterTimeout()` 均不再设置任何文字提示。

实测：
- 锁定后立即执行 `uiautomator dump`，获取到的 `text` 节点为空（无任何「屏幕已锁定 / 点击屏幕显示解锁按钮 / 再次点击解锁按钮」文字）。
- 截图 [42-v1.5-locked-no-text-no-controls.png](screenshots/42-v1.5-locked-no-text-no-controls.png)：仅锁图标，无提示文字、无底部控制栏。
- 截图 [43-v1.5-locked-unlock-button.png](screenshots/43-v1.5-locked-unlock-button.png)：单击后仅显示锁图标 + 粉色圆形解锁按钮，无提示文字、无底部控制栏。

### 3. 锁屏时立即隐藏底部控制栏

实现位置：
- `PlayerActivity.lockPlayer()`：设置 `locked=true` 时立刻 `controlsVisible=false`、移除控制栏倒计时、`bottomBar.setVisibility(View.GONE)`；不再显示底部栏。
- `showControls()`：若 `locked` 为真则强制 `controlsVisible=false`、取消倒计时并保持 `bottomBar` 为 `GONE`，直接返回；因此任何锁屏状态下的单击屏幕（只会触发 `revealUnlock()`）都不会显示控制栏。
- `applyLockState()` / `applyPlayerUi()`：`locked` 为真时 `bottomBar` 始终为 `GONE`；解锁后 `unlockPlayer()` 才调用 `showControls()` 让底部栏重新出现并开始新的 2 秒计时。
- 锁屏期间播放/暂停、进度条、收藏、横竖屏、全屏、锁屏、返回、重试控件仍全部禁用，锁定遮罩拦截全部触摸，返回键仍被拦截并只显示解锁按钮；视频继续播放。

实测：
- 点击锁屏按钮后 `+0.18s` 通过 `dumpsys activity top` 检查：`bottomBar flags=GFE`、`lockOverlay flags=VFE`、`btnUnlock flags=GFED`，控制栏立即消失。
- 锁屏后执行慢速 `uiautomator dump`（约 2 秒）后再检查：`bottomBar` 仍为 `GFE`；单击屏幕显示解锁按钮的整个过程中 `bottomBar` 始终为 `GFE`（见下方时序日志 `bottomBar=GFE btnUnlock=VFED`）。
- 锁屏后按系统返回键：`topResumedActivity` 仍为 `.PlayerActivity`，`bottomBar=GFE`、`lockOverlay=VFE`、`btnUnlock=VFED`，未退出。
- 在 2 秒内点击解锁按钮后：`bottomBar=VFE`、`lockOverlay=GFE`、`btnUnlock=GFED`；2.5 秒后 `bottomBar=GFE`（恢复后按新 2 秒计时隐藏）。

### 4. 倒计时统一为 2 秒

实现位置：
- `PlayerActivity.java`：`CONTROLS_AUTO_HIDE_MS = 2000L`、`UNLOCK_AUTO_HIDE_MS = 2000L`。控制栏的显示/刷新逻辑与解锁按钮的两步解锁逻辑保持不变：单击屏幕只显示控制栏不触发播放/暂停；点击控制栏按钮或拖动进度条重新计时；横竖屏切换/全屏切换/解锁后重新计时；锁屏解锁按钮单击显示后 2 秒未点击自动隐藏并回到初始无按钮状态，再次单击可重新显示。

时序实测（`docs/v1.5_timing.txt`，用 `dumpsys activity top` 读取 `bottomBar`/`btnUnlock` 的 `V`/`G` 标志）：
- **竖屏控制栏**：单击屏幕显示后 `bottomBar` 在 `t=0.26…1.97s` 为 `VFE`，`t=2.22s` 为 `GFE`（约 2 秒自动隐藏）。
- **点击暂停按钮重新计时**：`tap_pause at 17:27:35.181`，`bottomBar` 在 `t=1.92s` 仍为 `VFE`，`t=2.14s` 为 `GFE`；暂停后 UI dump 显示 `btnPlayPause content-desc="播放"`、时间 `00:16/28:09`；暂停状态下单击屏幕只显示控制栏，仍为「播放」且时间保持 `00:16`；点击播放后恢复播放（截图显示暂停图标与 `00:33/28:09`）。
- **横屏控制栏**：旋转后（`rotate_tap at 17:28:16.442`）`bottomBar` 在 `t=1.58/1.79/2.02s` 为 `VFE`，`t=2.26s` 为 `GFE`（screencap 前置耗时约 1.2s，实际约 2 秒隐藏）。
- **解锁按钮**：单击屏幕（`tap_reveal at 17:28:33.696`）后 `btnUnlock` 在 `t=1.41…2.00s` 为 `VFED`（可见），`t=2.23s` 起为 `GFED`（GONE，约 2 秒自动隐藏），期间 `bottomBar` 始终为 `GFE`；超时后 `btnUnlock=GFED`、`lockOverlay=VFE`，再次单击屏幕可重新显示（`btnUnlock=VFED`），在 2 秒内点击解锁按钮成功解锁。
- 截图：
  - [40-v1.5-controls-hidden-portrait.png](screenshots/40-v1.5-controls-hidden-portrait.png)（控制栏 2 秒后隐藏）
  - [41-v1.5-controls-shown-portrait.png](screenshots/41-v1.5-controls-shown-portrait.png)（单击屏幕重新显示控制栏，播放未暂停）
  - [42-v1.5-locked-no-text-no-controls.png](screenshots/42-v1.5-locked-no-text-no-controls.png)（锁屏初始：仅锁图标，无文字、无底部控制栏）
  - [43-v1.5-locked-unlock-button.png](screenshots/43-v1.5-locked-unlock-button.png)（锁屏单击后：锁图标 + 粉色解锁按钮，无文字、无底部控制栏）

### 5. 回归验证

- **全屏**：竖屏点击全屏图标后 `topBar flags=G`，再次点击后 `topBar flags=V`，全屏切换正常。
- **横竖屏**：旋转到横屏 2400×1080、再旋回竖屏 1080×2400；2 秒控制栏规则在两种方向均生效。
- **收藏同步与取消确认**：独立 API `favorite/list total=19`；主页「我的收藏，共 19 项」；列表「共 19 个收藏 · 与飞牛账号同步」；点击列表项取消收藏弹出「取消收藏 / 确定取消收藏「1158204.mp4」吗？/ 取消 / 确定」，点取消后仍为 19 项。
- **锁屏两步解锁/返回拦截/视频续播**：单击只显示解锁按钮、2 秒内点击解锁才恢复；锁定期间返回键不退出；锁屏时控制栏不再出现；播放时间在锁屏期间继续推进（v1.3.0/v1.4.0 已验证的逻辑保持）。
- **构建/测试**：clean build `BUILD SUCCESSFUL in 16s`；单元测试 `tests="3" failures="0" errors="0"`；v2 签名校验通过。

---

## v1.4.0（历史记录）

> 本次新增：播放页底部控制栏 5 秒自动隐藏、单击屏幕重新显示（不改变播放/暂停）；锁屏状态下解锁按钮 3 秒自动隐藏并回到锁屏初始状态。v1.3.0 及更早的全屏、锁屏两步解锁、取消收藏确认、线上收藏同步、图标按钮、横竖屏、记住密码、目录浏览与视频播放均保持正常。

### 1. 构建产物与版本区分

- APK：`./app/build/outputs/apk/debug/app-debug.apk`
- 大小：`9,339,485` 字节（约 8.91 MiB）
- SHA-256：`fe4d02e48a3ea93ee8613902c9da03dca0458ba1697b974130df341607872db3`
- 包名：`com.feiniu.player`
- 版本：`versionName=1.4.0`，`versionCode=5`（前次为 `1.3.0` / `versionCode=4`，更早 `1.2.0` / `versionCode=3`、`1.1.0` / `versionCode=2`）
- 构建：`./gradlew --no-daemon clean` 后执行 `bash scripts/build.sh`；`BUILD SUCCESSFUL in 16s`，`33 actionable tasks: 33 executed`
- 单元测试：`tests="3" skipped="0" failures="0" errors="0"`（`BUILD SUCCESSFUL`）
- 签名校验：`apksigner` 显示 `Verifies`，v2 签名通过；证书 `CN=Android Debug`
- 完整日志：`docs/build_output.txt`、`docs/unit_test_output.txt`、`docs/apk_info.txt`；时序日志：`docs/v1.4_timing.txt`

`aapt dump badging`：

```text
package: name='com.feiniu.player' versionCode='5' versionName='1.4.0' platformBuildVersionName='17' platformBuildVersionCode='37' compileSdkVersion='37' compileSdkVersionCodename='17'
sdkVersion:'24'
targetSdkVersion:'36'
application-label:'飞牛播放器'
launchable-activity: name='com.feiniu.player.LoginActivity'
```

最终 APK 已覆盖安装到模拟器（`versionCode=5`、`versionName=1.4.0`；冷启动 `LoginActivity` `Status: ok`，`LaunchState: COLD`，`TotalTime: 809`，进入 `MainActivity`，pid `5394`，logcat 无 FATAL），并覆盖升级到 OnePlus 13（`versionCode=5`、`versionName=1.4.0`，`lastUpdateTime=2026-12-28 17:18:53`）。

### 2. 底部控制栏 5 秒自动隐藏与单击显示

实现位置：
- `activity_player.xml`：在 `PlayerView` 上方新增透明可点击的 `playerTouchLayer`（覆盖视频区域，位于顶栏/错误框/底部控制栏/锁屏遮罩之下）；`bottomBar` 设为可点击以刷新空白区域点击；`lockOverlay` 仍位于最上层。
- `PlayerActivity.java`：
  - 新增 `CONTROLS_AUTO_HIDE_MS=5000L`、`controlsHandler`、`controlsHideRunnable`、`controlsVisible`；`showControls()` 显示 `bottomBar` 并重置 5s 定时器；`hideControls()` 设为 `GONE`；`resetControlsHideTimer()` 在未锁定时重新 `postDelayed(..., 5000)`。
  - `playerTouchLayer` 单击只调用 `showControls()`，不调用播放/暂停，也不使用 `PlayerView` 自带控制器；播放/暂停、收藏、横竖屏、全屏、锁屏按钮以及进度条拖动开始/结束均调用 `showControls()` 刷新倒计时；`onStart`、`onConfigurationChanged`（横竖屏切换）、`toggleFullscreen`、收藏确认框关闭后恢复控制栏时重新计时。
  - 锁定时取消控制栏倒计时并保持 `bottomBar` 可见于遮罩下方（锁图标状态可见）；解锁后调用 `showControls()` 重新开始 5s 计时。
  - 控制栏隐藏/显示仅切换 `bottomBar` 可见性，不影响 ExoPlayer 播放状态；单击屏幕不会被映射为播放/暂停。

模拟器时序实测（`docs/v1.4_timing.txt`，用 `dumpsys activity top` 读取 `bottomBar` 可见性标志，`V`=VISIBLE、`G`=GONE）：
- **竖屏**：单击屏幕 `t0` 后，`bottomBar` 在 `t=0.44s…4.99s` 为 `VFE`，`t=5.40s` 为 `GFE`（5 秒自动隐藏）。
- **横屏**：单击屏幕 `t0` 后，`bottomBar` 在 `t=0.43s…4.86s` 为 `VFE`，`t=5.25s` 为 `GFE`；横屏同样生效。
- **控制栏按钮刷新计时**：点击播放/暂停按钮暂停（`btnPlayPause content-desc="播放"`，时间停在 `01:41/28:09`），从点击起 `bottomBar` 在 `t=4.85s` 仍为 `VFE`，`t=5.14s` 才 `GFE`（重新计算 5 秒）。
- **单击显示不误触播放/暂停**：播放中隐藏状态下单击屏幕，`btnPlayPause content-desc` 保持「暂停」，时间 `01:14 → 01:19` 继续推进；暂停且控制栏隐藏时单击屏幕，只显示控制栏，`btnPlayPause` 保持「播放」、时间保持 `01:41` 不变。
- 截图：
  - [35-v1.4-controls-hidden-portrait.png](screenshots/35-v1.4-controls-hidden-portrait.png)（竖屏 5 秒后底部控制栏隐藏）
  - [36-v1.4-controls-shown-portrait.png](screenshots/36-v1.4-controls-shown-portrait.png)（单击屏幕后控制栏重新显示，播放未暂停）

### 3. 锁屏解锁按钮 3 秒自动隐藏

实现位置：
- `PlayerActivity.java`：新增 `UNLOCK_AUTO_HIDE_MS=3000L`、`lockHandler`、`unlockHideRunnable`、`resetUnlockHideTimer()`、`resetUnlockButtonAfterTimeout()`。
- `revealUnlock()`（单击锁屏遮罩）：显示 `btnUnlock`、提示改为「再次点击解锁按钮」，并重置 3s 定时器；若 3 秒内未点击解锁按钮，`resetUnlockButtonAfterTimeout()` 隐藏 `btnUnlock`、提示恢复为「点击屏幕显示解锁按钮」，回到锁屏初始状态。再次单击屏幕可重新显示解锁按钮并重新开始 3 秒计时。
- 解锁仍为两步：单击只显示解锁按钮，不解锁；再次点击 `btnUnlock` 才调用 `unlockPlayer()`。锁定期间遮罩拦截全部触摸、所有控件 `enabled=false`、返回键被拦截并显示解锁按钮、视频继续播放；解锁后控件恢复并重新开始控制栏 5 秒计时。
- `lockPlayer()`/`unlockPlayer()`/`onStart`/`onStop`/`onDestroy` 负责取消或恢复 `unlockHideRunnable`，避免后台/退出后残留定时器。

模拟器时序实测（横屏全屏锁屏）：
- `tap_reveal at 17:15:48.512`：`btnUnlock` 在 `t=0.37s…2.86s` 为 `VFED`（可见），`t=3.24s` 起为 `GFED`（GONE，3 秒自动隐藏）；超时后 UI dump：`tvLockSubtitle="点击屏幕显示解锁按钮"`，`btnUnlock` 节点不存在（回到初始状态）。
- 锁屏视频继续播放：锁定期间时间从 `02:19` 推进到 `02:37`、`02:43`；`btnPlayPause` 等控件 `enabled=false`、`btnLock content-desc="已锁定"`。
- 超时后再次单击屏幕：`btnUnlock flags=VFED`（重新显示），随后在 3 秒内点击解锁按钮 `(1200,726)`：`lockOverlay flags=GFE`、`btnUnlock flags=GFED`，`btnPlayPause enabled=true`（「暂停」）、`btnLock content-desc="锁定屏幕"`、时间继续推进到 `02:56/28:09`。
- 截图：
  - [37-v1.4-lock-timeout-back-to-initial.png](screenshots/37-v1.4-lock-timeout-back-to-initial.png)（解锁按钮 3 秒自动隐藏后：无解锁按钮，提示「点击屏幕显示解锁按钮」）
  - [38-v1.4-lock-unlock-reveal.png](screenshots/38-v1.4-lock-unlock-reveal.png)（单击屏幕后显示白色开锁圆形解锁按钮，提示「再次点击解锁按钮」）

### 4. 回归验证

- **全屏/横竖屏**：横屏下控制栏显示后点击全屏图标 `content-desc` 在「退出全屏/进入全屏」间切换；旋转回竖屏后截图 1080×2400；底部控制栏在竖屏 `[0,2158][1080,2400]`、横屏 `[0,838][2400,1080]`，仍贴底并避开系统栏/手势区。
- **锁屏两步解锁/返回拦截**：锁定后返回键仍停留在 `PlayerActivity` 并显示解锁按钮；3s 超时后再次单击可重新显示，两步解锁正常。
- **收藏同步与取消确认**：独立 API `favorite/list total=19`；主页徽章「我的收藏，共 19 项」；我的收藏列表「共 19 个收藏 · 与飞牛账号同步」；点击列表项取消收藏图标弹出「取消收藏 / 确定取消收藏「1158204.mp4」吗？/ 取消 / 确定」，点取消后仍为 19 项（未误删）。
- **记住密码**：退出后用密码登录并勾选记住密码 → `feiniu_credentials.xml` 含 `remember=true` 与加密 `password_iv/password_cipher`；退出后登录页自动填充 8 个圆点且勾选，清除图标可见；点击清除图标后密码框清空、取消勾选、`feiniu_credentials.xml` 变为空 `<map />`。图标登录/清除流程正常。
- **目录浏览与视频播放**：电影 → 鹊刀门传奇 → 返老还童记正常进入与播放，时间正常推进、进度条可拖动；底部栏 5 个图标按钮（含全屏/锁屏）齐全。

---

## v1.3.0（历史记录）

> 本次新增：播放页底部控制栏增加全屏（沉浸式）按钮与锁屏按钮；v1.2.0 及更早的取消收藏确认、线上收藏同步、全部图标按钮、横竖屏切换、记住密码、底部固定控制栏、目录浏览与视频播放功能保持不变。

### 1. 构建产物与版本区分

- APK：`./app/build/outputs/apk/debug/app-debug.apk`
- 大小：`9,338,149` 字节（约 8.91 MiB）
- SHA-256：`dca13276d38264a9be4e79a377ad630a60e825b41537d715465d3111d32a3ed8`
- 包名：`com.feiniu.player`
- 版本：`versionName=1.3.0`，`versionCode=4`（前次为 `1.2.0` / `versionCode=3`，前前次 `1.1.0` / `versionCode=2`）
- 构建：`./gradlew --no-daemon clean` 后执行 `bash scripts/build.sh`；`BUILD SUCCESSFUL in 40s`，`33 actionable tasks: 33 executed`
- 单元测试：`tests="3" skipped="0" failures="0" errors="0"`（`BUILD SUCCESSFUL`）
- 签名校验：`apksigner` 显示 `Verifies`，v2 签名通过；证书 `CN=Android Debug`
- 完整日志：`docs/build_output.txt`、`docs/unit_test_output.txt`、`docs/apk_info.txt`

`aapt dump badging`：

```text
package: name='com.feiniu.player' versionCode='4' versionName='1.3.0' platformBuildVersionName='17' platformBuildVersionCode='37' compileSdkVersion='37' compileSdkVersionCodename='17'
sdkVersion:'24'
targetSdkVersion:'36'
application-label:'飞牛播放器'
launchable-activity: name='com.feiniu.player.LoginActivity'
```

最终 APK 已覆盖安装到模拟器（`versionCode=4`、`versionName=1.3.0`，冷启动 `LoginActivity` `Status: ok`，`TotalTime: 687`，进入 `MainActivity`，pid 存活，logcat 无 FATAL），并覆盖升级到 OnePlus 13（`versionCode=4`、`versionName=1.3.0`，`lastUpdateTime=2026-12-28 17:08:02`）。

### 2. 全屏按钮（沉浸式）

实现位置：
- `activity_player.xml`：底部控制栏新增 `btnFullscreen`（48dp `ImageButton`，`ic_fullscreen`/`ic_fullscreen_exit` 矢量图标，无文字，`contentDescription` 在「进入全屏/退出全屏」之间切换）。
- `PlayerActivity.java`：新增 `fullscreen` 状态、`toggleFullscreen()` 与 `applyPlayerUi()`；`applyPlayerUi()` 在全屏时隐藏 `topBar` 与系统状态栏/导航栏（`WindowInsetsControllerCompat.hide(systemBars)` + 边缘滑动临时显示），退出全屏时 `show(systemBars)`；横竖屏均可用。横屏默认保持原有全屏行为（`onConfigurationChanged` 时 `fullscreen = landscape`），之后仍可用按钮在横屏内退出/重新进入全屏；竖屏默认恢复状态栏并显示标题栏。
- 全屏时底部控制栏仍固定贴底并避开手势区域。

模拟器实测：
- 竖屏 1080×2400：正常状态 `topBar` 可见、状态栏图标可见；点击全屏图标后 `topBar` 消失，状态栏区域像素全黑（截屏顶部由含系统状态栏变为全黑），`btnFullscreen` 的 `content-desc` 由 `进入全屏` 变为 `退出全屏`；再次点击后 `topBar` 恢复、状态栏恢复、`content-desc` 回到 `进入全屏`。
- 旋转到横屏 2400×1080：进入横屏默认全屏（`content-desc="退出全屏"`）；点击全屏图标退出全屏后，截屏可见系统状态栏（时间 5:06、5G、电量）与底部手势条，`content-desc="进入全屏"`；再次点击恢复沉浸全屏，`content-desc="退出全屏"`。底部 `bottomBar` 始终位于 `[0,838][2400,1080]`。
- 截图：
  - [29-v1.3-player-portrait-controls.png](screenshots/29-v1.3-player-portrait-controls.png)（竖屏正常状态，底部 5 个图标：播放/暂停、收藏、横竖屏、全屏、锁屏）
  - [30-v1.3-fullscreen-portrait.png](screenshots/30-v1.3-fullscreen-portrait.png)（竖屏全屏：状态栏/标题栏隐藏，底部栏仍在）
  - [31-v1.3-landscape-nonfullscreen.png](screenshots/31-v1.3-landscape-nonfullscreen.png)（横屏退出全屏：状态栏与手势条可见，全屏按钮为「进入全屏」态）

### 3. 锁屏按钮与两步解锁

实现位置：
- `activity_player.xml`：底部控制栏新增 `btnLock`（48dp `ImageButton`，`ic_lock` 图标，`contentDescription="锁定屏幕"`）；新增全屏触摸拦截层 `lockOverlay` 及锁定提示（锁图标、「屏幕已锁定」、「点击屏幕显示解锁按钮」/「再次点击解锁按钮」、初始隐藏的 `btnUnlock` 64dp 圆形解锁按钮）。
- 新增 `ic_lock`（白色锁定）与 `ic_lock_open`（粉色开锁）矢量图标，锁屏按钮在锁定后切换为 `ic_lock_open` 且 `contentDescription="已锁定"`，状态区分明显。
- `PlayerActivity.java`：`lockPlayer()` 锁定后设置 `locked=true`，通过 `applyLockState()` 禁用播放/暂停、进度条、收藏、横屏切换、全屏、锁屏按钮、返回和重试按钮（设置 `enabled=false` 并降低 alpha），显示 `lockOverlay` 拦截全部触摸；不暂停 ExoPlayer，视频继续播放。`lockOverlay` 首次点击只调用 `revealUnlock()` 显示解锁按钮（提示变为「再次点击解锁按钮」），不会解锁；点击其他地方不触发解锁；再次点击 `btnUnlock` 才调用 `unlockPlayer()` 恢复控件与锁图标。锁定期间系统返回键被拦截并显示解锁按钮，不会退出播放页。

模拟器实测：
- 横屏全屏锁定：点击 `btnLock` 后 `lockOverlay` 全屏显示（`[0,0][2400,1080]`），`tvLockSubtitle="点击屏幕显示解锁按钮"`，`btnLock content-desc="已锁定" enabled=false`，`btnPlayPause/seekBar/btnFavorite/btnRotate/btnFullscreen` 均 `enabled=false`；时间从 `00:59` 继续推进到 `01:03`、再 2.5 秒后 `01:16`，确认视频继续播放。
- 触摸拦截：锁定时点击原播放/暂停位置 `(80,917)`，仅显示解锁按钮（`btnUnlock` 出现，`content-desc="解锁"`），`btnPlayPause` 仍为 `content-desc="暂停"` 且 `enabled=false`，时间继续 `01:26 → 01:31`，未误触暂停。
- 解锁：点击屏幕其他位置仍保持锁定与解锁按钮可见；点击 `btnUnlock` 后 `lockOverlay` 隐藏，所有控件恢复 `enabled=true`，`btnLock content-desc` 恢复 `锁定屏幕`；解锁后播放/暂停图标可正常暂停（`00:39` 保持）与继续（`00:43`）。
- 竖屏锁定：同样显示锁定遮罩与提示；锁定后时间继续推进；首次点击只显示白锁图标圆形解锁按钮（修复了图标颜色与背景同色问题，最终为白 icon + 粉色圆底）；点击解锁后控件恢复。锁定状态下按系统返回键停留在 `PlayerActivity` 并显示「再次点击解锁按钮」，未退出。
- 截图：
  - [32-v1.3-locked-landscape.png](screenshots/32-v1.3-locked-landscape.png)（横屏锁定初始：锁图标、屏幕已锁定、点击屏幕显示解锁按钮，底部控件变暗、锁图标切换为粉色开锁）
  - [33-v1.3-locked-unlock-reveal.png](screenshots/33-v1.3-locked-unlock-reveal.png)（点击屏幕后出现粉色圆形解锁按钮，提示变为「再次点击解锁按钮」）
  - [34-v1.3-locked-unlock-reveal-portrait.png](screenshots/34-v1.3-locked-unlock-reveal-portrait.png)（竖屏解锁按钮状态）

### 4. 底部控制栏布局与既有功能回归

- 底部固定单行依次为：播放/暂停、`当前时间/总时长`、进度条、收藏星标、横竖屏旋转、全屏、锁屏；全部图标按钮 48dp 可点击区域，带 `contentDescription`。竖屏 `bottomBar=[0,2158][1080,2400]`（`seekBar=[291,2184][560,2289]` 仍可拖动）；横屏 `bottomBar=[0,838][2400,1080]`（`seekBar=[291,864][1880,969]`）。
- 时间显示压缩为 `MM:SS/MM:SS` 以给 5 个图标和进度条留出空间；播放时间正常推进，进度条拖动到约 50% 后从 `14:05` 继续播放。
- 取消收藏二次确认、线上收藏同步（当前服务端收藏数 19，主页徽章显示 19）、全部图标按钮、图标登录/清除密码、横竖屏切换与退出恢复竖屏、记住密码、目录逐级浏览、视频播放均回归正常。
- 最终 APK 在模拟器上冷启动 `LoginActivity` 后进入 `MainActivity`（token 持久化），进程 pid `4875`，`FATAL EXCEPTION` 0 条；最终 APK 同时覆盖升级到 OnePlus 13，版本确认 `1.3.0` / `versionCode=4`。

---

## v1.2.0（历史记录）

> 本次新增：取消收藏二次确认；操作按钮全面图标化。以下 v1.1.0 功能（线上收藏同步、横竖屏切换、记住密码、播放器底部控制栏、目录浏览、视频播放）仍保持可用。

### 1. 构建产物与版本区分

- APK：`./app/build/outputs/apk/debug/app-debug.apk`
- 大小：`9,332,991` 字节（约 8.90 MiB）
- SHA-256：`240a5551f6d47d13f109470b6c7efc720445852088ca6b30e23fbf9e523e5924`
- 包名：`com.feiniu.player`
- 版本：`versionName=1.2.0`，`versionCode=3`（前次安装版本为 `1.1.0` / `versionCode=2`，已区分）
- 构建：`./gradlew --no-daemon clean` 后执行 `bash scripts/build.sh`；`BUILD SUCCESSFUL in 1m 20s`，`33 actionable tasks: 33 executed`
- 单元测试：`tests="3" skipped="0" failures="0" errors="0"`（`BUILD SUCCESSFUL`）
- 签名校验：`apksigner` 显示 `Verifies`，v2 签名通过；证书 `CN=Android Debug`
- 完整日志：`docs/build_output.txt`、`docs/unit_test_output.txt`、`docs/apk_info.txt`

`aapt dump badging`：

```text
package: name='com.feiniu.player' versionCode='3' versionName='1.2.0' platformBuildVersionName='17' platformBuildVersionCode='37' compileSdkVersion='37' compileSdkVersionCodename='17'
sdkVersion:'24'
targetSdkVersion:'36'
application-label:'飞牛播放器'
launchable-activity: name='com.feiniu.player.LoginActivity'
```

最终 APK 已覆盖安装到模拟器（`versionCode=3`、`versionName=1.2.0`，冷启动 `LoginActivity` `Status: ok`），并覆盖升级到 OnePlus 13（`versionCode=3`、`versionName=1.2.0`，`lastUpdateTime=2026-12-28 16:55:02`）。

### 2. 取消收藏二次确认

实现位置：
- 播放页：`PlayerActivity.toggleFavorite()` 在 `isFavorite=true` 时调用 `confirmUnfavorite()`；`MaterialAlertDialogBuilder` 弹出标题「取消收藏」、正文「确定取消收藏「标题」吗？」、「取消」/「确定」按钮；点确定才进入 `performFavoriteSet(false)` 调用服务端 `DELETE /v/api/v1/item/favorite` 并读取确认；点取消/点外部仅关闭对话框，不发起网络请求。
- 我的收藏列表：`FavoritesActivity.confirmRemoveFavorite(item)` 弹出相同确认对话框；确定后调用 `removeFavorite(item)`，取消不删除；`FavoriteAdapter` 的移除按钮触发确认流程。
- 收藏（添加）不弹确认；取消收藏仍与飞牛线上收藏同步。

模拟器实测（独立 Python 客户端重新登录读取服务端状态）：

1. 播放页打开「返老还童记」（初始服务端收藏总数 19，不含该条目）：
   - 点击底部星形图标（content-desc `收藏`）→ 变为粉色实心星（content-desc `取消收藏`）；独立 API `favorite/list total=20` 且包含该条目。
   - 再次点击星形图标 → 弹出对话框（UI dump：`alertTitle="取消收藏"`、`message="确定取消收藏「返老还童记」吗？"`、按钮 `取消`/`确定`）。
   - 点「取消」→ 对话框关闭，按钮仍为 `取消收藏`；独立 API `total=20`，条目仍在收藏中。
   - 再次点击星形图标 → 点「确定」→ 按钮变为空心星（content-desc `收藏`）；独立 API `total=19`，条目已移除。
2. 重新收藏后在「我的收藏」列表（共 20 项，首项「返老还童记」）：
   - 点击行尾星形减号图标（content-desc `取消收藏`）→ 弹出确认对话框；点「取消」→ 列表仍为「共 20 个收藏」，独立 API `total=20`。
   - 再次点击并点「确定」→ 列表刷新为「共 19 个收藏」，首项变为 `1158204.mp4`；独立 API `total=19` 且不含该条目。
3. 测试结束后线上收藏恢复为原始 19 项。
4. 截图：[28-v1.2-unfavorite-confirm-dialog.png](screenshots/28-v1.2-unfavorite-confirm-dialog.png)（播放页确认对话框、实心收藏星标与底部图标栏）。

### 3. 操作按钮图标化

- 新增矢量图标：`ic_play`、`ic_pause`、`ic_star_outline`、`ic_star_filled`、`ic_star_remove`、`ic_screen_rotation`、`ic_refresh`、`ic_logout`、`ic_login`、`ic_close`；新增圆形图标按钮背景 `bg_icon_circle` 与收藏数徽章背景 `bg_badge`。
- 所有操作按钮改为 `ImageButton`（无文字），统一 48dp 可点击区域（登录主按钮 64dp），并保留或动态更新 `contentDescription`；扫描全部布局无缺失 `contentDescription` 的 `ImageButton`，项目中不再有 `MaterialButton` 文字按钮。
  - 播放页底部固定栏 `activity_player.xml`：播放/暂停（`播放`/`暂停`）、收藏（`收藏`/`取消收藏`，实心粉色星/空心星切换）、横竖屏切换（`切换到横屏`/`切换到竖屏`）、返回（`返回`）、错误重试（`重新获取播放地址`）。
  - 我的收藏 `activity_favorites.xml` / `item_favorite.xml`：返回、刷新收藏列表、重试、列表项取消收藏（星形减号图标，`取消收藏`）。
  - 目录浏览 `activity_browse.xml`：返回、刷新当前目录、重试。
  - 主页 `activity_main.xml`：刷新、退出登录、重试；「我的收藏」入口改为星形图标 + 数量徽章（`contentDescription="我的收藏，共 N 项"`）。
  - 登录页 `activity_login.xml`：登录主按钮改为圆形箭头图标（`登录`/`登录中`）；清除已保存密码改为关闭图标（`清除已保存密码`）。
- 无障碍与可点击区域：底部栏按钮 48dp（1.2 版竖屏 bounds 如 `btnPlayPause=[26,2174][152,2300]`，横屏 `[26,854][152,980]`）；`btnFavorites` 整卡可点击且带动态 contentDescription；`btnClearPassword` 48dp；`btnLogin` 64dp 圆形按钮。

模拟器验证：
- 主页、目录浏览、我的收藏、播放页与登录页 UI dump 均确认 `content-desc` 正确；主页显示刷新/退出图标、收藏入口为星形图标加数字徽章（19）；目录页刷新图标点击后重新加载目录（5 项）；我的收藏刷新图标点击后重新拉取服务端列表。
- 登录页使用箭头图标登录成功；勾选记住密码并登录后退出，登录页显示密码圆点、已勾选记住密码与右侧清除图标（`content-desc="清除已保存密码"`，bounds `[880,1381][1006,1507]`）；点击清除图标后密码框清空、勾选取消、`feiniu_credentials.xml` 变为空 `<map />`，记住密码功能未回退。
- 播放页竖屏截屏 1080×2400：底部一行仅图标 + 时间 + 进度条（暂停图标、`14:07 / 28:09`、进度条、空心星、横屏旋转图标），无文字按钮；点击横屏图标后 2400×1080，底部栏仍贴底（`bottomBar=[0,838][2400,1080]`），控制栏图标清晰；再点旋转图标可回竖屏。
- 首次在全新模拟器进入横屏会弹出 Android 系统自带的「Viewing full screen」沉浸模式提示（非 App 控件）；点击 Got it / 系统确认后不再出现，控制栏仍位于底部。
- 截图：
  - [23-v1.2-login-icon-buttons.png](screenshots/23-v1.2-login-icon-buttons.png)
  - [24-v1.2-main-icon-buttons.png](screenshots/24-v1.2-main-icon-buttons.png)
  - [25-v1.2-browse-icon-buttons.png](screenshots/25-v1.2-browse-icon-buttons.png)
  - [26-v1.2-player-portrait-icon-bottom-bar.png](screenshots/26-v1.2-player-portrait-icon-bottom-bar.png)
  - [27-v1.2-player-landscape-icon-bottom-bar.png](screenshots/27-v1.2-player-landscape-icon-bottom-bar.png)
  - [28-v1.2-unfavorite-confirm-dialog.png](screenshots/28-v1.2-unfavorite-confirm-dialog.png)

### 4. 既有功能回归

- 线上收藏同步：添加/取消收藏后独立新会话 API 均与 App 一致；最终服务端收藏数恢复 19 并显示在主页徽章与「我的收藏」。
- 播放器控制栏：仍为底部固定单行，竖屏/横屏均贴底避开系统手势区；播放时间正常推进（测试中 `00:15 → 00:19`、竖屏 14:07 → 横屏 14:14），进度条拖动至 50% 左右后继续播放并显示新画面。
- 横竖屏切换：旋转图标切换 1080×2400 ↔ 2400×1080；横屏隐藏标题栏和系统栏；退出返回竖屏浏览页（沿用 v1.1.0 实现，本次仅替换按钮外观）。
- 记住密码：保存/自动填充/清除功能保留，UI 清除按钮改为图标（见上）。
- 目录逐级浏览与视频播放：电影 → 鹊刀门传奇 → 返老还童记 正常播放；返回栈与刷新正常。

---

# v1.1.0 历史验证记录

## 1. 构建产物

- APK：`./app/build/outputs/apk/debug/app-debug.apk`
- 大小：`9,323,502` 字节（约 8.89 MiB）
- SHA-256：`c24486efae7f2233d1f34b0c618907510d5ef963f4d33bd6284c223bf14aca42`
- 包名 / 版本：`com.feiniu.player`，`versionName=1.1.0`，`versionCode=2`
- SDK：`minSdk=24`，`targetSdk=36`，`compileSdk=37`
- 构建命令：`./gradlew --no-daemon clean` 后执行 `bash scripts/build.sh`
- 构建结果：`BUILD SUCCESSFUL in 56s`，`33 actionable tasks: 33 executed`
- 单元测试：`BUILD SUCCESSFUL`，`tests="3" skipped="0" failures="0" errors="0"`
- 完整日志：`docs/build_output.txt`、`docs/unit_test_output.txt`、`docs/apk_info.txt`

`aapt dump badging`：

```text
package: name='com.feiniu.player' versionCode='2' versionName='1.1.0' platformBuildVersionName='17' platformBuildVersionCode='37' compileSdkVersion='37' compileSdkVersionCodename='17'
sdkVersion:'24'
targetSdkVersion:'36'
application-label:'飞牛播放器'
launchable-activity: name='com.feiniu.player.LoginActivity'
```

`apksigner verify --verbose --print-certs`：

```text
Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
Number of signers: 1
Signer #1 certificate DN: C=US, O=Android, CN=Android Debug
Signer #1 certificate SHA-256 digest: d1e6c56756b869f8f259721af9d1f62290a9eb19006bc5b11ae99af9baaa707a
```

最终 APK 已覆盖安装到模拟器并再次启动/进入播放页确认底部控制栏正常；同时通过 `adb install -r` 安装到真机（版本 `1.1.0`、`versionCode=2`）。

## 2. 需求一：收藏与飞牛账号线上同步

### 2.1 接口探测结果

前期实现用的是飞牛影视网页端接口体系：`/v/api/v1/*`（登录密码接口为 `/v/api/v2/user/loginByPassword`）。本次从网页端 JS 中定位到账号收藏接口并实测：

| 用途 | 请求 | 结果 |
| --- | --- | --- |
| 账号收藏列表 | `POST /v/api/v1/favorite/list`，body `{}` 或 `{"page":1,"page_size":100}` | `code=0`，`data.total=19`，`data.list` 共 19 项，字段与 `/item/list` 相同 |
| 收藏 | `PUT /v/api/v1/item/favorite`，body `{"item_guid":"<guid>"}` | `code=0`，`data=true` |
| 取消收藏 | `DELETE /v/api/v1/item/favorite`，body `{"item_guid":"<guid>"}` | `code=0`，`data=true` |
| 单条收藏状态 | `GET /v/api/v1/item/<guid>` | `data.is_favorite` 由 0 变 1、再由 1 变 0 |

服务端确认（使用与 App 无关的独立 Python 请求 + 重新登录得到的新 token）：

1. 初始：`favorite/list total=19`，目标条目 `a6d6bd8eed4948a3bb67a5eb117dfa58`（`1268413.mp4`）不在列表且 `is_favorite=0`。
2. PUT 后：App 侧请求成功；`item.is_favorite=1`；原会话 `favorite/list total=20` 且包含目标；**重新登录的新会话**同样返回 `total=20` 且包含目标，条目 `is_favorite=1`。
3. DELETE 后：`item.is_favorite=0`；`favorite/list total=19`；新会话列表中不再包含目标。

结论：收藏状态保存在飞牛账号服务端，不是本地或单会话状态；其他已登录账号的客户端/网页端会看到同样的变化。

> 说明：验证过程中服务端出现过一次短暂读取超时（curl 也出现一次 10s 超时），App 在「我的收藏」显示了「连接服务器超时，请检查网络或服务器地址后重试」及「重试」按钮，点击重试后恢复正常加载；这是网络/服务端瞬时波动，不是收藏逻辑问题。所有测试结束后已恢复线上收藏原状：`total=19`。

### 2.2 客户端实现

- `ApiClient` 新增：`getFavorites()`（自动翻页拉全量）、`getItemFavoriteState(guid)`、`addFavorite(guid)`（PUT）、`removeFavorite(guid)`（DELETE）；`request()` 已支持 PUT/DELETE 的签名（与 POST 相同，对实际发送的 body 做 MD5）。
- `PlayerActivity`：进入时调用 `getItemFavoriteState` 显示服务端真实状态；点击收藏/取消收藏时先调用 PUT/DELETE，再调用 `getItemFavoriteState` 确认，确认后才更新按钮并提示「已收藏并同步到飞牛账号 / 已取消收藏并同步到飞牛账号」；失败则提示并重新同步状态。
- `FavoritesActivity`：每次 `onResume` 调用 `getFavorites()` 从服务端拉取；列表内「取消收藏」先调用 `removeFavorite`，成功后重新拉取服务端列表；不再读取本地收藏。
- `BrowseActivity` / `MediaAdapter`：目录「已收藏」角标通过 `getFavorites()` 得到的 guid 集合渲染。
- `MainActivity`：「我的收藏（N）」的 N 来自服务端 `favorite/list`；从收藏页返回时刷新。
- 旧版本地收藏兼容：`FavoriteStore` 改为旧版存储迁移器；升级后首次进入主页时，把旧本地收藏逐条 PUT 到账号（PUT 幂等），全部成功后清空本地旧数据；普通网络失败时保留待下次重试，登录失效则交由上层跳登录。

### 2.3 模拟器实测

1. **升级迁移**：模拟器保留 1.0.0 数据（旧本地收藏 `1268413.mp4`）覆盖安装 1.1.0：
   - 启动前独立 API：`total=19`，不含目标。
   - 启动后主页显示「★ 我的收藏（20）」；旧 `feiniu_favorites.xml` 变为空 `<map />`；独立新会话 API：`total=20`，包含 `1268413.mp4`。
   - 进入「我的收藏」：顶部显示「共 20 个收藏 · 与飞牛账号同步」，第一项为 `1268413.mp4`（旧本地收藏已迁移）。
   - 在该列表点击第一项「取消收藏」：提示成功，列表刷新为 19 项；独立 API 确认 `total=19`、目标 `is_favorite=0`、不在收藏列表。
2. **播放页收藏/取消**：进入「电影 → 鹊刀门传奇 → 返老还童记」播放页：
   - 初始按钮显示「☆ 收藏」（服务端 `is_favorite=0`）。
   - 点击后按钮变「★ 已收藏」；独立新会话 API `favorite/list total=20` 且包含 `e46629d8a059452bbadfbba409c91454`（标题「返老还童记」、类型 `Episode`、`is_favorite=1`）。
   - 在横屏底部控制栏再次点击「★ 已收藏」→ 变「☆ 收藏」；独立 API `total=19`，目标不在列表。再次点击恢复 `★ 已收藏`、`total=20`。
   - 返回「我的收藏」能看到该条目；点击其「取消收藏」→ 列表恢复 19 项，独立 API `total=19` 且目标不存在。
3. 最终线上状态恢复为原始 19 项（测试新增的 `1268413.mp4`、`返老还童记` 均已取消收藏）。
4. 最终 APK 重新安装启动后主页显示「★ 我的收藏（19）」，与 `scripts/api_probe.py` 输出「线上收藏: total = 19」一致。

## 3. 需求二 + 新增 UI 要求：底部控制栏与横竖屏切换

### 3.1 实现位置

- `app/src/main/res/layout/activity_player.xml`：根布局改为 `FrameLayout` + 全屏 `PlayerView`（`app:use_controller="false"`）；底部固定 `LinearLayout#bottomBar`（`layout_gravity="bottom"`），单行依次为：
  `btnPlayPause`（播放/暂停）→ `tvTime`（当前/总时长）→ `seekBar`（拖动条）→ `btnFavorite`（收藏）→ `btnRotate`（横屏/竖屏）。
- `PlayerActivity.java`：
  - `setupBottomBarInsets()`：`WindowCompat.setDecorFitsSystemWindows(false)` + `ViewCompat.setOnApplyWindowInsetsListener`，底部 padding 取 `max(systemBars, displayCutout, mandatorySystemGestures, 10dp) + 6dp`，两侧加 insets，保证不压住系统导航栏/手势条。
  - `setupSeekBar()` / `updateProgressUi()` / `togglePlayPause()`：自绘进度条（0–1000）、500ms 刷新、拖动松手后 `player.seekTo`；播放/暂停按钮文案随 `onIsPlayingChanged` 切换。
  - `applyOrientationUi()` / `toggleOrientation()` / `onConfigurationChanged()`：横屏时隐藏 `topBar`、底部控制栏保持可见并贴底，隐藏系统栏；竖屏时恢复 `topBar` 与系统栏；`btnRotate` 文案在「横屏/竖屏」间切换。
  - `AndroidManifest.xml`：`PlayerActivity` 的 `screenOrientation` 由 `portrait` 改为 `sensor`，`configChanges` 增加 `smallestScreenSize`，旋转不重建 Activity、不中断播放。
- 原有 `PlayerView` 自带控制栏被关闭，画面中间不再出现播放/暂停、快进等悬浮按钮；加载指示器与错误重试框仅在加载/报错时出现，不属于常态控制按钮。

### 3.2 模拟器实测

模拟器 `Medium_Phone_API_37.0`，1080×2400，density 420。

**竖屏（启动播放页初始状态）**：

```text
playerView  bounds=[0,0][1080,2400]
topBar      bounds=[0,0][1080,216]                 (含状态栏 inset)
bottomBar   bounds=[0,2179][1080,2400]
btnPlayPause text="暂停"     bounds=[26,2195][133,2300]
tvTime       text="00:07 / 28:09"
seekBar      bounds=[311,2195][808,2300]
btnFavorite  text="★ 已收藏" bounds=[808,2195][942,2300]
btnRotate    text="横屏"     bounds=[947,2197][1054,2297]
```

- 全部控制都在 `bottomBar` 内，按钮实际像素位于屏幕底部 2195–2300（屏幕高 2400），其下 100px 为系统手势安全区；截图中控制栏下方可见系统手势条且无遮挡。
- 点击底部「暂停」：按钮变「播放」，`tvTime` 在 2.5 秒后仍为 `00:31 / 28:09`；点击「播放」后恢复「暂停」，2.5 秒后 `tvTime` 前进到 `00:37 / 28:09`。
- 点击进度条约 60% 位置：`tvTime` 跳到 `17:03 / 28:09`，稍后变为 `17:12 / 28:09`，播放继续（无错误弹层）。
- 底部收藏按钮点击：`★ 已收藏` → `☆ 收藏` → `★ 已收藏`，服务端独立会话同步变化（见第 2 节）。

**横屏（点击底部「横屏」按钮）**：

```text
截屏尺寸: 2400×1080
playerView  bounds=[0,0][2400,1080]
topBar      不存在（GONE）
bottomBar   bounds=[0,859][2400,1080]
btnPlayPause text="暂停"     bounds=[26,875][133,980]
tvTime       text="00:20 / 28:09"
seekBar      bounds=[311,875][2096,980]
btnFavorite  text="★ 已收藏" bounds=[2096,875][2262,980]
btnRotate    text="竖屏"     bounds=[2267,877][2374,977]
```

- 横屏全屏：状态栏、导航栏、标题栏均隐藏；控制栏仍位于底部一行（y=875–980，屏幕高 1080），下方保留手势安全间距。
- 在横屏底部栏完成：暂停/继续、进度条拖动到 17:03、收藏切换（与服务端同步），全部正常。
- 点击底部「竖屏」：回到 1080×2400，`topBar` 与系统栏恢复，`bottomBar` 仍在 `[0,2179][1080,2400]`，按钮文案变回「横屏」。
- **传感器旋转**：重新进入播放页（恢复 Manifest `sensor` 默认）后执行 `adb emu rotate`：
  - 第 1 次旋转：截屏 2400×1080，`bottomBar=[0,859][2400,1080]`，全部按钮在底部一行，`btnRotate` 文案为「竖屏」；
  - 继续旋转回到竖屏：截屏 1080×2400，`bottomBar=[0,2179][1080,2400]`，`topBar` 恢复。
- **退出恢复默认**：点击「横屏」进入 2400×1080 后按返回键，回到 `BrowseActivity`「鹊刀门传奇」剧集列表，截屏恢复 1080×2400；底部控制栏不再出现。

**证据截图**（最终 APK 复测）：

- [19-final-v1.1-portrait-bottom-bar.png](screenshots/19-final-v1.1-portrait-bottom-bar.png)：竖屏播放页，底部单行控制栏 + 手势安全间距
- [20-final-v1.1-landscape-bottom-bar.png](screenshots/20-final-v1.1-landscape-bottom-bar.png)：横屏全屏播放页，底部单行控制栏
- [14-v1.1-player-portrait-bottom-bar.png](screenshots/14-v1.1-player-portrait-bottom-bar.png)：竖屏控制栏（含 ★ 已收藏 状态）
- [15-v1.1-player-landscape-bottom-bar.png](screenshots/15-v1.1-player-landscape-bottom-bar.png)：横屏控制栏
- [18-v1.1-player-landscape-after-seek.png](screenshots/18-v1.1-player-landscape-after-seek.png)：横屏拖动进度后

## 4. 需求三：记住密码与清除

### 4.1 实现位置

- `CredentialStore.java`：Android Keystore 别名 `feiniu_password_key`，AES-256-GCM；`savePassword/loadPassword/isRemembered/clear`。`SharedPreferences("feiniu_credentials")` 仅保存 `remember`、`password_cipher`、`password_iv`（Base64 的密文与随机 IV）；清除时删除密文、标志与 Keystore 密钥。无任何密码日志输出。
- `activity_login.xml`：新增 `CheckBox#cbRemember`「记住密码」与 `MaterialButton#btnClearPassword`「清除已保存密码」（仅有已保存密码时显示）。
- `LoginActivity.java`：进入登录页时若已保存密码则勾选并自动填充；登录成功后若勾选则加密保存（失败会 Toast 提示但登录继续），否则清除；点击清除按钮或取消勾选会立即清除密文与密钥并清空密码框。

### 4.2 模拟器实测

1. **保存**：登录页输入密码，勾选「记住密码」，点击登录 → 成功进入主页。
   - `shared_prefs/feiniu_credentials.xml` 实际内容：
     ```xml
     <map>
         <boolean name="remember" value="true" />
         <string name="password_iv">A6jSd2IOqiDMOM7D</string>
         <string name="password_cipher">0bk7chYfUiWb8uTlSCmTD9k9uuC00dvk</string>
     </map>
     ```
   - `run-as ... grep -R "<密码明文>" shared_prefs` 无结果；证明磁盘中无明文。
2. **自动填充 + 重启生效**：
   - 主页点「退出登录」→ 登录页密码框自动显示 8 个圆点、`cbRemember checked=true`、`清除已保存密码` 按钮可见。
   - 在登录页执行 `am force-stop` 后重新启动：仍停留在登录页（token 已清除），密码框仍为 8 个圆点、复选框勾选、清除按钮可见。
   - 不清空密码直接点「登录」→ 成功进入主页（`已登录：user · your-server.example.com:5667`）。
   - 这次登录前执行了 `adb logcat -c`，登录过程未使用 `adb input text` 输入密码；登录后 `adb logcat -d | grep -c "<密码明文>"` 结果为 `0`，日志中无密码明文（此前日志里出现的明文仅来自测试脚本自身的 `adb shell input text` 命令记录，不是 App 输出）。
3. **清除**：
   - 退出登录 → 登录页自动填充状态；点击「清除已保存密码」→ 密码框恢复提示文字「飞牛影视密码」、`cbRemember checked=false`、清除按钮消失；`feiniu_credentials.xml` 变为空 `<map />`。
   - force-stop 重启后登录页密码框为空、未勾选、无清除按钮。
   - 不勾选「记住密码」重新登录成功；`feiniu_credentials.xml` 仍为空，未保存密码。
4. 截图：[16-v1.1-login-remembered-password.png](screenshots/16-v1.1-login-remembered-password.png)（重启后自动填充、复选框勾选、清除按钮可见）。

## 5. 回归验证（原有功能）

- 登录/错误密码/服务器不可达/TLS 自签名证书、登录状态持久化：沿用 v1.0.0 逻辑；本次升级后仍自动登录，退出后重新登录成功；`feiniu_credentials`/favorites 变更未影响 `feiniu_session`。
- 目录浏览：电影库、剧集列表、`my → 20261220` 文件夹列表及返回上级均正常（本次用于进入播放页与收藏验证）。
- 播放：`返老还童记` 单集正常播放；底部进度条拖动后继续播放；暂停/继续正常；播放链接短时效刷新逻辑保留（旧逻辑回归通过）。
- 底部控制栏加载期间显示加载指示器；服务端超时场景在「我的收藏」显示错误与重试，重试成功后恢复（见 2.1 说明）。
- 最终 APK（clean build）重新安装到模拟器后：自动登录、主页显示媒体库与「我的收藏（19）」、进入播放页底部控制栏正常、横屏/竖屏切换正常、收藏状态 `☆ 收藏` 与服务端一致。

## 6. 真机验证（部分）

- 设备：`T1107128GB25315681036`，`iPlay60_Pro`，Android 14（API 34），1200×1920。
- 最终 APK 通过 `adb install -r` 安装成功；`dumpsys package` 显示 `versionName=1.1.0`、`versionCode=2`、`minSdk=24`、`targetSdk=36`。
- 该真机 Wi-Fi 仍未连接（`Active default network: none`，无法解析 `your-server.example.com`），因此在线登录/收藏/播放与横竖屏交互在模拟器上完成验证。
- 后续用户确认电脑始终未识别到平板后，授权将 v1.1.0 安装到 `iPlay60_Pro`（Alldocube，Android 14 / API 34，serial `T1107128GB25315681036`）：`adb -s ... install -r` 输出 `Success`；`dumpsys package` 确认 `versionName=1.1.0`、`versionCode=2`；`am start -W -n com.feiniu.player/.LoginActivity` 返回 `Status: ok`、`LaunchState: COLD`、`TotalTime: 1046`，进程存活（pid 3387），logcat 无 `FATAL EXCEPTION`；首屏（登录页，含「记住密码」新 UI）截图见 `screenshots/21-iplay60pro-v1.1-first-screen.png`。`MainActivity` 不导出（exported=false），因此 shell 直接 `am start -n .MainActivity` 会被系统拒绝，实际启动入口为导出的 `LoginActivity`。

## 7. 已知限制

- 主要在线验证环境为 API 37 模拟器；真机未联网，未做在线流程实测。
- 未测试 4K/HDR/HEVC 等所有源格式；当前统一请求服务端转码为 H.264 + AAC，对常见 MP4 源（H.264/10-bit HLG 等）实测可播放；若 NAS 转码不可用，播放页显示错误并可重试。
- 收藏依赖服务端账号接口，需要登录且 NAS 服务可用；服务端偶发超时时界面会显示错误与重试，不会本地伪造收藏。
- 记住密码的安全强度依赖 Android Keystore（设备锁屏/系统安全模块）；清除密码会同时删除 Keystore 密钥。APK 为 debug 签名，仅用于测试/自用安装。
