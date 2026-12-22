"""
作者：心飞为你飞
主页：https://gitee.com/itxinfei
仓库：https://gitee.com/itxinfei/itxinfei-logistics
描述：从页面模板提取表格列与列表接口，生成演示站假数据 pages.json
"""

import json
import re
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")

SRC = Path(r"D:\MyCode\itxinfei-logistics\itxinfei-logistics-admin-ui-vue3\src")
VIEWS = SRC / "views"
APIDIR = SRC / "api"
OUT = SRC / "demo/data/pages.json"

COL_TAG = re.compile(r"<el-table-column\b[^>]*>", re.S)
PROP_RE = re.compile(r'prop="([^"]+)"')
LABEL_RE = re.compile(r'label="([^"]+)"')
ROW_RE = re.compile(r"scope\.row\.([A-Za-z_$][\w$]*)(?:\??\.([A-Za-z_$][\w$]*))?")
IMPORT_API = re.compile(r'import\s+(\w+)\s*(?:,\s*\{[^}]*\}\s*)?from\s+"@/api/([\w./$\-]+)"', re.S)
URL_RE = re.compile(r'url:\s*`\$\{([A-Za-z_$][\w$]*)\}([^`]*)`')
BASE_RE = re.compile(r'const\s+([A-Za-z_$][\w$]*)\s*=\s*"([^"]+)"')
CALL_RE = re.compile(r"(\w+)\.(\w+)\(")
REQ_REF = re.compile(r"request:\s*([A-Za-z_$][\w$]*)\.([A-Za-z_$][\w$]*)")
TYPE_IMPORT = re.compile(r'import\s+(?:type\s+)?\{([^}]*)\}\s*from\s+"@/api/([\w./$\-]+)"', re.S)
IFACE_RE = re.compile(r"export\s+interface\s+(\w+)\s*\{(.*?)\n\}", re.S)
TREE_METHOD = re.compile(r"tree|children|getList|getTree|options|Options", re.I)


def iface_fields(api_file: Path, names: set) -> list:
    """从 api 模块的 interface 定义里取字段（带就近中文注释作 label）"""
    text = api_file.read_text(encoding="utf-8", errors="replace")
    out = []
    for m in IFACE_RE.finditer(text):
        name, body = m.group(1), m.group(2)
        if name not in names:
            continue
        label = ""
        for line in body.splitlines():
            cm = re.search(r"/\*\*\s*(.+?)\s*\*/", line)
            if cm:
                label = cm.group(1).strip()
            fm = re.match(r"\s*([A-Za-z_$][\w$]*)\??:\s*([^;]+);", line)
            if fm:
                out.append((fm.group(1), label))
                label = ""
    return out


FUNC_HEAD = re.compile(r"^\s*(?:export\s+)?(?:async\s+)?([A-Za-z_$][\w$]*)\s*\([^)]*\)\s*(?::\s*[^{]+)?\{")


def api_urls(api_file: Path) -> dict:
    """把 api 模块里的方法名 → (url, method) 解开（行扫描，避免对象字面量干扰）"""
    text = api_file.read_text(encoding="utf-8", errors="replace")
    bases = {m.group(1): m.group(2) for m in BASE_RE.finditer(text)}
    funcs = []  # (start_line, name)
    lines = text.splitlines()
    for idx, line in enumerate(lines):
        m = FUNC_HEAD.match(line)
        if m:
            funcs.append((idx, m.group(1)))
    out = {}
    for k, (start, name) in enumerate(funcs):
        end = funcs[k + 1][0] if k + 1 < len(funcs) else len(lines)
        body = "\n".join(lines[start:end])
        um = re.search(r"url:\s*`\$\{([A-Za-z_$][\w$]*)\}([^`]*)`", body)
        if um:
            url = bases.get(um.group(1), "") + um.group(2)
        else:
            um2 = re.search(r"url:\s*([A-Za-z_$][\w$]*)", body)
            if not um2:
                continue
            url = bases.get(um2.group(1), "")
        mm = re.search(r'method:\s*"([^"]+)"', body)
        out[name] = (url, (mm.group(1) if mm else "get").lower())
    return out


