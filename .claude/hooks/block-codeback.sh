#!/usr/bin/env bash
# PreToolUse hook：阻断任何往「旧备份代码区」写入的操作
# 红线来源：CLAUDE.md §4.1 —— 旧代码备份 codeback/ 已由用户删除（2026-10-15），
#           旧知识唯一真源是《52-旧代码独占知识固化》，严禁把旧代码复制进业务模块；
#           本钩子保留是为了挡住后续会话"顺手重建 codeback/"这种回潮。
#           仓库外 D:\MyCode\pinda-authority 目录仍在磁盘，但用户拍定废弃、不再依赖，故不拦它。
# 输入：Claude Code 经 stdin 传入的 PreToolUse JSON
# 2026-12-31 修订：原只读 tool_input.file_path，**Bash 里写 codeback 路径可绕过**（实测 exit 0 放行）；
#               现同时读 tool_input.command/cmd，两路命中即拦截。
# 退出码：2 = 阻断本次工具调用，stderr 反馈给 Claude
set -euo pipefail

input=$(cat)

probe=$(printf '%s' "$input" | node -e '
let raw = "";
process.stdin.on("data", chunk => raw += chunk);
process.stdin.on("end", () => {
  try {
    const evt = JSON.parse(raw);
    // file_path 只覆盖 Edit/Write 类工具；Bash 写入没有该字段（2026-12-31 修红线绕过）
    const t = evt.tool_input || {};
    process.stdout.write([t.file_path || "", t.command || "", t.cmd || ""].filter(Boolean).join(" "));
  } catch (e) {
    // 解析失败不阻断，交由正常权限流程处理
  }
});
')

# 兼容 Windows 反斜杠路径与 POSIX 路径
case "$probe" in
  *[/\\]codeback[/\\]*|*[/\\]codeback)
    cat >&2 <<EOF
[block-codeback] 已拦截写入（file_path/command 命中 codeback 路径）：$probe
CLAUDE.md §4.1 红线：codeback/ 是已删除的旧备份区，禁止重建、禁止把旧代码复制进业务模块。
旧实现的结论以《52-旧代码独占知识固化》为真源；确需旧代码局部对照，从 git 历史 54261db6 只读取，不落地成文件。
EOF
    exit 2
    ;;
esac

exit 0
