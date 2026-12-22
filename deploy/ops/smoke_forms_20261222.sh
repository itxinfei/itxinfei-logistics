#!/usr/bin/env bash
# ============================================================================
# forms 主链冒烟（《113》DoD#2/#3，2026-12-22）——在能访问网关的环境执行
# 前置：88 应用栈已起（网关 8760）；V20261223_1000 建表 + 1900 表单菜单已落库
# 用法：bash smoke_forms_20261222.sh [网关地址]   # 缺省 http://192.168.20.88:8760
# 依赖：curl + jq（无 jq 时输出原始 JSON 人工核对）
# ============================================================================
set -uo pipefail
GW="${1:-http://192.168.20.88:8760}"
BASE="$GW/api/v1/forms"
JQ() { if command -v jq >/dev/null; then jq -r "$1"; else cat; fi; }

echo "== 1. admin 登录取 token =="
LOGIN=$(curl -s -X POST "$GW/api/v1/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"xinfei","tenantCode":"xinfei"}')
TOKEN=$(echo "$LOGIN" | JQ '.data.token // .data.accessToken // empty')
[ -z "$TOKEN" ] && { echo "登录失败：$LOGIN"; exit 1; }
AUTH="Authorization: $TOKEN"
echo "   token 已获取"

echo "== 2. 创建表单（草稿） =="
CREATE=$(curl -s -X POST "$BASE" -H "$AUTH" -H 'Content-Type: application/json' -d '{
  "formKey":"smoke_leave_a","formName":"冒烟-请假申请","category":"workflow",
  "formJson":"[{\"type\":\"input\",\"field\":\"reason\",\"title\":\"事由\"},{\"type\":\"input\",\"field\":\"days\",\"title\":\"天数\"}]",
  "optionsJson":"{}"}')
ID=$(echo "$CREATE" | JQ '.data // empty')
echo "   id=$ID  $(echo "$CREATE" | JQ '.code')"

echo "== 3. 发布 =="
curl -s -X PUT "$BASE/$ID/publish" -H "$AUTH" | JQ '.code'

echo "== 4. 登录渲染（workflow 发起页同一接口） =="
curl -s "$BASE/smoke_leave_a/render" -H "$AUTH" | JQ '{code, formKey: .data.formKey, version: .data.version}'

echo "== 5. 登录提交（版本快照） =="
curl -s -X POST "$BASE/smoke_leave_a/data" -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"reason":"年假","days":"3"}' | JQ '.code'

echo "== 6. 数据分页 + 详情快照（form_version 应=1，formJson 为提交时规则） =="
curl -s "$BASE/smoke_leave_a/data?pageNum=1&pageSize=10" -H "$AUTH" | JQ '{code, total: .data.total}'
DATA_ID=$(curl -s "$BASE/smoke_leave_a/data?pageNum=1&pageSize=1" -H "$AUTH" | JQ '.data.list[0].id // .data.list[0]..id' | head -1)
curl -s "$BASE/smoke_leave_a/data/$DATA_ID" -H "$AUTH" | JQ '{code, formVersion: .data.formVersion, hasSnapshot: (.data.formJson != null)}'

echo "== 7. 匿名渲染（未开放公开，应拒绝） =="
curl -s "$BASE/public/smoke_leave_a/render" | JQ '.code'

echo "== 8. 开公开后匿名渲染+提交（DB: UPDATE wf_form_definition SET is_public=1 WHERE form_key='smoke_leave_a'; 后重跑本段） =="
curl -s "$BASE/public/smoke_leave_a/render" | JQ '.code'
for i in 1 2 3; do curl -s -X POST "$BASE/public/smoke_leave_a/data" -H 'Content-Type: application/json' -d '{"reason":"匿名","days":"1"}' | JQ '.code'; done

echo "== 9. 引用保护（绑定流程定义后删除应 409——先在审批中心绑定流程再验） =="
curl -s -X DELETE "$BASE/$ID" -H "$AUTH" | JQ '.code'

echo "== 完成。判定：2~6 全 00000、7 非 00000、8 开公开后 00000×4、9 绑定后 409 语义码。异常输出贴回会话核对。 =="
