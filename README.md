# 飞牛播放器（Android）

飞牛播放器是一款兼容飞牛 NAS（fnOS）影视服务的第三方原生 Android 播放器，使用 Java + AndroidX + Media3 ExoPlayer 实现。它适合在手机或平板上登录自己的飞牛账号，随时随地浏览媒体库、播放影视资源并同步收藏。应用提供账号登录与可选记住密码、媒体库/目录逐级浏览、HLS 流式播放与过期静默续播、底部控制栏、播放进度记忆与「✓ 已播放」标记、账号同步收藏，以及播放页手势调节亮度和音量等能力。

开发这款播放器的主要初衷，是希望改善日常在手机上使用飞牛影视服务的播放体验。相比飞牛自带播放器，本播放器在播放页直接提供收藏/取消收藏按钮，并配套「我的收藏」列表，方便在观看过程中随手收藏和管理喜欢的内容；同时围绕实际使用场景补充了播放进度记忆与「✓ 已播放」标记、控制栏自动隐藏、锁屏防误触、手势调节亮度/音量以及播放链接过期静默续播等细节，让浏览、播放和账号收藏形成更连贯的体验。

> 本项目为个人自用的第三方客户端，与飞牛官方无关联，也非飞牛官方产品；使用时需自备可访问的飞牛影视服务器与账号。

## 下载 / 安装

- **下载地址**：[前往 Releases 下载最新 APK](../../releases/latest)。
- **下载文件名**：`feiniu-player-v<版本号>.apk`，当前版本对应 `feiniu-player-v1.9.0.apk`；同页附带 `SHA256SUMS.txt` 用于校验。
- **版本信息**：`v1.9.0` / `versionCode 10`，支持 **Android 7.0 及以上**（`minSdk 24`）。
- **仓库内构建产物路径**：`app/build/outputs/apk/release/app-release.apk`，也可按下方「构建与运行」章节自行构建。
- **二进制不入库**：APK 等构建产物不提交到 Git（`.gitignore` 已忽略 `*.apk`、`build/` 与 `app/build/`），APK 通过 GitHub Releases 附件分发。

**安装说明：**

1. 打开 [Releases 页面](../../releases/latest)，下载对应版本的 `feiniu-player-v<版本号>.apk`（当前为 `feiniu-player-v1.9.0.apk`）到手机。
2. 在手机文件管理器中点击 APK 安装；若系统提示，请在设置中允许该来源「安装未知来源应用」。也可使用 `adb install -r feiniu-player-v1.9.0.apk` 安装。
3. 首次打开后在登录页填写自己的飞牛影视服务器地址、用户名和密码即可使用。

**开发者发布新版本（自动创建 GitHub Release）：**

1. 修改 `app/build.gradle` 中的 `versionName` 与 `versionCode`，更新 [CHANGELOG.md](CHANGELOG.md) 并提交代码。
2. 推送标签，例如：
   ```bash
   git tag v1.9.0
   git push origin v1.9.0
   ```
