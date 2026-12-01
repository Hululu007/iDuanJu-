# 发版手册（Android 应用内升级 / 正式 Release）

这份文档是**可执行的**：照做就能发一个能被应用内升级收到的 Android 版本。
规则由 `scripts/android-version.sh` 强制，不靠记忆。

- 本仓应用内升级读的是 **`feyakit/iDuanJu` 自己的 Release**，不是上游（上游包签名不同，装不上去）。
  代码：`android/core/.../update/AppRelease.kt`（解析）、`android/app/.../update/AppUpdater.kt`（下载/校验/安装）。
- 发 Release 的有两个 workflow：
  - **`release.yml`（常规路径）**：推 tag `v<ver>-android` 即构建 Android 并建 Release（只挂 APK）。
    构建逻辑与手动打包共用 `_android-apk.yml`，tag 版本与 `versionName` 不一致直接 fail、不构建。
  - **`release-on-tag.yml`（旧的“全平台”路径）**：推 `v*`（**不带** `-android`）会去建 iOS + macOS + Windows +
    Android 四条线。本项目只做移动端，**不要**推这种 tag，除非确实要发 PC 包。
  - **`release-ios.yml`（iOS 未签名 ipa，跟 tag 并行）**：`release.yml` 收到同一个 tag 时它也在跑，
    在 macOS 上构未签名 ipa，等 Android 的 Release 建好后再 `gh release upload` 挂到**同一个 Release**上
    （不自己建 Release、不动 APK、不改 draft/prerelease）。它与 Android 发版**完全解耦**：它红了只说明 ipa 没出来，
    APK 和 Release 照旧按 3~5 分钟出。iOS 构建逻辑只有一份 → `_ios-ipa.yml`（`package.yml` 手动打包也调它）。
  `package.yml` 只有 `workflow_dispatch`、`permissions: contents: read`，**只出 artifact（Android + iOS），不发 Release**；
  PC（Windows/macOS）两个 job 已移除，源码保留不再构建。
- 客户端只认 **tag 以 `-android` 结尾、非 draft、带 `.apk` 资产** 的 Release（**不排除 prerelease**，见 ④），按 tag 里的版本号判断新旧。

---

## 1. 版本号规则

| 场景 | versionName | versionCode | 推的 tag | CI 产出的 Release |
|---|---|---|---|---|
| 跟上游 1.0.5 | `1.0.5-android` | `1050` | `v1.0.5` | `v1.0.5-android`（APK）+ `v1.0.5`（iOS/macOS/Windows） |
| 自有修复 1 | `1.0.5.1-android` | `1051` | `v1.0.5.1` | `v1.0.5.1-android` + `v1.0.5.1` |
| 自有修复 2 | `1.0.5.2-android` | `1052` | `v1.0.5.2` | … |
| 上游升到 1.0.6 | `1.0.6-android` | `1060` | `v1.0.6` | 后缀归零 |
| 上游 1.0.6 + 我们的整包改动 | `1.0.6.0-android` | `1060` | `v1.0.6.0-android` | `v1.0.6.0-android`（APK） |

- **版本号跟上游**：上游发 1.0.5，本仓就写 `1.0.5`，不自造 1.0.5-fork。
- **第四位纯数字，从 0 起**：`0` = 上游基线 + 我们的整包改动；之后的自有修复 +1：`1.0.6.0` → `1.0.6.1`。
- **versionCode = 上游 versionCode × 10 + 后缀序**。上游 1.0.5 的 code 是 105 → 本仓 1050 / 1051 / 1052；上游 1.0.6 的 code 是 106 → 1060。
- 上游升版时上游 code 变了，脚本要求你显式给出（`scripts/android-version.sh 1.0.6 106`），避免猜。

```bash
scripts/android-version.sh --check          # 校验当前文件是否符合规则（不合规 exit 1）
scripts/android-version.sh 1.0.5.1          # 写 versionName/versionCode + 同步 android/README.md
scripts/android-version.sh 1.0.5.2 --dry-run # 只算不写
```

### 硬约束（违反 → 应用内升级静默失效，或把测试包推给所有人）

**① 后缀必须是纯数字点分，不能用 `1.0.5-fix1`。**
`AppRelease.parseVersion` 的正则是 `^v?(\d+(?:\.\d+)*)`，遇到 `-` 就停：

