# 演示站发布流程

> 适用于 itxinfei-logistics 全部演示入口（后台 admin + 客户端 / 快递员端 / 司机端）。
> 一句话：**改源码 → 构建 → 产物提交进 `docs/` → 推 GitHub → GHA 直传 Cloudflare Pages（主站）+ GitHub Pages 自动部署（镜像）**。
> 最后核对日期：2026-12-10（GHA+wrangler 直传已在跑，CF Git 自动部署待关闭，见 §1.1）。

---

## 1. 机制：一次 push，两条发布链路

| 站点 | 触发 | 读哪个目录 | 生效耗时 |
| --- | --- | --- | --- |
| **Cloudflare Pages（主站）** | **GitHub Actions**（`.github/workflows/deploy-cf-pages.yml`）在 `docs/**` 变更时 `wrangler pages deploy docs` 直传；CF 侧 Git 自动构建应关闭（见 §1.1） | `docs/`（wrangler 直传，不经 CF 构建器） | GHA run 约 1 分钟内（最近一次 38 秒） |
| GitHub Pages（镜像） | 推 `github` 远端的 `master`（仓库自带 `pages-build-deployment` workflow） | `docs/` | 1–2 分钟 |

三条推论，必须记住：

1. **推 Gitee 不触发部署**。Gitee 是镜像，只有 GitHub 有 Actions 与 Pages 集成。只推 Gitee = 两站都不更新。
2. **Cloudflare 不做本地构建**，产物必须在本地构建好并提交进仓库；CF 侧只接收 GHA 直传的 `docs/`。
3. **`docs/` 里是产物，不是源码**。改了 `src/` 而不重新构建同步，两站都不会变。

### 1.1 Cloudflare 部署架构与 500 构建额度（2026-12-10 校准）

**目标架构（全局规则 §6.3 定版）**：CF Pages 由 **GitHub Actions + `wrangler pages deploy docs` 直传**，CF 侧**关闭 Git 自动构建**；GitHub Pages 仅作镜像。免费版 **500 builds/月、1 并发**针对的是 **Git push 触发的 CF 构建器**；wrangler 直传走 Deployment 上传，不经 CF 构建器，不占这 500 次 Git build（精确用量以 CF 控制台「部署记录 / 用量」为准）。

**当前实测状态（2026-12-10 核查，零幻觉）**：

- ✅ GHA workflow `.github/workflows/deploy-cf-pages.yml` active，`CLOUDFLARE_API_TOKEN` / `CLOUDFLARE_ACCOUNT_ID` 两个 secret 已配（2026-12-08）；最近 10 次 run 全 success，最新 `4d4e7be7` 直传 734 文件成功（run 48280318394）。
- ✅ workflow 已带 `paths: docs/**` 过滤、`concurrency` 取消旧 run、同提交 dedupe（`wrangler pages deployment list --json` 取最近 `Source` SHA 比对）。
- ⏳ **待人工在 CF 控制台关闭 Git 自动部署**（我无有效 token，无法代做）：Workers & Pages → `itxinfei-logistics` → **Settings → Build → Branch control**：关闭 **Enable automatic production branch deployments**，**Preview branch 选 None**，保存。关闭前先在部署记录/用量页记下本月已用 build 数作基线。官方明确：Git 集成项目关闭自动部署后仍可用 wrangler 直传同一项目，不影响历史部署、自定义域与回滚。
- ⏳ 预览域名 `*.<project>.pages.dev` 挂 CF Access（仅本人邮箱）属 §6.3 要求；当前 GHA 只部署 master 生产、无 preview 域名，可暂缓；**生产域 `itxinfei-logistics.pages.dev` 不挂 Access**。

**省额度手段（按有效性排序）**：

1. **攒批推送**：本地多个 commit 攒一批再一次双推；GHA 按 push 事件触发，`concurrency` 会取消同组旧 run。`deploy-demo.ps1` 提交后打印本次一次性推送的提交数。
2. **GHA 侧过滤与去重已内置**：`paths: docs/**` 使纯后端/规则/文档提交不触发 GHA；dedupe 跳过已部署 SHA。
3. **关闭 CF Git 自动构建（根治）**：见上，关闭后 CF 不再因 push 产生 Git build，500 额度不再被消耗。
4. **`[CF-Pages-Skip]` / `deploy-demo.ps1 -SkipCfBuild`（过渡手段，仅 CF Git 集成仍开着时有效）**：commit message 最前加 `[CF-Pages-Skip]`（官方支持，大小写不敏感）可让**仍连着的 CF Git 集成**跳过该次构建；**CF Git 自动部署关闭后该前缀对 GHA 无效**（GHA 不识别它，只看 `paths` 与 dedupe），届时应移除该开关，避免误导。含 `docs/` 产物的发布提交在 Git 集成模式下不要加，否则 CF 不更新。

