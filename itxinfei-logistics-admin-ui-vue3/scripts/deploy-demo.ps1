# 作者：心飞为你飞
# 主页：https://gitee.com/itxinfei
# 仓库：https://github.com/itxinfei/itxinfei-logistics（旧名 itxinfei/itxinfei-logistics 由 GitHub 自动 301 重定向）
# 描述：一键发布演示页——构建产物并入主仓库 docs/demo/，提交后先推 GitHub（触发 Pages 与 GHA 直传 CF），再推 Gitee 镜像
#
# 用法：
#   pwsh scripts/deploy-demo.ps1              # 构建 + 同步 + 提交 + 双推（两站随后自动部署）
#   pwsh scripts/deploy-demo.ps1 -SkipBuild   # 复用已有 dist-demo（只改了部署侧配置时）
#   pwsh scripts/deploy-demo.ps1 -BuildApps   # 同时重建三端 App 演示（customer/courier/driver）
#   pwsh scripts/deploy-demo.ps1 -SkipCfBuild # 【过渡】仅当 CF Git 自动部署仍开着时有效：提交带 [CF-Pages-Skip] 跳过 CF Git 构建；CF 关闭 Git 自动部署后此开关对 GHA 无效，待移除
#
# CF 部署与额度（2026-12-10 校准，详见 PUBLISHING.md §1.1）：
#   主链路是 GHA（.github/workflows/deploy-cf-pages.yml）在 docs/** 变更时 wrangler pages deploy 直传，
#   不占 CF 免费版 500 次 Git build；CF 控制台应关闭 Git 自动部署（Branch control）。
#   1) 攒批：本地多个 commit 攒一批再跑本脚本/一次双推，GHA 按 push 事件触发并 concurrency 取消旧 run。
#   2) 过渡期（CF Git 集成未关）：非 docs 提交手动 push 时 message 最前加 [CF-Pages-Skip]；含 docs 产物的发布提交不要加。
#   3) -SkipCfBuild 仅在 CF Git 自动部署仍开时让本次 docs 发布跳过 CF Git 构建（GitHub Pages 照常）；关闭 Git 后失效。
#
# 产出位置（都在主仓库里，跟随 docs/ 一起发布）：
#   docs/demo/admin/        后台管理端演示
#   docs/demo/app/<端>/     移动端 H5 演示
#
# 部署机制（2026-12-25 校准，远端名以 git remote 实测为准）：
#   本脚本只构建/同步/提交/推送，不直接调 wrangler。
#   - origin = GitHub（itxinfei/itxinfei-logistics）：GitHub Pages 读 master 的 /docs 出站，生效 1–2 分钟；
#     Cloudflare Pages 由 GHA（deploy-cf-pages.yml）在 docs/** 变更时 wrangler pages deploy docs 直传，生效约 1 分钟内。
#     推 GitHub 先试 SSH（git@github.com，复用 ~/.ssh/config 里 ssh.github.com:443 + 本机代理的 CONNECT 隧道，
#     2026-12-25 实测本机该通道最稳）；SSH 不可用再回退「清空代理 + HTTP/1.1」的 HTTPS 直连重试 5 次。
#   - gitee = Gitee 镜像：push 不触发任何部署，失败只警告不阻断。
#   - gitea = 内网 Gitea：不在本脚本发布范围。
#   - CF 侧 Git 自动构建应在控制台 Branch control 关闭（见 PUBLISHING.md §1.1）。
#
# 前置：
#   - 三端 App 产物落在 <端>\dist\build\h5；各端 .env.demo 的 VITE_BASE 与 manifest.json 的
#     h5.router.base 统一用相对 ./，同一份产物挂 GitHub Pages(/itxinfei-logistics/) 或
#     Cloudflare(/itxinfei-logistics/) 任意子路径都能加载，无需按域名单独构建
param(
    [switch]$SkipBuild,
    [switch]$BuildApps,
    [switch]$SkipCfBuild
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot                 # itxinfei-logistics-admin-ui-vue3
$RepoRoot = Split-Path -Parent $Root                     # itxinfei-logistics 主仓库
$DocsDemo = Join-Path $RepoRoot "docs\demo"
$AdminOut = Join-Path $DocsDemo "admin"
$Dist = Join-Path $Root "dist-demo"

# 产物目录自愈：历史沙箱构建会在 dist-demo 下留下 images / ocr 这类当前账号连列出都会被拒的子目录，
# vite 构建前清空产物目录会直接失败（目录不是空的 / Access is denied），整条一键发布就卡在第一步。
# 这里先探测这类子目录，命中就改用带时间戳的新产物目录构建，同步逻辑仍按 $Dist 走，不依赖管理员删目录。
$BuildOutDir = $null
if (-not $SkipBuild -and (Test-Path $Dist)) {
    $blockedSubs = @()
    foreach ($sub in Get-ChildItem -LiteralPath $Dist -Directory -Force -ErrorAction SilentlyContinue) {
        try { Get-ChildItem -LiteralPath $sub.FullName -Force -ErrorAction Stop | Out-Null }
        catch { $blockedSubs += $sub.Name }
    }
    if ($blockedSubs.Count -gt 0) {
        $BuildOutDir = "dist-demo-run-" + (Get-Date -Format "yyyyMMdd-HHmmss")
        $Dist = Join-Path $Root $BuildOutDir
        Write-Host ("  旧产物目录里有当前账号不可访问的子目录（" + ($blockedSubs -join "、") + "），本次改构建到 " + $BuildOutDir) -ForegroundColor Yellow
    }
}
$BuildStart = Get-Date

if (-not $SkipBuild) {
    Write-Host "[1/4] 构建演示页（相对 base，挂任意子路径都能跑）" -ForegroundColor Cyan
    Push-Location $Root
    try {
        $env:NODE_OPTIONS = "--max-old-space-size=6144"
        $viteArgs = @("node_modules\vite\bin\vite.js", "build", "--mode", "demo")
        if ($BuildOutDir) { $viteArgs += @("--outDir", $BuildOutDir) }
        node @viteArgs
        if ($LASTEXITCODE -ne 0) { throw "vite build 失败，退出码 $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
}

if (-not (Test-Path (Join-Path $Dist "index.html"))) { throw "缺少 $Dist\index.html，请先构建" }

# version.json 由构建插件按固定产物目录名写入（换 outDir 时不会跟过去），这里补齐到本次产物目录：
# 优先用本次构建刚写下的那份；拿不到就现场生成时间戳，保证产物目录里始终有一份新鲜版本号。
if (-not (Test-Path (Join-Path $Dist "version.json"))) {
    $legacyVer = Join-Path $Root "dist-demo\version.json"
    $copied = $false
    if (Test-Path $legacyVer) {
        $verTime = (Get-Item -LiteralPath $legacyVer).LastWriteTime
        if ($verTime -ge $BuildStart.AddMinutes(-1)) {
            Copy-Item -LiteralPath $legacyVer -Destination (Join-Path $Dist "version.json") -Force
            $copied = $true
        }
    }
    if (-not $copied) {
        $ms = [DateTimeOffset]::Now.ToUnixTimeMilliseconds()
        Set-Content -LiteralPath (Join-Path $Dist "version.json") -Value ('{"version":' + $ms + '}') -Encoding utf8NoBOM
    }
}

# App 演示三端：先按需构建，再把已有产物合并进 dist-demo\app\<端>
$Mobile = Join-Path $RepoRoot "itxinfei-logistics-mobile"
$Ends = @("customer", "courier", "driver")
if ($BuildApps) {
    Write-Host "[2/4] 构建三端 App 演示（demo 模式）" -ForegroundColor Cyan
    foreach ($end in $Ends) {
        $endDir = Join-Path $Mobile $end
        $uni = Join-Path $endDir "node_modules\.bin\uni.cmd"
        if (-not (Test-Path $uni)) { Write-Host "  跳过 $end（未安装依赖）"; continue }
        Push-Location $endDir
        try {
            $env:NODE_OPTIONS = "--max-old-space-size=4096"
            & $uni build --mode demo | Out-Null
            if ($LASTEXITCODE -ne 0) { throw "$end 构建失败，退出码 $LASTEXITCODE" }
            Write-Host "  ✓ $end"
        } finally {
            Pop-Location
        }
    }
}
foreach ($end in $Ends) {
    $h5 = Join-Path $Mobile "$end\dist\build\h5"
    if (Test-Path (Join-Path $h5 "index.html")) {
        robocopy $h5 (Join-Path $Dist "app\$end") /MIR /NFL /NDL /NJH /NJS | Out-Null
        if ($LASTEXITCODE -ge 8) { throw "同步 app/$end 失败，退出码 $LASTEXITCODE" }
        Write-Host "  + app/$end" -ForegroundColor DarkGray
    }
}

Write-Host "[3/4] 同步产物到主仓库 docs/demo" -ForegroundColor Cyan
# 只同步后台自身产物；app 子目录单独同步到 docs/demo/app，避免在 admin 下出现重复的一份
# images/preview 是真实代码里的界面截图素材（public 下保留），演示站零引用且 7.9MB，产物不同步
robocopy $Dist $AdminOut /MIR /XD (Join-Path $Dist "app") (Join-Path $Dist "images\preview") /NFL /NDL /NJH /NJS | Out-Null
if ($LASTEXITCODE -ge 8) { throw "同步 admin 失败，退出码 $LASTEXITCODE" }
$srcApps = Join-Path $Dist "app"
if (Test-Path $srcApps) {
    robocopy $srcApps (Join-Path $DocsDemo "app") /MIR /NFL /NDL /NJH /NJS | Out-Null
    if ($LASTEXITCODE -ge 8) { throw "同步 app 失败，退出码 $LASTEXITCODE" }
}
# /MIR 会删掉门禁文件、覆盖被注入过的 index.html，镜像完必须重新落地公众号门禁（后台 + 三端）
$appOuts = @()
foreach ($end in $Ends) {
    $p = Join-Path $DocsDemo "app\$end"
    if (Test-Path (Join-Path $p "index.html")) { $appOuts += $p }
}
& (Join-Path $Root "scripts\demo-gate\apply.ps1") -AdminOut $AdminOut -AppOuts $appOuts

Write-Host "[4/4] 提交（如有产物变化）并推送双远端" -ForegroundColor Cyan
git -C $RepoRoot add -- docs/demo
$changed = (git -C $RepoRoot status --porcelain -- docs/demo | Measure-Object).Count
if ($changed -eq 0) {
    # 产物无变化也要继续走推送：可能存在已提交但未推送的产物/代码提交（补推场景）
    Write-Host "  产物无变化，跳过提交，直接进入推送" -ForegroundColor DarkGray
} else {
    # 过渡开关：仅当 CF Git 自动部署仍开着时，给提交加官方跳过前缀 [CF-Pages-Skip] 跳过 CF Git 构建；
    # CF 关闭 Git 自动部署后，GHA 不识别该前缀，此开关失效（届时可移除）。默认不加。
    $subject = "chore: 更新演示站产物 $(Get-Date -Format 'yyyy-MM-dd HH:mm')"
    if ($SkipCfBuild) {
        $subject = "[CF-Pages-Skip] " + $subject
        Write-Host "  -SkipCfBuild：提交带 [CF-Pages-Skip]（仅 CF Git 集成未关时有效；GHA 直传不受此前缀控制）" -ForegroundColor Yellow
    }
    git -C $RepoRoot -c core.safecrlf=false commit -q -m $subject
    if ($LASTEXITCODE -ne 0) { throw "提交失败（可能无暂存内容或 hook 拦截）" }
}

# 远端实际配置（2026-12-25 校准，以 git remote 实测为准）：
#   origin = GitHub（itxinfei/itxinfei-logistics）：GitHub Pages 镜像 + GHA wrangler 直传 CF 都由 push 它触发
#   gitee  = Gitee 镜像（itxinfei/itxinfei-logistics）：仅镜像，push 不触发任何部署
#   gitea  = 内网 Gitea（192.168.20.88）：不在本脚本发布范围
# 兼容历史配置：若存在名为 github 的远端，GitHub 推送优先使用它，否则用 origin。
$remotes = @(git -C $RepoRoot remote)
$GithubRemote = if ($remotes -contains "github") { "github" } else { "origin" }
$GiteeRemote = if ($remotes -contains "gitee") { "gitee" } else { $null }

# 攒批提示：一次 push 推送全部未推提交，GHA 按 push 事件触发并由 concurrency 取消同组旧 run
$pendingRaw = git -C $RepoRoot rev-list --count "$GithubRemote/master..master" 2>$null
$pending = if ($LASTEXITCODE -eq 0 -and $pendingRaw) { [int]$pendingRaw } else { 0 }
Write-Host "  待推送到 $GithubRemote 的提交 $pending 个（攒批；GHA 按 push 事件触发一次部署）" -ForegroundColor DarkGray

# 1) GitHub（主发布链）：2026-12-25 本机实测 HTTPS 直连 github.com 受 DNS 污染 / POST 断连影响
#    （curl 52 Empty reply），而 ~/.ssh/config 已配 github.com 走 ssh.github.com:443 + 本机代理
#    CONNECT 隧道，一次成功。故先把 HTTPS 远端地址转成 SSH URL 试推；SSH 不可用（无 key /
#    代理软件未开）再回退旧的「清空代理 + HTTP/1.1」HTTPS 直连重试，两条路都失败才中断。
$ghUrl = (git -C $RepoRoot remote get-url $GithubRemote 2>$null | Select-Object -First 1)
$sshPushUrl = $null
if ($ghUrl -match '^https?://github\.com/(.+?)(?:\.git)?/?$') {
    $sshPushUrl = "git@github.com:$($Matches[1]).git"
} elseif ($ghUrl -match '^(git@github\.com:|ssh://git@github\.com/)') {
    $sshPushUrl = $ghUrl
}

$pushed = $false
if ($sshPushUrl) {
    Write-Host "  GitHub 首选 SSH 通道：$sshPushUrl" -ForegroundColor DarkGray
    # BatchMode 防止 key 口令/主机确认交互把脚本挂住；ssh 仍读 ~/.ssh/config 的 ProxyCommand
    $env:GIT_SSH_COMMAND = 'ssh -o BatchMode=yes -o ConnectTimeout=15'
    for ($i = 1; $i -le 3; $i++) {
        git -C $RepoRoot push $sshPushUrl master
        if ($LASTEXITCODE -eq 0) { $pushed = $true; break }
        Write-Host "  GitHub SSH 推送第 $i 次失败，5 秒后重试（若代理软件未开请先启动）" -ForegroundColor Yellow
        Start-Sleep -Seconds 5
    }
    Remove-Item Env:\GIT_SSH_COMMAND -ErrorAction SilentlyContinue
}
if (-not $pushed) {
    Write-Host "  SSH 通道未成功，回退 HTTPS 直连（清空代理 + HTTP/1.1，重试 5 次）" -ForegroundColor DarkGray
    for ($i = 1; $i -le 5; $i++) {
        git -C $RepoRoot -c http.https://github.com.proxy= -c http.version=HTTP/1.1 push $GithubRemote master
        if ($LASTEXITCODE -eq 0) { $pushed = $true; break }
        Write-Host "  GitHub($GithubRemote) HTTPS 推送第 $i 次失败，6 秒后重试" -ForegroundColor Yellow
        Start-Sleep -Seconds 6
    }
}
if (-not $pushed) { throw "推送到 GitHub($GithubRemote) 失败：SSH 与 HTTPS 通道均未成功；检查代理/网络后重跑本脚本（产物无变化不会重复提交），或手动 git push origin master" }

# 2) Gitee（镜像链）：失败只警告不阻断——两站部署只依赖 GitHub 侧
if ($GiteeRemote) {
    $giteePushed = $false
    for ($i = 1; $i -le 3; $i++) {
        git -C $RepoRoot push $GiteeRemote master
        if ($LASTEXITCODE -eq 0) { $giteePushed = $true; break }
        Write-Host "  Gitee 推送第 $i 次失败，6 秒后重试" -ForegroundColor Yellow
        Start-Sleep -Seconds 6
    }
    if (-not $giteePushed) {
        Write-Host "  [警告] Gitee 镜像推送失败（不影响 GitHub Pages / Cloudflare 两站部署），网络恢复后手动：git push gitee master" -ForegroundColor Yellow
    }
} else {
    Write-Host "  未配置 gitee 远端，跳过 Gitee 镜像" -ForegroundColor DarkGray
}

Write-Host "完成，两站约 1 分钟后自动生效：" -ForegroundColor Green
Write-Host "  GitHub     https://itxinfei.github.io/itxinfei-logistics/" -ForegroundColor Green
Write-Host "  Cloudflare https://itxinfei-logistics.pages.dev/itxinfei-logistics/" -ForegroundColor Green
Write-Host "  后台演示   GitHub /itxinfei-logistics/demo/admin/ ；CF /itxinfei-logistics/demo/admin/" -ForegroundColor Green
Write-Host "  客户端 H5  GitHub /itxinfei-logistics/demo/app/customer/ ；CF /itxinfei-logistics/demo/app/customer/" -ForegroundColor Green
Write-Host "  快递员端   GitHub /itxinfei-logistics/demo/app/courier/ ；CF /itxinfei-logistics/demo/app/courier/" -ForegroundColor Green
Write-Host "  司机端     GitHub /itxinfei-logistics/demo/app/driver/ ；CF /itxinfei-logistics/demo/app/driver/" -ForegroundColor Green
