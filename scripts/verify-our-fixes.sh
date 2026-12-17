#!/usr/bin/env bash
# 自有修复守门脚本：合并上游后先跑这个，任何一项被上游盖掉就报红。
#   bash scripts/verify-our-fixes.sh            # 在仓库根目录跑
# 只做静态检查（本机没有 Android SDK / JDK 也能跑）；语义由 CI 的 core 测试兜底。
#
# 2026-12-17 起：TVBox / 苹果 CMS 随上游 1.0.34 一同移除（用户决定跟上游），
# 因此原第 3 项「TVBox 切分类钉顶」与 TV 端「影视仓」入口作废，不再检查。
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

# 1) 详情页换源不再有 12 源上限（合并 + 去重，不截断）
check "1 换源无上限（mergeSwitchableSources，无 take(12) 截断）" \
  bash -c "grep -q 'internal fun mergeSwitchableSources' $APP/ui/detail/DetailScreen.kt && grep -q 'mergeSwitchableSourcesKeepsMoreThanTwelveSources' $APP/../../../../test/java/app/iduanju/ui/detail/SwitchSourcePlannerTest.kt && ! grep -q 'take(12)' $APP/ui/detail/DetailScreen.kt"

# 2) Cloudflare 验证收敛 + 验证失败停下来讲清楚（不再无限弹验证页）
check "2 CF 验证收敛 VerifyResult + MAX_CF_RETRIES + onVerifyFailed" \
  bash -c "grep -q 'onVerifyRequired: ((String) -> VerifyResult)?' $CORE/core/plugin/PluginHost.kt && grep -q 'MAX_CF_RETRIES' $CORE/core/plugin/PluginHost.kt && grep -q 'fun onVerifyFailed' $CORE/core/plugin/SiteSessions.kt && grep -q 'data class VerifyResult' $CORE/core/plugin/SiteSessions.kt"

# 3) DNS-over-HTTPS 覆盖插件安装、应用更新、音乐等直连客户端
check "3 DoH 加密解析（插件/更新/音乐/播放器客户端均接入 DohDns）" \
  bash -c "[ \$(grep -rl 'core.net.DohDns' $A --include=*.kt | wc -l) -ge 6 ] && grep -q 'DohDns' $APP/update/AppUpdater.kt && grep -q 'DohDns' $APP/plugin/PluginStore.kt && grep -q 'DohDns' $APP/ui/player/PlayerMedia.kt"

# 4) 应用内升级：只认本仓、SHA-256 校验、6h 节流、可关闭自动检测
check "4 应用内更新（REPO=feyakit/iDuanJu + SHA-256 + 6h 节流 + 自动检测开关）" \
  bash -c "grep -q 'const val REPO = \"feyakit/iDuanJu\"' $CORE/core/update/AppRelease.kt && grep -q 'SHA-256 不一致' $APP/update/AppUpdater.kt && grep -q 'AUTO_INTERVAL_MS = 6 \* 60 \* 60 \* 1000L' $APP/update/AppUpdater.kt && grep -q 'fun shouldAutoCheck' $CORE/core/update/AppRelease.kt && grep -q 'updateAutoCheckEnabled' $APP/update/AppUpdater.kt"

# 5) iOS 身份属于本仓（app.iduanju + 不生成 Info.plist，否则 CFBundleName 变 STV）
check "5 iOS 身份 app.iduanju + GENERATE_INFOPLIST_FILE: NO" \
  bash -c "grep -q 'PRODUCT_BUNDLE_IDENTIFIER: app.iduanju' project.yml && grep -q 'GENERATE_INFOPLIST_FILE: NO' project.yml && grep -rq \"CFBundleIdentifier'] == 'app.iduanju'\" .github/workflows/"

# 6) 小说书架顶部安全区（卡片不再压状态栏）
check "6 小说书架状态栏安全区（statusBarsPadding）" \
  bash -c "grep -q 'then(if (shelf && !searching) Modifier.statusBarsPadding() else Modifier)' $APP/novel/NovelScreen.kt"

# 7) 观看历史不把雪花 id 当标题，缺元数据自动补齐
check "7 历史标题（cleanTitle + HistoryMetaRepair）" \
  bash -c "grep -q 'fun cleanTitle' $CORE/core/history/WatchHistoryText.kt && [ -f $APP/plugin/HistoryMetaRepair.kt ] && grep -q 'HistoryMetaRepair.request()' $APP/plugin/PluginAccountManager.kt && grep -q 'cleanTitle' $APP/data/HongguoWebAccount.kt"

# 附带：版本号规则（Android + iOS 同步、versionCode = 上游 code*10 + 后缀）
check "8 版本号规则（scripts/android-version.sh --check）" \
  bash scripts/android-version.sh --check

# 反向守门：TVBox / 苹果 CMS 已随上游移除，不应留下半套代码（会直接编不过）
check "9 TVBox/苹果CMS 已彻底移除（无残留目录与引用）" \
  bash -c "[ ! -d $APP/tvbox ] && [ ! -d $CORE/core/tvbox ] && [ ! -d $CORE/core/cms ] && [ ! -d STV/TVBox ] && ! grep -rq 'core.tvbox\\|core.cms\\|MacCMS' $A --include=*.kt --include=*.kts"

echo
if [ "$fail" -eq 0 ]; then
  echo "全部通过：自有修复 7 项 + 版本规则 + TVBox/CMS 移除守门。"
else
  echo "有 $fail 项没通过，先修再合。"
fi
exit "$fail"
