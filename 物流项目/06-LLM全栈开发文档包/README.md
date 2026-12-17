# README · LLM 全栈开发文档包

> 给大模型（Claude Code / Cursor / Codex）用的物流项目文档入口。2026-12-17，v1.1.0。
> 一句话：**AI 只需读本包 4 个文件就能开工；其余文档是背景，不是指令。**

---

## 一、30 秒上手

```text
1. 读 00-总索引.md            ← 真源表 + 状态快照
2. 读 02-issues.schema.json  ← 字段约束
3. 读 05-AI-EXECUTION.md     ← 铁律 R1–R8（优先级最高）
4. 取任务：03-issues.json（102 条：101 基线 + PAY-008）或 04-features.json（25 项）
```

**第一条命令**（看有哪些可开工）：

```bash
python3 -c "
import json;d=json.load(open('03-issues.json'))
for x in sorted([i for i in d if i['status']=='ready'],key=lambda i:(i['priority'],i['id'])):
    print(x['id'],x['priority'],x['iteration'],x['effort'],x['title'])"
```

---

## 二、冲突时哪份为准

| 问题 | 以谁为准 |
|---|---|
| 条数 / 状态 / 优先级 | **`03-issues.json`** |
| 未来功能取舍 | **`04-features.json`** |
| 代码行为 | **仓库代码**（基线 `421f77d`） |
| 3PL 业务口径 | `../03-3PL试点与商用门禁.md` |
| 决策是否已签 | `../04-G1执行清单.md` 签字页 |
| 人日 / 金额 | 《完美版范围与成本估算》 |
| 配置化细节 | 《M0 口径拍板包（配置化版）》（本包只有摘要） |

> 不存在“整体以某一份为准”：**按主题取单品真源**。任何两份不一致，先看 `01-审查报告.md` 是否已登记。

---

## 三、哪些旧文档不要读（会误导）

| 不要读 | 原因 | 替代 |
|---|---|---|
| `itxinfei-logistics-monolith` 相关说明 | 模块已停用 | `00` §2 |
| `docs/` 下 620 个 demo 静态文件 | 假数据、构建产物 | 不读 |
| `Gitee自荐描述.md`、旧版说明书 | 86 页面 / 103 条 / JDK 21 已过期 | `01-审查报告` §2 |
| `CHANGELOG.md` 的“后续计划” | 指向不存在的章节，且 Kafka 已被 BA-09 否决 | `04-features.json` |
| `docs/badges/*.svg` 的徽章 | 13 个“规划中”埋在 `aria-label`，且 MinIO/Resilience4j/MapStruct 已实现却仍标规划 | `01-审查报告` C 系列 |
| `需求知识库/` 19 个 md | 临时基线，状态未随 D1/D3/D5 更新 | `03-issues.json` |

---

## 四、Claude Code / Cursor / Codex 用法

### Claude Code

```bash
cd /path/to/itxinfei-logistics
claude
# 提示词：
# 读 物流项目/06-LLM全栈开发文档包/{00,02,03,05}，按 05 的 session 模板执行 SEC-007，
# 只改 02 C4 白名单内文件，先跑断言，产出 diff + 测试 + 回滚。不要提交。
```

- 用 `CLAUDE.md` 指向本包（一行）：`见 物流项目/06-LLM全栈开发文档包/README.md`。
- 单会话只做一个 ID；上下文超限时新开 session 并复述 `ID + 断言`。

### Cursor

- 把 `06-LLM全栈开发文档包/` 加入 workspace，`.cursor/rules` 写：**“任何改动前先读 05-AI-EXECUTION.md 的 R1–R8”**。
- 用 `@03-issues.json` 引用单条，不要整包 `@`（10 万字符会挤掉代码上下文）。
- Agent 模式下把 `files` 白名单粘进 prompt，禁止其自行扩大范围。

### Codex / 通用 CLI

```bash
# 取单条任务 → 生成提示词文件 → 交给 codex
python3 -c "
import json;x=[i for i in json.load(open('03-issues.json')) if i['id']=='SIG-006'][0]
print(json.dumps(x,ensure_ascii=False,indent=1))" > /tmp/task.json
```

- 把 `/tmp/task.json` 与 `05-AI-EXECUTION.md` 一起喂入；要求输出 unified diff。
- 禁止让模型自行 `git commit`。

---

## 五、本包文件

| 文件 | 行数/大小 | 用途 |
|---|---|---|
| `00-总索引.md` | 索引 | 阅读顺序、真源、快照 |
| `01-审查报告.md` | 审查 | 18 项冲突/过期/断链 + 仍缺 4 项 |
| `02-issues.schema.json` | schema | 19 字段 + 3 条件约束 |
| `03-issues.json` / `.csv` | **102 条**（101 + PAY-008/R1） | 机器/表格 |
| `04-features.json` / `.csv` | 25 项 | 9 推荐 / 16 not-recommended |
| `05-AI-EXECUTION.md` | 协议 | 铁律、模板、闸门 |
| `06-一致性修正清单.md` | 清单 | 21 处已改 + 5 项待补 |

**校验**（改动后必跑）：见 `00-总索引.md` §7 与 `06-一致性修正清单.md` §5。
