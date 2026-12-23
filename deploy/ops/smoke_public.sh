#!/usr/bin/env bash
# ⚠️ 服务器执行版收编（2026-12-23 于 88 实跑通过）。凭据经环境变量（REDIS_PASS/ADMIN_PASS，真源《57》）——入库前确认无明文。
# forms 匿名公开主链冒烟（免登录）：渲染 → 提交 → 限流 429 → 快照核对
GW=${1:-http://127.0.0.1:8760}
FK=smoke_leave_a
JQ() { if command -v jq >/dev/null; then jq -r "$1"; else cat; fi; }

echo "== A. 匿名渲染（isPublic=1 已发布） =="
R=$(curl -s "$GW/api/v1/forms/public/$FK/render")
echo "$R" | JQ '{code, formKey: .data.formKey, version: .data.version}'

echo "== B. 匿名提交 x3（应全 00000） =="
for i in 1 2 3; do
  curl -s -X POST "$GW/api/v1/forms/public/$FK/data" -H 'Content-Type: application/json' \
    -d "{\"reason\":\"匿名$i\",\"days\":\"$i\"}" | JQ '.code'
done

echo "== C. 连发 12 次触发限流（第 11 次起应 4xx 且 msg=提交过于频繁） =="
for i in $(seq 4 15); do
  CODE=$(curl -s -o /tmp/rl.json -w "%{http_code}" -X POST "$GW/api/v1/forms/public/$FK/data" -H 'Content-Type: application/json' -d "{\"reason\":\"f\",\"days\":\"$i\"}")
  [ $i -eq 11 ] && echo "   第11次 http=$CODE body=$(cat /tmp/rl.json)"
done

echo "== D. 快照核对（DB：提交行的 form_version=1 且 form_json 含 smoke 规则） =="
docker exec mysql sh -c "mysql -uroot -p\"\$MYSQL_ROOT_PASSWORD\" -N -e \"SELECT COUNT(*), MIN(form_version), MAX(form_version) FROM xinfei_tms.wf_form_data WHERE form_key='$FK' AND deleted=0; SELECT SUBSTRING(form_json,1,40) FROM xinfei_tms.wf_form_data WHERE form_key='$FK' AND deleted=0 LIMIT 1;\""
echo "== 完成。判定：A 00000+formKey、B 三次 00000、C 第11次 4xx、D count>=3 且 form_version 全 1、formJson 快照含 type:input。 =="
