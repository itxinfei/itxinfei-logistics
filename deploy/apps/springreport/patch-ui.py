#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""SpringReport 前端（ui/index.html）第三方票据补丁

背景：报表引擎前端把「第三方票据登录」当成半个客人对待，两个坑都在 index.html 里能补：

1. thirdPartyType：前端只在 URL 带参数时才把这个值写进 localStorage，SPA 内部
   跳转后取到 null，axios 就把字符串 "null" 发给后端；引擎 JWTFilter 判定
   header 的 thirdPartyType 不等于配置的 thirdParty.type，于是退回普通 JWT 校验，
   整个报表模块报 50004。补丁在 app 启动前把 URL 的 thirdPartyType 落盘。

2. userName / roleName：引擎页头 Avatar 组件只在 setup 里
   ref(localStorage.getItem('userName')) 读一次，而它的登录流程先写字符串
   "undefined" 再写真实值，ref 不会跟着变，页头就永远停在 undefined。
   补丁做两件事：在 app 启动前把主站签票 URL 里的 userName 落盘；并过滤掉
   值为 undefined/null 的 setItem 调用，避免空值覆盖。

用法（在 192.168.20.88 上、报表 ui 目录已就位后执行）：
    python3 patch-ui.py                    # 默认改 /home/itxinfei/springreport/ui/index.html
    python3 patch-ui.py --root /path/ui    # 指定其它 ui 目录
    python3 patch-ui.py --check            # 只检查是否已打补丁

注意：nginx 若开了 gzip_static，必须同步刷新 index.html.gz，否则浏览器拿旧 HTML。
"""
import argparse
import gzip
import os
import re

SNIPPET = (
    "<script>(function(){try{"
    "var P=new URLSearchParams(location.search);"
    "var t=P.get('token'),tp=P.get('thirdPartyType'),un=P.get('userName'),rn=P.get('roleName');"
    "var o=Storage.prototype.setItem;"
    "Storage.prototype.setItem=function(k,v){"
    "if(v===undefined||v===null||v==='undefined'||v==='null'){return;}"
    "return o.apply(this,arguments);};"
    "function cur(k){var v=localStorage.getItem(k);return (!v||v==='undefined'||v==='null')?null:v;}"
    "if(t&&t!=='null'){localStorage.setItem('token',t);}"
    "if(tp&&tp!=='null'){localStorage.setItem('thirdPartyType',tp);}"
    "if(un){localStorage.setItem('userName',decodeURIComponent(un));}"
    "else if(!cur('userName')&&cur('thirdPartyType')){localStorage.setItem('userName',cur('thirdPartyType'));}"
    "if(rn){localStorage.setItem('roleName',decodeURIComponent(rn));}"
    "else if(!cur('roleName')){localStorage.setItem('roleName','管理员');}"
    "}catch(e){}})();</script>"
)


def patch(root):
    page = os.path.join(root, "index.html")
    if not os.path.exists(page):
        raise SystemExit("找不到 " + page)

    html = open(page, encoding="utf-8").read()
    if SNIPPET in html:
        print("已打过补丁，跳过")
        return
    # 清掉历史版本补丁，避免叠加
    html = re.sub(r"<script>\(function\(\)\{try\{var (?:t|P)=new URLSearchParams.*?\}\)\(\);</script>",
                  "", html, flags=re.S)
    html = html.replace("<head>", "<head>" + SNIPPET, 1) if "<head>" in html else SNIPPET + html
    open(page, "w", encoding="utf-8").write(html)
    print("已注入补丁 ->", page)

    gz = page + ".gz"
    if os.path.exists(gz):
        with gzip.open(gz, "wb", compresslevel=6) as f:
            f.write(open(page, "rb").read())
        print("已同步刷新", gz)


def check(root):
    html = open(os.path.join(root, "index.html"), encoding="utf-8").read()
    print("patched" if SNIPPET in html else "NOT patched")


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default="/home/itxinfei/springreport/ui")
    ap.add_argument("--check", action="store_true")
    a = ap.parse_args()
    check(a.root) if a.check else patch(a.root)