def page_list_api(vue_text: str, imports: dict, apis: dict) -> list:
    """找出页面里调用的列表类接口（方法名含 page/list/query/tree，或作为 request 引用传入）"""
    found = []
    for m in CALL_RE.finditer(vue_text):
        alias, method = m.group(1), m.group(2)
        if alias not in imports or alias not in apis:
            continue
        if not re.search(r"page|list|query|Page|List|tree|Tree|children", method):
            continue
        if method in apis[alias]:
            url, hm = apis[alias][method]
            found.append((alias, method, url, hm))
    for m in REQ_REF.finditer(vue_text):
        alias, method = m.group(1), m.group(2)
        if alias not in imports or alias not in apis or method not in apis[alias]:
            continue
        url, hm = apis[alias][method]
        found.append((alias, method, url, hm))
    return found


METHOD_NAMES = {
    "startswith", "endswith", "replace", "map", "filter", "slice", "includes", "tolowercase",
    "touppercase", "split", "join", "tostring", "length", "concat", "substring", "trim",
    "push", "foreach", "find", "some", "every", "reduce", "indexof", "charat", "padstart",
}


def columns(vue_text: str) -> list:
    """表格列：优先 prop，其次 scope.row 路径；按出现顺序"""
    fields = []
    seen = set()

    def add(path, label):
        path = path.replace("?", "")
        if not path or path in seen or path.startswith("_"):
            return
        seen.add(path)
        fields.append((path, label))

    # 先按列块提取（prop 或 scope.row）
    for tag in COL_TAG.finditer(vue_text):
        head = tag.group(0)
        label = LABEL_RE.search(head)
        label_text = label.group(1) if label else ""
        prop = PROP_RE.search(head)
        if prop:
            add(prop.group(1), label_text)
    # 再补齐模板里用 scope.row 的字段（保留嵌套路径）
    for m in ROW_RE.finditer(vue_text):
        second = m.group(2)
        if second and second.lower() in METHOD_NAMES:
            add(m.group(1), "")
            continue
        path = m.group(1) + ("." + second if second else "")
        add(path, "")
    # 操作列不造数据；组件内部逻辑用的字段（value/label/children 等）也不掺进业务行
    fields = [(p, l) for p, l in fields if l not in ("操作", "编号") and p not in ("value", "label", "children", "task", "key")]
    # 自定义单元格函数里的 row.xxx（如 driverNames(row) 取 row.drivers）
    for m in re.finditer(r"\b(?:row|item|record)\.([A-Za-z_$][\w$]*)", vue_text):
        add(m.group(1), "")
    # (scope.row as XxxRecord).field 这种断言写法，普通 row. 正则抓不到
    for m in re.finditer(r"\b(?:row|item|record)\s+as\s+[^)\n]+\)\.([A-Za-z_$][\w$]*)", vue_text):
        add(m.group(1), "")
    return fields


SURNAME = "赵钱孙李周吴郑王陈刘杨黄张徐胡朱高林何郭马罗"
GIVEN = ["子涵", "雨桐", "浩然", "思远", "嘉怡", "宇航", "雅婷", "俊杰", "晓明", "欣然", "文博", "雅静"]
CITY = ["武汉市江岸区", "武汉市武昌区", "武汉市洪山区", "武汉市汉阳区", "武汉市江汉区", "武汉市东西湖区"]
ROAD = [
    "解放大道 1168 号", "中南路 7 号", "关山大道 355 号", "龙阳大道 128 号",
    "航空路 8 号", "珞喻路 1230 号", "建设二路 66 号", "径河街道 12 号仓库",
]
COMPANY = ["心飞供应链", "江城物流", "中科精密", "云途电商仓", "吉泰机电", "恒信工贸", "光谷电子", "欧派家居"]


