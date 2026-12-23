#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""心飞物流 TMS —— SpringReport「正式 Excel 报表」seed（可打印 / 可导出 xlsx）

用法（在 192.168.20.88 上执行，需要能访问 127.0.0.1:9099）：
    python3 seed_formal_report.py                 # 生成全部 REPORTS
    python3 seed_formal_report.py order_detail    # 只生成指定 key
    python3 seed_formal_report.py order_detail --no-export   # 跳过导出校验

真源说明：本文件是唯一真源（项目仓库 deploy/apps/springreport/seed/），
部署副本 /home/itxinfei/springreport/seed/seed_formal_report.py 由 scp 覆盖。

== 与 seed_screens.py（大屏）的区别 ==
大屏走 screenTpl + screen_content；本脚本走 reportTpl + report_tpl_sheet
+ luckysheet_report_cell，产出的是 Luckysheet 报表，支持「打印（PDF）」与
「导出全部 Excel」，也就是业务方要的正式报表形态。

== 踩过的坑（勿重复） ==
1. `login/doLogin` 的 password 必须是 md5(明文)：开源版后端 LoginServiceImpl:132
   会再做一次 md5 与 sys_user.password 比对，而 vue3 前端自己已经 md5 了一层。
   本地口令明文见 conf/admin.pass；库里 sys_user.password 已按 md5(md5()) 存。
2. `reportTpl/insert` 必须带 `dataSource: [datasourceId]`，否则 insert 里
   for(model.getDataSource().size()) 直接 NPE（ReportTplServiceImpl:565）。
3. `reportTpl/previewLuckysheetReportData` 与 `luckySheetExportExcel` 必须带
   `pagination: {currentPage, pageSize}`，否则 :3629 NPE。
4. 单元格值写成 `${数据集名.字段}` 才会被判定为动态数据（cell_value_type=2）；
   否则是固定值。判定点：ReportTplServiceImpl.getReportCell（正则 \\$\\{(.*?)}）。
5. 扩展方向枚举 CellExtendEnum：1 不扩展 / 2 横向 / 3 纵向 / 4 交叉。
   数据行必须是 3；写 2 的话 64 行会横向铺到右边，右侧看不到数据。
6. 扩展/聚合等属性来自 extraCustomCellConfigs，key 是 "行_列"（r_c），
   不是单元格内嵌字段。
7. 免费版在非 localhost 部署时，预览页会弹一次「目前仅支持本地部署测试…」
   授权提示（版权信息，按用户决定保留不动，点了关掉即可）。
8. 视图里编码列（order_type / payment_method 等）目前是数字，未做中文映射，
   避免凭空猜业务枚举；要中文化请先在 v_rpt_* 视图里补 *_name。