- `1.0.5-fix1-android` → `[1, 0, 5]`，与 `1.0.5` **相等**，`compare` 返回 0，永远不提示更新；
- `1.0.5.1-android` → `[1, 0, 5, 1]`，`compare` 补 0 后 `[1,0,5,1] > [1,0,5,0]` ✓。

单测锁死这条：`android/core/src/test/kotlin/app/iduanju/core/AppReleaseTest.kt` 的 `fourPartSuffixIsNewer`。

**② versionCode 必须严格递增**，否则系统拒绝覆盖安装（`INSTALL_FAILED_VERSION_DOWNGRADE`），
而应用内升级会表现为「下载完点安装没反应」。脚本已加单调性检查。
注意本仓已从旧规则的 `105` 迁到 `1050`：`1050 > 105`，已装 `1.0.5 (105)` 的设备能正常覆盖。

**③ 必须用分发证书签名，且证书不能换。**
keystore 来自仓库 secrets：

| secret | 用途 |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | 分发 keystore（base64） |
| `ANDROID_KEYSTORE_PASSWORD` | store/key 密码（alias 固定 `iduanju`） |

本仓分发证书 SHA-256：`76d0741aa40b74d44d1cd75658ce8b5d19816fcf487de3e3c6e89d0500c680f1`
（`CN=feyakit, OU=iDuanJu fork`，notBefore 2026-11-30）。CI 在 `release-on-tag.yml` /
`publish-existing.yml` 里钉死这个值——换证书等于换签名，**老用户必须先卸载才能装新包（会丢本地数据）**，
所以只在明确决定换证书时改那两行。

> **已验证（2026-12-01）**：CI 产物 run `46565368084` 的 `android-apk`（63,102,129 字节，
> SHA-256 `92ed1f5d…`）与小米9 上已装的 `app.iduanju 1.0.5` 是同一个包、同一把证书
> **`76d0741a…`**（前 8 位 `76d0741a`），即 CI 的 keystore 就是用户当前安装的那把 →
> 后续正式版可**直接覆盖安装**，无需卸载、不丢数据，应用内升级路径成立。
> 此前 CI 里钉的是 `a0750fb0…`（旧/上游证书），会让 publish 步骤 `grep -qi` 直接失败，已在本仓修正。

### ④ 客户端不区分 prerelease —— **需用户选择**

`AppRelease.newestAndroid()` 只跳过 `draft`，**不跳过 `prerelease`**：

```kotlin
if (r.optBoolean("draft") || !tag.endsWith("-android")) continue   // 没有 prerelease 判断
```

所以一个 `-android` 结尾、带 `.apk` 的**预发布**也会被当成正式新版推给所有用户。
两种做法，二选一（**待用户拍板，默认按 (a) 执行**）：

- **(a) 只靠命名约定（零改动，推荐先用这条）**
  测试包 tag 一律**不以 `-android` 结尾**（例如 `test-20261201-105lp`）；只有要推给用户的包才用
  `vX.Y.Z[.n]-android`。现网唯一的 `test-20261201-105lp` 正是这样，当前不会被推送。
- **(b) 改代码过滤（更保险，但会禁掉灰度）**
  在 `newestAndroid()` 里加 `r.optBoolean("prerelease")` 跳过，约 1 行 + 单测。
  代价：以后想用 prerelease 做灰度/内测推送就没了，需要另开通道。
  这条**要单独开 PR 且需用户点头再合并**，本 PR 只写文档、不改代码。

---

## 2. 发版前检查清单

- [ ] `scripts/android-version.sh --check` 通过，versionCode 比上一版大
- [ ] 版本基线对齐上游（上游发新版时：`project.yml` 的 `MARKETING_VERSION` 同步改）
- [ ] `project.yml` 的 `MARKETING_VERSION` / `CURRENT_PROJECT_VERSION` 与 tag 版本一致（iOS ipa 直接用它们，
      不一致 `_ios-ipa.yml` 在构建前就 fail，不会发出对不上的包）
- [ ] 想好 `docs/releases/v<tag>.md`（可选；存在则被用作 Release 说明，否则自动生成）
- [ ] 测试包 tag 不以 `-android` 结尾（见 ④，否则会被当成正式版推给所有人）
- [ ] tag 名形如 `v1.0.5.2-android`：以 `v` + 数字开头、**以 `-android` 结尾**（`release.yml` 只认这个形状；
      推不带 `-android` 的 `v1.0.5.2` 会落到旧的 `release-on-tag.yml` 去构建 PC 包，本项目不需要）