3. GitHub Actions 会运行 [`.github/workflows/release.yml`](.github/workflows/release.yml)，自动构建 release APK、生成 `feiniu-player-v1.9.0.apk` 与 `SHA256SUMS.txt`，并创建同名 GitHub Release 上传附件。
4. 若希望在 Actions 中使用正式发布签名，请在仓库 **Settings → Secrets and variables → Actions** 配置 `KEYSTORE_BASE64`（keystore 文件 base64）、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`；未配置时工作流会自动生成一个 debug keystore 来签名，产出的 APK 仍可直接安装，但属于 debug 签名，适合个人分发测试。
5. 如果标签已推送但需要补发 Release，可在 GitHub 仓库的 **Actions → Release APK → Run workflow** 中输入要发布的标签（如 `v1.9.0`）手动触发同一套构建与发布流程。

> 也可以手动发布：将 `app/build/outputs/apk/release/app-release.apk` 重命名为 `feiniu-player-v1.9.0.apk`，在 Releases 页面创建标签 `v1.9.0` 并上传该 APK；或执行 `gh release create v1.9.0 feiniu-player-v1.9.0.apk --title "飞牛播放器 v1.9.0" --notes-file CHANGELOG.md`。

## 截图

以下截图均在一加 13 真机上运行 **v1.9.0（versionCode 10）** 时截取，保持设备原始分辨率（竖屏 1080×2376，横屏 2376×1080）。登录页的服务器地址/用户名与收藏列表的封面缩略图已做脱敏或隐藏处理。

### 登录页

<img src="docs/screenshots/device-v1.9-01-login.png" width="260" alt="登录页">

登录页展示应用标题、服务器地址、用户名、密码三个输入框，以及「记住密码」复选框、清除已保存密码图标、圆形登录按钮和底部安全说明。用户可在此配置服务器并登录；本图对真实服务器地址和用户名做了遮盖脱敏，密码框仅显示为圆点。

### 媒体库/目录列表

<img src="docs/screenshots/device-v1.9-02-media-list.png" width="260" alt="媒体库/目录列表">

目录浏览页展示当前目录「电影」的标题、路径面包屑、条目数量和刷新按钮。列表中的每个条目包含封面、名称、类型与时长，以及播放/进入下一级的操作图标；已播放过的条目会显示绿色「✓ 已播放」徽标（已收藏条目也会显示对应标记）。本图可见多部电影带有「✓ 已播放」徽标。

### 我的收藏

<img src="docs/screenshots/device-v1.9-03-favorites.png" width="260" alt="我的收藏">

“我的收藏”页展示当前账号的收藏总数与同步状态（与飞牛账号同步），每条收藏包含封面、名称、类型说明以及右侧的取消收藏图标入口。取消收藏会触发二次确认。为避免暴露原始媒体封面，本图中的缩略图已统一隐藏并标注「已隐藏」。

### 播放页（竖屏，控制栏）

<img src="docs/screenshots/device-v1.9-04-player-portrait.png" width="260" alt="播放页竖屏">

竖屏播放页展示顶部标题栏（返回按钮与当前影片名称）和视频画面。底部控制区分为两行：最下方是整宽播放进度条与右侧时间显示，其上方是 7 个操作按钮，依次为上一个、播放/暂停、下一个、收藏、横竖屏切换、全屏和锁屏。控制栏在单击画面后显示，2 秒无操作自动隐藏。

### 播放页（横屏，控制栏）

<img src="docs/screenshots/device-v1.9-05-player-landscape.png" width="420" alt="播放页横屏">

横屏播放页展示沉浸式横屏视频画面，状态栏与标题栏隐藏，底部控制区的布局与竖屏一致：进度条固定在最底部，操作按钮排在其上方，并避开底部手势/导航安全区，方便在横屏下切换上一个/下一个、暂停、收藏、旋转、全屏和锁屏。

### 亮度手势提示

<img src="docs/screenshots/device-v1.9-06-brightness-hint.png" width="260" alt="亮度手势提示">

在非锁屏播放页的左半区上下滑动可调节播放器窗口亮度（上滑增亮、下滑变暗）。滑动过程中屏幕中央显示轻量胶囊提示，本图显示「亮度 77%」；松手约 0.8 秒后提示自动隐藏，且不会修改系统亮度设置。

### 音量手势提示

<img src="docs/screenshots/device-v1.9-07-volume-hint.png" width="260" alt="音量手势提示">

在非锁屏播放页的右半区上下滑动可调节媒体音量（上滑增大、下滑减小）。滑动过程中屏幕中央显示「音量 XX%」胶囊提示，本图显示「音量 100%」；离开播放页时会自动恢复进入前的媒体音量。

## 功能特性（v1.9.0）

- **账号登录**：可配置服务器地址、用户名和密码；登录 token 持久化，重启后自动进入主页；密码错误、服务器不可达、超时等均有中文提示。
- **可选记住密码**：勾选「记住密码」并登录成功后，使用 Android Keystore 的 AES-256-GCM 密钥加密保存密码，磁盘仅保存密文与 IV；可随时通过清除按钮或取消勾选删除。
- **媒体库/目录浏览**：主页展示带封面的媒体库；目录支持文件夹、剧集、季逐级下钻与返回、分页加载、封面加载、刷新；列表显示「已收藏」和本地「✓ 已播放」标记。
- **HLS 流式播放与静默续播**：通过飞牛服务端转码获取 HLS 清单，使用 Media3 ExoPlayer 播放；播放链接过期（HTTP 410/403/404）、网络超时/重置等错误会在后台刷新播放地址并从当前进度静默续播（最多 5 次退避重试）；开启记住密码时 token 失效可静默重新登录。
- **底部控制栏**：进度条固定在最底部，操作按钮排在其上方；包含上一个、播放/暂停、下一个、收藏、横竖屏切换、全屏、锁屏。
- **单击切换与自动隐藏**：单击画面显示/隐藏控制栏；显示后 2 秒无操作自动隐藏；点击按钮、拖动进度条、旋转、全屏、解锁等操作会重新计时。
- **上一个/下一个**：按当前目录或收藏列表队列切换，首尾项按钮置灰禁用；切换后同步标题、播放地址、收藏状态和播放进度。
- **手势调节亮度与音量**：非锁屏时，左半区上下滑调节播放器窗口亮度，右半区上下滑调节媒体音量；横向滑动不触发；滑动时显示中央胶囊提示（亮度/音量百分比），松手约 0.8 秒后隐藏；锁屏时手势无效。
- **退出自动恢复**：离开播放页（返回、退后台、销毁）时自动恢复进入前的媒体音量与窗口亮度，不永久修改系统亮度设置。
- **锁屏防误触**：锁屏后隐藏控制栏、标题栏与系统栏，仅保留视频；单击显示中央解锁按钮，再次点击解锁（两步解锁）；解锁按钮 2 秒未点击自动隐藏；锁定期间返回键不退出播放页。
- **全屏与横竖屏**：支持沉浸式全屏（隐藏状态栏、导航栏、标题栏）和横竖屏切换，也支持传感器自动旋转；退出一致恢复。
- **播放进度记忆与「✓ 已播放」**：本地持久化每个视频的播放位置，再次打开自动续播（接近结尾时从头播放）；实际播放达到 5 秒后标记已播放，并在目录/收藏列表显示「✓ 已播放」。
- **账号同步收藏与「我的收藏」**：收藏/取消收藏直接读写飞牛账号服务端；取消收藏需二次确认；「我的收藏」从服务端拉取，列表内取消收藏后同步刷新。

## 技术栈与项目结构

- 语言：Java 17
- 构建：Gradle 9.9.4（wrapper）+ Android Gradle Plugin 9.2.1
- UI：AndroidX AppCompat、RecyclerView、ConstraintLayout、Material Components
- 播放：AndroidX Media3 ExoPlayer 1.11.2（含 HLS）
- 存储：`SharedPreferences`（会话、播放进度、收藏旧数据迁移）；Android Keystore（记住密码）
- 网络：`HttpURLConnection`/`HttpsURLConnection`，自定义 TLS 证书指纹校验（TOFU）
- 测试：JUnit 4.13.2

```text
.
├── app/
│   ├── build.gradle                 # 应用配置、依赖与签名读取
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/feiniu/player/
│       │   │   ├── ApiClient.java                # 登录、目录、播放、收藏 API
│       │   │   ├── LoginActivity.java            # 登录页
│       │   │   ├── MainActivity.java             # 媒体库主页
│       │   │   ├── BrowseActivity.java           # 目录逐级浏览
│       │   │   ├── PlayerActivity.java           # 播放页、控制栏、手势、锁屏
│       │   │   ├── FavoritesActivity.java        # 我的收藏
│       │   │   ├── GesturePolicy.java            # 手势判定纯逻辑
│       │   │   ├── PlaybackPolicy.java           # 进度/已播策略
│       │   │   ├── PlaybackRecoveryPolicy.java   # 播放错误恢复策略
│       │   │   ├── PlaybackStore.java            # 本地播放进度存储
│       │   │   ├── CredentialStore.java          # Keystore 记住密码
│       │   │   ├── SessionManager.java           # 登录会话
│       │   │   ├── PosterLoader.java             # 封面加载与缓存
│       │   │   └── ...                           # 数据模型、适配器、TLS 支持
│       │   └── res/                              # 布局、图标、主题、字符串
│       └── test/java/com/feiniu/player/          # 单元测试
├── docs/
│   ├── API_NOTES.md                 # 飞牛影视接口笔记
│   ├── VERIFICATION.md              # 历次构建/真机/模拟器验证记录
│   └── screenshots/                 # README 使用的 v1.9.0 真机截图
├── scripts/
│   ├── build.sh                     # 构建 debug APK
│   └── api_probe.py                 # 接口冒烟探测脚本
├── CHANGELOG.md                     # v1.0–v1.9 版本演进记录
├── build.gradle
├── settings.gradle
└── gradlew / gradlew.bat
```

## 构建与运行

### 环境要求

- JDK 17 或更高版本（`JAVA_HOME` 指向可用 JDK）
- Android SDK：platform `android-37.0`、build-tools `36.0.0`
- 首次构建需联网下载 Gradle 与 AndroidX/Media3 依赖
- 如 SDK 不在默认位置，设置 `ANDROID_HOME`，或在项目根目录创建被 `.gitignore` 忽略的 `local.properties`，写入 `sdk.dir=<你的 Android SDK 路径>`

### 构建 debug APK

```bash
./gradlew --no-daemon :app:assembleDebug
# 也可以使用脚本自动探测常见 JDK/SDK 位置
./scripts/build.sh
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

