# 03 · 阅读顺序（需求调研与功能完善报告）

> 版本 1.0｜2026-12-17｜3 份文件 + 2 份数据，约 1,100 行

---

## 一、谁读什么

| 角色 | 读什么 | 用时 |
|---|---|---|
| 老板 / 3PL 决策者 | `00` §1 结论摘要 + §9 KPI | 10 分钟 |
| 产品 / 需求 | `00` 全文，重点 §5 矩阵、§6 backlog | 40 分钟 |
| 架构 / 后端 | `00` §4 现状、§7 可行性；`01-feature-backlog.json` | 30 分钟 |
| 测试 | `00` §9 验收、`01-feature-backlog.csv` 的 acceptance 列 | 20 分钟 |
| **Claude / AI** | **`02-Claude执行交接.md` → `01-feature-backlog.json` → 需要时再读 `00`** | 5 分钟 |

---

## 二、文件

| 文件 | 行数/大小 | 内容 |
|---|---|---|
| `00-需求调研与功能完善详细报告.md` | **956 行 / 48KB** | 10 章：结论、角色与端、端到端流程、12 域现状、Must/Should/Could/Won't、30 项 FEAT 卡片、Top15 可行性、Claude 交接、KPI、风险 |
| `01-feature-backlog.json` | 30 项 / 25KB | 机器可读：用户故事、验收、模块、数据/API、依赖、人日、阶段、优先级、风险、与 101/RM 关系 |
| `01-feature-backlog.csv` | 30 行 + 表头 / 12KB | 表格工具（UTF-8 BOM） |
| `02-Claude执行交接.md` | 一页 | 当前该做/不该做、30 分钟动作、红线、模板 |
| `03-README.md` | 本文件 | 阅读顺序 |

---

## 三、与其他文档的关系

```text
需求（是什么）      06-LLM全栈开发文档包/03-issues.json   102 条任务
修复（怎么修）      02-代码级修复方案.md                  C1–C10
口径（按什么）      03-3PL试点与商用门禁.md              3PL + G1–G5
执行（今天做什么）  04-G1执行清单.md                     逐日
规划（以后做什么）  06-LLM…/04-features.json             RM-01～25
新功能（业务增量）  07-…/01-feature-backlog.json         FEAT-001～030  ← 本包
```

**不重复**：101 条需求不在此重写；16 项 not-recommended 不在此出现；C1/C2/R1 不在此重做。

---

## 四、校验

```bash
python3 -c "
import json
f=json.load(open('01-feature-backlog.json'))
assert 25<=len(f)<=35 and len({x['id'] for x in f})==len(f)
assert all(x['acceptance'] for x in f)
print('features OK',len(f))"
wc -l 00-需求调研与功能完善详细报告.md   # 956
```
