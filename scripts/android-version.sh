#!/usr/bin/env bash
# 按 RELEASE.md 的版本规则读写版本号（Android + iOS 同步；不需要 Android SDK，可在任意机器上跑）。
#
#   scripts/android-version.sh --check                 # 只校验：versionName/versionCode 与规则是否一致
#   scripts/android-version.sh 1.0.5.1                 # 写 versionName=1.0.5.1-android / versionCode=1051
#   scripts/android-version.sh 1.0.6 106               # 上游升版：显式给上游 versionCode
#   scripts/android-version.sh 1.0.5.2 --dry-run       # 只算不写
#
# 规则（详见 RELEASE.md）：
#   1) 版本号跟上游；自有修复加第四位纯数字：1.0.5 → 1.0.5.1 → 1.0.5.2
#   2) versionCode = 上游 versionCode * 10 + 后缀序（1.0.5 → 1050，1.0.5.1 → 1051）
#   3) 上游升版时后缀归零，versionCode 必须严格递增，否则设备装不上（INSTALL_FAILED_VERSION_DOWNGRADE）
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
GRADLE="$ROOT/android/app/build.gradle.kts"
README="$ROOT/android/README.md"
IOS_PROJECT="$ROOT/project.yml"

mode=write
dry=0
new_version=""
upstream_code=""

for arg in "$@"; do
  case "$arg" in
    --check) mode=check ;;
    --dry-run) dry=1 ;;
    -h|--help) sed -n '2,14p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "未知参数：$arg" >&2; exit 2 ;;
    *) if [ -z "$new_version" ]; then new_version="$arg"; elif [ -z "$upstream_code" ]; then upstream_code="$arg"; else echo "参数过多：$arg" >&2; exit 2; fi ;;
  esac
done

[ -f "$GRADLE" ] || { echo "找不到 $GRADLE" >&2; exit 1; }

cur_code=$(sed -n -E 's/^[[:space:]]*versionCode = ([0-9]+).*/\1/p' "$GRADLE" | head -1)
cur_name=$(sed -n -E 's/^[[:space:]]*versionName = "([^"]+)".*/\1/p' "$GRADLE" | head -1)
[ -n "$cur_code" ] && [ -n "$cur_name" ] || { echo "解析不了 $GRADLE 里的 versionCode/versionName" >&2; exit 1; }

ios_marketing=$(sed -n -E 's/^[[:space:]]*MARKETING_VERSION: "([^"]+)".*/\1/p' "$IOS_PROJECT" 2>/dev/null | head -1)
ios_build=$(sed -n -E 's/^[[:space:]]*CURRENT_PROJECT_VERSION: "([^"]+)".*/\1/p' "$IOS_PROJECT" 2>/dev/null | head -1)

cur_version=${cur_name%-android}
case "$cur_version" in
  *.*.*.*) cur_suffix=${cur_version##*.}; cur_base=${cur_version%.*} ;;
  *) cur_suffix=0; cur_base=$cur_version ;;
esac

# 后缀必须是纯数字点分：1.0.5-fix1 会被 AppRelease.parseVersion 截成 [1,0,5]，永远升不了级。
check_version() {
  local v=$1
  case "$v" in
    *[!0-9.]*|.*|*.) echo "版本号只能由数字和点组成：$v（不要 1.0.5-fix1 这种后缀）" >&2; exit 1 ;;
  esac
  if ! printf '%s' "$v" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+(\.[0-9]+)?$'; then
    echo "版本号必须是 1.0.5 或 1.0.5.1 这种形式：$v" >&2; exit 1
  fi
  case "$v" in
    *.*.*.0) echo "第四位从 1 起；纯上游版本直接写 1.0.5" >&2; exit 1 ;;
  esac
}

