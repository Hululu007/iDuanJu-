# i短剧 Android

原生 Kotlin + Jetpack Compose，目标与 iOS 功能对齐。计划见 [PLAN_ZH.md](PLAN_ZH.md)，进度见 [PROGRESS.md](PROGRESS.md)。

当前版本：**1.0.11.0-android (1110)**（`versionName` / `versionCode` 见 `android/app/build.gradle.kts`）。版本号规则与发版步骤见根目录 [RELEASE.md](../RELEASE.md)，改版本号用 `scripts/android-version.sh`。

下载：前往 [本仓 Releases](https://github.com/feyakit/iDuanJu/releases) 取对应 `*-android` 包，SHA-256 见 Release 说明。测试包（`test-*` tag）是预发布，`app.iduanju` 与上游包签名不同，不能互相覆盖安装。

本仓在 v1.0.5 之上修了 Android 侧三处：TVBox 加固 JAR（饭太硬等 `csp_*Guard` 源）的沙箱 Context / SQLite / native 库加载；插件 Cloudflare 验证通过后被 UA 影子覆盖导致的重复验证循环；选集格子按集名长度自适应列数并支持长按查看完整名称。详见对应提交说明。

小说支持 CSS/Jsoup、JSONPath、部分 XPath / JS、GET/POST、分页、分组发现、预取、离线下载与同书换源。已用用户提供的合集 1335 检查；不是全部书源都可用，详见 [验收记录](../docs/novel-followup-20261117.md)。完整 Java/WebView 兼容、EPUB 文件导入与朗读尚未完成。

详情和阅读页的“缓存 / 下载”可下载后 50 / 200 章或全本，支持暂停、继续和预取章数设置。保持应用在前台，已完成章节可从离线条目读取。换源按同名同作者匹配，优先按章节标题接续。

## 要求
- minSdk 26 / targetSdk 35
- JDK 21（字节码目标 17）

## 构建
```bash
cd android
./gradlew :app:assembleDebug :app:assembleRelease
```
APK：`app/build/outputs/apk/{debug,release}/`

TVBox 的 Python 站点需要内嵌解释器（Chaquopy，构建时联网取 wheel，构建机要有 Python 3.11）：加 `-Pidj.python=true`，默认只打 ARM，
模拟器用 `-Pidj.abis=arm64-v8a,armeabi-v7a,x86_64`。不加该参数时 Python 站点显示「此版本未包含 Python 运行时」，其余功能相同。

GitHub Actions 使用固定分发签名；本地默认仍用调试签名。分发构建需要设置 `ANDROID_KEYSTORE_PATH` 与 `ANDROID_KEYSTORE_PASSWORD`，别名为 `iduanju`。不要提交私钥。
从旧调试签名包升级可能需要卸载重装，卸载会清除数据；先保存书源和插件配置。

## 红果取流
已同步 gateway `0613b49`：当前 Medusa 播放签名、复用健康匿名身份、同身份端点回退、最多 3 次身份恢复；筛选独立使用 551，按剧种加载面板。公开构建不写死设备 ID 或 SDK token。也可在“我的”填入自己的 `device_id,iid` 覆盖。上方新版已包含这些修复。

## 测试
```bash
./gradlew :core:test
./gradlew :core:test -Plive=1                          # 联网：注册+榜单
./gradlew :core:test -Plive=1 -PhgDevice=did,iid       # 联网：取流（需可用设备对）
```