### 构建 release APK 与签名配置

仓库**不包含**签名文件与口令。请自行生成 keystore：

```bash
keytool -genkeypair -v -keystore release.jks -alias feiniu-release \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass '<你的 keystore 口令>' -keypass '<你的 key 口令>' \
  -dname "CN=Feiniu Player, OU=Personal, O=Feiniu, L=Beijing, ST=Beijing, C=CN"
```

在项目根目录创建 `keystore.properties`（该文件与 `*.jks` 已被 `.gitignore` 排除）：

```properties
storeFile=release.jks
storePassword=<你的 keystore 口令>
keyAlias=feiniu-release
keyPassword=<你的 key 口令>
```

然后执行：

```bash
./gradlew --no-daemon :app:assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`。若未提供 `keystore.properties`，release 构建将不会应用自定义签名配置。

### 运行

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

打开应用后，在登录页填写你的飞牛影视服务器地址、用户名和密码即可使用。

### 单元测试

```bash
./gradlew --no-daemon :app:testDebugUnitTest
```

## 版本信息

| 项目 | 值 |
| --- | --- |
| 包名 | `com.feiniu.player` |
| versionName | `1.9.0` |
| versionCode | `10` |
| minSdk | `24` |
| targetSdk | `36` |
| compileSdk | `37` |

完整版本演进见 [CHANGELOG.md](CHANGELOG.md)，构建、功能与真机/模拟器验证细节见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

## 说明与免责声明

- 本项目为个人自用的第三方客户端，与飞牛官方无关联，未获得官方授权或认可。
- 使用前需自备可访问的飞牛（fnOS）影视服务器与账号；应用仅调用你配置的服务器接口，不提供任何媒体内容。
- 请遵守所在地法律法规及服务器所在网络的使用规定，仅用于访问你有权访问的内容。
- 本项目按现状提供，不保证与任意飞牛版本的接口兼容；因使用本软件产生的任何数据、账号或播放问题由使用者自行承担。
- 应用默认保留系统 CA 校验，并对单张自签名证书采用首次信任（TOFU）策略；首次连接请确保处于可信网络。

## 支持作者 / 捐款

个人创作不易，感谢捐款，多少不限。如果这个项目对你有帮助，欢迎扫码捐赠支持后续维护与更新。

<img src="docs/donate.jpg" width="220" alt="捐款二维码">
