#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""心飞物流 TMS —— 主站后台「报表中心」菜单 seed

为什么需要：报表中心是后台里的一个普通菜单项，路由与组件都由 sys_menu 驱动
（component=report/index 对应 itxinfei-logistics-admin-ui-vue3/src/views/report/index.vue）。
菜单数据不在代码里，换环境重建库就会丢，所以这里做成幂等脚本，随报表部署一起跑。

用法（在 192.168.20.88 上执行）：
    python3 seed_menu.py          # 幂等：已存在则按 path 更新，不存在则插入
    python3 seed_menu.py --dry    # 只打印将要执行的 SQL

依赖：宿主已装 docker CLI，且主站库容器名为 mysql（口令 123456）。
"""
import argparse
import subprocess
import sys

DB = "xinfei_tms"
CONTAINER = "mysql"
ROOT_PASS = "123456"

MENU_ID = 279          # 88 上现网使用的 id，固定下来便于多环境对齐
MENU_PATH = "/report"

SQL = f"""
INSERT INTO sys_menu
  (id, parent_id, type, name, route_name, path, component, perm, icon,
   sort_value, visible, status, redirect, keep_alive, external_url,
   create_by, create_time, update_by, update_time, deleted)
VALUES
  ({MENU_ID}, 0, 'M', '报表中心', 'ReportCenter', '{MENU_PATH}', 'report/index',
   'rpt:report', 'el-icon-DataAnalysis', 8, 1, 1, NULL, 1, NULL,
   NULL, NOW(), NULL, NULL, 0)
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  route_name = VALUES(route_name),
  component = VALUES(component),
  perm = VALUES(perm),
  icon = VALUES(icon),
  sort_value = VALUES(sort_value),
  visible = VALUES(visible),
  status = VALUES(status),
  keep_alive = VALUES(keep_alive),
  deleted = 0,
  update_time = NOW();
"""

CHECK = f"SELECT id, name, path, component FROM sys_menu WHERE path = '{MENU_PATH}';"


def run(sql):
    p = subprocess.run(
        ["docker", "exec", "-i", CONTAINER, "mysql", "-uroot", f"-p{ROOT_PASS}", DB],
        input=sql.encode("utf-8"), capture_output=True,
    )
    out = p.stdout.decode("utf-8", "replace").strip()
    err = [l for l in p.stderr.decode("utf-8", "replace").splitlines() if "insecure" not in l]
    if p.returncode != 0:
        print("\n".join(err) or f"mysql exit {p.returncode}", file=sys.stderr)
        sys.exit(p.returncode)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry", action="store_true")
    a = ap.parse_args()

    if a.dry:
        print(SQL)
        return

    run(SQL)
    print("menu seeded ->")
    print(run(CHECK))


if __name__ == "__main__":
    main()