if [ "$mode" = check ]; then
  check_version "$cur_version"
  printf 'versionName=%s  versionCode=%s\n' "$cur_name" "$cur_code"
  printf 'iOS  project.yml MARKETING_VERSION=%s  CURRENT_PROJECT_VERSION=%s\n' "${ios_marketing:-?}" "${ios_build:-?}"
  if [ -n "$ios_marketing" ] && [ "$ios_marketing" != "$cur_version" ]; then
    echo "iOS 版本没跟上 Android：project.yml 是 $ios_marketing，Android 是 $cur_version。请运行 scripts/android-version.sh $cur_version" >&2
    exit 1
  fi
  if [ -n "$ios_build" ] && [ "$ios_build" != "$cur_code" ]; then
    echo "iOS build 号没跟上 Android：project.yml 是 $ios_build，Android versionCode 是 $cur_code。" >&2
    exit 1
  fi
  printf '触发 tag：v%s（CI 会另发 v%s-android）\n' "$cur_version" "$cur_version"
  if [ $(( cur_code % 10 )) -ne "$cur_suffix" ]; then
    echo "versionCode $cur_code 不满足新规则（应为 上游 code*10 + 后缀 $cur_suffix，例如 1050），" >&2
    echo "请运行：scripts/android-version.sh $cur_version" >&2
    exit 1
  fi
  echo "版本号符合 RELEASE.md 规则。"
  exit 0
fi

[ -n "$new_version" ] || { echo "缺版本号，例如：scripts/android-version.sh 1.0.5.1" >&2; exit 2; }
check_version "$new_version"

# 版本号本身不许倒退（1.0.5 → 1.0.4 这种一定不是发版）
if [ "$(printf '%s\n%s\n' "$cur_version" "$new_version" | sort -V | head -1)" != "$cur_version" ]; then
  echo "新版本 $new_version 低于当前 $cur_version，拒绝写入" >&2
  exit 1
fi

case "$new_version" in
  *.*.*.*) suffix=${new_version##*.}; base=${new_version%.*} ;;
  *) suffix=0; base=$new_version ;;
esac

if [ -n "$upstream_code" ]; then
  case "$upstream_code" in *[!0-9]*|'') echo "上游 versionCode 必须是整数：$upstream_code" >&2; exit 2 ;; esac
  code=$(( upstream_code * 10 + suffix ))
elif [ "$base" = "$cur_base" ]; then
  # 同一个上游基线内加后缀：沿用当前上游 code。
  # 若当前还是旧规则（105 而不是 1050），把当前 code 直接当上游 code，借此完成迁移。
  if [ $(( cur_code % 10 )) -eq "$cur_suffix" ]; then
    upstream=$(( (cur_code - cur_suffix) / 10 ))
  else
    upstream=$cur_code
  fi
  code=$(( upstream * 10 + suffix ))
else
  echo "基线从 $cur_base 换到 $base：请显式给出上游 versionCode（见上游 android/app/build.gradle.kts）" >&2
  echo "例如：scripts/android-version.sh $new_version 106" >&2
  exit 2
fi

if [ "$code" -le "$cur_code" ]; then
  echo "versionCode 必须严格递增：新 $code 必须 > 当前 $cur_code（否则设备装不上）" >&2
  exit 1
fi

new_name="${new_version}-android"
echo "versionName=$new_name  versionCode=$code（当前 $cur_name / $cur_code）"
echo "合并后打 tag：v$new_version"

if [ "$dry" = 1 ]; then
  echo "（--dry-run，未写入）"
  exit 0
fi

sed -i -E "s/^([[:space:]]*)versionCode = [0-9]+/\1versionCode = $code/" "$GRADLE"
sed -i -E "s/^([[:space:]]*)versionName = \"[^\"]*\"/\1versionName = \"$new_name\"/" "$GRADLE"
if [ -f "$README" ]; then
  sed -i -E "s/当前版本：\*\*[^*]+\*\*/当前版本：**$new_name ($code)**/" "$README"
fi
# iOS 跟同一套号：MARKETING_VERSION = 版本号，CURRENT_PROJECT_VERSION = versionCode
# （scripts/package.sh 从这里读版本，产物名 iDuanJu-<版本>-unsigned.ipa）
if [ -f "$IOS_PROJECT" ]; then
  sed -i -E "s/^([[:space:]]*MARKETING_VERSION: )\"[^\"]*\"/\1\"$new_version\"/" "$IOS_PROJECT"
  sed -i -E "s/^([[:space:]]*CURRENT_PROJECT_VERSION: )\"[^\"]*\"/\1\"$code\"/" "$IOS_PROJECT"
fi
echo "已写入 android/app/build.gradle.kts$( [ -f "$README" ] && echo ' 与 android/README.md' )$( [ -f "$IOS_PROJECT" ] && echo ' 与 project.yml（iOS）' )"
