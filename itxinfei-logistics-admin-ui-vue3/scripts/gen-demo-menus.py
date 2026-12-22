"""
作者：心飞为你飞
主页：https://gitee.com/itxinfei
仓库：https://gitee.com/itxinfei/itxinfei-logistics
描述：从 sql/auth 下的 sys_menu 迁移脚本还原菜单树，生成演示站用的 routes.json
"""

import json
import re
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")

ROOT = Path(r"D:\MyCode\itxinfei-logistics")
SQL_DIR = ROOT / "sql/auth"
OUT = ROOT / "itxinfei-logistics-admin-ui-vue3/src/demo/data/routes.json"

# 无列名的 INSERT 按建表顺序解读
COLS = [
    "id", "parent_id", "type", "name", "route_name", "path", "component", "perm",
    "icon", "sort_value", "visible", "status", "redirect", "keep_alive",
    "external_url", "create_by", "create_time", "update_by", "update_time", "deleted",
]

MOJIBAKE_HINT = ("宸", "鍙", "璁", "涓", "鏂", "閿", "瀹", "缁")


def read_any(path: Path) -> str:
    """兼容 UTF-8 / UTF-16：PowerShell 的 > 重定向会把文本写成 UTF-16LE"""
    raw = path.read_bytes()
    if raw[:2] in (b"\xff\xfe", b"\xfe\xff"):
        return raw.decode("utf-16", "replace")
    if raw.count(b"\x00") > len(raw) // 4:
        return raw.decode("utf-16-le", "replace")
    return raw.decode("utf-8", "replace")


def unquote(v: str):
    v = v.strip()
    if not v or v.upper() == "NULL":
        return None
    if v.startswith("'") and v.endswith("'"):
        return v[1:-1].replace("''", "'")
    if re.fullmatch(r"-?\d+", v):
        return int(v)
    return v


def split_fields(row: str):
    """按顶层逗号切字段，跳过引号内逗号"""
    out, cur, inq, i = [], [], False, 0
    while i < len(row):
        ch = row[i]
        if inq:
            if ch == "'":
                if i + 1 < len(row) and row[i + 1] == "'":
                    cur.append("''")
                    i += 2
                    continue
                inq = False
            cur.append(ch)
        else:
            if ch == "'":
                inq = True
                cur.append(ch)
            elif ch == ",":
                out.append("".join(cur))
                cur = []
            else:
                cur.append(ch)
        i += 1
    out.append("".join(cur))
    return out


def skip_noise(text: str, i: int) -> int:
    """跳过空白、逗号与 SQL 注释（迁移脚本每行元组之间常夹 -- 注释）"""
    n = len(text)
    while i < n:
        ch = text[i]
        if ch in " \t\r\n,":
            i += 1
        elif text.startswith("--", i):
            j = text.find("\n", i)
            i = n if j < 0 else j + 1
        elif text.startswith("/*", i):
            j = text.find("*/", i)
            i = n if j < 0 else j + 2
        else:
            return i
    return i


def rows_after(text: str, pos: int):
    """从 pos 起连续读取 (..),(..) 元组，直到遇到非括号内容"""
    rows, i, n = [], pos, len(text)
    while True:
        i = skip_noise(text, i)
        if i >= n or text[i] != "(":
            return rows
        depth, inq, start = 0, False, i
        while i < n:
            ch = text[i]
            if inq:
                if ch == "'":
                    if i + 1 < n and text[i + 1] == "'":
                        i += 2
                        continue
                    inq = False
            else:
                if ch == "'":
                    inq = True
                elif ch == "(":
                    depth += 1
                elif ch == ")":
                    depth -= 1
                    if depth == 0:
                        rows.append(text[start : i + 1])
                        i += 1
                        break
            i += 1
        else:
            return rows
        if i >= n:
            return rows


INS_HEAD = re.compile(r"INSERT\s+INTO\s+`?sys_menu`?", re.I)
VALUES_KW = re.compile(r"\s*VALUES", re.I)


def parse_inserts(text: str):
    out = []
    for m in INS_HEAD.finditer(text):
        j = m.end()
        while j < len(text) and text[j] in " \t\r\n":
            j += 1
        cols = None
        if j < len(text) and text[j] == "(":
            k, depth, inq = j, 0, False
            while k < len(text):
                ch = text[k]
                if inq:
                    if ch == "'":
                        if k + 1 < len(text) and text[k + 1] == "'":
                            k += 2
                            continue
                        inq = False
                else:
                    if ch == "'":
                        inq = True
                    elif ch == "(":
                        depth += 1
                    elif ch == ")":
                        depth -= 1
                        if depth == 0:
                            break
                k += 1
            nxt = VALUES_KW.match(text, k + 1)
            if nxt:
                cols = [c.strip().strip("`") for c in text[j + 1 : k].split(",")]
                j = k + 1
        vm = VALUES_KW.match(text, j)
        if not vm:
            continue
        for t in rows_after(text, vm.end()):
            fields = [unquote(x) for x in split_fields(t[1:-1])]
            if cols:
                if len(cols) != len(fields):
                    continue
                out.append((m.start(), dict(zip(cols, fields))))
            else:
                if len(fields) < len(COLS):
                    continue
                out.append((m.start(), dict(zip(COLS, fields[: len(COLS)]))))
    return out


