#!/bin/sh
# 下载 Wx-enh 正式 APK；校验通过才写入 dist，绝不覆盖不同内容的本地包。
set -eu
cd "$(dirname "$0")/.."
repo=YooShare/Wx-enh
if [ "$#" -gt 1 ]; then echo '用法: sh scripts/download_release_apk.sh [vX.Y.Z]' >&2; exit 2; fi
tag=${1:-}
if [ -z "$tag" ] || [ "$tag" = main ]; then
  tag=$(gh release view --repo "$repo" --json tagName --jq .tagName)
fi
case "$tag" in v*[!0-9.]*|[!v]*) echo '版本标签无效' >&2; exit 2;; esac
if ! printf '%s\n' "$tag" | grep -Eq '^v[0-9]+\.[0-9]+\.[0-9]+$'; then
  echo '请提供正式版本标签，例如 v4.0.5' >&2; exit 2
fi
base="Wx-enh-${tag#v}"
mkdir -p dist
work=$(mktemp -d dist/.wxenh-download.XXXXXX)
trap 'rm -f -- "$work/$base.apk" "$work/$base-SHA256SUMS.txt"; rmdir -- "$work"' EXIT
gh release download "$tag" --repo "$repo" --dir "$work" \
  --pattern "$base.apk" --pattern "$base-SHA256SUMS.txt"
(
  cd "$work"
  expected=$(awk -v filename="$base.apk" '$2 == filename {print $1}' "$base-SHA256SUMS.txt")
  actual=$(sha256sum "$base.apk")
  [ "$expected" = "${actual%% *}" ] || { echo 'APK 摘要不匹配' >&2; exit 1; }
)
if [ -e "dist/$base.apk" ]; then
  cmp -s "$work/$base.apk" "dist/$base.apk" || { echo '本地已有不同内容的同名 APK，未覆盖' >&2; exit 1; }
else
  ln "$work/$base.apk" "dist/$base.apk"
fi
printf 'SHA-256 核对通过: dist/%s.apk (%s)\n' "$base" "$tag"
