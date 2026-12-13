#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Nacos ↔ 本地 application.yml 配置一致性校验（只检测，不修改）。

背景：2026-12-13 补发 Nacos 配置时，曾用本地 yml 整份覆盖线上 dataId，
导致线上独有键 `netty.port` 丢失（NettyServer @Value("${netty.port}") 无默认值，
非命令行启动直接失败）。本工具对每个服务做「叶子路径 + 值」的深层比对，
防止同类「补发覆盖丢键」复发。

用法：
    python deploy/ci/nacos-config-check.py                # 使用下方默认值
    NACOS_USERNAME=xxx NACOS_PASSWORD=yyy python deploy/ci/nacos-config-check.py

依赖：python3 + PyYAML。退出码：全部一致 0，有差异或读取失败 1。
"""
import json
import os
import sys
import urllib.request

import yaml

NACOS_BASE = os.environ.get('NACOS_BASE', 'http://192.168.20.88:8848/nacos')
NAMESPACE = os.environ.get('NACOS_NAMESPACE', '1cb93ce4-dc0e-4730-b759-d35fd7ed93c3')
GROUP = os.environ.get('NACOS_GROUP', 'xinfei-tms')
USERNAME = os.environ.get('NACOS_USERNAME', 'nacos')
PASSWORD = os.environ.get('NACOS_PASSWORD', '123456')
# 项目根 = 本文件所在目录的上两级（deploy/ci/ -> 仓库根）
PROJECT_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))

# dataId 后缀历史不一致：auth 用 .yaml，其余用 .yml
SERVICES = [
    ('gateway', 'itxinfei-logistics-gateway', 'yml'),
    ('base', 'itxinfei-logistics-base', 'yml'),
    ('user', 'itxinfei-logistics-user', 'yml'),
    ('oms', 'itxinfei-logistics-oms', 'yml'),
    ('work', 'itxinfei-logistics-work', 'yml'),
    ('dispatch', 'itxinfei-logistics-dispatch', 'yml'),
    ('aggregation', 'itxinfei-logistics-aggregation', 'yml'),
    ('netty', 'itxinfei-logistics-netty', 'yml'),
    ('file-server', 'itxinfei-logistics-file-server', 'yml'),
    ('optimizer', 'itxinfei-logistics-optimizer', 'yml'),
    ('auth', 'itxinfei-logistics-auth', 'yaml'),
]


def login():
    req = urllib.request.Request(
        f'{NACOS_BASE}/v1/auth/login',
        data=f'username={USERNAME}&password={PASSWORD}'.encode(),
    )
    return json.loads(urllib.request.urlopen(req, timeout=10).read().decode())['accessToken']


def fetch_config(token, data_id):
    url = (f'{NACOS_BASE}/v3/admin/cs/config?accessToken={token}'
           f'&dataId={data_id}&groupName={GROUP}&namespaceId={NAMESPACE}')
    body = json.loads(urllib.request.urlopen(url, timeout=10).read().decode())
    data = body.get('data')
    return (data or {}).get('content', '') if isinstance(data, dict) else ''


def strip_import(text):
    """删掉本地 yml 的 spring.config 块（Nacos 侧不存在该键）。"""
    out, skip = [], False
    for line in text.splitlines():
        if line.rstrip() == '  config:':
            skip = True
            continue
        if skip:
            stripped = line.strip()
            if stripped == '' or (len(line) - len(line.lstrip())) >= 4:
                continue
            skip = False
        out.append(line)
    return '\n'.join(out)


def flatten(obj, prefix=''):
    """展平为 {点分路径: 字符串值}，列表整体序列化后作为叶子。"""
    flat = {}
    if isinstance(obj, dict):
        for key, val in obj.items():
            flat.update(flatten(val, f'{prefix}.{key}' if prefix else str(key)))
    elif isinstance(obj, list):
        flat[prefix] = json.dumps(obj, ensure_ascii=False)
    else:
        flat[prefix] = '' if obj is None else str(obj)
    return flat


def main():
    try:
        token = login()
    except Exception as exc:  # noqa: BLE001
        print(f'[FATAL] Nacos 登录失败：{exc}')
        return 1

    failures = []
    for svc, module, ext in SERVICES:
        data_id = f'itxinfei-logistics-{svc}.{ext}'
        local_path = os.path.join(PROJECT_ROOT, module, 'src', 'main', 'resources', 'application.yml')
        try:
            remote_text = fetch_config(token, data_id)
            with open(local_path, encoding='utf-8') as fh:
                local_text = strip_import(fh.read())
            remote = flatten(yaml.safe_load(remote_text))
            local = flatten(yaml.safe_load(local_text))
        except Exception as exc:  # noqa: BLE001
            failures.append(svc)
            print(f'[ERROR] {svc}: {exc}')
            continue

        only_remote = sorted(set(remote) - set(local))
        only_local = sorted(set(local) - set(remote))
        value_diff = [k for k in set(remote) & set(local) if remote[k] != local[k]]

        if not (only_remote or only_local or value_diff):
            print(f'[OK]    {svc}')
            continue

        failures.append(svc)
        print(f'[DIFF]  {svc}')
        for key in only_remote:
            print(f'         Nacos独有（本地缺失，可能被覆盖丢失）: {key} = {remote[key][:60]}')
        for key in only_local:
            print(f'         本地独有（Nacos 无此键）: {key} = {local[key][:60]}')
        for key in sorted(value_diff):
            print(f'         值不同: {key} | Nacos={remote[key][:60]} | 本地={local[key][:60]}')

    print(f'\n合计 {len(SERVICES)} 个服务，异常 {len(failures)} 个' + (f'：{failures}' if failures else ''))
    return 1 if failures else 0


if __name__ == '__main__':
    sys.exit(main())
