#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
sql-state-check.py —— sql/ 增量脚本 ↔ dev 库实际状态 的内容感知校验（只读）

用途：把「SQL 落盘 ≠ 已执行」这条口径变成可复跑的检查。因为 `schema_migrations`
      记账已与脚本脱节（见《136》§十三 D-1：账本停在 V20261223、53 个脚本零对名命中），
      所以判定必须落在**库里的对象本身**，且必须覆盖 ALTER／索引／菜单／字典／Job
      这些「不建新表」的脚本——只查表存在性会漏判（《136》§十三 D-2 的教训）。

用法（仓库根）：
    python scripts/sql-state-check.py            # 全部 V2026*.sql
    python scripts/sql-state-check.py --since 20261224
    python scripts/sql-state-check.py --full     # 连每条缺失项一起打印
退出码：0＝全部命中；1＝存在未落库对象；2＝环境/连接错误。
凭据：口令读仓库根 `.env` 的 MYSQL_ROOT_PASSWORD，全程只 SELECT / information_schema，
      绝不回显口令、绝不写库。
依赖：python3 + pymysql（本机已装）；dev 库 192.168.20.88:3306/xinfei_tms。
   演进：2026-12-31 支持 `MODIFY COLUMN ... COMMENT` 类脚本（校验点＝information_schema 列注释精确相等，
   按 (表,列) 定位）——此前该类脚本解析为 0 项，靠「无可提取对象」显式态暴露，而非静默通过。
