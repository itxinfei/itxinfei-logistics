#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""dev-cred-unbind.py —— 把 dev 配置里的内联口令默认值解绑为裸占位符 ${VAR}。

依据（实测，用本仓 target/*.jar 里的 spring-core 7.0.11 经 jshell 验证）：
  ${VAR:devpwd} -> "devpwd"                     内联秘密被静默采用
  ${VAR:}       -> ""                           空口令，报错难定位
  ${VAR:?msg}   -> "?:msg"                      ★不会强制注入，垃圾串当口令
  ${VAR}        -> PlaceholderResolutionException 缺失即启动失败（我们要的形态）
所以解绑目标形态是**裸 ${VAR}**，而不是 compose 里的 ${VAR:?}（compose 才认 :?）。

用法：
  python scripts/dev-cred-unbind.py                      # 干跑，只报计划
  python scripts/dev-cred-unbind.py --root <目录>        # 沙箱试跑（只动该目录）
  python scripts/dev-cred-unbind.py --apply             # 真正改写（自动备份到 .dev-cred-backup-*/）
"""
import argparse
import io
import os
import re
import shutil
import sys
import time

NAME_RE = re.compile(r'(PASSWORD|SECRET|TOKEN|ACCESS_?KEY)', re.I)
# 捕获 ${KEY:默认值}，默认值非空且不以 ? 开头（? 形态交给 compose 语义，不在本工具范围）
USE_RE = re.compile(r'\$\{\s*([A-Za-z_][A-Za-z0-9_]*)\s*:([^}?][^}]*)\}')
CFG_EXT = ('.yml', '.yaml', '.properties')
SKIP_DIRS = {'target', 'node_modules', '.git', 'backup'}


def plan(root):
    """返回 [(绝对路径, 行号, 原文, 新文)]，只含 dev 面配置文件的凭据类内联默认值。"""
    rows = []
    for base, dirs, fs in os.walk(root):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS
                   and not d.startswith('.docs-backup') and not d.startswith('.dev-cred-backup')]
        for f in fs:
            low = f.lower()
            if not low.endswith(CFG_EXT):
                continue
            if 'prod' in low:
                continue
            p = os.path.join(base, f)
            try:
                txt = io.open(p, encoding='utf-8', errors='replace').read()
            except Exception:
                continue
            for i, line in enumerate(txt.split('\n'), 1):
                def sub(m):
                    return m.group(0) if not NAME_RE.search(m.group(1)) else '${%s}' % m.group(1)
                new = USE_RE.sub(sub, line)
                if new != line:
                    rows.append((p, i, line.strip()[:70], new.strip()[:70]))
    return rows


def preflight(root):
    """解绑前置体检：逐模块列出「yml 需要的凭据键 / compose 是否透传 / 本机 env 文件是否有值」。
    三条通道都通，才能安全地把内联默认值改成裸 ${VAR}，否则解绑＝下次重启起不来。"""
    mods = {}
    for base, dirs, fs in os.walk(root):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS and not d.startswith('.')]
        rel = os.path.relpath(base, root).replace(os.sep, '/')
        if not rel.endswith('/src/main/resources') or not rel.startswith('itxinfei-logistics') and '/itxinfei-logistics-' not in '/'+rel:
            continue
        # 兼容嵌套模块目录（itxinfei-logistics-web/itxinfei-logistics-web-manager/…）
        need = set()
        for f in fs:
            if not f.endswith(CFG_EXT) or 'prod' in f.lower():
                continue
            txt = io.open(os.path.join(base, f), encoding='utf-8', errors='replace').read()
            for m in USE_RE.finditer(txt):
                if NAME_RE.search(m.group(1)):
                    need.add(m.group(1))
        if need:
            mods[rel.split('/')[-4]] = need
    svc = {}
    # 必须用 YAML 解析器：本仓 compose 大量使用锚点（x-nacos-env / x-redis-env / <<: *app-core），
    # 缩进式正则会漏计，曾据此得出过错误结论（见《142》§二十 订正）。
    try:
        import yaml
    except Exception:
        print('   ✘ 缺 PyYAML，无法可靠解析 compose（锚点会漏计）——拒绝给出结论')
        sys.exit(2)
    svc = {}          # 并集（兼容旧输出）
    svc_by_file = {}  # 分文件口径：服务器路径 vs mac 路径
    for cp in ('deploy/apps/docker-compose.app.yml', 'deploy/mac/docker-compose.app.mac.yml',
               'deploy/docker-compose.min.yml'):
        f = os.path.join(root, cp)
        if not os.path.exists(f):
            continue
        try:
            doc = yaml.safe_load(io.open(f, encoding='utf-8', errors='replace'))
        except Exception as e:
            print('   ✘ %s 解析失败：%s' % (cp, e))
            continue
        for name, body in ((doc or {}).get('services') or {}).items():
            got = set()
            env = (body or {}).get('environment') or {}
            if isinstance(env, dict):
                got |= {k for k, v in env.items() if v is None or str(v).strip()}
            elif isinstance(env, list):
                for e2 in env:
                    if '=' in str(e2):
                        got.add(str(e2).split('=', 1)[0])
            for ef in (body or {}).get('env_file') or []:
                got.add('__ENV_FILE__:' + str(ef))
            svc.setdefault(name, set()).update(got)
            svc_by_file.setdefault(cp.replace('deploy/apps/', '').replace('deploy/mac/', ''), {}).setdefault(name, set()).update(got)
    envk = set()
    for ef in ('deploy/mac/.env.apps', 'deploy/mac/.env.infra', '.env'):
        f = os.path.join(root, ef)
        if os.path.exists(f):
            for line in io.open(f, encoding='utf-8', errors='replace'):
                m = re.match(r'^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=', line)
                if m:
                    envk.add(m.group(1))
    print('== 解绑前置体检（通道：Spring yml 需要 → compose 透传 → 本机 env 有值）==')
    print('本机 env 文件提供 %d 个键（deploy/mac/.env.apps ＋ .env.infra ＋ 仓库根 .env）' % len(envk))
    gap = 0
    for m in sorted(mods):
        need = mods[m]
        raw = svc.get(m, set())
        srv_only = svc_by_file.get('docker-compose.app.yml', {}).get(m, set())
        mac_only = svc_by_file.get('docker-compose.app.mac.yml', {}).get(m, set())
        envfile = {x for x in raw if x.startswith('__ENV_FILE__:')}
        if envfile:  # env_file 整表注入：键名由文件决定，保守视为已透传
            srv_only |= need
            mac_only |= need
        passed = raw - envfile
        miss = sorted(need - passed)
        noenv = sorted(need - envk)
        srv_gap = sorted(need - srv_only)
        mac_gap = sorted(need - mac_only)
        # ✔ 必须两条部署路径都齐（服务器 apps compose ＋ mac 覆盖层）；只有一条齐不算
        mark = '✔' if not (miss or noenv or srv_gap or mac_gap) else '✘'
        if miss or noenv or srv_gap or mac_gap:
            gap += 1
        print('  %s %-32s 需 %d ｜服务器缺 %d%s｜mac 缺 %d%s｜env 缺 %d'
              % (mark, m, len(need), len(srv_gap), ('（' + ','.join(srv_gap[:2]) + '…）' if len(srv_gap) > 2 else ('（' + ','.join(srv_gap) + '）' if srv_gap else '')),
                 len(mac_gap), ('（' + ','.join(mac_gap[:2]) + '…）' if len(mac_gap) > 2 else ('（' + ','.join(mac_gap) + '）' if mac_gap else '')),
                 len(noenv)))
    print('结论：%d/%d 个模块通道完整；通道不齐时**禁止解绑**（内联默认值是它们现在唯一的取值来源）。'
          % (len(mods) - gap, len(mods)))
    return gap


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--root', default=None, help='只处理该目录（沙箱试跑用）')
    ap.add_argument('--apply', action='store_true', help='真正改写')
    ap.add_argument('--preflight', action='store_true', help='解绑前置通道体检（只读）')
    a = ap.parse_args()
    here = os.path.dirname(os.path.abspath(__file__))
    root = os.path.abspath(a.root) if a.root else os.path.dirname(here)

    if a.preflight:
        sys.exit(1 if preflight(root) else 0)

    rows = plan(root)
    files = {}
    for p, i, old, new in rows:
        files.setdefault(p, []).append((i, old, new))
    print('扫描根目录：%s' % root)
    print('计划解绑 %d 处，涉及 %d 个文件' % (len(rows), len(files)))
    for p in sorted(files)[:6]:
        print('   %-58s %d 处' % (os.path.relpath(p, root).replace(os.sep, '/'), len(files[p])))
    if len(files) > 6:
        print('   …另 %d 个文件' % (len(files) - 6))
    if rows:
        print('样例改写：')
        for p, i, old, new in rows[:3]:
            print('   %s:%d\n     旧  %s\n     新  %s' % (os.path.relpath(p, root).replace(os.sep, '/'), i, old, new))

    if not a.apply:
        print('（干跑，未改动任何文件。加 --apply 才生效）')
        return 0

    stamp = time.strftime('%Y%m%d-%H%M%S')
    bundle = os.path.join(root, '.dev-cred-backup-' + stamp)
    changed = 0
    for p, items in files.items():
        dst = os.path.join(bundle, os.path.relpath(p, root))
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy2(p, dst)
        txt = io.open(p, encoding='utf-8', errors='replace').read()
        new_txt = USE_RE.sub(lambda m: m.group(0) if not NAME_RE.search(m.group(1)) else '${%s}' % m.group(1), txt)
        if new_txt != txt:
            io.open(p, 'w', encoding='utf-8', newline='\n').write(new_txt)
            changed += 1
    print('已改写 %d 个文件；原文件备份在 %s' % (changed, bundle))
    left = len(plan(root))
    print('复扫残留内联默认值 = %d 处' % left)
    return 0 if left == 0 else 1


if __name__ == '__main__':
    sys.exit(main())
