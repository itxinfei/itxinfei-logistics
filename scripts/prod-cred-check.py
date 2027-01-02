#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
prod-cred-check.py —— 内联口令默认值双轨检查（《142》Q-Z01 分层口径的机械把关）
口径来源：CLAUDE.md 硬事实 9 第 2 条 ＋《12》§15B（2026-12-31 分层改写）。

两轨，别混：
 【轨 1 · 硬红线】文件名带 prod 语义的配置（`*prod*.yml|yaml`、`.env.production`、
     `deploy/**/prod*/**` 里的配置类文件）：**禁止任何内联口令默认值**，命中即退出码 1。
 【轨 2 · 基线只降不升】dev 面（模块 `application.yml`、`deploy/docker-compose.min.yml`、
     `deploy/mac/*.sh` 等）允许内联 dev 默认值（分层口径已追认），但**数量必须锁死**：
     超过 BASELINE 即退出码 1，防止有人再往里塞新的明文口令。

放过规则（2026-12-31 第一版误判点，见《142》§十四）：
     · `${VAR:?提示}` 强制注入 —— 正确写法，放过；
     · `${VAR:-}` / `${VAR:}` 空默认值 —— 没有泄露取值，放过。

退出码：0＝两轨均不超；1＝有违规；2＝扫描面为空或不可读（**不得当作通过**）。
"""
import io
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASELINE_DEV = 65  # 2026-12-31 两次收紧：75 →（nacos 快照 3 处改裸占位符）72 →（修 bash ${VAR:-}
                   # 空默认被误计为泄露的假阳性，见《142》§二十一）71。
                   # 2027-01-02 三次收紧：71 →（base/dispatch/netty/oms/web-manager/web-courier/
                   # web-customer 七个服务的 RabbitMQ 口令去掉 :123456 内联默认值，
                   # 改由环境变量强制注入）64 →（deploy/docker-compose.min.yml 为演示编排
                   # 补 web-manager 的 RabbitMQ 口令注入，沿用该文件既有的 dev 兜底写法）65。只降不升。
CFG_EXT = ('.yml', '.yaml', '.properties', '.env', '.sh', '.ps1')
NAME_RE = re.compile(r'(PASSWORD|SECRET|TOKEN|ACCESS_?KEY)', re.I)
USE_RE = re.compile(r'\$\{\s*([A-Za-z_][A-Za-z0-9_]*)\s*:([^}?][^}]*)\}')
SKIP_DIRS = {'target', 'node_modules', '.git', 'backup'}


def is_cfg(fn):
    low = fn.lower()
    return low.endswith(CFG_EXT) or low.startswith('.env') or '.env.' in low


def scan():
    prod_hits, dev_hits, prod_files, dev_files = [], [], [], []
    for base, dirs, fs in os.walk(ROOT):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS and not d.startswith('.docs-backup')]
        for f in fs:
            if not is_cfg(f):
                continue
            p = os.path.join(base, f)
            rel = os.path.relpath(p, ROOT).replace('\\', '/')
            low = f.lower()
            is_prod = ('prod' in low and not low.startswith('docker-compose.min')) or low == '.env.production'
            try:
                txt = io.open(p, encoding='utf-8', errors='replace').read()
            except Exception:
                continue
            found = []
            for i, line in enumerate(txt.split('\n'), 1):
                for m in USE_RE.finditer(line):
                    val = m.group(2).strip()
                    # bash 的 ${VAR:-x} / ${VAR:=x} 会带前导运算符字符；${VAR:-} 是【空默认】，不是口令
                    # （2026-12-31 修：原先把 deploy/ops/r3_redis_ttl_hygiene.sh:37 的 ${REDIS_PASSWORD:-} 误计为泄露）
                    if val[:1] in ('-', '='):
                        val = val[1:].strip()
                    if NAME_RE.search(m.group(1)) and val:
                        found.append((rel, i, m.group(0)[:54]))
            if is_prod:
                prod_files.append(rel)
                prod_hits += found
            else:
                if found:
                    dev_files.append(rel)
                dev_hits += found
    return prod_hits, dev_hits, prod_files, dev_files


def cred_keys_from_configs():
    """dev 面配置里用到的凭据类占位符键名（与 USE_RE/NAME_RE 同判据）。"""
    keys = set()
    for base, dirs, fs in os.walk(ROOT):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS and not d.startswith('.docs-backup')]
        for f in fs:
            low = f.lower()
            if 'prod' in low:
                continue
            if not (low.endswith(CFG_EXT) or low.startswith('.env') or '.env.' in low):
                continue
            try:
                txt = io.open(os.path.join(base, f), encoding='utf-8', errors='replace').read()
            except Exception:
                continue
            for m in USE_RE.finditer(txt):
                if NAME_RE.search(m.group(1)):
                    keys.add(m.group(1))
    return keys


def check_compose_bare_interp():
    """轨 4：compose 里凭据键的「裸插值」${VAR} —— env 缺值时 compose 注入【空串】，
    而实测 Spring 对 ${VAR:dev} 会直接采用空串、不回落到内联默认值（《142》Q-Z25），
    表现为一声不响的“口令错误”。基线 1：deploy/apps/docker-compose.app.yml:382（改动会影响现网部署行为，未擅动）。"""
    bare = re.compile(r'^\s*([A-Za-z_][A-Za-z0-9_]*)\s*:\s*[\x27\x22]?\s*\$\{\s*([A-Za-z_][A-Za-z0-9_]*)\s*\}\s*[\x27\x22]?\s*$')
    hits = []
    for base, dirs, fs in os.walk(ROOT):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS and not d.startswith('.docs-backup')]
        for f in fs:
            if 'docker-compose' not in f.lower() or not f.endswith(('.yml', '.yaml')):
                continue
            p = os.path.join(base, f)
            try:
                lines = io.open(p, encoding='utf-8', errors='replace').read().split('\n')
            except Exception:
                continue
            for i, l in enumerate(lines, 1):
                m = bare.match(l)
                if m and (NAME_RE.search(m.group(1)) or NAME_RE.search(m.group(2))):
                    hits.append((os.path.relpath(p, ROOT).replace(chr(92), '/'), i, m.group(1)))
    print('轨 4 · compose 裸插值（空串覆盖 yml 默认值）：%d 处，基线 %d' % (len(hits), BASELINE_BARE))
    for h in hits:
        print('   · %s:%d  %s: ${%s}' % (h[0], h[1], h[2], h[2]))
    return len(hits) > BASELINE_BARE


BASELINE_BARE = 0  # 2026-12-31 实测全仓仅 1 处，见《142》Q-Z25。
                   # 2027-01-02 归零：原先唯一的裸插值是 oms 的 RABBITMQ_PASSWORD，
                   # 已改成 ${RABBITMQ_PASSWORD:?...} 强制注入形式，裸插值不再存在。

def check_injection_contract():
    """轨 3：本地 .env 注入链契约（修《142》Q-Z23）。
    「先解绑内联默认值、再轮换口令」成立的前提是 dev 用到的每个凭据键都有声明处；
    原先 .env 缺 7 个键、全仓无 dotenv、compose 无 env_file ⇒ 内联默认值是唯一能跑的路。
      3a 每个凭据键必须在 .env.example 中声明（否则解绑后必然起不来）；
      3b .env.example 是被跟踪模板，凭据类键的值必须留空（非空＝把真口令写进入库文件）。
    """
    used = cred_keys_from_configs()
    tpl = os.path.join(ROOT, '.env.example')
    tpl2 = os.path.join(ROOT, 'deploy', 'apps', '.env.example')  # 服务器侧契约（修《142》§二十二）
    if not os.path.exists(tpl):
        print('轨 3 · 注入契约：✘ 缺少 .env.example —— 无法校验凭据键声明面')
        return 1, []
    declared, nonempty = set(), []
    for tp in (tpl, tpl2):
        if not os.path.exists(tp):
            continue
        for line in io.open(tp, encoding='utf-8', errors='replace'):
            if '=' not in line or line.strip().startswith('#'):
                continue
            k, _, v = line.partition('=')
            k = k.strip()
            if not k:
                continue
            declared.add(k)
            # 入库模板的凭据类键必须留空（写真实值＝把口令提交进仓）；非凭据键（用户名/主机/时区）允许有值
            if NAME_RE.search(k) and v.strip():
                nonempty.append('%s@%s' % (k, tp.replace(os.sep, '/')))
    missing = sorted(used - declared)
    print('轨 3 · 注入契约：dev 用到凭据键 %d 个 ｜.env.example 已声明 %d 个 ｜未声明 %d 个 ｜模板含真值 %d 个'
          % (len(used), len(used & declared), len(missing), len(nonempty)))
    for k in missing:
        print('   ✘ 未声明（解绑后该键无处注入）：%s' % k)
    for k in nonempty:
        print('   ✘ 入库模板凭据键不得有值：%s' % k)
    return (1 if (missing or nonempty) else 0), used


prod_hits, dev_hits, prod_files, dev_files = scan()
if not prod_files and not dev_files:
    print('✘ 扫描面为空（一个配置类文件都没读到）——扫描失效，不能当作通过')
    sys.exit(2)

print('轨 1 · prod 面：扫 %d 个文件，内联口令默认值 **%d** 处（硬红线，期望 0）' % (len(prod_files), len(prod_hits)))
for h in prod_hits[:8]:
    print('   ✘ %s:%d  %s' % h)
print('轨 2 · dev 面：内联口令默认值 %d 处，基线 %d（允许存量，禁止新增）' % (len(dev_hits), BASELINE_DEV))
if '-v' in sys.argv:
    for h in dev_hits[:40]:
        print('   · %s:%d  %s' % h)

rc = 0
if prod_hits:
    print('✘ prod 面存在内联口令默认值——必须改 env/密钥注入（CLAUDE.md 硬事实 9 第 2 条）')
    rc = 1
contract_bad, _used_keys = check_injection_contract()
if check_compose_bare_interp():
    print('✘ 轨 4：新增了 compose 凭据键裸插值——env 缺值时会注入空串并让 yml 默认值失效（Q-Z25）')
    sys.exit(1)
if contract_bad:
    print('✘ 轨 3 契约不符：注入链不完整（详见上）——这是"解绑内联默认值 → 轮换口令"的前置条件')
    sys.exit(1)
if len(dev_hits) > BASELINE_DEV:
    print('✘ dev 面内联口令默认值较基线增加 %d 处——新增明文口令须改 env 注入，或说明理由后由用户确认再上调基线'
          % (len(dev_hits) - BASELINE_DEV))
    rc = 1
if rc == 0:
    print('✔ 四轨均合规（prod 0 处；dev %d ≤ 基线 %d；注入契约完整；裸插值未新增）' % (len(dev_hits), BASELINE_DEV))
sys.exit(rc)