"""
import io, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SQLDIR = os.path.join(ROOT, 'sql')
DB = 'xinfei_tms'

def env_creds():
    d = {}
    p = os.path.join(ROOT, '.env')
    if os.path.exists(p):
        for l in io.open(p, encoding='utf-8', errors='replace'):
            l = l.strip()
            if l and not l.startswith('#') and '=' in l:
                k, v = l.split('=', 1); d[k.strip()] = v.strip()
    return d

def parse(path):
    """返回该脚本要求库里存在的对象清单 [(类型, 名称, 限定)]"""
    s = io.open(path, encoding='utf-8', errors='replace').read()
    s = re.sub(r'--?[ \t].*$', '', s, flags=re.M)          # 去行注释
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)            # 去块注释
    want = []
    for m in re.finditer(r'CREATE\s+TABLE(?:\s+IF\s+NOT\s+EXISTS)?\s+`?([a-zA-Z0-9_]+)`?', s, re.I):
        want.append(('table', m.group(1), ''))
    for m in re.finditer(r"ALTER\s+TABLE\s+`?([a-zA-Z0-9_]+)`?\s+ADD\s+(.{0,60})", s, re.I):
        t, tail = m.group(1), m.group(2)
        mc = re.match(r"COLUMN\s+`?([a-zA-Z0-9_]+)`?", tail, re.I)
        mi = re.match(r"(?:UNIQUE\s+|FULLTEXT\s+)?(?:INDEX|KEY)\s+`?([a-zA-Z0-9_]+)`?", tail, re.I)
        if mc:
            want.append(('column', mc.group(1), t))
        elif mi:
            want.append(('index', mi.group(1), t))
        # ADD CONSTRAINT / ADD PRIMARY KEY / ADD DROP 等不建对象，忽略
    # MODIFY COLUMN ... COMMENT '...'：只改注释/默认值，可校验点＝该列注释文本
    for m in re.finditer(r"ALTER\s+TABLE\s+`?([a-zA-Z0-9_]+)`?[\s\S]{0,80}?MODIFY\s+COLUMN\s+`?([a-zA-Z0-9_]+)`?[\s\S]{0,220}?COMMENT\s+'([^']{4,120})'", s, re.I):
        want.append(('colcomment', m.group(3), '%s.%s' % (m.group(1), m.group(2))))
    for m in re.finditer(r'CREATE\s+(?:UNIQUE\s+)?INDEX\s+`?([a-zA-Z0-9_]+)`?\s+ON\s+`?([a-zA-Z0-9_]+)`?', s, re.I):
        want.append(('index', m.group(1), m.group(2)))
    for m in re.finditer(r'INSERT\s+INTO\s+`?sys_menu`?[^;]*', s, re.I):
        for i in re.findall(r"\(\s*'?(\d{3,6})'?\s*,", m.group(0)):
            want.append(('menu', i, ''))
    for m in re.finditer(r"'([a-z][a-z0-9]*(?::[a-z0-9\-]+){1,4})'", s):
        want.append(('perm', m.group(1), ''))
    if re.search(r'xxl_job_info', s, re.I):
        for h in sorted(set(re.findall(r"'([A-Za-z][A-Za-z0-9]*(?:Job|Task|Handler|Scan|Retry|Sync|Monitor|Close|Archive|Timeout)[A-Za-z0-9]*)'", s))):
            want.append(('job', h, ''))
    for tbl, kind in (('sys_role', 'role'), ('sys_user', 'user'), ('sys_config', 'config')):
        for m in re.finditer(r"INSERT\s+INTO\s+`?" + tbl + r"`?([\s\S]{0,4000}?)(?:;|$)", s, re.I):
            blk = m.group(1)
            if kind == 'config':
                # 键名＝带点分段的标识符形态（privacy.member.phone.mask）；值/类型列不会命中
                for v in sorted(set(re.findall(r"'([a-z][a-z0-9_]*(?:\.[a-z0-9_]+){2,4})'", blk))):
                    want.append(('config', v, ''))
            else:
                for v in re.findall(r"'([A-Za-z][A-Za-z0-9_.:\-]{2,40})'", blk)[:8]:
                    if kind == 'role' and not re.fullmatch(r'[A-Za-z][A-Za-z0-9_]{3,40}', v):
                        continue
                    want.append((kind, v, ''))
    for m in re.finditer(r'INSERT\s+INTO\s+`?sys_dict_type`?.*', s, re.I):
        for cd in re.findall(r"'([a-z][a-z0-9_.]{3,40})'", m.group(0)):
            if ':' not in cd: want.append(('dict', cd, ''))
    seen = set(); out = []
    for w in want:
        if w not in seen:
            seen.add(w); out.append(w)
    return out

def main():
    args = sys.argv[1:]
    since = None
    if '--since' in args:
        since = args[args.index('--since') + 1]
    files = []
    for root, ds, fs in os.walk(SQLDIR):
        if os.sep + 'backup' in root:
            continue
        for f in sorted(fs):
            if f.startswith('V2026') and f.endswith('.sql'):
                if since and f[1:9] < since:
                    continue
                files.append(os.path.join(root, f))
    if not files:
        print('未找到 sql/ 下的 V2026*.sql'); return 2
    try:
        import pymysql
    except ImportError:
        print('缺 pymysql（本机已装；未装则用 pip install pymysql）'); return 2
    ev = env_creds()
    try:
        c = pymysql.connect(host='192.168.20.88', port=3306, user='root',
                            password=ev.get('MYSQL_ROOT_PASSWORD', ''), database=DB,
                            connect_timeout=6, read_timeout=25)
    except Exception as e:
        print('连接 dev 库失败：', type(e).__name__, str(e)[:100]); return 2
    cur = c.cursor()
    cur.execute("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=%s", (DB,))
    tables = {r[0].lower() for r in cur.fetchall()}
    cur.execute("SELECT TABLE_NAME,COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=%s", (DB,))
    cols = {(r[0].lower(), r[1].lower()) for r in cur.fetchall()}
    cur.execute("SELECT DISTINCT INDEX_NAME,TABLE_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=%s", (DB,))
    idxs = {(r[0].lower(), r[1].lower()) for r in cur.fetchall()}
    cur.execute("SELECT CAST(id AS CHAR), perm FROM sys_menu")
    menu_ids, perms = set(), set()
    for r in cur.fetchall():
        menu_ids.add(str(r[0])); perms.add((r[1] or '').lower())
    cur.execute("SELECT executor_handler FROM xxl_job.xxl_job_info")
    jobs = {(r[0] or '') for r in cur.fetchall()}
    cur.execute("SELECT code FROM sys_dict_type")
    dicts = {(r[0] or '') for r in cur.fetchall()}
    cur.execute("SELECT code FROM sys_role"); roles = {r[0] or '' for r in cur.fetchall()}
    cur.execute("SELECT account FROM sys_user"); users = {r[0] or '' for r in cur.fetchall()}
    cur.execute("SELECT config_key FROM sys_config"); cfgs = {r[0] or '' for r in cur.fetchall()}
    cur.execute("SELECT TABLE_NAME,COLUMN_NAME,COLUMN_COMMENT FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=%s", (DB,))
    colcmt = {(r[0].lower(), r[1].lower()): (r[2] or '') for r in cur.fetchall()}
    cur.execute("SELECT version FROM schema_migrations"); led = {r[0] for r in cur.fetchall()}
    c.close()

    total = miss = 0
    rows = []
    for p in sorted(files):
        w = parse(p)
        bad = []
        for kind, name, qual in w:
            total += 1
            if kind == 'table':
                ok = name.lower() in tables
            elif kind == 'column':
                ok = (qual.lower(), name.lower()) in cols
            elif kind == 'index':
                ok = (name.lower(), qual.lower()) in idxs
            elif kind == 'colcomment':
                tab, col = qual.lower().split('.', 1)
                ok = colcmt.get((tab, col), '').strip() == name.strip()
            elif kind == 'menu':
                ok = name in menu_ids
            elif kind == 'perm':
                ok = name.lower() in perms
            elif kind == 'job':
                ok = name in jobs
            elif kind == 'dict':
                ok = name in dicts
            elif kind == 'role':
                ok = name in roles
            elif kind == 'user':
                ok = name in users
            else:
                ok = name in cfgs
            if not ok:
                miss += 1; bad.append((kind, name, qual))
        rows.append((os.path.relpath(p, ROOT), len(w), bad))
    unacc = [os.path.basename(p2)[:-4] for p2 in files if os.path.basename(p2)[:-4] not in led]
    print('脚本 %d 个 ｜ 校验项 %d 条 ｜ 未落库 %d 条 ｜ 账本 %d 条 ｜ 未记账 %d 个'
          % (len(files), total, miss, len(led), len(unacc)))
    for v in unacc[:8]:
        print('  ⚠ 未记账：%s' % v)
    blind = 0
    for rel, n, bad in rows:
        if n == 0:
            flag = '⚠'; blind += 1          # 无可提取对象：不代表已执行，必须人工核
        else:
            flag = '✔' if not bad else '✘'
        print('  %s %-46s 校验项 %3d ｜缺 %d' % (flag, rel, n, len(bad)))
        if bad and '--full' in args:
            for kind, name, qual in bad[:10]:
                print('        － %s %s%s' % (kind, ('%s.' % qual if qual else ''), name))
    print('其中 ⚠ 无可提取对象（不代表已执行，需人工核或补解析规则）：%d 个' % blind)
    return 1 if (miss or blind) else 0

if __name__ == '__main__':
    sys.exit(main())