- [ ] 同名 Release 不存在（CI 拒绝覆盖已存在的 Release，换后缀号重发）
- [ ] 已合入 `main`（tag 从 main 的提交打；CI 用 tag 指向的提交构建）
- [ ] 手机侧准备：`设置 → 应用 → i短剧 → 安装未知应用` 允许（首次升级时 App 会引导）

## 3. 发版步骤

```bash
# 1) 改版本号（走 PR 合入 main）
scripts/android-version.sh 1.0.5.2
scripts/android-version.sh --check

# 2) 可选：本地跑纯 JVM 单测（不需要 Android SDK）
(cd android && ./gradlew :core:test --tests 'app.iduanju.core.AppReleaseTest')

# 3) 合入 main 后，推“带 -android”的 tag —— 这一步就会自动出包并发 Release
git tag v1.0.5.2-android && git push origin v1.0.5.2-android
```

`release.yml` 收到 tag 后：

1. 复用 `_android-apk.yml`：先校验 tag 版本 == `build.gradle.kts` 的 `versionName`（不一致直接失败，不构建），
   再用分发证书构建，`apksigner --print-certs` 校验证书 pin，`aapt dump badging` 读出 versionCode/versionName；
2. `publish` job：再复核一遍 tag/版本、拒绝覆盖已存在的 Release；
3. APK 重命名为 `iDuanJu-<version>-android.apk` + `SHA256SUMS.txt`，写 notes（`docs/releases/<tag>.md` 优先）；
4. `gh release create <tag> … --verify-tag`（正式版，非 draft、非 prerelease）；
5. 最后自检：release 非 draft、恰好一个 `.apk` 资产、size 正常、资产带 `sha256:` digest。

**手动兜底**（CI 挂掉或要发一次特殊包时，1.0.5.1 就是这么发的）：

```bash
gh workflow run package.yml --ref main          # 只出 artifact，不发 Release
gh run download <run-id> -n android-apk -D dist/android
# 校验 versionName/versionCode/证书，再手动建 Release：
gh release create v1.0.5.2-android dist/android/iDuanJu-1.0.5.2-android.apk \
  --target <main 的完整 sha> --title "i短剧 Android 1.0.5.2 (v1.0.5.2-android)" --notes-file notes.md
```

## 4. 发完怎么验收

```bash
export GH_CONFIG_DIR=$HOME/.config/gh
gh release view v1.0.5.2-android -R feyakit/iDuanJu --json tagName,isDraft,isPrerelease,assets \
  --jq '{tag:.tagName,draft:.isDraft,pre:.isPrerelease,assets:[.assets[]|{name,size,digest}]}'
```

不想推 tag 的自测办法：Actions → `release android` → Run workflow，填 tag（甚至可以是还没创建的 tag），
`dry_run=true`（默认）只做版本校验+构建+签名校验，不建 Release。

- [ ] `isDraft=false`、`isPrerelease=false`
- [ ] 资产名以 `.apk` 结尾（客户端只认 `*.apk`），size 和 digest 都在
- [ ] 手机实测：旧版打开 App（启动自动检查，6 小时节流）或「我的 → 检查更新」→ 弹「发现新版本」→ 更新 → 安装 → **数据保留**

客户端行为细节：自动检查最多每 6 小时一次、失败静默；「我的 → 检查更新」必定查询并报告结果；
「忽略此版本」按 tag 记住，换 tag 后会再提示。

## 5. 常见故障

| 现象 | 原因 | 处理 |
|---|---|---|
| 点安装提示「应用未安装 / 解析包出错」 | 签名与已装包不一致 | 用同一 keystore；确实换过证书则卸载重装 |
| 下载完点安装毫无反应 | versionCode 没涨 | 重新按规则递增后重发 |
| 「检查更新」说已是最新 | tag 不以 `-android` 结尾 / Release 还是 draft / versionName 没涨 / 点过「忽略此版本」 | 对照第 1、4 节 |
| CI publish 挂在 `grep -qi` 证书 | pin 与 keystore 不符 | 用 `apksigner verify --print-certs <apk>` 取新值，同步改两个 workflow |
| `Release v1.0.5.1-android already exists; refusing to overwrite` | tag 复用 | 换后缀号（1.0.5.2）重发 |
| 预发布包被当成正式版推给用户 | 测试包 tag 也以 `-android` 结尾了（客户端不看 prerelease） | 测试包改名重发，见 ④ |
| 检查更新报「请求过于频繁」 | GitHub 未认证 API 限流（60 次/小时/IP） | 等一小时；或后续给客户端加 token 缓存 |
| 提示「请允许安装未知应用」 | Android 8+ 需要 `REQUEST_INSTALL_PACKAGES` 授权 | 按引导去设置里允许，返回再点「安装」 |
| Release 上没有 `.ipa` | `release ios`（`release-ios.yml`）失败了；iOS 慢（冷缓存 ~40 分钟） | 看那个 run 的日志；Actions → `release ios` → Run workflow 填同一个 tag 重跑，见第 6 节 |

