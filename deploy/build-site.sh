#!/bin/bash
# ============================================
# 心飞物流TMS 展示站构建脚本（纯静态，零后端依赖）
#
# 用途：把 docs/ 下的展示页源文件整理成可发布的静态站点目录。
#      同一份产物同时用于：本机预览、内网 nginx 托管、GitHub Pages 发布。
#
# 用法：
#   bash deploy/build-site.sh                 # 输出到 <仓库>/_site
#   bash deploy/build-site.sh /path/to/out    # 输出到指定目录
#
# 说明：
#   - docs/ 下含大量内部文档（md/sql/需求文档等，已 .gitignore），不对外发布；
#     本脚本只挑选展示页真正引用到的资源，避免把内部资料带上公网。
#   - _site/ 已在 .gitignore 中，属构建产物，可安全重建。
# ============================================
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="$ROOT/docs"
OUT="${1:-$ROOT/_site}"

# 安全护栏：拒绝空值或指向仓库根之外的危险目标
case "$OUT" in
  ""|"/"|"/."|"$ROOT") echo "!! 拒绝写入危险目标: '$OUT'"; exit 1 ;;
esac

# 展示页引用的资源子集（index.html 内均为相对路径引用）
ASSETS=(
  "badges"
  "brand"
  "screenshots"
  "business-flow.png"
  "microservice-arch.png"
  "system-arch.png"
  "tech-arch.png"
)

echo ">> 源目录: $SRC"
echo ">> 输出目录: $OUT"

# 清空旧产物（仅限本脚本产出的目录）
# Windows 下目录/文件可能被占用（浏览器、杀软、残留服务），整目录 rm 会失败；
# 改为逐项删除并容忍失败，随后 cp 覆盖同名文件兜底。
if [ -d "$OUT" ]; then
  echo ">> 清空旧产物"
  find "$OUT" -mindepth 1 -maxdepth 1 -exec rm -rf {} + 2>/dev/null || true
fi
mkdir -p "$OUT"

echo ">> 拷贝页面与资源"
cp "$SRC/index.html" "$OUT/index.html"
for a in "${ASSETS[@]}"; do
  if [ ! -e "$SRC/$a" ]; then
    echo "!! 缺少资源: $SRC/$a"; exit 1
  fi
  cp -R "$SRC/$a" "$OUT/$a"
done

# 管理端演示产物（脱网运行，接口由 src/demo 适配器返回本地假数据）
# 来源: itxinfei-logistics-admin-ui-vue3 执行 `node node_modules/vite/bin/vite.js build --mode demo`
# 该产物体积约 22M；未构建时跳过，不影响展示页本身。
ADMIN_DEMO="$ROOT/itxinfei-logistics-admin-ui-vue3/dist-demo"
if [ -d "$ADMIN_DEMO" ]; then
  echo ">> 纳入管理端演示产物 -> demo/"
  cp -R "$ADMIN_DEMO" "$OUT/demo"
else
  echo ">> 跳过管理端演示产物（未找到 $ADMIN_DEMO）"
fi

# 外链自检：不应再有指向内部 md 的相对链接（静态托管下必死链）
echo ">> 检查残留的 ../ 相对链接"
if grep -nE 'href="\.\./' "$OUT/index.html"; then
  echo "!! 仍存在 ../ 相对链接，静态托管后会 404，请改为锚点或绝对地址"
  exit 1
fi

echo ">> 构建完成"
find "$OUT" -type f | wc -l | xargs echo "   文件数:"
du -sh "$OUT" 2>/dev/null | awk '{print "   体积: "$1}'