**本机救急与核查**：

- 本机 wrangler 4.169.1 已装（`C:\Users\itxinfei\.npm-global\wrangler.ps1`），但 OAuth 已过期、non-interactive 无法刷新；需 `wrangler login`（交互浏览器授权）或在本机终端设 `CLOUDFLARE_API_TOKEN` 后才能 `wrangler pages deployment list --project-name=itxinfei-logistics` 只读核查。**不要在对话里粘贴 token。**
- 本地手工 `wrangler pages deploy docs --project-name=itxinfei-logistics --branch=master` 仅作 GHA 故障时救急（§6.3 允许），平时走 GHA。

> **历史漂移说明**：2026-12-01 项目曾短暂采用「纯 CF Git 集成、脚本不调 wrangler」；2026-12-08 起 GHA+wrangler 直传已落地（commit `424f52b2`/`05e78a85`），但本文档旧版仍写 Git 集成，2026-12-10 校准为本节。`github` remote 已对齐 §6.3 的 `ssh://git@ssh.github.com:443/itxinfei/itxinfei-logistics.git`（2026-12-10 验证连通）。

---

## 2. 全流程

### 2.1 后台（admin）

```pwsh
# 1) 构建：VITE_DEMO 模式下产物是 dist-demo（不是 dist）
cd D:\MyCode\itxinfei-logistics\itxinfei-logistics-admin-ui-vue3
node node_modules/vite/bin/vite.js build --mode demo

# 2) 同步：退出码 3 = 有差异且复制成功，>= 8 才是错误
robocopy 'dist-demo' '..\docs\demo\admin' /MIR /NFL /NDL /NJH /NJS /NP

# 3) 提交：只加源码与产物，别用 git add -A
cd D:\MyCode\itxinfei-logistics
git add 'itxinfei-logistics-admin-ui-vue3/src' 'docs/demo/admin'
git -c core.safecrlf=false commit -m "feat: 说明本次改了什么"

# 4) 双推：GitHub 那条必须带 -c 参数绕代理
git push origin master
git -c http.https://github.com.proxy= -c http.version=HTTP/1.1 push github master
```

需要重建三端 App 时，加 `-BuildApps` 跑脚本，脚本会把 `<端>\dist\build\h5` 合并进 `docs/demo/app/<端>`：

```pwsh
pwsh itxinfei-logistics-admin-ui-vue3/scripts/deploy-demo.ps1 -SkipBuild -BuildApps
```

### 2.2 移动端三端（customer / courier / driver）

```pwsh
cd D:\MyCode\itxinfei-logistics\itxinfei-logistics-mobile\<端>
& ".\node_modules\.bin\uni.cmd" build --mode demo      # 产物 dist\build\h5
robocopy 'dist\build\h5' '..\..\docs\demo\app\<端>' /MIR /NFL /NDL /NJH /NJS /NP
```

三端的 `manifest.json` 里 `h5.router.base` 与 `.env.demo` 的 `VITE_BASE` 统一用相对 `./`：同一份产物挂 GitHub Pages（`/itxinfei-logistics/demo/app/<端>/`）或 Cloudflare（`/itxinfei-logistics/demo/app/<端>/`）任意子路径都能加载，无需按域名单独构建。**不要写死 `/itxinfei-logistics/demo/app/<端>/` 绝对前缀**——仓库改名后 GitHub Pages 项目站点前缀变为 `/itxinfei-logistics/`，写死旧前缀会导致资源 404 白屏。

---

## 3. 手动发布一键脚本

```pwsh
pwsh itxinfei-logistics-admin-ui-vue3/scripts/deploy-demo.ps1                 # 构建 + 同步 + 提交 + 双推
pwsh itxinfei-logistics-admin-ui-vue3/scripts/deploy-demo.ps1 -SkipBuild       # 复用已有 dist-demo
pwsh itxinfei-logistics-admin-ui-vue3/scripts/deploy-demo.ps1 -BuildApps       # 连带重建三端 App
pwsh itxinfei-logistics-admin-ui-vue3/scripts/deploy-demo.ps1 -SkipCfBuild     # 本次只更 GitHub Pages，跳过 CF 构建（省额度，见 §1.1）
```

