<div align="center">

<img alt="logo" width="40" valign="middle" src="./src/assets/images/logo.png"> Xinfei Logistics TMS Admin

**Vue3 + Vite + TypeScript Enterprise Admin Frontend (Xinfei Logistics TMS)**

[![Vue](https://img.shields.io/badge/Vue-3.5.46-brightgreen.svg)](https://vuejs.org/)
[![Element Plus](https://img.shields.io/badge/Element%20Plus-2.14.9-blue.svg)](https://element-plus.org/)
[![Gitee](https://img.shields.io/badge/Gitee-itxinfei%2Fitxinfei-logistics-orange.svg)](https://gitee.com/itxinfei/itxinfei-logistics)
[![GitHub](https://img.shields.io/badge/GitHub-itxinfei%2Fitxinfei-logistics-blue.svg)](https://github.com/itxinfei/itxinfei-logistics)
[![License](https://img.shields.io/badge/License-AGPL-3.0-green.svg)](../../LICENSE)

</div>

![](https://foruda.gitee.com/images/1708618984641188532/a7cca095_716974.png "rainbow.png")

<div align="center">

[![Online Preview](https://img.shields.io/badge/Online%20Preview-2D8CF0?style=for-the-badge&logo=google-chrome&logoColor=white)](https://itxinfei.github.io/itxinfei-logistics/demo/admin/)
[![中文](https://img.shields.io/badge/中文-00B4D8?style=for-the-badge&logo=google-translate&logoColor=white)](./README.md)

</div>

## Introduction

This directory is the admin frontend of [Xinfei Logistics TMS](https://gitee.com/itxinfei/itxinfei-logistics), built with Vue 3, Vite, TypeScript, and Element Plus. It serves dispatchers, operations, finance, and administrators with order, scheduling, capacity, monitoring, settlement, and system-configuration capabilities. The backend is reached through the gateway at `http://localhost:8760` (see the repository-root `README.md`). It originates from the vue3-element-admin template and has been adapted to Xinfei Logistics business.

> **UI constraints**: Before building pages, read `DESIGN.md` and `AGENTS.md` at the repository root for the UI rules — use design tokens only, never hard-coded color literals; brand color is `#CC0029`; project conventions take precedence on conflicts.

## Project Features

- **Simple and Easy-to-use** — A Vue3 upgrade of [vue-element-admin](https://gitee.com/panjiachen/vue-element-admin) with no over-encapsulation, easy to get started.
- **Permission System** — Dynamic routing, button permissions, role permissions, and data permissions.
- **Multi-tenant** — Supports multi-tenant mode and tenant isolation.
- **Infrastructure** — Internationalization, multiple layouts, dark mode, full screen, watermark, API documentation, and code generator.
- **Data Interaction** — Supports Mock data and online API documentation, with accompanying Java / Node backend source code.
- **Continuous Updates** — The project is continuously open-sourced and updated, keeping pace with the mainstream tech stack.

## System Preview

**PC**

<table align="center">
  <tr>
    <td><img alt="PC Preview 1" width="400" src="./public/images/preview/pc-01.png"></td>
    <td><img alt="PC Preview 2" width="400" src="./public/images/preview/pc-02.png"></td>
  </tr>
  <tr>
    <td><img alt="PC Preview 3" width="400" src="./public/images/preview/pc-03.png"></td>
    <td><img alt="PC Preview 4" width="400" src="./public/images/preview/pc-04.png"></td>
  </tr>
  <tr>
    <td><img alt="PC Preview 5" width="400" src="./public/images/preview/pc-05.png"></td>
    <td><img alt="PC Preview 6" width="400" src="./public/images/preview/pc-06.png"></td>
  </tr>
</table>

**Mobile**

<table align="center">
  <tr>
    <td><img alt="APP Preview 1" width="200" src="./public/images/preview/app-01.png"></td>
    <td><img alt="APP Preview 2" width="200" src="./public/images/preview/app-02.png"></td>
    <td><img alt="APP Preview 3" width="200" src="./public/images/preview/app-03.png"></td>
    <td><img alt="APP Preview 4" width="200" src="./public/images/preview/app-04.png"></td>
  </tr>
</table>

## Quick Start

**Environment Requirements**: Node.js `>=24.16.0` · npm `>=11.0.0`

| Environment Type | Version Requirement | Notes |
| -------- | -------- | ---- |
| **Node.js** | `>=24.16.0` | See package.json `engines` |
| **Package Manager** | `npm >= 11.0.0` | See package.json `engines`, ships with Node 24 |
| **IDE** | [Visual Studio Code](https://code.visualstudio.com/Download) | Vue and TypeScript extensions recommended |

```bash
# Clone repository (repo root is the Xinfei Logistics TMS multi-module project)
git clone https://gitee.com/itxinfei/itxinfei-logistics.git
cd itxinfei-logistics/itxinfei-logistics-admin-ui-vue3

# Install dependencies
npm install

# Start development server (default port 5173)
npm run dev
```

After starting, visit http://localhost:5173 and log in with `admin` / `123456` (account subject to the actual backend seed data).

> For more, see the repository-root `README.md` and this directory's `FRONTEND-STACK.md`.

## AI Collaboration

This repo uses its in-repo conventions as the source of truth for AI coding assistants: the root `AGENTS.md` and `DESIGN.md` define the UI rules (specs before pages, design tokens only, brand color `#CC0029`), with additional `AGENTS.md` / `CLAUDE.md` per module. When using CodeBuddy, Claude Code, Cursor, Codex, etc., follow these files rather than generic upstream-template conventions.

## Tech Stack

Xinfei Logistics TMS is a transportation management system shared by four clients; this admin frontend is one of them. The table below lists the pinned versions (from each module's `pom.xml` / `package.json` in the repo; see the repository-root `README.md` "Tech Stack" and this directory's `FRONTEND-STACK.md`).

| Layer | Selection (pinned) |
|:---|:---|
| Frontend (this directory) | Vue 3.5.46 · Vite 8.4.1 · TypeScript · Element Plus 2.14.9 · Pinia · Vue Router |
| Mobile (three clients) | uni-app (Vue 3) · uview-plus |
| Gateway | Spring Cloud Gateway · Sa-Token auth · unified entry on 8760 |
| Backend | JDK 25 · Spring Boot 4.0.10 · Spring Cloud 2025.1.5 · MyBatis-Plus 3.5.18.1 |
| Database / Cache | MySQL 8.4.13 · Redis 8.10.3 · Nacos v3.3.1 |
| Service scale | 15 Maven modules / microservices shared by all four clients |

> The backend is a single microservice system (not multiple language implementations); the frontend connects through gateway `8760`, and contracts/routes are defined by the code in this repo (see `deploy/apps/route-inventory.md`).

## Development Guide

| Name | Link |
| -------- | -------- |
| Overview / Getting Started | repository-root `README.md` |
| Frontend version ledger | this directory's `FRONTEND-STACK.md` |
| UI specs and rules | repository-root `DESIGN.md` · `AGENTS.md` |
| Feature specification | `docs/wiki/项目功能说明书.md` |
| Gateway route inventory | `deploy/apps/route-inventory.md` |
| API contracts | per-service Controllers and DTOs in this repo |

## Project Deployment

Run `npm run build` to bundle and generate the `dist` directory, upload it to the server and configure Nginx reverse proxy.

```bash
npm run build
```

In deployment the frontend reaches the backend through gateway `8760`; routes and forwarding are documented in the repository-root `deploy/apps/route-inventory.md`.

## Data Interface

The frontend uses the online API by default, and can also switch to local Mock or connect to a local backend.

**Local Mock**: Set `VITE_MOCK_ENABLED` in `.env.development` to `true` to enable local Mock interfaces, allowing standalone development without a backend.

**Connect to Backend**: The backend is fronted by Spring Cloud Gateway on default port `8760`. Change `VITE_PROXY_TARGET` in `.env.development` to `http://localhost:8760` and start the gateway plus microservices (service and route inventory: `deploy/apps/route-inventory.md`; startup order: repository-root `README.md`). The login response field is `token`, not `access_token`.

## Commit Conventions

Run `npm run commit` to invoke the interactive git commit and complete the information input and selection according to the prompts (commit conventions are defined in the repository-root `AGENTS.md`).

![](https://foruda.gitee.com/images/1687755823165218215/c1705416_716974.png)

## Technical Cooperation

This project is open-sourced under the [AGPL-3.0](../../LICENSE) license (network-served deployments must publish modified source; closed-source commercial use requires a commercial license). Feel free to submit issues or feedback in [Issue](https://gitee.com/itxinfei/itxinfei-logistics/issues), and pull requests in [Pull Request](https://gitee.com/itxinfei/itxinfei-logistics/pulls) are also welcome.

<p align="center"><em>Issue Feedback · Co-building · See repository-root README.md "License & Contact" for licensing</em></p>
