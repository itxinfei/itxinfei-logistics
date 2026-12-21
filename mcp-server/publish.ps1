<#
  心飞物流 TMS MCP server 一键发布：npm -> 官方 MCP Registry

  用法（在 mcp-server 目录下）：
      pwsh -File .\publish.ps1 -Otp 123456

  说明：
    - npm 账号若开启了两步验证，必须提供动态口令（认证器上的 6 位数字）。
    - 官方 Registry 只托管元数据，会校验 npm 包真实存在，因此必须先成功发布 npm。
    - Registry 认证依赖本机 mcp-publisher 的登录态（首次使用先执行 `mcp-publisher login github`）。
#>
param(
    [Parameter(Mandatory = $true, HelpMessage = "npm 两步验证动态口令（6 位数字）")]
    [string]$Otp,

    [string]$NpmRegistry = "https://registry.npmjs.org/"
)

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

Write-Host "=== 1/3 构建 ===" -ForegroundColor Cyan
npm run build

Write-Host "=== 2/3 发布到 npm ===" -ForegroundColor Cyan
npm publish --registry=$NpmRegistry --access=public --otp=$Otp

Write-Host "=== 3/3 发布到官方 MCP Registry ===" -ForegroundColor Cyan
$publisher = (Get-Command mcp-publisher -ErrorAction SilentlyContinue).Source
if (-not $publisher) {
    $fallback = Join-Path $HOME ".local\bin\mcp-publisher.exe"
    if (Test-Path $fallback) { $publisher = $fallback }
}
if (-not $publisher) {
    Write-Warning "未找到 mcp-publisher，已跳过 Registry 发布。"
    Write-Warning "安装方式见 README.md 的「维护者发版」小节，装好后单独执行 mcp-publisher publish。"
    exit 0
}

& $publisher publish
Write-Host "=== 完成 ===" -ForegroundColor Green