---

## 6. iOS 未签名 ipa（自签用）

一次推 tag `v<ver>-android` = **一个已签名 APK + 一个未签名 ipa**，挂在**同一个 Release** 上：

| 谁出 | workflow | 耗时 | 产物 |
|---|---|---|---|
| Android | `release.yml`（`apk` → `publish`） | 3~5 分钟 | `iDuanJu-<ver>-android.apk` + `SHA256SUMS.txt`，Release 由它创建 |
| iOS | `release-ios.yml`（并行，不参与建 Release） | **冷缓存 ~40 分钟**，暖缓存 10~20 分钟 | `iDuanJu-<ver>-unsigned.ipa` + `SHA256SUMS-ios.txt`，等 Release 出现后 `gh release upload` |

- **两条线互不阻塞**：`release.yml` 一个字节都没改，Android 该多久还是多久；`release-ios.yml` 红了只是「这次没有 ipa」，
  APK、Release、应用内升级全都不受影响。iOS 构建逻辑只有一份（`_ios-ipa.yml`），`package.yml` 手动打包也调它。
- **ipa 一律未签名**：仓库里没有任何 Apple 证书/描述文件。安装要自己签：**全能签**、Sideloadly、AltStore、巨魔（TrollStore）都行。
  bundle id `app.iduanju`、显示名「i短剧」、最低 iOS 16（改了 bundle id 等于换了一个 App，老用户要先用「导出备份」）。
- **上传前硬校验**（任一条不过就不上传，宁缺勿错）：`CFBundleIdentifier=app.iduanju`、`CFBundleName` 与 `CFBundleDisplayName`=「i短剧」、
  `CFBundleShortVersionString`=tag 版本、`CFBundleVersion`=versionCode 规则值（`(A*100+B*10+C)*10+第四位`）、
  `Payload/STV.app/<CFBundleExecutable>` 非空、`CFBundleSupportedPlatforms` 含 `iPhoneOS`。
  `project.yml` 的 `MARKETING_VERSION` / `CURRENT_PROJECT_VERSION` 必须等于 tag 版本，否则 `_ios-ipa.yml` 构建前就 fail。
- **只加资产，不改 Release**：只 `gh release upload` ipa 与 `SHA256SUMS-ios.txt`；不建 Release、不覆盖已有 APK、
  不动 `SHA256SUMS.txt`、不改 draft/prerelease（客户端 `AppRelease.newestAndroid()` 只认 `*.apk`，多一个 ipa 无影响）。
- **手动回补**（某个 Release 缺 ipa 时）：

```bash
gh workflow run release-ios.yml -R feyakit/iDuanJu --ref main -f tag=v1.0.5.2-android   # 重跑一次 iOS 构建并自动上传
# 或者直接拿那次 run 的 artifact 手动挂：
gh run download <run-id> -n ios-unsigned -R feyakit/iDuanJu -D dist/ios
gh release upload v1.0.5.2-android -R feyakit/iDuanJu dist/ios/iDuanJu-1.0.5.2-unsigned.ipa
```

- 本地自验（不需要 Xcode）：

```bash
python3 - <<'PY'
import plistlib, zipfile
with zipfile.ZipFile('iDuanJu-1.0.6.2-unsigned.ipa') as z:
    info = plistlib.loads(z.read('Payload/STV.app/Info.plist'))
print(info['CFBundleIdentifier'], info['CFBundleName'], info['CFBundleShortVersionString'], info['CFBundleVersion'])
PY
```

> 首个 ipa：1.0.6.2 / build 1062，2026-12-01 手动挂到 `v1.0.6.2-android`（当时 `release-ios.yml` 还没上）。

