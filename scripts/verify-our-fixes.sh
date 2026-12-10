#!/usr/bin/env bash
# 八项自有修复的守门脚本：合并上游后先跑这个，任何一项被上游盖掉就报红。
#   bash scripts/verify-our-fixes.sh            # 在仓库根目录跑
# 只做静态检查（本机没有 Android SDK / JDK 也能跑）；语义由 CI 的 core 测试兜底。
set -uo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"
A=android
APP=$A/app/src/main/java/app/iduanju
CORE=$A/core/src/main/kotlin/app/iduanju
fail=0

check() { # name, then a command to run
  local name=$1; shift
  if "$@" >/dev/null 2>&1; then
    printf '✅ %s\n' "$name"
  else
    printf '❌ %s\n' "$name"
    fail=$((fail+1))
  fi
}

# 1) 详情页换源不再有 12 源上限（三组顺序合并 + 去重，不截断）
check "1 换源无上限（mergeSwitchableSources，无 take(12) 截断）" \
  bash -c "grep -q 'internal fun mergeSwitchableSources' $APP/ui/detail/DetailScreen.kt && grep -q 'mergeSwitchableSourcesKeepsMoreThanTwelveSources' $APP/../../../../test/java/app/iduanju/ui/detail/SwitchSourcePlannerTest.kt && ! grep -q 'take(12)' $APP/ui/detail/DetailScreen.kt"

# 2) Cloudflare 验证收敛 + 验证失败停下来讲清楚（不再无限弹验证页）
check "2 CF 验证收敛 VerifyResult + MAX_CF_RETRIES + onVerifyFailed" \
  bash -c "grep -q 'onVerifyRequired: ((String) -> VerifyResult)?' $CORE/core/plugin/PluginHost.kt && grep -q 'MAX_CF_RETRIES' $CORE/core/plugin/PluginHost.kt && grep -q 'fun onVerifyFailed' $CORE/core/plugin/SiteSessions.kt && grep -q 'data class VerifyResult' $CORE/core/plugin/SiteSessions.kt"

# 3) TVBox 切分类钉顶（PinGridToTop + 每分类独立 grid state）
check "3 TVBox 切分类钉顶（PinGridToTop / selectCategory）" \
  bash -c "grep -q 'PinGridToTop' $APP/tvbox/TVBoxHubScreen.kt && grep -q 'fun selectCategory' $APP/tvbox/TVBoxHubModel.kt"

# 4) DNS-over-HTTPS 覆盖插件安装、应用更新、音乐等直连客户端
check "4 DoH 加密解析（插件/更新/音乐/TVBox 客户端均接入 DohDns）" \
  bash -c "[ \$(grep -rl 'core.net.DohDns' $A --include=*.kt | wc -l) -ge 6 ] && grep -q 'DohDns' $APP/update/AppUpdater.kt && grep -q 'DohDns' $APP/plugin/PluginStore.kt"

# 5) 应用内升级：只认本仓、SHA-256 校验、6h 节流、可关闭自动检测
check "5 应用内更新（REPO=feyakit/iDuanJu + SHA-256 + 6h 节流 + 自动检测开关）" \
  bash -c "grep -q 'const val REPO = \"feyakit/iDuanJu\"' $CORE/core/update/AppRelease.kt && grep -q 'SHA-256 不一致' $APP/update/AppUpdater.kt && grep -q 'AUTO_INTERVAL_MS = 6 \* 60 \* 60 \* 1000L' $APP/update/AppUpdater.kt && grep -q 'fun shouldAutoCheck' $CORE/core/update/AppRelease.kt && grep -q 'updateAutoCheckEnabled' $APP/update/AppUpdater.kt"

# 6) iOS 身份属于本仓（app.iduanju + 不生成 Info.plist，否则 CFBundleName 变 STV）
check "6 iOS 身份 app.iduanju + GENERATE_INFOPLIST_FILE: NO" \
  bash -c "grep -q 'PRODUCT_BUNDLE_IDENTIFIER: app.iduanju' project.yml && grep -q 'GENERATE_INFOPLIST_FILE: NO' project.yml && grep -rq \"CFBundleIdentifier'] == 'app.iduanju'\" .github/workflows/"

# 7) 小说书架顶部安全区（卡片不再压状态栏）
check "7 小说书架状态栏安全区（statusBarsPadding）" \
  bash -c "grep -q 'then(if (shelf && !searching) Modifier.statusBarsPadding() else Modifier)' $APP/novel/NovelScreen.kt"

# 8) 观看历史不把雪花 id 当标题，缺元数据自动补齐
check "8 历史标题（cleanTitle + HistoryMetaRepair）" \
  bash -c "grep -q 'fun cleanTitle' $CORE/core/history/WatchHistoryText.kt && [ -f $APP/plugin/HistoryMetaRepair.kt ] && grep -q 'HistoryMetaRepair.request()' $APP/plugin/PluginAccountManager.kt && grep -q 'cleanTitle' $APP/data/HongguoWebAccount.kt"

# 附带：版本号规则（Android + iOS 同步、versionCode = 上游 code*10 + 后缀）
check "9 版本号规则（scripts/android-version.sh --check）" \
  bash scripts/android-version.sh --check

echo
if [ "$fail" -eq 0 ]; then
  echo "全部通过：自有修复 8 项 + 版本规则都在。"
else
  echo "有 $fail 项没通过，先修再合。"
fi
exit "$fail"