脚本本身**不直接调 wrangler**：它只负责构建、同步 `docs/demo`、提交并双推；推到 GitHub 后，GitHub Pages 由仓库自带 workflow 部署，Cloudflare 由 `.github/workflows/deploy-cf-pages.yml` 调 wrangler 直传（见 §1.1）。`-SkipCfBuild` 仅在 CF Git 自动部署仍开着时有效，关闭后可移除（见 §1.1）。

---

## 4. 多 Agent 分工

三个角色，二可并行、一必须独占。

| 角色 | 数量 | 能并行 | 职责 |
| --- | --- | --- | --- |
| 编排者（主 Agent） | 1 | — | 拆任务、派活、合并、最终验收 |
| 页面改造 Agent | 1–N | ✅ 各自文件不重叠 | 只改 `src/`，不构建不推送 |
| 构建发布 Agent | 1（全局唯一） | ❌ 必须串行 | 构建、同步、提交、双推、线上核验 |

### 4.1 编排者提示词

```
你负责把 itxinfei-logistics 演示站的页面改造上线，两站同步：
GitHub https://itxinfei.github.io/itxinfei-logistics/demo/admin/
Cloudflare https://itxinfei-logistics.pages.dev/itxinfei-logistics/demo/admin/
工作目录 D:\MyCode\itxinfei-logistics。

先读 D:\MyCode\itxinfei-logistics\PUBLISHING.md 与 AGENTS.md 的站点地址约定。

编排规则：
1. 页面改造可并行，每个子 Agent 只改自己那几个文件，互不重叠。
2. 构建发布只有一条流水线，必须串行，只由 1 个 Agent 做；改造没全完成前不许开始。
3. 开工前把「禁止越界」原文贴给每个子 Agent；回收只要改动清单，不要大段代码。
4. 全部改动合并后，交发布 Agent 一次构建、一次提交、一次双推。
5. 你亲自验收两站（见 PUBLISHING.md 第 5 节），贴实际输出。

禁止：让子 Agent 各自 push；手改 docs/ 里的文件；改生产配置。
```

### 4.2 页面改造 Agent 提示词

```
你只负责 itxinfei-logistics 演示站的页面改动，目录 D:\MyCode\itxinfei-logistics\itxinfei-logistics-admin-ui-vue3，只改 src/ 下文件。
本次需求：<写具体要改什么>

先读现状：src/views/<相关页面>、src/demo/index.ts、src/demo/store.ts、src/demo/mock.ts

硬性约束：
1. 只改分配给你的文件，不顺手重构别的页面。
2. 样式只改该组件 scoped，不加 :deep()、不加 !important。
3. 不改 vite.config、package.json、构建脚本。
4. 不改 docs/ 下任何文件，不执行构建，不 git commit / push。
5. 不改依赖版本、中间件配置、Spring Boot 版本。
6. 只动样式就写"仅样式"；动了逻辑要写清改前改后的行为差异。

交付只需：文件清单（每行写改了什么、为什么）、行为变化、风险点。
```

### 4.3 构建发布 Agent 提示词

```
你是 itxinfei-logistics 演示站唯一的构建发布执行者。前置：改造已全部合并。目录 D:\MyCode\itxinfei-logistics。
先读 D:\MyCode\itxinfei-logistics\PUBLISHING.md。以下命令已实测，照抄别自创。

1) 构建（约 10 秒）
cd D:\MyCode\itxinfei-logistics\itxinfei-logistics-admin-ui-vue3
node node_modules/vite/bin/vite.js build --mode demo
  → 产物是 dist-demo 不是 dist；成功标志：输出 "✓ built in ..." 且 dist-demo\index.html 存在

2) 同步产物
robocopy 'dist-demo' '..\docs\demo\admin' /MIR /NFL /NDL /NJH /NJS /NP
  → 退出码 3 = 成功，>= 8 才是错误

3) 提交（只加源码与产物）
cd D:\MyCode\itxinfei-logistics
git add 'itxinfei-logistics-admin-ui-vue3/src' 'docs/demo/admin'
git -c core.safecrlf=false commit -m "<type>: <中文简述>"
  → 不要 git add -A，会带进 _shots 截图与临时脚本

4) 双推
git push origin master
git -c http.https://github.com.proxy= -c http.version=HTTP/1.1 push github master
  → GitHub 那条必须带 -c；Gitee 不触发部署
git rev-parse HEAD; git ls-remote github refs/heads/master   → 两者必须相同

5) 等部署
Start-Sleep -Seconds 75
  → GitHub Pages 1–2 分钟；CF 走 GHA 直传，先 `gh run list --workflow=deploy-cf-pages.yml --limit 1` 看最新 run 是否 success，再等约 1 分钟。此期间别调 Cloudflare API（本机 OAuth 已过期，会报 Authentication error）

6) 线上验收（必须贴实际输出）
playwright（channel msedge，proxy http://127.0.0.1:7897）打开两站，各查：
  · location.hash 是否以 #/login 开头（未登录必须先落登录页）
  · .el-menu / .sidebar-container 是否为 false
  · 页面是否含「欢迎登录」
  · 标语中心 x 是否等于 .login-brand 中心 x（偏差 0）
  · pageerror 数量是否为 0
任一项不符：先判断"没部署完"还是"产物没同步"——比对本地 docs/demo/admin/index.html 的入口 js 名
与线上返回的 src 是否一致；等满 3 分钟仍不一致，再查 GitHub 上 commit 是否推成功。

交付：提交号、两站入口 hash（本地/线上）、验收逐条结果、截图路径。
```