ID_PREFIX = {
    "taskid": "TT2026113",
    "transporttaskid": "TT2026113",
    "tasktransportid": "TT2026113",
    "truckid": "TRK",
    "driverid": "DRV",
    "driverjobid": "DJ2026113",
    "orderid": "XFTMS2026113",
    "businessid": "XF2026113",
    "customerid": "C",
    "memberid": "M",
    "planid": "TP-",
    "orgid": "ORG-",
    "deptid": "DEPT-",
    "roleid": "ROLE-",
    "menuid": "MENU-",
    "userid": "U",
    "tenantid": "T",
    "appid": "APP",
    "stationid": "ST",
    "feeitemid": "FI-",
    "trucktypeid": "TT-",
    "fleetid": "FL-",
    "lineid": "LN-",
    "planno": "LP2026113",
    "fleetnumber": "F",
}
TEXT_POOL = {
    "alarmcontent": ["车辆超速：时速 92km/h，限速 80km/h", "偏离规划线路 12km", "GPS 信号中断 18 分钟，判定车辆离线", "长时间停留 45 分钟", "货物外包装破损，现场拍照留证", "客户拒收，原因：送货延误", "预计到达延误 2 小时"],
    "reasondetail": ["客户临时变更收货时间", "车辆故障改派备用车", "线路拥堵改走备选路线", "价格协商后调整运费"],
    "handleResult": ["已电话联系客户并改约明日送达", "已补发缺件并回传签收单", "已完成异常闭环，客户确认"],
    "description": ["货物外包装破损，现场拍照留证", "客户拒收，原因：送货延误", "面单信息与货物不符，已重新贴单"],
    "remark": ["演示样例数据", "默认配置，勿改", "由调度中心统一分配"],
}
NAME_POOL = ["王磊", "李静", "张伟", "陈晨", "刘洋", "赵敏", "周涛", "吴倩"]
PINYIN = ["wanglei", "lijing", "zhangwei", "chenchen", "liuyang", "zhaomin", "zhoutao", "wuqian"]


PARENT_POOL = {
    "trucktype": ["9.6 米厢式", "13 米高栏", "4.2 米冷藏", "17.5 米平板"],
    "fleet": ["武汉一车队", "武汉二车队", "长沙车队", "郑州车队"],
    "truck": ["鄂A·D1000", "鄂A·D1001", "鄂A·D1002", "鄂A·D1003"],
    "driver": ["王磊", "李静", "张伟", "陈晨"],
    "courier": ["刘洋", "赵敏", "周涛", "吴倩"],
    "startagency": ["武汉东西湖分拨中心", "武汉江岸营业部", "武汉洪山营业部"],
    "endagency": ["长沙芙蓉分拨中心", "郑州二七营业部", "南昌青山湖营业部"],
    "transportline": ["武汉 → 长沙", "武汉 → 郑州", "武汉 → 南昌"],
    "transportlinetype": ["干线", "支线", "同城"],
    "member": ["周敏", "李承泽", "陈立", "王芳"],
    "goodstype": ["电子产品", "日用百货", "冷链生鲜", "机械设备"],
    "tasktransport": ["TT20261130001", "TT20261130002", "TT20261130003"],
    "agency": ["武汉东西湖分拨中心", "长沙芙蓉分拨中心", "郑州二七营业部"],
    "transporttrips": ["武汉→长沙 第 1 班", "武汉→郑州 第 2 班", "长沙→武汉 返程班"],
    "station": ["武汉东西湖站", "长沙芙蓉站", "郑州二七站"],
}


def set_deep(row: dict, path: str, value):
    parts = path.split(".")
    cur = row
    for p in parts[:-1]:
        if not isinstance(cur.get(p), dict):
            cur[p] = {}
        cur = cur[p]
    cur[parts[-1]] = value


STATUS_POOL = [1, 2]