UPD = re.compile(r"UPDATE\s+`?sys_menu`?\s+SET\s(.*?)WHERE\s(.*?);", re.I | re.S)
DEL = re.compile(r"DELETE\s+FROM\s+`?sys_menu`?\s+WHERE\s(.*?);", re.I | re.S)
ID_ONE = re.compile(r"id\s*=\s*(\d+)", re.I)
ID_MANY = re.compile(r"id\s+(?:IN|in)\s*\(([^)]*)\)")


def parse_changes(text: str):
    """返回 (语句位置, 动作, 载荷)，供与 INSERT 一起按文件内顺序回放"""
    ops = []
    for m in UPD.finditer(text):
        assigns, where = m.group(1), m.group(2)
        if "CASE" in assigns.upper():
            continue
        patch = {}
        for pair in split_fields(assigns):
            if "=" not in pair:
                continue
            k, v = pair.split("=", 1)
            key = k.strip().strip("`")
            if key in COLS:
                patch[key] = unquote(v.strip())
        ids = [int(x) for x in ID_ONE.findall(where)]
        for grp in ID_MANY.findall(where):
            ids += [int(x) for x in re.findall(r"\d+", grp)]
        if patch and ids:
            ops.append((m.start(), "up", (ids, patch)))
    for m in DEL.finditer(text):
        where = m.group(1)
        if "SELECT" in where.upper():
            continue
        ids = [int(x) for x in ID_ONE.findall(where)]
        for grp in ID_MANY.findall(where):
            ids += [int(x) for x in re.findall(r"\d+", grp)]
        if ids:
            ops.append((m.start(), "del", ids))
    return ops


PATH_ZH = {
    "dashboard": "工作台",
    "order-center": "订单中心",
    "dispatch-center": "调度中心",
    "transit-center": "运输在途",
    "finance-center": "财务结算",
    "base-data": "基础档案",
    "system": "系统管理",
    "monitor": "运维监控",
}


def collect():
    rows = {}
    files = sorted(p for p in SQL_DIR.glob("*.sql") if re.match(r"V\d{8}", p.name))
    for f in files:
        text = read_any(f)
        ops = [(p, "ins", it) for p, it in parse_inserts(text)] + parse_changes(text)
        for _, kind, payload in sorted(ops, key=lambda x: x[0]):
            if kind == "ins":
                if payload.get("id") is not None:
                    rows[int(payload["id"])] = payload
            elif kind == "up":
                ids, patch = payload
                for mid in ids:
                    if mid in rows:
                        rows[mid].update(patch)
            else:
                for mid in payload:
                    rows.pop(mid, None)
    return rows, [f.name for f in files]


def build(rows):
    alive = {
        k: v for k, v in rows.items()
        if not v.get("deleted") and v.get("status") != 0 and v.get("type") in ("C", "M", "E")
    }

    def title_of(v):
        name = str(v.get("name") or "").strip()
        if name and not any(h in name for h in MOJIBAKE_HINT):
            return name
        p = str(v.get("path") or "").strip("/").split("/")[-1]
        return PATH_ZH.get(p) or p or str(v.get("route_name") or "")

    def kids(pid):
        return sorted(
            [v for v in alive.values() if (v.get("parent_id") or 0) == pid],
            key=lambda x: (x.get("sort_value") or 1, x.get("id")),
        )

    def walk(item):
        ctype = item.get("type")
        node = {
            "path": (str(item.get("path") or "")).strip(),
            "name": item.get("route_name") or None,
            "component": item.get("component") or ("Layout" if ctype == "C" else None),
            "meta": {
                "title": title_of(item),
                "icon": item.get("icon") or None,
                "hidden": (item.get("visible") or 1) == 0,
                "keepAlive": (item.get("keep_alive") or 0) == 1,
            },
            "children": [walk(k) for k in kids(item["id"])],
        }
        if item.get("redirect"):
            node["redirect"] = item["redirect"]
        if item.get("external_url"):
            node["meta"]["externalUrl"] = item["external_url"]
        if node["meta"]["icon"] is None:
            node["meta"].pop("icon")
        return node

    return [walk(t) for t in kids(0)]


def main():
    rows, files = collect()
    routes = build(rows)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(routes, ensure_ascii=False, indent=1), encoding="utf-8")

    def count(nodes):
        return sum(1 + count(n.get("children") or []) for n in nodes)

    print(f"扫描脚本 {len(files)} 个，sys_menu 记录 {len(rows)} 条")
    print(f"顶级菜单 {len(routes)} 个，路由节点 {count(routes)} 个")
    for t in routes:
        print(f"  {t['meta']['title']:<12} {str(t['path']):<22} 子项 {len([c for c in t['children'] if not c['meta']['hidden']])}")
    print(OUT)


if __name__ == "__main__":
    main()
