#!/usr/bin/env bash
# 自有修复守门脚本：合并上游后先跑这个，任何一项被上游盖掉就报红。
#   bash scripts/verify-our-fixes.sh            # 在仓库根目录跑
# 只做静态检查（本机没有 Android SDK / JDK 也能跑）；语义由 CI 的 core 测试兜底。
#
# 2026-12-17 最终口径（用户确认）：全量跟上游（TVBox/苹果 CMS 随 1.0.34 一并移除，TV 端零定制），
# 只保留 5 项自有修复 + iOS 身份 + 版本规则：
#   1) DoH（DohDns）
#   2) CF 验证修复（putHeader / learnedUA / 共享 cookie 池与站点身份）
#   3) 验证失败停止重试（VerifyResult + MAX_CF_RETRIES + onVerifyFailed / 浏览器内核兜底）
#   4) 红果观看历史标题（WatchHistoryText / HistoryMetaRepair / displayTitle）
#   5) 应用内更新指向本仓（AppRelease.REPO = feyakit/iDuanJu）
# 另：小说书架安全区与换源无上限已由上游自带，不再单独检查；TVBox 切分类钉顶随 TVBox 移除作废。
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

# 1) DNS-over-HTTPS 覆盖插件安装、应用更新、音乐、播放器等直连客户端 + 设置开关
check "1 DoH 加密解析（DohDns + 插件/更新/音乐/播放器客户端 + 设置开关）" \
  bash -c "[ -f $CORE/core/net/DohDns.kt ] && [ \$(grep -rl 'core.net.DohDns' $A --include=*.kt | wc -l) -ge 6 ] && grep -q 'DohDns' $APP/update/AppUpdater.kt && grep -q 'DohDns' $APP/plugin/PluginStore.kt && grep -q 'DohDns' $APP/ui/player/PlayerMedia.kt && grep -q 'updateDnsOverHttps' $APP/data/SettingsStore.kt"

# 2) Cloudflare 验证修复：UA 由验证身份覆盖（putHeader）+ 验证身份共享（learnedUA / SiteSessions / CookiePool）
check "2 CF 验证修复（putHeader + learnedUA + SiteSessions/CookiePool + 浏览器内核兜底）" \
  bash -c "grep -q 'fun putHeader' $CORE/core/plugin/PluginHost.kt && grep -q 'SiteSessions.identityFor' $CORE/core/plugin/PluginHost.kt && grep -q 'var learnedUA' $CORE/core/plugin/PluginHost.kt && [ -f $CORE/core/plugin/SiteSessions.kt ] && [ -f $CORE/core/plugin/CookiePool.kt ] && [ -f $APP/plugin/BrowserFetch.kt ] && [ -f $CORE/core/plugin/PluginHost.kt ] && [ -f android/core/src/test/kotlin/app/iduanju/core/plugin/SiteCFTest.kt ]"

# 3) 验证失败停止重试：VerifyResult / MAX_CF_RETRIES / onVerifyFailed 失败预算，不再无限弹验证页
check "3 验证失败停止重试（VerifyResult + MAX_CF_RETRIES + onVerifyFailed）" \
  bash -c "grep -q 'onVerifyRequired: ((String) -> VerifyResult)?' $CORE/core/plugin/PluginHost.kt && grep -q 'MAX_CF_RETRIES' $CORE/core/plugin/PluginHost.kt && grep -q 'fun onVerifyFailed' $CORE/core/plugin/SiteSessions.kt && grep -q 'data class VerifyResult' $CORE/core/plugin/SiteSessions.kt"

# 4) 红果观看历史不把雪花 id 当标题，缺元数据自动补齐
check "4 红果观看历史标题（cleanTitle + displayTitle + HistoryMetaRepair）" \
  bash -c "grep -q 'fun cleanTitle' $CORE/core/history/WatchHistoryText.kt && [ -f $APP/plugin/HistoryMetaRepair.kt ] && grep -q 'HistoryMetaRepair.request()' $APP/plugin/PluginAccountManager.kt && grep -q 'displayTitle' $APP/data/LibraryStore.kt && grep -q 'cleanTitle' $APP/data/HongguoWebAccount.kt"

# 5) 应用内更新只认本仓（上游 REPO 是 my-name-is-alan/iDuanJu，必须改回）
check "5 应用内更新（REPO=feyakit/iDuanJu + SHA-256 + 6h 节流 + 自动检测开关）" \
  bash -c "grep -q 'const val REPO = \"feyakit/iDuanJu\"' $CORE/core/update/AppRelease.kt && grep -q 'SHA-256 不一致' $APP/update/AppUpdater.kt && grep -q 'AUTO_INTERVAL_MS = 6 \* 60 \* 60 \* 1000L' $APP/update/AppUpdater.kt && grep -q 'fun shouldAutoCheck' $CORE/core/update/AppRelease.kt && grep -q 'updateAutoCheckEnabled' $APP/update/AppUpdater.kt"

# 6) iOS 身份属于本仓（app.iduanju + 不生成 Info.plist，否则 CFBundleName 变 STV）
check "6 iOS 身份 app.iduanju + GENERATE_INFOPLIST_FILE: NO" \
  bash -c "grep -q 'PRODUCT_BUNDLE_IDENTIFIER: app.iduanju' project.yml && grep -q 'GENERATE_INFOPLIST_FILE: NO' project.yml && grep -rq \"CFBundleIdentifier'] == 'app.iduanju'\" .github/workflows/"

# 7) 版本号规则（Android + iOS 同步、versionCode = 上游 code*10 + 后缀）
check "7 版本号规则（scripts/android-version.sh --check）" \
  bash scripts/android-version.sh --check

# 8) 反向守门：TVBox / 苹果 CMS 已随上游移除，TV 端零定制（无残留目录/引用/影视仓/悬浮入口）
check "8 TVBox/苹果CMS 已彻底移除 + TV 端无本仓定制（无影视仓）" \
  bash -c "[ ! -d $APP/tvbox ] && [ ! -d $CORE/core/tvbox ] && [ ! -d $CORE/core/cms ] && [ ! -d STV/TVBox ] && [ ! -d $APP/ui/tv/tvbox ] && ! grep -rq 'core.tvbox\\|core.cms\\|MacCMS\\|影视仓' $A --include=*.kt --include=*.kts && ! grep -rq '影视仓' STV --include=*.swift"

echo
if [ "$fail" -eq 0 ]; then
  echo "全部通过：自有修复 5 项 + iOS 身份 + 版本规则 + TVBox/CMS 移除守门。"
else
  echo "有 $fail 项没通过，先修再合。"
fi
exit "$fail"
