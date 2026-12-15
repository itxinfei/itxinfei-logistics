#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""心飞物流 TMS —— SpringReport 大屏种子脚本（三屏）。

为什么要脚本：SpringReport 大屏没有 YAML/JSON 导入入口，元素只能逐条进 screen_content。
本脚本走引擎自身 REST API（管理员登录取 JWT），把「数据集 + 元素布局」写成代码，
保证 88 上重建、改字段、加一屏都能一条命令复现，不手点设计器、不手写数据库。

依赖：以普通用户 itxinfei 在 88 宿主执行（要用 docker exec mysql 读演示模板元素做样板），
      引擎 api 容器监听的 9099 仅绑 127.0.0.1，故必须在 88 本机跑。

用法：
    python3 seed_screens.py                # 三屏全建（已存在且未变的 SQL 自动跳过）
    python3 seed_screens.py fin ops        # 只建指定屏

口径：所有 SQL 只查 v_rpt_* 视图（见 sql/20261215_report_views.sql），
      rpt_app 账号无底表权限，视图里已固化多租户与状态中文名。

踩过的坑（改本文件前先看一遍）：
  1. 数据集缺 sqlType → addTplDataSets 抛 NPE（ReportTplDatasetServiceImpl:543）。
  2. SQL 里写 <> 号 → 引擎按 XML 解析报 XPathParser/createDocument，用 != 代替。
  3. 元素的 primaryKey 非空会被当成「更新已有元素」，随机 id 在库里不存在 →
     老元素逻辑删除、新元素一条没进，接口还返回 200。必须留空走新增分支。
  4. VChart 的 xField/yField/seriesField 是**数组**，写成字符串图不报错但画不出来。
  5. 饼图 label.formatter 的占位符是数据字段名，字段对不上会渲染成 {type}:NaN。
  6. 模板 background 默认浅灰 #EDEDEF，克隆来的深色元素上去直接看不清，必须改深色。
  7. 演示模板横向柱的 spec.color 是空数组，不补色板柱子透明，只剩坐标轴。
  8. 第二排并排两个元素（各 920 宽）在 screenView 下只画空轴（刻度 0~1），
     接口和 canvas 都正常、数据也回来了，纯渲染问题；三屏底部一律用单个满宽图规避。