def build_value(path: str, label: str, i: int, rel: str = ""):
    parts = path.split(".")
    parent = parts[-2].lower() if len(parts) >= 2 else ""
    key = parts[-1].lower()
    lb = label or ""
    n = i + 1
    # 页面级特例
    if rel and "goods-type/" in rel and key == "name":
        return ["普货", "冷链", "大件", "易碎", "生鲜", "医药", "服装", "电子"][i % 8]
    if rel and "member/" in rel and key in ("name", "nickname", "membername"):
        return SURNAME[i % len(SURNAME)] + GIVEN[i % len(GIVEN)]
    if rel and "truck-type/" in rel and key == "goodstypes":
        return [{"id": f"G{i + 1}", "name": ["普货", "冷链", "大件", "易碎"][i % 4]}, {"id": f"G{i + 2}", "name": ["普货", "冷链"][i % 2]}]
    if rel and "transport-line/" in rel and not parent:
        if key == "name":
            return ["武汉→长沙干线", "武汉→郑州干线", "武汉→南昌支线", "长沙→广州干线", "郑州→西安干线", "南昌→福州支线", "武汉→合肥干线", "长沙→贵阳支线"][i % 8]
        if key == "linenumber":
            return f"LN{1001 + i}"
        if key == "cost":
            return round(1200 + i * 320.5, 2)
    if key == "invoiceno":
        return f"IN2026{1100 + i}"
    if key in ("licenseexpiry", "licenseexpire", "validuntil"):
        return f"2027-{(6 + i % 4):02d}-{(10 + i):02d}"
    if rel and "/role/" in rel and not parent and key == "name":
        return ["管理员", "调度员", "财务专员", "客服专员", "车队长", "仓管主管", "运营总监", "数据专员"][i % 8]
    if rel and "/menu/" in rel and not parent:
        if key == "name":
            return ["订单管理", "运单管理", "车辆管理", "司机管理", "线路管理", "财务结算", "用户管理", "菜单管理"][i % 8]
        if key == "icon":
            return ["el-icon-Document", "el-icon-Van", "el-icon-User", "el-icon-Money"][i % 4]
        if key == "type":
            return ["C", "M"][i % 2]
        if key == "visible":
            return 1
        if key == "externalurl":
            return ""
    if not parent and key == "path":
        return ["/order-center/order", "/order-center/transport", "/truck", "/driver", "/task", "/freight-bill", "/user", "/menu"][i % 8]
    if not parent and key == "component":
        return ["order/index", "transport/index", "truck/index", "driver/index", "transport-task/index", "finance/freightBill/index", "system/user/index", "system/menu/index"][i % 8]
    if not parent and key == "scope":
        return ["GLOBAL", "TENANT"][i % 2]
    if rel and "/dict/" in rel and not parent and key == "name":
        return ["订单状态", "支付方式", "运输方式", "告警类型", "费用类型", "车辆状态", "单据类型", "结算状态"][i % 8]
    if rel and "/dict/" in rel and not parent and key == "dictcode":
        return ["ORDER_STATUS", "PAY_METHOD", "TRANSPORT_TYPE", "ALARM_TYPE", "FEE_TYPE", "TRUCK_STATUS", "BILL_TYPE", "SETTLE_STATUS"][i % 8]
    if rel and "/role/" in rel and not parent:
        if key == "code":
            return ["ADMIN", "DISPATCHER", "FINANCE", "CS", "TEAM_LEADER", "WM", "OPS", "DATA"][i % 8]
        if key == "group":
            return ["管理组", "运营组", "财务组", "客服组"][i % 4]
        if key == "depth":
            return 1 + i % 3
    if rel and "alarm/" in rel and key == "alarmtype":
        return [1, 3, 4, 2, 10, 11, 15][i % 7]
    if key in ("longitude", "lon"):
        return f"{114.20 + i * 0.01:.2f}"
    if key == "latitude":
        return f"{30.50 + i * 0.01:.2f}"
    if key.startswith("period") and key.endswith(("start", "end")):
        return "2026-11-01" if key.endswith("start") else "2026-11-30"
    # 本身就是对象字段（页面上直接 row.truckType.name / row.fleet.name 取值）
    if not parent and key in ("trucktype", "fleet", "driver", "courier", "startagency", "endagency", "transportline", "transportlinetype", "member", "agency"):
        pool = PARENT_POOL[key.replace("goods", "goods")]
        return {"id": f"{key[:3].upper()}-{1000 + i}", "name": pool[i % len(pool)]}
    # 嵌套对象：按父字段决定取值（子字段只给标量，避免重复套娃）
    if parent:
        pool = PARENT_POOL.get(parent)
        if pool and key == "name":
            return pool[i % len(pool)]
        if pool and key == "id":
            return f"{parent[:3].upper()}-{1000 + i}"
    if not parent and key == "truck":
        return {"id": f"TRK{1000 + i}", "licensePlate": f"鄂A·D{1000 + i}"}
    # 字段名精确规则（优于按中文 label 猜测）
    if key == "devicegpsid":
        return f"GPS-88{12 + i}"
    if key == "allowableload":
        return 9000 + i * 400
    if key == "drivers":
        return [{"name": PARENT_POOL["driver"][i % 4], "mobile": f"138****{(i + 1) * 111 % 10000:04d}"}]
    if key == "transporttrips":
        return {"id": f"TRIPS-{1000 + i}", "name": PARENT_POOL["transporttrips"][i % 3]}
    if key == "mergestatus":
        return ["merged", "split_child", None][i % 3]
    if key == "sendername":
        return COMPANY[i % len(COMPANY)]
    if key == "receivername":
        return NAME_POOL[i % len(NAME_POOL)]
    if key == "licenseplate":
        return f"鄂A·D{1000 + i}"
    if key in ("licenseno", "license"):
        return f"鄂A{12345 + i}"
    if key.endswith("id") and key != "id":
        return f"{ID_PREFIX.get(key, 'NO-')}{1000 + i}"
    if key in TEXT_POOL:
        return TEXT_POOL[key][i % len(TEXT_POOL[key])]
    if key in ("email",):
        return f"{PINYIN[i % len(PINYIN)]}@xinfei.com"
    if key in ("username", "account", "loginname"):
        return PINYIN[i % len(PINYIN)]
    if key in ("operator", "operatorname", "publishername", "creator", "nickname"):
        return NAME_POOL[i % len(NAME_POOL)]
    if key == "brand":
        return ["东风", "解放", "重汽", "陕汽", "江淮"][i % 5]
    if key == "deptname":
        return ["运营中心", "调度中心", "财务部", "客服中心"][i % 4]
    if key == "rolenames":
        return ["管理员", "调度员", "财务专员", "客服专员"][i % 4]
    if key == "avatar":
        return ""
    if key == "gender":
        return 1 + (i % 2)
    if key in ("code", "codenumber", "worknumber"):
        return f"XF-{1000 + i}"
    if key == "configkey":
        return ["system.order.timeout", "system.freight.rate", "coldchain.temp.threshold"][i % 3]
    if key == "configname":
        return ["订单超时提醒（分钟）", "默认运费费率", "冷链温度阈值"][i % 3]
    if key == "title":
        return ["系统升级维护通知", "双十一运力保障方案", "新版本功能上线说明"][i % 3]
    if key in ("cargoname", "goodsname"):
        return ["电子产品 12 箱", "日用百货 86 件", "冷链生鲜 3 托", "机械设备 2 件"][i % 4]
    if key in ("stationname", "orgname", "agencyname"):
        return ["武汉东西湖站", "长沙芙蓉站", "郑州二七站"][i % 3]
    if key == "loadseq":
        return f"第 {1 + i} 车"
    if key in ("plannedquantity", "loadedquantity", "quantity", "qty", "count", "tripcount", "ordercount", "truckcount", "drivercount", "instances"):
        return 3 + i * 4
    if key == "feename":
        return ["基础运费", "装卸费", "冷链附加费", "上楼费"][i % 4]
    if key == "feecode":
        return ["BASE_FREIGHT", "LOAD_FEE", "COLD_FEE", "UPSTAIRS"][i % 4]
    if key == "idcardnoverify":
        return True
    if key in ("ip", "clientip"):
        return f"192.168.20.{88 + (i % 6)}"
    if key == "requesturi":
        return "/api/manager/order-manager/order/page"
    if key == "requestmethod":
        return ["GET", "POST"][i % 2]
    if key == "executiontime":
        return 12 + i * 9
    if key == "worknumber":
        return f"GZ{1000 + i}"
    if key == "idcardno":
        return f"4201**********{10 + i:04d}"
    if key == "devicegpsid":
        return f"GPS-88{12 + i}"
    if key == "icon":
        return ["Setting", "User", "Document", "Van"][i % 4]
    if key == "perm":
        return ["system:user:list", "order:order:list", "finance:bill:list", "archive:truck:list"][i % 4]
    if key == "discount":
        return round(0.8 + i * 0.02, 2)
    if key == "distance":
        return round(38 + i * 12.6, 1)
    if key == "estimatedtime":
        return 90 + i * 15
    if key in ("sort", "sortvalue", "level"):
        return 1 + (i % 5)
    if key in ("version", "formversion"):
        return f"v1.{i}"
    if key in ("field", "fieldname"):
        return f"field{i + 1}"
    if key in ("visible", "ispublic", "isread", "enabled"):
        return bool(i % 2 == 0)
    if key in ("instances", "tripcount", "ordercount", "truckcount", "drivercount", "count"):
        return 3 + i * 4
    if key in ("age",):
        return 28 + i * 3
    if key in ("lng",):
        return round(114.2 + i * 0.01, 4)
    if key in ("lat",):
        return round(30.5 + i * 0.01, 4)
    if key in ("sealno",):
        return f"SEAL{100000 + i}"
    if key in ("price", "fee", "basewage", "tripfee", "totalamount", "amount", "defaultweight", "defaultvolume", "allowableload", "allowablevolume"):
        return round(12 + i * 8.5, 2)
    if "车牌" in lb or "plate" in key:
        return f"鄂A·D{1000 + i}"
    if "时间" in lb or "time" in key or "date" in key or "At" in path:
        return f"2026-11-{28 + (i % 3):02d} {8 + (i % 10):02d}:{(i * 7) % 60:02d}:00"
    if key.endswith("ratio") or "比例" in lb or "费率" in lb:
        # 比例字段是 0.x 的小数（0.0500 = 5%），不能当金额给 10/17.5 这种数
        return round(0.02 + i * 0.015, 4)
    if "金额" in lb or "重量" in lb or "体积" in lb or "载重" in lb:
        return round(10 + i * 7.5, 2)
    if key.endswith(("amount", "deduction", "allowance", "latency")):
        return round(10 + i * 7.5, 2)
    if key in ("failreason", "errormsg", "errorreason"):
        return ["承运商已满仓，改派下一班次", "车辆临时检修，计划顺延 2 小时", "客户临时取消提货"][i % 3]
    if "amount" in key or "price" in key or "fee" in key or "weight" in key or "volume" in key:
        return round(10 + i * 7.5, 2)
    if "电话" in lb or "手机" in lb or "phone" in key or "mobile" in key:
        return f"13{8 + (i % 2)}****{(i + 1) * 111 % 10000:04d}"
    if "地址" in lb or "address" in key:
        return f"{CITY[i % len(CITY)]}{ROAD[i % len(ROAD)]}"
    if "姓名" in lb or "联系人" in lb:
        return SURNAME[i % len(SURNAME)] + GIVEN[i % len(GIVEN)]
    if "名称" in lb or "品牌" in lb or "公司" in lb:
        return COMPANY[i % len(COMPANY)]
    if "状态" in lb or "status" in key or "state" in key:
        return STATUS_POOL[i % len(STATUS_POOL)]
    if "类型" in lb or "type" in key or "类别" in key:
        return [1, 2][i % 2]
    if "数量" in lb or "件数" in lb or "count" in key or "qty" in key or "quantity" in key:
        return 3 + i * 4
    if "单号" in lb or path in ("id", "code", "no", "orderNo", "billNo", "taskNo"):
        return f"XF{20261100 + i}"
    if "司机" in lb or "driver" in key:
        return SURNAME[i % len(SURNAME)] + GIVEN[i % len(GIVEN)]
    if "备注" in lb or "说明" in lb or "remark" in key or "desc" in key:
        return "演示样例数据"
    if "是否" in lb or "enable" in key:
        return True
    return f"{COMPANY[i % len(COMPANY)]}{i + 1}"


