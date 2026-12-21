<div align="center">

# <img alt="logo" width="40" valign="middle" src="./src/assets/images/logo.png"> 心飞物流 TMS 管理端

**Vue3 + Vite + TypeScript 企业级中后台前端（心飞物流 TMS）**

[![Vue](https://img.shields.io/badge/Vue-3.5.46-brightgreen.svg)](https://vuejs.org/)
[![Element Plus](https://img.shields.io/badge/Element%20Plus-2.14.9-blue.svg)](https://element-plus.org/)
[![License](https://img.shields.io/badge/License-AGPL-3.0-green.svg)](../../LICENSE)
[![Gitee](https://img.shields.io/badge/Gitee-itxinfei%2Fitxinfei-logistics-orange.svg)](https://gitee.com/itxinfei/itxinfei-logistics)
[![GitHub](https://img.shields.io/badge/GitHub-itxinfei%2Fitxinfei-logistics-blue.svg)](https://github.com/itxinfei/itxinfei-logistics)

</div>

<p align="center"><img src="./public/images/rainbow.png" alt="rainbow"></p>

<div align="center">

[![在线预览](https://img.shields.io/badge/在线预览-2D8CF0?style=for-the-badge&logo=google-chrome&logoColor=white)](https://itxinfei.github.io/itxinfei-logistics/demo/admin/)
[![English](https://img.shields.io/badge/English-00B4D8?style=for-the-badge&logo=google-translate&logoColor=white)](./README.en-US.md)

</div>

## 项目简介

本目录是[心飞物流 TMS](https://gitee.com/itxinfei/itxinfei-logistics) 的管理端前端，基于 Vue 3、Vite、TypeScript、Element Plus 构建，为调度、运营、财务、管理员提供订单、调度、运力、监控、结算与系统配置能力；后端经网关 `http://localhost:8760` 统一接入（见仓库根 `README.md`）。前端源自 vue3-element-admin 模板，已按心飞物流业务改造。

> **UI 约束**：开发页面前先读仓库根 `DESIGN.md` 与 `AGENTS.md` 的 UI 铁律——只用 token、不写字面量色值，品牌色 `#CC0029`，冲突以项目规范为准。

## 项目特色

- **简洁易用** — 基于 [vue-element-admin](https://gitee.com/panjiachen/vue-element-admin) 升级的 Vue3 版本，无过度封装，易上手
- **权限体系** — 动态路由、按钮权限、角色权限和数据权限
- **多租户** — 支持多租户模式与租户隔离
- **基础设施** — 国际化、多布局、暗黑模式、全屏、水印、接口文档、代码生成器
- **数据交互** — 支持 Mock 数据与线上接口文档，配套 Java / Node 后端源码
- **持续更新** — 项目持续开源更新，跟进主流技术栈

## 系统预览

**PC 端**

<table align="center">
  <tr>
    <td><img alt="PC预览1" width="400" src="./public/images/preview/pc-01.png"></td>
    <td><img alt="PC预览2" width="400" src="./public/images/preview/pc-02.png"></td>
  </tr>
  <tr>
    <td><img alt="PC预览3" width="400" src="./public/images/preview/pc-03.png"></td>
    <td><img alt="PC预览4" width="400" src="./public/images/preview/pc-04.png"></td>
  </tr>
  <tr>
    <td><img alt="PC预览5" width="400" src="./public/images/preview/pc-05.png"></td>
    <td><img alt="PC预览6" width="400" src="./public/images/preview/pc-06.png"></td>
  </tr>
</table>

**移动端**

<table align="center">
  <tr>
    <td><img alt="APP预览1" width="200" src="./public/images/preview/app-01.png"></td>
    <td><img alt="APP预览2" width="200" src="./public/images/preview/app-02.png"></td>
    <td><img alt="APP预览3" width="200" src="./public/images/preview/app-03.png"></td>
    <td><img alt="APP预览4" width="200" src="./public/images/preview/app-04.png"></td>
  </tr>
</table>

## 快速开始

**环境要求**：Node.js `>=24.16.0` · npm `>=11.0.0`

| 环境类型 | 版本要求 | 备注 |
| -------- | -------- | ---- |
| **Node.js** | `>=24.16.0` | 见 package.json `engines` |
| **包管理器** | `npm >= 11.0.0` | 见 package.json `engines`，随 Node 24 提供 |
| **开发工具** | [Visual Studio Code](https://code.visualstudio.com/Download) | 推荐安装 Vue、TypeScript 相关插件 |

```bash
# 克隆代码（仓库根即心飞物流 TMS 多模块工程）
git clone https://gitee.com/itxinfei/itxinfei-logistics.git
cd itxinfei-logistics/itxinfei-logistics-admin-ui-vue3

# 安装依赖
npm install

# 启动运行（默认端口 5173）
npm run dev
```

启动后访问 [http://localhost:5173](http://localhost:5173)，使用 `admin` / `123456` 登录（账号以实际后端种子数据为准）。

> 更多内容见仓库根 `README.md` 与本目录 `FRONTEND-STACK.md`。

## AI 编程协作

本项目以仓库内规范作为 AI 编程助手的约定来源：根目录 `AGENTS.md` 与 `DESIGN.md` 明确 UI 铁律（先规范后页面、只用 token、品牌色 `#CC0029`），各模块另附 `AGENTS.md` / `CLAUDE.md`。使用 CodeBuddy、Claude Code、Cursor、Codex 等工具时，请以这些文件为准，不要套用上游模板的通用约定。

## 技术栈

心飞物流 TMS 是一套四端共用的运输管理系统，本管理端只是其中一个前端。下表为全栈定版版本（取自仓库内各模块 `pom.xml` / `package.json`，详见仓库根 `README.md`「技术栈」与本目录 `FRONTEND-STACK.md`）。

| 层 | 选型（定版） |
|:---|:---|
| 前端（本目录） | Vue 3.5.46 · Vite 8.4.1 · TypeScript · Element Plus 2.14.9 · Pinia · Vue Router |
| 移动三端 | uni-app（Vue 3）· uview-plus |
| 网关 | Spring Cloud Gateway · Sa-Token 鉴权 · 统一入口 8760 |
| 后端 | JDK 25 · Spring Boot 4.0.10 · Spring Cloud 2025.1.5 · MyBatis-Plus 3.5.18.1 |
| 数据库 / 缓存 | MySQL 8.4.13 · Redis 8.10.3 · Nacos v3.3.1 |
| 服务规模 | 15 个 Maven 模块 / 微服务，四端共用同一后端 |

> 后端为单一微服务体系（非多语言多实现），前端经网关 `8760` 接入，契约与路由以仓库内代码为准（见 `deploy/apps/route-inventory.md`）。

## 开发指南

| 名称 | 地址 |
| -------- | -------- |
| 项目总览 / 启动 | 仓库根 `README.md` |
| 前端版本台账 | 本目录 `FRONTEND-STACK.md` |
| UI 规范与铁律 | 仓库根 `DESIGN.md` · `AGENTS.md` |
| 功能说明书 | 仓库 `docs/wiki/项目功能说明书.md` |
| 网关路由清单 | 仓库 `deploy/apps/route-inventory.md` |
| 接口契约 | 以仓库内各服务 Controller 与 DTO 为准 |

## 项目部署

执行 `npm run build` 打包生成 `dist` 目录，上传至服务器并配置 Nginx 反向代理。

```bash
npm run build
```

部署时前端经网关 `8760` 访问后端；路由与转发见仓库根 `deploy/apps/route-inventory.md`。

## 数据接口

前端默认使用线上接口，也可切换为本地 Mock 或对接本地后端。

**本地 Mock**：将 `.env.development` 的 `VITE_MOCK_ENABLED` 设为 `true` 即启用本地 Mock 接口，无需后端即可独立开发。

**对接后端**：本项目后端由 Spring Cloud Gateway 统一接入，网关默认端口 `8760`，将 `.env.development` 的 `VITE_PROXY_TARGET` 改为 `http://localhost:8760` 并启动网关与各微服务即可（服务与路由清单见仓库根 `deploy/apps/route-inventory.md`、启动顺序见根 `README.md`）。登录接口返回字段为 `token`，不存在 `access_token`。

## 提交规范

执行 `npm run commit` 唤起 git commit 交互，根据提示完成信息的输入和选择（提交规范以仓库根 `AGENTS.md` 为准）。

![](https://foruda.gitee.com/images/1687755823165218215/c1705416_716974.png)

## 技术合作

本项目采用 [AGPL-3.0](../../LICENSE) 协议开源（网络提供服务须公开修改源码；闭源商用需商业许可）。欢迎在 [Issue](https://gitee.com/itxinfei/itxinfei-logistics/issues) 提交问题或反馈，也欢迎提交 [Pull Request](https://gitee.com/itxinfei/itxinfei-logistics/pulls) 共建。

<p align="center"><em>问题反馈 · 共建协作 · 授权详见仓库根 README.md「授权与联系」</em></p>