"""

import json
import subprocess
import sys
import urllib.request

API = "http://127.0.0.1:9099/springReport/api"
HOME = "/home/itxinfei/springreport"

# 演示模板（引擎自带 tpl001）里可复用的元素样板：按主键取，克隆后改坐标/绑定。
# 之所以克隆而不是凭 schema 手写：这些 JSON 是设计器真实产物，字段一个不少。
DEMO_TPL_ID = 1818930409728884738
PROTO = {
    "text": 1818934927027847171,                 # 文本（标题 + KPI，支持 spec.valueField 取数）
    "histogram": 1818943061406498820,            # 竖向柱状
    "horizontalHistogram": 1818943061406498822,  # 横向条形（排行）
    "pie": 1818939601609015299,                  # 饼图
    "smoothArea": 1818937519858499588,           # 平滑面积（趋势）
    "table": 1818943445785100289,                # 滚动表格（改 type=pageTable 变分页表格）
}

BACKGROUND = "#081c25"  # 与演示模板同色：深色底，浅色元素才看得清
PALETTE = ["#04F3FB", "#4FA8FF", "#7C6BFF", "#FFB84D", "#FF7A7A",
           "#48E5B0", "#FFD666", "#6FD3E0", "#B48CFF", "#9BE38A"]


def call(path, body, token=None, timeout=60):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = token
    req = urllib.request.Request(
        API + path, data=json.dumps(body).encode("utf-8"), headers=headers
    )
    return json.loads(urllib.request.urlopen(req, timeout=timeout).read().decode("utf-8"))


def login():
    """管理员登录，返回 JWT。口令由部署脚本随机生成，落在 conf/admin.pass。"""
    pw = open(HOME + "/conf/admin.pass").read().strip()
    return call("/login/doLogin", {"userName": "admin", "password": pw})["responseData"]["token"]


def ensure_datasource(token):
    """业务库数据源：rpt_app 只读连 xinfei_tms。已存在则复用。"""
    rows = call("/reportDatasource/getTableList", {"pageNum": 1, "pageSize": 50}, token)[
        "responseData"
    ]["data"]
    for r in rows:
        if r.get("code") == "XFTMS":
            return r["id"]
    call(
        "/reportDatasource/insert",
        {
            "code": "XFTMS",
            "name": "心飞物流业务库",
            "type": 1,  # DriverClassEnum.MYSQL.getCode()
            "driverClass": "com.mysql.cj.jdbc.Driver",
            "jdbcUrl": "jdbc:mysql://mysql:3306/xinfei_tms?useUnicode=true&characterEncoding=utf8"
            "&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai",
            "userName": "rpt_app",
            "password": open(HOME + "/conf/db.pass").read().strip(),
        },
        token,
    )
    rows = call("/reportDatasource/getTableList", {"pageNum": 1, "pageSize": 50}, token)[
        "responseData"
    ]["data"]
    return [r for r in rows if r.get("code") == "XFTMS"][0]["id"]


def ensure_tpl(token, code, name, width=1920, height=1080):
    """大屏模板：按 tplCode 复用，没有就新建。"""
    rows = call("/screenTpl/getTableList", {"pageNum": 1, "pageSize": 100}, token)[
        "responseData"
    ]["data"]
    for r in rows:
        if r.get("tplCode") == code:
            return r["id"]
    res = call(
        "/screenTpl/insert",
        {"tplCode": code, "tplName": name, "width": width, "height": height},
        token,
    )
    assert res["code"] == "200", res
    rows = call("/screenTpl/getTableList", {"pageNum": 1, "pageSize": 100}, token)[
        "responseData"
    ]["data"]
    return [r for r in rows if r.get("tplCode") == code][0]["id"]


def ensure_datasets(token, tpl_id, ds_id, datasets):
    """数据集按名字幂等创建；SQL 文本变了才走更新（带 id 复用 addTplDataSets）。"""
    existing = {
        d["datasetName"]: d
        for d in call("/reportTplDataset/getTplDatasets", {"tplId": tpl_id}, token)["responseData"]
    }
    for name, sql in datasets.items():
        body = {
            "datasetName": name,
            "tplId": tpl_id,
            "datasourceId": ds_id,
            "tplSql": sql,
            "datasetType": 1,  # DatasetTypeEnum.SQL
            "sqlType": 1,      # 标准 SQL；缺它就是那个 NPE
            "type": 3,         # DatasourceTypeEnum.SQL
        }
        if name in existing:
            if (existing[name].get("tplSql") or "").strip() == sql.strip():
                continue
            body["id"] = existing[name]["id"]
        res = call("/reportTplDataset/addTplDataSets", body, token)
        assert res["code"] == "200", (name, res)
    return {
        d["datasetName"]: str(d["id"])
        for d in call("/reportTplDataset/getTplDatasets", {"tplId": tpl_id}, token)["responseData"]
    }


def load_proto():
    """从演示模板取元素样板 JSON（走 docker exec，避免直连 MySQL 客户端依赖）。"""
    ids = tuple(PROTO.values())
    sql = (
        "SELECT id, content FROM springreport.screen_content "
        "WHERE tpl_id=%d AND id IN %s" % (DEMO_TPL_ID, str(ids))
    )
    out = subprocess.run(
        ["docker", "exec", "mysql", "mysql", "-uroot", "-p123456", "-N", "-e", sql],
        capture_output=True,
        text=True,
    ).stdout
    proto = {}
    for line in out.splitlines():
        if "\t" not in line:
            continue
        cid, content = line.split("\t", 1)
        proto[int(cid)] = json.loads(content)
    missing = [k for k, v in PROTO.items() if v not in proto]
    assert not missing, "演示模板缺样板元素: %s" % missing
    return proto


_PROTO = {}


def p():
    if not _PROTO:
        _PROTO.update(load_proto())
    return _PROTO


def clone(kind, x, y, w, h, z=99):
    e = json.loads(json.dumps(p()[PROTO[kind]]))
    e["x"], e["y"], e["w"], e["h"], e["zindex"] = x, y, w, h, z
    e["primaryKey"] = ""  # 留空才走新增分支，见文件头坑 3
    e["locked"] = False
    return e


def bind(e, dataset_id, cols):
    """dataSource=2 才是动态；'1' 是元素自带静态数据（演示模板都是 1）。

    运行时前端拿 dynamicDataSettings 调 /screenDesign/getDynamicDatas，
    回包直接塞进 spec.data.values；text 元素再用 spec.valueField 取首行单列。
    """
    e["dataSource"] = "2"
    e["dynamicDataSettings"] = {"dataColumns": cols, "datasetId": dataset_id}
    if isinstance(e.get("spec"), dict):
        e["spec"].setdefault("data", {})["values"] = []
    return e


def text(content, x, y, w, h, size=20, align="center"):
    e = clone("text", x, y, w, h)
    e["content"] = content
    e["dataSource"] = "1"
    e["dynamicDataSettings"] = {"dataColumns": ["value"], "datasetId": ""}
    e["spec"] = {"data": {"values": [{"value": content}]}, "valueField": "value"}
    e["style"]["fontSize"] = str(size)
    e["style"]["textAlign"] = align
    return e


def kpi(col, dataset_id, x, y, w, h, label, unit=""):
    """KPI 值 + 上方标签两个元素，返回列表（一起 append）。"""
    lab = text(label, x, y, w, 36, size=20)
    lab["style"]["color"] = "#7FD3E0"
    val = clone("text", x, y + 36, w, h - 36)
    val["content"] = "--"
    val["spec"] = {"data": {"values": []}, "valueField": col}
    val["style"]["fontSize"] = "46"
    if unit:
        # 单位做成标题的一部分，避免再拆元素
        lab["content"] = "%s（%s）" % (label, unit)
        lab["spec"]["data"]["values"] = [{"value": lab["content"]}]
    bind(val, dataset_id, [col])
    return [lab, val]


def chart(kind, dataset_id, columns, x, y, w, h, xf, yf, sf=None, label=None, color=None):
    """图表元素。xf/yf/sf 按 VChart 规范一律给数组（坑 4）。"""
    e = clone(kind, x, y, w, h)
    spec = e["spec"]
    spec["xField"] = list(xf) if xf else []
    spec["yField"] = list(yf) if yf else []
    if "seriesField" in spec:
        spec["seriesField"] = list(sf) if sf else []
    # 演示模板里横向柱的 color 是空数组：不补色板的话柱子透明，只剩坐标轴（坑 7）
    if color is not None:
        spec["color"] = list(color)
    elif kind == "horizontalHistogram":
        spec["color"] = list(BAR_COLOR)
    if kind == "horizontalHistogram":
        # 演示模板 barWidth=100% + 圆角 20，十行会挤成糖果条；barMaxWidth 按设计像素封顶，
        # 类目多时细条、类目少时也不至于变成一块板
        spec["barMaxWidth"] = 22
        spec.setdefault("bar", {}).setdefault("style", {})["cornerRadius"] = 6
    if kind == "histogram":
        # 类目少（财务屏月度只有 2 个月、在途屏只有 5 条线路）时默认柱宽会涨到 300px
        spec["barMaxWidth"] = 70
        spec.setdefault("bar", {}).setdefault("style", {})["cornerRadius"] = 4
    if label is not None:
        spec["label"] = label
    return bind(e, dataset_id, columns)


def pie(dataset_id, columns, x, y, w, h, cat, val, show_legend=True):
    e = clone("pie", x, y, w, h)
    spec = e["spec"]
    spec["categoryField"] = cat
    spec["seriesField"] = cat
    spec["valueField"] = val
    spec["color"] = list(PALETTE)
    # 占位符必须是真实字段名，否则渲染成 {type}:NaN（坑 5）
    spec["label"] = {
        "visible": not show_legend,
        "position": "outside",
        "formatter": "{%s}:{%s}" % (cat, val),
        "style": {"fontSize": 14, "fill": None},
    }
    if "legends" in spec:
        spec["legends"]["visible"] = show_legend
    return bind(e, dataset_id, columns)


# ---------------------------------------------------------------------------
# 屏定义。1920×1080 画布，左右各留 30，两列各 920、中缝 20：
#   0-76 主标题 / 104-242 KPI 四连 / 258-636 上排（小标题 + 图）/ 660-1042 下排
# 每块图上方都有小标题，否则满屏图表分不清哪块是什么。
# ---------------------------------------------------------------------------
PAD, COL_W, GAP = 30, 920, 20
ROW1_TITLE_Y, ROW1_Y, ROW1_H = 236, 268, 370
ROW2_TITLE_Y, ROW2_Y, ROW2_H = 652, 684, 370
KPI_Y, KPI_H = 88, 134
TITLE_H = 64
BAR_COLOR = ["#04F3FB"]          # 柱/面积统一主色，跟标题同一青系
SUB_COLOR = "#5FCBE0"            # 小标题


def section(title, x, y, w):
    e = text(title, x, y, w, 34, size=19, align="left")
    e["style"]["color"] = SUB_COLOR
    return e


def build_fin(token, ds_id):
    tpl_id = ensure_tpl(token, "XFTMS_FIN", "心飞财务大屏")
    ds = ensure_datasets(
        token,
        tpl_id,
        ds_id,
        {
            "fin_overview": "SELECT COUNT(*) AS bill_count, ROUND(SUM(total_amount),2) AS total_amount,"
            " ROUND(SUM(invoiced_amount),2) AS invoiced_amount,"
            " ROUND(SUM(uninvoiced_amount),2) AS uninvoiced_amount FROM v_rpt_receivable_bill",
            "fin_receivable_monthly": "SELECT period_month, ROUND(SUM(total_amount),2) AS total_amount,"
            " ROUND(SUM(invoiced_amount),2) AS invoiced_amount FROM v_rpt_receivable_bill"
            " GROUP BY period_month ORDER BY period_month",
            "fin_cost_monthly": "SELECT period_month, cost_type, amount_sum FROM v_rpt_cost_monthly"
            " ORDER BY period_month",
            # 现网 work_task_cost 无数据，饼图先用开票占比；有成本单后换回 fin_cost_monthly 口径
            "fin_invoice_split": "SELECT '已开票' AS split_name, ROUND(SUM(invoiced_amount),2) AS amount_sum"
            " FROM v_rpt_receivable_bill UNION ALL SELECT '未开票', ROUND(SUM(uninvoiced_amount),2)"
            " FROM v_rpt_receivable_bill",
            "fin_customer_top": "SELECT COALESCE(customer_name,'散客') AS customer_name,"
            " ROUND(SUM(amount_sum),2) AS amount_sum, SUM(order_count) AS order_count"
            " FROM v_rpt_customer_volume GROUP BY COALESCE(customer_name,'散客')"
            " ORDER BY amount_sum DESC LIMIT 10",
        },
    )
    comps = [text("心飞物流 TMS · 财务经营大屏", 0, 0, 1920, TITLE_H, size=32)]
    xs = [30, 490, 950, 1410]
    for (col, lab, unit), x in zip(
        [("total_amount", "应收总额", "元"), ("invoiced_amount", "已开票", "元"),
         ("uninvoiced_amount", "未开票", "元"), ("bill_count", "账单数", "张")], xs
    ):
        comps += kpi(col, ds["fin_overview"], x, KPI_Y, 440, KPI_H, lab, unit)
    comps.append(section("月度应收（元）", PAD, ROW1_TITLE_Y, COL_W))
    comps.append(
        chart("histogram", ds["fin_receivable_monthly"], ["period_month", "total_amount"],
              PAD, ROW1_Y, COL_W, ROW1_H, ["period_month"], ["total_amount"],
              color=BAR_COLOR,
              label={"visible": True, "position": "inside-top", "style": {"fontSize": 14, "fill": None}})
    )
    comps.append(section("开票占比", PAD + COL_W + GAP, ROW1_TITLE_Y, COL_W))
    comps.append(
        pie(ds["fin_invoice_split"], ["split_name", "amount_sum"], PAD + COL_W + GAP, ROW1_Y,
            COL_W, ROW1_H, "split_name", "amount_sum")
    )
    comps.append(section("客户应收 TOP10（元）", PAD, ROW2_TITLE_Y, 1880))
    comps.append(
        chart("horizontalHistogram", ds["fin_customer_top"], ["customer_name", "amount_sum"],
              PAD, ROW2_Y, 1880, ROW2_H, ["amount_sum"], ["customer_name"], ["customer_name"])
    )
    return tpl_id, comps


def build_ops(token, ds_id):
    """运营总览：订单量 / 签收 / 在途 / 金额 + 趋势 + 任务状态 + 线路 + 网点。"""
    tpl_id = ensure_tpl(token, "XFTMS_OPS", "心飞运营总览大屏")
    ds = ensure_datasets(
        token,
        tpl_id,
        ds_id,
        {
            "ops_overview": "SELECT SUM(order_count) AS order_count,"
            " SUM(received_count) AS received_count, SUM(in_transit_count) AS in_transit_count,"
            " ROUND(SUM(amount_sum),2) AS amount_sum FROM v_rpt_order_daily",
            # 日期只留 MM-DD，否则 X 轴挤成一串 "2026-10-06 00:00:00"
            "ops_order_daily": "SELECT DATE_FORMAT(stat_date,'%m-%d') AS stat_date, order_count,"
            " received_count, in_transit_count FROM v_rpt_order_daily ORDER BY stat_date",
            "ops_task_status": "SELECT status_name, COUNT(*) AS task_count FROM v_rpt_task_detail"
            " GROUP BY status_name ORDER BY task_count DESC",
            "ops_line_volume": "SELECT COALESCE(line_name,'未命名线路') AS line_name,"
            " SUM(task_count) AS task_count, ROUND(AVG(on_time_rate),2) AS on_time_rate"
            " FROM v_rpt_task_timeliness GROUP BY COALESCE(line_name,'未命名线路')"
            " ORDER BY task_count DESC LIMIT 10",
            "ops_station_daily": "SELECT COALESCE(org_name,'未知网点') AS org_name,"
            " SUM(task_count) AS task_count, SUM(completed_count) AS completed_count"
            " FROM v_rpt_station_daily GROUP BY COALESCE(org_name,'未知网点')"
            " ORDER BY task_count DESC LIMIT 10",
        },
    )
    comps = [text("心飞物流 TMS · 运营总览", 0, 0, 1920, TITLE_H, size=32)]
    xs = [30, 490, 950, 1410]
    for (col, lab, unit), x in zip(
        [("order_count", "订单总数", "单"), ("received_count", "已签收", "单"),
         ("in_transit_count", "在途", "单"), ("amount_sum", "订单金额", "元")], xs
    ):
        comps += kpi(col, ds["ops_overview"], x, KPI_Y, 440, KPI_H, lab, unit)
    comps.append(section("订单趋势（单）", PAD, ROW1_TITLE_Y, COL_W))
    comps.append(
        chart("smoothArea", ds["ops_order_daily"], ["stat_date", "order_count"],
              PAD, ROW1_Y, COL_W, ROW1_H, ["stat_date"], ["order_count"], color=BAR_COLOR)
    )
    comps.append(section("任务状态分布", PAD + COL_W + GAP, ROW1_TITLE_Y, COL_W))
    comps.append(
        pie(ds["ops_task_status"], ["status_name", "task_count"], PAD + COL_W + GAP, ROW1_Y,
            COL_W, ROW1_H, "status_name", "task_count")
    )
    comps.append(section("网点作业量 TOP10（单）", PAD, ROW2_TITLE_Y, 1880))
    # 底部两图并排（各 920 宽）时 VChart 画布能建、数据也回来了，但两个都只画空轴（0~1 刻度）；
    # 财务屏、在途屏底部都是单个满宽图，均正常。这里合并成一个满宽图，X 轴标签自动旋转。
    auto_rotate = {"unit": {"visible": False, "style": {}}, "orient": "bottom",
                   "label": {"visible": True, "autoLimit": True, "autoRotate": True,
                             "autoRotateAngle": [0, 45],
                             "style": {"fill": "#F8F8F9"}}}
    e = chart("histogram", ds["ops_station_daily"], ["org_name", "task_count"],
              PAD, ROW2_Y, 1880, ROW2_H, ["org_name"], ["task_count"], color=BAR_COLOR,
              label={"visible": True, "position": "inside-top",
                     "style": {"fontSize": 14, "fill": None}})
    e["spec"]["axes"] = [auto_rotate, e["spec"]["axes"][1]]
    comps.append(e)
    return tpl_id, comps


def build_transit(token, ds_id):
    """在途监控：在线态 / 在途任务 / 准时率 + 在线分布 + 线路准时率 + 在途分布。"""
    tpl_id = ensure_tpl(token, "XFTMS_TRANSIT", "心飞在途监控大屏")
    ds = ensure_datasets(
        token,
        tpl_id,
        ds_id,
        {
            "transit_truck_kpi": "SELECT COUNT(*) AS truck_total,"
            " SUM(CASE WHEN conn_state='在线' THEN 1 ELSE 0 END) AS online_count,"
            " SUM(CASE WHEN conn_state != '在线' THEN 1 ELSE 0 END) AS offline_count"
            " FROM v_rpt_truck_online",
            "transit_task_kpi": "SELECT COUNT(*) AS task_total,"
            " SUM(CASE WHEN status=2 THEN 1 ELSE 0 END) AS running_count,"
            " ROUND(AVG(CASE WHEN on_time_flag IS NOT NULL THEN on_time_flag END)*100,2)"
            " AS on_time_rate, ROUND(AVG(arrival_delay_minutes),1) AS avg_delay_minutes"
            " FROM v_rpt_task_detail",
            "transit_conn_state": "SELECT conn_state, COUNT(*) AS truck_count FROM v_rpt_truck_online"
            " GROUP BY conn_state",
            # 原 ORDER BY on_time_rate DESC 取到的是全 100 的线路，柱子齐平看不出差异；
            # 改成 ASC + 过滤 NULL，让准时率最差的线路排在前面
            "transit_line_ontime": "SELECT COALESCE(line_name,'未命名线路') AS line_name,"
            " ROUND(AVG(on_time_rate),2) AS on_time_rate FROM v_rpt_task_timeliness"
            " WHERE on_time_rate IS NOT NULL"
            " GROUP BY COALESCE(line_name,'未命名线路') ORDER BY on_time_rate ASC LIMIT 10",
            # 现网无异常单，先按「在途任务分布」出数；有异常数据后换回 v_rpt_exception_monthly
            "transit_running_by_line": "SELECT COALESCE(line_name,'未命名线路') AS line_name,"
            " COUNT(*) AS task_count FROM v_rpt_task_detail WHERE status=2"
            " GROUP BY COALESCE(line_name,'未命名线路') ORDER BY task_count DESC LIMIT 10",
        },
    )
    comps = [text("心飞物流 TMS · 在途监控", 0, 0, 1920, TITLE_H, size=32)]
    xs = [30, 490, 950, 1410]
    for (col, lab, unit), x in zip(
        [("online_count", "在线车辆", "台"), ("offline_count", "离线/失联", "台"),
         ("running_count", "在途任务", "单"), ("on_time_rate", "准时率", "%")], xs
    ):
        comps += kpi(col, ds["transit_truck_kpi"] if col in ("online_count", "offline_count")
                     else ds["transit_task_kpi"], x, KPI_Y, 440, KPI_H, lab, unit)
    # 窄区域放饼，outside 标签会顶出画布，这里只留图例
    comps.append(section("车辆在线态", PAD, ROW1_TITLE_Y, 620))
    comps.append(
        pie(ds["transit_conn_state"], ["conn_state", "truck_count"], PAD, ROW1_Y, 620, ROW1_H,
            "conn_state", "truck_count", show_legend=True)
    )
    comps.append(section("线路准时率（%）", 670, ROW1_TITLE_Y, 1220))
    comps.append(
        chart("horizontalHistogram", ds["transit_line_ontime"], ["line_name", "on_time_rate"],
              670, ROW1_Y, 1220, ROW1_H, ["on_time_rate"], ["line_name"], ["line_name"])
    )
    comps.append(section("在途任务分布 TOP10（单）", PAD, ROW2_TITLE_Y, 1880))
    comps.append(
        chart("histogram", ds["transit_running_by_line"], ["line_name", "task_count"],
              PAD, ROW2_Y, 1880, ROW2_H, ["line_name"], ["task_count"], color=BAR_COLOR,
              label={"visible": True, "position": "inside-top", "style": {"fontSize": 14, "fill": None}})
    )
    return tpl_id, comps


# ---------------------------------------------------------------------------
# 12 张明细报表：大屏模板 + pageTable（el-table 分页版），一屏一张清单。
# 为什么用 pageTable 而不是正式 Luckysheet 报表：report_tpl 表是空的、没有样板可克隆，
# 类 Excel sheet 的 cellBindData 只能手工拼，风险不可控；pageTable 是设计器里现成组件，
# 字段在 screenConstants.pageTableInit 里写死，可稳定生成。
# ---------------------------------------------------------------------------
REPORTS = {
    "order_detail": (
        "XFTMS_RPT_ORDER", "订单明细表",
        "SELECT order_no, status_name, customer_name, customer_phone, current_org_name,"
        " sender_city_name, receiver_city_name, amount, distance, create_time"
        " FROM v_rpt_order_detail ORDER BY create_time DESC",
        [("订单号", "order_no"), ("状态", "status_name"), ("客户", "customer_name"),
         ("手机号", "customer_phone"), ("所属网点", "current_org_name"),
         ("发货市", "sender_city_name"), ("收货市", "receiver_city_name"),
         ("金额(元)", "amount"), ("距离(km)", "distance"), ("下单时间", "create_time")],
    ),
    "task_detail": (
        "XFTMS_RPT_TASK", "运单任务明细",
        "SELECT trips_name, line_name, license_plate, status_name, loaded_weight, weight_utilization,"
        " plan_departure_time, actual_departure_time, arrival_delay_minutes, on_time_flag,"
        " start_org_name, end_org_name FROM v_rpt_task_detail ORDER BY create_time DESC",
        [("车次", "trips_name"), ("线路", "line_name"), ("车牌", "license_plate"),
         ("状态", "status_name"), ("载重(kg)", "loaded_weight"), ("装载率", "weight_utilization"),
         ("计划发车", "plan_departure_time"), ("实际发车", "actual_departure_time"),
         ("延误(分)", "arrival_delay_minutes"), ("准时", "on_time_flag"),
         ("起点", "start_org_name"), ("终点", "end_org_name")],
    ),
    "receivable": (
        "XFTMS_RPT_RECEIVABLE", "应收账单表",
        "SELECT bill_no, customer_name, period_month, order_count, total_amount, invoiced_amount,"
        " uninvoiced_amount, period_start, period_end FROM v_rpt_receivable_bill ORDER BY period_month DESC",
        [("账单号", "bill_no"), ("客户", "customer_name"), ("账期", "period_month"),
         ("单量", "order_count"), ("应收(元)", "total_amount"), ("已开票(元)", "invoiced_amount"),
         ("未开票(元)", "uninvoiced_amount"), ("起始", "period_start"), ("截止", "period_end")],
    ),
    "cost_monthly": (
        "XFTMS_RPT_COST", "成本月报表",
        "SELECT period_month, cost_type, cost_count, amount_sum, amount_avg"
        " FROM v_rpt_cost_monthly ORDER BY period_month DESC",
        [("账期", "period_month"), ("成本类型", "cost_type"), ("笔数", "cost_count"),
         ("金额合计(元)", "amount_sum"), ("单笔均值(元)", "amount_avg")],
    ),
    "customer_volume": (
        "XFTMS_RPT_CUSTOMER", "客户货量表",
        "SELECT period_month, customer_name, customer_phone, order_count, amount_sum, amount_avg,"
        " received_count, failed_count, last_order_time FROM v_rpt_customer_volume"
        " ORDER BY amount_sum DESC",
        [("账期", "period_month"), ("客户", "customer_name"), ("手机号", "customer_phone"),
         ("单量", "order_count"), ("金额(元)", "amount_sum"), ("单均(元)", "amount_avg"),
         ("已签收", "received_count"), ("失败", "failed_count"), ("最近下单", "last_order_time")],
    ),
    "exception_monthly": (
        "XFTMS_RPT_EXCEPTION", "异常月报表",
        "SELECT period_month, exception_type, handle_status_name, exception_count, handled_count,"
        " pending_count, avg_handle_minutes, exception_rate FROM v_rpt_exception_monthly"
        " ORDER BY period_month DESC",
        [("账期", "period_month"), ("异常类型", "exception_type"), ("处理状态", "handle_status_name"),
         ("异常数", "exception_count"), ("已处理", "handled_count"), ("待处理", "pending_count"),
         ("平均处理(分)", "avg_handle_minutes"), ("异常率(%)", "exception_rate")],
    ),
    "station_daily": (
        "XFTMS_RPT_STATION", "网点日报表",
        "SELECT stat_date, org_name, task_count, pending_count, processing_count, completed_count,"
        " cancelled_count, avg_duration_minutes, signed_count FROM v_rpt_station_daily"
        " ORDER BY stat_date DESC, task_count DESC",
        [("日期", "stat_date"), ("网点", "org_name"), ("任务数", "task_count"),
         ("待处理", "pending_count"), ("处理中", "processing_count"), ("已完成", "completed_count"),
         ("已取消", "cancelled_count"), ("平均时长(分)", "avg_duration_minutes"),
         ("已签收", "signed_count")],
    ),
    "driver_performance": (
        "XFTMS_RPT_DRIVER", "司机绩效表",
        "SELECT period_month, driver_name, job_count, completed_count, reassigned_count,"
        " cancelled_count, avg_transit_minutes, avg_delay_minutes, settle_amount"
        " FROM v_rpt_driver_performance ORDER BY job_count DESC",
        [("账期", "period_month"), ("司机", "driver_name"), ("任务数", "job_count"),
         ("完成", "completed_count"), ("改派", "reassigned_count"), ("取消", "cancelled_count"),
         ("平均在途(分)", "avg_transit_minutes"), ("平均延误(分)", "avg_delay_minutes"),
         ("结算金额(元)", "settle_amount")],
    ),
    "truck_online": (
        "XFTMS_RPT_TRUCK_ONLINE", "车辆在线表",
        "SELECT license_plate, truck_type_name, truck_status, online_status, conn_state,"
        " minutes_since_report, report_time, longitude, latitude FROM v_rpt_truck_online"
        " ORDER BY minutes_since_report DESC",
        [("车牌", "license_plate"), ("车型", "truck_type_name"), ("车辆状态", "truck_status"),
         ("在线状态", "online_status"), ("连接状态", "conn_state"),
         ("距上次上报(分)", "minutes_since_report"), ("上报时间", "report_time"),
         ("经度", "longitude"), ("纬度", "latitude")],
    ),
    "task_timeliness": (
        "XFTMS_RPT_TIMELINESS", "线路时效表",
        "SELECT plan_date, line_name, task_count, completed_count, on_time_count, late_count,"
        " on_time_rate, avg_delay_minutes, max_delay_minutes FROM v_rpt_task_timeliness"
        " ORDER BY plan_date DESC, late_count DESC",
        [("计划日期", "plan_date"), ("线路", "line_name"), ("任务数", "task_count"),
         ("完成", "completed_count"), ("准时", "on_time_count"), ("延误", "late_count"),
         ("准时率(%)", "on_time_rate"), ("平均延误(分)", "avg_delay_minutes"),
         ("最大延误(分)", "max_delay_minutes")],
    ),
    "warehouse_daily": (
        "XFTMS_RPT_WAREHOUSE", "分拨仓日报表",
        "SELECT stat_date, intake_count, piece_count, gross_weight, sort_count, handover_count,"
        " handover_weight FROM v_rpt_warehouse_daily ORDER BY stat_date DESC",
        [("日期", "stat_date"), ("入库票数", "intake_count"), ("件数", "piece_count"),
         ("毛重(kg)", "gross_weight"), ("分拣数", "sort_count"),
         ("交接数", "handover_count"), ("交接重量(kg)", "handover_weight")],
    ),
    "truck_performance": (
        "XFTMS_RPT_TRUCK_PERF", "车辆绩效表",
        "SELECT license_plate, truck_type_name, task_count, completed_count, cancelled_count,"
        " avg_weight_utilization, avg_volume_utilization, total_loaded_weight, avg_delay_minutes,"
        " last_arrival_time FROM v_rpt_truck_performance ORDER BY task_count DESC",
        [("车牌", "license_plate"), ("车型", "truck_type_name"), ("任务数", "task_count"),
         ("完成", "completed_count"), ("取消", "cancelled_count"),
         ("平均装载率", "avg_weight_utilization"), ("平均体积利用率", "avg_volume_utilization"),
         ("累计载重(kg)", "total_loaded_weight"), ("平均延误(分)", "avg_delay_minutes"),
         ("最近到达", "last_arrival_time")],
    ),
}


def page_table(dataset_id, cols, columns, x, y, w, h, page_size=18):
    """分页表格：字段照 screenConstants.pageTableInit 补齐，type 改 pageTable 才走 el-table 分支。"""
    e = clone("table", x, y, w, h)
    e["type"] = "pageTable"
    e["tableColumn"] = [{"name": name, "key": key} for name, key in columns]
    e["isIndex"], e["indexWidth"] = True, 60
    e["align"], e["overflow"], e["border"] = "left", True, True
    # stripe 必须关：el-table 斑马纹底色是浅灰白，深色大屏上偶数行变成白底白字（看起来整行空白）
    e["stripe"], e["highlight"] = False, False
    e["headStyle"] = {"backgroundColor": "rgba(4,243,251,0.08)", "color": "#5FCBE0",
                      "fontSize": 13, "fontWeight": "bold", "height": 40}
    e["rowStyle"] = {"backgroundColor": "transparent", "color": "#E8F6FA",
                     "fontSize": 13, "fontWeight": "normal"}
    e["pagination"] = {"pageSize": page_size, "currentPage": 1, "backgroundColor": "transparent"}
    e["spec"] = {"data": {"total": 0, "values": []}}
    return bind(e, dataset_id, cols)


def build_report(token, ds_id, key):
    code, name, sql, columns = REPORTS[key]
    tpl_id = ensure_tpl(token, code, name)
    ds = ensure_datasets(token, tpl_id, ds_id, {"detail": sql})
    title = text(name, PAD, 0, 1872, 66, size=30, align="left")
    title["style"]["color"] = "#04F3FB"
    comps = [title, page_table(ds["detail"], [k for _, k in columns], columns,
                              PAD, 78, 1860, 978, page_size=26)]
    return tpl_id, comps


SCREENS = {"fin": build_fin, "ops": build_ops, "transit": build_transit}


def save_design(token, tpl_id, comps):
    """整屏覆盖保存：先取模板头，改背景为深色，只替换 components。"""
    cur = call("/screenTpl/getScreenDesign", {"id": tpl_id}, token)["responseData"]
    payload = {k: v for k, v in cur.items() if k != "components"}
    payload["id"] = tpl_id
    payload["background"] = BACKGROUND
    payload["components"] = comps
    res = call("/screenTpl/saveScreenDesign", payload, token)
    assert res["code"] == "200", res
    back = call("/screenTpl/getScreenDesign", {"id": tpl_id}, token)["responseData"]
    return len(back.get("components") or [])


def main():
    """用法：
      python3 seed_screens.py                 # 三块大屏
      python3 seed_screens.py ops             # 指定大屏
      python3 seed_screens.py reports         # 全部 12 张明细报表
      python3 seed_screens.py report:receivable  # 单张
    """
    wanted = sys.argv[1:] or list(SCREENS)
    token = login()
    ds_id = ensure_datasource(token)
    for key in wanted:
        if key == "reports":
            keys = list(REPORTS)
        elif key.startswith("report:"):
            keys = [key.split(":", 1)[1]]
        else:
            keys = None
        if keys is not None:
            for rk in keys:
                tpl_id, comps = build_report(token, ds_id, rk)
                n = save_design(token, tpl_id, comps)
                print("%-20s tpl=%s elements=%d (saved %d)" % (rk, tpl_id, len(comps), n))
            continue
        tpl_id, comps = SCREENS[key](token, ds_id)
        n = save_design(token, tpl_id, comps)
        print("%-8s tpl=%s elements=%d (saved %d)" % (key, tpl_id, len(comps), n))


if __name__ == "__main__":
    main()