def make_rows(fields: list, n: int = 8, rel: str = "") -> list:
    rows = []
    # 少层级字段先写，多层级（a.b）后写，避免父字段把已生成的嵌套对象覆盖成字符串
    ordered = sorted(fields, key=lambda f: f[0].count("."))
    for i in range(n):
        row = {}
        for path, label in ordered:
            set_deep(row, path, build_value(path, label, i, rel))
        rows.append(row)
    return rows


def main():
    global STATUS_POOL
    pages = {}
    report = []
    skipped = []
    for vue in sorted(VIEWS.rglob("*.vue")):
        rel = vue.relative_to(VIEWS).as_posix()
        # 系统管理类页面的状态是 1 正常 / 0 禁用，用 1/2 会让开关初始值非法并误触停用确认框
        STATUS_POOL = [1, 0] if rel.startswith("system/") else [1, 2]
        if rel.startswith("demo/") or "/components/" in rel:
            continue
        # 看板类页面（工作台/大屏/调度看板）有专属手写数据，不参与模板生成
        if rel.startswith(("dashboard/", "bigscreen/", "dispatch/")):
            continue
        text = vue.read_text(encoding="utf-8", errors="replace")
        imports = {m.group(1): m.group(2) for m in IMPORT_API.finditer(text)}
        if not imports:
            skipped.append((rel, "无 api 导入"))
            continue
        aliases = {}
        for alias, mod in imports.items():
            f = APIDIR / f"{mod}.ts"
            if not f.exists():
                f = APIDIR / mod / "index.ts"
            if f.exists():
                aliases[alias] = api_urls(f)
        listed = page_list_api(text, imports, aliases)
        if not listed:
            skipped.append((rel, "无列表接口调用"))
            continue
        fields = columns(text)
        if len(fields) < 2:
            # 模板没写死列（动态列/自定义表格）时，退回 api interface 定义
            picked = []
            for tm in TYPE_IMPORT.finditer(text):
                names = {n.strip().split()[-1] for n in tm.group(1).split(",") if n.strip()}
                mod = tm.group(2)
                f = APIDIR / f"{mod}.ts"
                if not f.exists():
                    f = APIDIR / mod / "index.ts"
                if f.exists():
                    picked += iface_fields(f, names)
            if len(picked) >= 2:
                fields = [(p, l) for p, l in picked if p not in ("page", "pageSize", "size", "pageNo")]
        if len(fields) < 2:
            skipped.append((rel, "列字段不足"))
            continue
        # 一个页面可能调用多个列表接口，按页面目录名给候选打分，选最贴合的一主表
        dirname = rel.split("/")[-2] if rel.count("/") >= 1 else rel.split("/")[0]
        dkey = dirname.replace("-", "").lower()

        def score(item):
            alias, method, url, _m = item
            s = 0
            if dkey and dkey in alias.lower().replace("api", ""):
                s += 3
            if dkey and dkey in url.lower().replace("-", "").replace("_", ""):
                s += 2
            if "page" in method.lower():
                s += 1
            return s

        alias, method, url, http_method = sorted(listed, key=score, reverse=True)[0]
        if "${" in url:  # 路径里还有变量（如 /forms/{formKey}/data），无法静态匹配
            skipped.append((rel, "接口路径含变量"))
            continue
        rows = make_rows(fields, rel=rel)
        kind = "page" if ("page" in method.lower() or url.lower().endswith("/page")) else "list"
        if url in pages and len(pages[url]["rows"][0]) >= len(rows[0]):
            continue  # 同一接口已被字段更全的页面占用
        pages[url] = {"rows": rows, "total": len(rows), "method": http_method, "kind": kind}
        report.append((rel, url, len(fields), [f[0] for f in fields][:8]))

    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(pages, ensure_ascii=False, indent=1), encoding="utf-8")

    print(f"覆盖 {len(pages)} 个列表接口")
    for rel, url, nf, sample in report:
        print(f"  {rel:<42} {url:<52} {nf:>2}列  {sample}")
    print(f"未覆盖 {len(skipped)} 个页面文件")
    for rel, why in skipped:
        print(f"  {rel:<46} {why}")


if __name__ == "__main__":
    main()
