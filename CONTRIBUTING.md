# 贡献指南 · Contributing to Xinfei TMS

感谢关注心飞物流TMS！推荐流程：**Issue 讨论 → Fork → 开发 → PR**。提交前请花两分钟读完本指南。

## 1. 环境准备

| 依赖 | 版本要求 | 说明 |
| --- | --- | --- |
| JDK | 25 LTS | 后端编译运行（根 `pom.xml` `java.version=25`，实测） |
| Maven | 3.9+ | `mvn compile` 全模块构建 |
| Node / pnpm | 24 / 10+ | 管理端与移动端构建（`.nvmrc` 24.16.0，实测） |
| Docker | 24+ | `docker compose -f deploy/middleware/docker-compose.infra.yml up -d` 一键起中间件 |

> 建库脚本**不随开源仓库发布**：建库 SQL（129 张表 + 13 个视图）与初始化数据随商业授权 / 私有化交付提供，获取途径见 README「60 秒看懂」与「商业合作」。开源仓库不含 `sql/` 目录，克隆后需先取得建库包并初始化数据库，后端才能启动。

## 2. 分支与提交规范

- 主开发分支为 `master`，功能开发请从最新 `master` 拉出独立分支
- 提交格式：`type(scope): description`，如 `feat(oms): 新增拆单接口`、`fix(dispatch): 修复路线规划空指针`
  - `type` ∈ feat / fix / docs / refactor / test / chore
  - `scope` 用模块或端名：auth / gateway / oms / dispatch / work / base / netty / admin-ui / mobile
- 描述用中文，一次提交聚焦一件事，避免夹带无关格式化改动

## 3. 开发红线（提交前自查）

- **所有请求走网关**：`http://<host>:8760/api` + 端前缀，禁止直连微服务
- **认证请求头为 `token`**（非 `Authorization`）
- **状态枚举禁止硬编码数字**，统一引用公共包共享常量
- cron / 阈值 / 地图 Key 一律外部化配置
- **模块归属**：订单 → `itxinfei-logistics-oms`、调度 → `itxinfei-logistics-dispatch`、作业 → `itxinfei-logistics-work`、基础 → `itxinfei-logistics-base`、轨迹 → `itxinfei-logistics-netty`，严禁跨模块写业务
- 不过度设计：只做直接需要的事
- SQL 与种子数据不进仓库，涉及数据结构变更请在 Issue 中说明方案
- **站点地址不要改回旧值**：官网和演示页是同一个站点，两个域名同路径各一份 —— GitHub Pages `itxinfei.github.io/itxinfei-logistics/`（仓库改名 `itxinfei/itxinfei-logistics` 后的新前缀；旧 `itxinfei.github.io/itxinfei-logistics/` 由 user 站点仓跳转过渡）、Cloudflare `itxinfei-logistics.pages.dev/itxinfei-logistics/`（镜像，前缀待 CF 关闭 Git 自动部署后统一）；后台演示在 `demo/admin/`，App 演示在 `demo/app/<端>/`。移动端三端与 admin 演示构建统一用相对 base `./`，同一份产物可挂任意子路径；官网 Astro 因不支持文档相对 base，GitHub 侧用 `/itxinfei-logistics/` 绝对前缀。不要再把演示页写回独立仓库 `itxinfei.github.io/itxinfei-logistics-demo/` 或 `itxinfei-logistics-demo.pages.dev/`，也不要写回旧仓库名 `github.com/itxinfei/xinfei-tms`。原因见 `AGENTS.md`「站点地址约定」

## 4. PR 流程

1. 先在 Issue 中发起讨论，确认方向一致后再动手
2. Fork → 功能分支 → 开发自测（后端 `mvn compile`，前端 `pnpm build`）
3. 按模板填写 PR 描述：变更内容 / 自测情况 / 影响面
4. CI 编译门禁跑绿后等待 Review

## 5. 行为准则与授权

- 社区交流请保持友善、对事不对人
- 提交 PR 即表示同意贡献内容随仓库按 **AGPL-3.0** 协议一并授权（闭源商用需求另购商业许可，不影响本协议效力）
- 商业合作与授权咨询见 README「授权与联系」