---

## 5. 验收契约

| 检查项 | 期望 | 怎么查 |
| --- | --- | --- |
| 两站可访问 | 200 | 直接请求 |
| 未登录先到登录页 | `#/login` | 浏览器读 `location.hash` |
| 登录前看不到后台 | 无侧栏、无菜单 | `.el-menu` 查询为 false |
| 标语居中 | 中心偏差 0 | 两个元素 `getBoundingClientRect` 求中心 |
| 无异常 | pageerror = 0 | 监听事件计数 |
| 版本一致 | 本地与线上入口 js 名相同 | 正则取 `src="..."` 比对 |
| 产物完整 | `docs/demo/admin` 文件数约 400 | 递归计数 |

验收必须用干净浏览器上下文（无 localStorage / sessionStorage），否则已登录状态会直接进后台，误判成"没修好"。

---

## 6. 故障排查

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 两站都没变 | 只推了 Gitee | 补推 GitHub，核对 `git ls-remote github refs/heads/master` |
| GitHub 变了、CF 没变 | CF 构建排队或失败 | 等 2 分钟；仍不变查 Cloudflare 控制台部署记录 |
| 页面 404 / 白屏 | base 前缀不对，或产物没同步 | 核对 `manifest.json` / `vite.config` 的 base 与 `docs/` 实际路径 |
| 构建报缺 `dist-demo\index.html` | demo 模式产物不是 `dist` | 确认命令带 `--mode demo` |
| 推 GitHub 报 `cannot lock ref` | 重复推送或并发推送 | 先 `git ls-remote` 看远端是否已经是目标 commit，是则无需再推 |
| CF 本月 500 构建额度用尽 / 想让某次 push 不触发 CF Git 构建 | CF Git 集成每次 push 都计一次 build（GHA 直传不占此额度） | 根治：控制台 Branch control 关闭生产自动部署 + Preview=None（见 §1.1）；过渡期 CF Git 仍开时，非 docs 提交可在 message 最前加 `[CF-Pages-Skip]`，docs 发布可临时用 `deploy-demo.ps1 -SkipCfBuild`（关闭 Git 后该开关失效） |
| GHA 直传失败 / `wrangler` 命令失败 | secret 过期、网络或 wrangler 版本问题 | 先看 `gh run view <id> --log`；本机可 `wrangler login` 后手工 `wrangler pages deploy docs --project-name=itxinfei-logistics --branch=master` 救急（§6.3 允许）。注意：Git 集成项目关闭自动部署后**仍可** wrangler 直传，并非"不能 Direct Upload" |
| Cloudflare API 报 `Authentication error` | OAuth token 过期或 `CLOUDFLARE_API_TOKEN` 失效 | 不影响已部署站点；GHA 侧检查 GitHub secret 是否有效，本机救急重新 `wrangler login`；不要在对话粘贴 token |

---

## 7. 禁止事项

- 禁止把构建产物之外的内部资料塞进 `docs/`：`docs/` 会整站公开，`.gitignore` 已忽略 `docs/**/*.md`（`README.md` 除外）与截图以外的私有文件，别用 `git add -f` 硬加。
- 禁止手工编辑 `docs/demo/**`：下次构建 `/MIR` 会把这些改动覆盖掉，要改就改源码再构建。
- 禁止单开演示站仓库或分支：`itxinfei-logistics-demo` 项目已废弃。
- 禁止把站点地址改回：`github.io/itxinfei-logistics-demo/`、`xfwl-demo.pages.dev`、`github.com/itxinfei/xinfei-tms`。
- 禁止在演示包里写真实密钥、真实手机号、真实企业名；演示数据一律虚构。