"""
import argparse
import gzip
import json
import sys
import urllib.request

BASE = "http://127.0.0.1:9099/springReport/api"
ADMIN_PASS_PLAIN = open("/home/itxinfei/springreport/conf/admin.pass").read().strip()
PW_MD5 = __import__("hashlib").md5(ADMIN_PASS_PLAIN.encode()).hexdigest()
DATASOURCE_ID = 2132684241364766721  # 心飞物流业务库 XFTMS

# 13 张报表定义见同目录 seed_formal_reports.py（数据与流程分离，便于增删报表）
from seed_formal_reports import REPORTS


def call(path, body, token=None, raw=False):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = token
    req = urllib.request.Request(
        BASE + path, data=json.dumps(body).encode("utf-8"), headers=headers
    )
    data = urllib.request.urlopen(req, timeout=180).read()
    if raw:
        return data
    return json.loads(data.decode("utf-8"))


def login():
    r = call("/login/doLogin", {"userName": "admin", "password": PW_MD5})
    return r["responseData"]["token"]


def ensure_tpl(token, spec):
    """按 tplCode 幂等创建报表，返回 tplId。"""
    rows = call("/reportTpl/getTableList", {"pageNum": 1, "pageSize": 200}, token)[
        "responseData"
    ]["data"]
    for r in rows:
        if r.get("tplCode") == spec["tpl_code"]:
            return int(r["id"])
    body = {
        "tplCode": spec["tpl_code"],
        "tplName": spec["tpl_name"],
        "tplType": 1,
        "isIndex": 1,
        "isParamMerge": 2,
        "viewAuth": 1,
        "exportEncrypt": 2,
        "concurrencyFlag": 2,
        "showToolbar": 1,
        "showRowHeader": 1,
        "showColHeader": 1,
        "showGridlines": 1,
        "delFlag": 1,
        "isTemplate": 2,
        "dataSource": [DATASOURCE_ID],
    }
    r = call("/reportTpl/insert", body, token)
    assert r["code"] == "200", r
    rows = call("/reportTpl/getTableList", {"pageNum": 1, "pageSize": 200}, token)[
        "responseData"
    ]["data"]
    return int([r for r in rows if r["tplCode"] == spec["tpl_code"]][0]["id"])


def ensure_dataset(token, tpl_id, spec):
    """按数据集名幂等创建/更新 SQL 数据集。"""
    existing = {
        d["datasetName"]: d
        for d in call("/reportTplDataset/getTplDatasets", {"tplId": tpl_id}, token)[
            "responseData"
        ]
    }
    body = {
        "datasetName": spec["ds_name"],
        "tplId": tpl_id,
        "datasourceId": DATASOURCE_ID,
        "tplSql": spec["sql"],
        "datasetType": 1,  # SQL
        "sqlType": 1,  # 标准 SQL，缺这个 addTplDataSets 会 NPE
        "type": 3,  # DatasourceTypeEnum.SQL
    }
    old = existing.get(spec["ds_name"])
    if old:
        if (old.get("tplSql") or "").strip() == spec["sql"].strip():
            return
        body["id"] = old["id"]
    r = call("/reportTplDataset/addTplDataSets", body, token)
    assert r["code"] == "200", r


def cell(value, *, bold=0, fill=None, size=10, fmt="General", height_fmt="0", halign=0):
    v = {
        "ff": "Noto Sans SC",
        "ct": {"t": "s", "fa": fmt},
        "v": value,
        "m": value,
        "bl": bold,
        "ht": str(halign),
        "fs": size,
        "vt": 0,
        "tb": "0",
    }
    if fill:
        v["bg"] = fill
    return v


def text_px(s):
    """按 13px Noto Sans SC 估宽：全角 13px、半角 7px。"""
    return sum(14 if ord(ch) > 127 else 8.2 for ch in str(s))


def auto_widths(cell_datas, spec):
    """用预览返回的真实数据把列宽撑到不溢出（有上限，避免打印挤成一团）。"""
    cols = spec["columns"]
    wid = [col[2] for col in cols]
    for c, col in enumerate(cols):
        need = text_px(col[0]) + 24
        for it in cell_datas:
            if it.get("r", 0) < 2 or it.get("c") != c:
                continue
            v = it.get("v")
            if isinstance(v, dict):
                v = v.get("v")
            if v is None:
                continue
            s = str(v)
            if s.startswith("${"):
                continue
            need = max(need, text_px(s) + 20)
        wid[c] = min(max(wid[c], int(need)), 260)
    return wid


def build_sheet(spec, widths=None, sheet_index="Sheet1"):
    cols = spec["columns"]
    n = len(cols)
    celldata = []
    # r0 标题
    celldata.append({"r": 0, "c": 0, "v": cell(spec["title"], bold=1, size=13, halign=0)})
    # r1 表头
    for c, head in enumerate(cols):
        celldata.append({"r": 1, "c": c, "v": cell(head[0], bold=1, fill="#DCEEF6", halign=0)})
    # r2 数据行（动态 ${ds.field}，纵向扩展）
    extra = {}
    for c, col in enumerate(cols):
        fmt = col[3] if len(col) > 3 else "General"
        expr = "${%s.%s}" % (spec["ds_name"], col[1])
        celldata.append({"r": 2, "c": c, "v": cell(expr, fmt=fmt)})
        extra["2_%d" % c] = {
            "cellExtend": 3,  # 3 = 纵向扩展
            "aggregateType": "list",
            "dataFrom": 1,
            "isGroupMerge": False,
        }
    config = {
        "colhidden": {},
        "rowhidden": {},
        "merge": {"0_0": {"cs": n, "rs": 1, "r": 0, "c": 0}},
        "rowlen": {"0": 46, "1": 28, "2": 26},
        "columnlen": {(str(i)): (widths[i] if widths else col[2]) for i, col in enumerate(cols)},
        "borderInfo": [],
    }
    return {
        "sheetIndex": sheet_index,
        "sheetName": spec.get("sheet_name") or spec["tpl_name"],
        "sheetOrder": 0,
        "config": config,
        "frozen": {"type": "row", "range": {"row_focus": 2, "column_focus": 0}},
        "images": {},
        "calcChain": [],
        "cellDatas": celldata,
        "extraCustomCellConfigs": extra,
        "chart": [],
        "chartXaxisData": [],
        "dataVerification": {},
        "luckysheetConditionformatSave": [],
        "luckysheetAlternateformatSave": [],
        "sheetLoopData": {"isLoop": False},
        "pageDivider": [],
    }


def save(token, tpl_id, sheet):
    r = call(
        "/reportTpl/saveLuckySheetTpl",
        {
            "tplId": tpl_id,
            "isParamMerge": 2,
            "configs": [sheet],
            "delSheetsIndex": [],
            "allowUpdate": False,
        },
        token,
    )
    assert r["code"] == "200", r


def verify(token, tpl_id):
    body = {"tplId": tpl_id, "isMobile": 2, "isTask": 2,
            "pagination": {"currentPage": 1, "pageSize": 500}}
    raw = call("/reportTpl/previewLuckysheetReportData", body, token, raw=True)
    try:  # 预览接口响应头带 Content-Encoding: gzip，但 urllib 不一定自动解
        raw = gzip.decompress(raw)
    except Exception:
        pass
    pv = json.loads(raw.decode("utf-8", "replace").lstrip("\ufeff"))
    assert pv["code"] == "200", pv
    sd = pv["responseData"]["sheetDatas"][0]
    rows = {c["r"] for c in sd["cellDatas"]}
    xlsx = call("/reportTpl/luckySheetExportExcel", body, token, raw=True)
    return max(rows) + 1, len(xlsx), sd["cellDatas"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("key", nargs="?", help="REPORTS 里的 key")
    ap.add_argument("--no-export", action="store_true")
    args = ap.parse_args()
    keys = [args.key] if args.key else list(REPORTS)
    token = login()
    for k in keys:
        spec = REPORTS[k]
        tpl_id = ensure_tpl(token, spec)
        ensure_dataset(token, tpl_id, spec)
        save(token, tpl_id, build_sheet(spec))
        if args.no_export:
            print("%-14s tpl_id=%s saved" % (k, tpl_id))
        else:
            rows, size, cells = verify(token, tpl_id)
            wid = auto_widths(cells, spec)
            if wid != [c[2] for c in spec["columns"]]:
                save(token, tpl_id, build_sheet(spec, wid))
                rows, size, cells = verify(token, tpl_id)
            print("%-14s tpl_id=%s rows=%d xlsx=%dB cols=%s"
                  % (k, tpl_id, rows, size, wid))


if __name__ == "__main__":
    main()
