<div align="center">

# Xinfei Logistics TMS

<p>
  <b>An Open-Source Transportation Management System (TMS) for carriers &amp; forwarders</b><br/>
  <span>Admin console plus three mobile apps, running from booking to settlement</span>
</p>

<p>
  <img src="docs/badges/spring-cloud.svg" alt="Spring Cloud"/> <img src="docs/badges/gateway.svg" alt="Spring Cloud Gateway"/> <img src="docs/badges/jdk.svg" alt="JDK 25"/> <img src="docs/badges/sa-token.svg" alt="Sa-Token"/> <img src="docs/badges/nacos.svg" alt="Nacos"/> <img src="docs/badges/vue.svg" alt="Vue 3"/> <img src="docs/badges/uniapp.svg" alt="uni-app"/>
</p>

<p>
  <img src="docs/badges/mysql.svg" alt="MySQL 8.4"/> <img src="docs/badges/redis.svg" alt="Redis"/> <img src="docs/badges/rustfs.svg" alt="RustFS"/> <img src="docs/badges/elasticsearch.svg" alt="Elasticsearch"/> <img src="docs/badges/doris.svg" alt="Apache Doris"/> <img src="docs/badges/druid.svg" alt="Druid"/>
</p>

<p>
  <img src="docs/badges/xxl-job.svg" alt="XXL-Job"/> <img src="docs/badges/drools.svg" alt="Drools"/> <img src="docs/badges/or-tools.svg" alt="OR-Tools"/> <img src="docs/badges/spring-ai.svg" alt="Spring AI"/> <img src="docs/badges/flowable.svg" alt="Flowable"/> <img src="docs/badges/jimu-report.svg" alt="JimuReport"/> <img src="docs/badges/kuaidi100.svg" alt="Kuaidi100"/>
</p>

<p>
  <img src="docs/badges/debezium.svg" alt="Debezium"/> <img src="docs/badges/resilience4j.svg" alt="Resilience4j"/> <img src="docs/badges/mapstruct.svg" alt="MapStruct"/> <img src="docs/badges/zipkin.svg" alt="Zipkin"/> <img src="docs/badges/netty.svg" alt="Netty"/> <img src="docs/badges/baidu-map.svg" alt="Baidu Map"/>
</p>

</div>

<p align="center"><a href="README.md">简体中文</a> · <b>English</b></p>

> Xinfei TMS is an open-source transportation management system: the admin console and the customer, courier and driver apps share one backend, built on JDK 25 + Spring Boot 4.0.10 + Vue 3.5. The chain runs from booking, orders, intelligent dispatch and operations through tracking to proof of delivery. Dispatch rules live in Drools, tracking ingestion is a self-built Netty service, and auth is Sa-Token with multi-tenancy.

<p align="center">
<b><a href="#sec-tech"><code>15</code></a></b> microservices · <b><code>4</code></b> apps · <b><code>117</code></b> functional requirements · <b><code>129</code></b> database tables · <b><code>27</code></b> technologies
</p>

<p align="center">
  <b>Cloudflare (primary)</b>　
  <a href="https://itxinfei-logistics.pages.dev/itxinfei-logistics/"><b>🌐 Home</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/itxinfei-logistics/demo/admin/"><b>🖥 Admin demo</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/itxinfei-logistics/demo/app/customer/"><b>📱 Customer H5</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/itxinfei-logistics/demo/app/courier/"><b>📦 Courier H5</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/itxinfei-logistics/demo/app/driver/"><b>🚚 Driver H5</b></a>
</p>

<p align="center">
  <b>GitHub Pages (mirror)</b>　
  <a href="https://itxinfei.github.io/itxinfei-logistics/"><b>🌐 Home</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/demo/admin/"><b>🖥 Admin demo</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/demo/app/customer/"><b>📱 Customer H5</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/demo/app/courier/"><b>📦 Courier H5</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/demo/app/driver/"><b>🚚 Driver H5</b></a>
</p>

---

## Table of Contents

- [1. What &amp; Why](#sec-intro)
- [2. Who It's For and What's Different](#sec-advantages)
- [3. Pain Points and What It Does About Them](#sec-pain)
- [4. The Four Apps](#sec-ends)
- [5. Feature Overview](#sec-features)
- [6. Technical Approach](#sec-tech)
- [7. Quick Start](#sec-quickstart)
- [8. Screenshots](#sec-screens)
- [9. Documents](#sec-docs)
- [10. Pre-built VM Image](#sec-vm)
- [11. Licensing, Services and Contact](#sec-contact)
- [12. Milestones](#sec-milestones)
- [13. FAQ](#sec-faq)
- [14. Contributing](#sec-contrib)

---

<a id="sec-intro"></a>

## 1. What &amp; Why

The four most common logistics business models are **express, less-than-truckload, dedicated lines and third-party logistics (3PL)**. Regardless of the model, the core pain points are the same: vehicles, drivers and routes are scattered and hard to manage; the transport process is opaque; dispatch and billing rely on manual work; cost and service-level performance cannot be evaluated.

Xinfei TMS puts resource preparation, ordering, dispatch, transport, delivery, signing and settlement into one flow. Vehicle, driver and route data sit in one place, and statistics and evaluation reports come out of it.

> Commercial TMS products run ¥30K–300K a year and take about six months to implement; most open-source ones still sit on JDK 8 + Vue 2. This project publishes its source and is free for personal learning and research. The business from ordering to settlement is implemented here, the stack is current, and all four apps ship in the repo, so it SQL init script must be requested from the author (see §7.2) and leaves room for secondary development.

---

<a id="sec-advantages"></a>

## 2. Who It's For and What's Different

### 2.1 Six Points

| # | Point | Note |
| --- | --- | --- |
| 1 | **4 ends, one backend** | Admin, customer, courier and driver apps; most open-source TMS ship only an admin console |
| 2 | **JDK 25 + Spring Boot 4.0.10 + Vue 3.5** | Current stack; most similar projects still sit on JDK 8 + SB 2.x + Vue 2 |
| 3 | **Dispatch via Drools + XXL-Job** | Rules and freight calculation sit in a rule engine instead of if-else; distributed scheduling replaces Quartz |
| 4 | **Self-built Netty tracking ingestion** | `itxinfei-logistics-netty` is a separate service with no third-party SDK |
| 5 | **Sa-Token multi-tenancy** | One codebase serving several tenants |
| 6 | **Roadmap in the repo** | TDengine / Yingyan, OR-Tools and Spring AI are planned; see §6.4 |

### 2.2 Who Is It For?

- **Small and medium fleets** (10–50 vehicles): want digitalization but cannot afford ¥30K–300K annual fees
- **Logistics startups**: need a runnable 4-end TMS as an MVP
- **Java learners**: one codebase to practice microservices, rule engine, Netty and multi-tenancy
- **Secondary developers**: deliver custom work for clients without spending 3 months on groundwork

### 2.3 Comparison

| Capability | Xinfei TMS | Similar open-source TMS | Commercial TMS |
| --- | --- | --- | --- |
| 4-end synergy (Admin+Customer+Courier+Driver) | ✅ | ❌ admin only | ✅ |
| JDK 25 + Spring Boot 4.0 | ✅ | ❌ mostly JDK 8 | partially |
| Multi-tenant SaaS | ✅ | ❌ | ✅ |
| Intelligent dispatch (Drools) | ✅ | ❌ if-else | ✅ |
| Netty self-built tracking ingestion | ✅ | ❌ | ✅ |
| Annual fee | **0 (AGPL — free for commercial use too, per AGPL-3.0)**; paid commercial license optional (to bypass AGPL copyleft) | 0 | **¥30K–300K** |
| Freedom to customize | ✅ AGPL-3.0 open source (commercial use permitted under AGPL copyleft; optional paid license to opt out) | ✅ | ❌ black box |

> "Similar open-source TMS" refers to mainstream open-source TMS projects on Gitee/GitHub in general, not any specific project; corrections are welcome via Issue.

### 2.4 See It In Action

<table>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-login.png" alt="Admin login"/>
  <br/><sub><b>Admin Login</b> · unified account + captcha</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-dashboard.png" alt="Admin dashboard"/>
  <br/><sub><b>Dashboard</b> · orders / alarms / todos &amp; charts</sub>
</td>
</tr>
</table>

### 2.5 Feature Progress Matrix

|  |  |  |  |
| --- | --- | --- | --- |
| ✅ Order Management | ✅ Intelligent Dispatch | ✅ Operations | ✅ Tracking |
| ✅ Multi-Tenant Auth | ✅ Master Data | ✅ Waybill | ✅ Reports |
| ✅ 4-End Apps | ✅ Permission / Menu | ✅ Vehicle / Route | ✅ Personnel |
| ✅ Settlement (core landed) | 🟡 OR-Tools route planning (pilot) | 🟡 OCR (waybill pre-fill, offline) | 🔲 Dynamic ETA |
| 🔲 AI Assistant (Spring AI) | 🔲 ES Search | 🔲 RustFS Object Storage | 🔲 TDengine / Yingyan |

---

<a id="sec-pain"></a>

## 3. Pain Points and What It Does About Them

| Industry pain point | How Xinfei TMS solves it |
| --- | --- |
| Vehicles / drivers / routes scattered, hard to evaluate | Vehicles, drivers and routes sit in one master-data set; reports cover all of them |
| Manual dispatch, experience-based load planning | Scheduled dispatch and route planning create transport tasks, then assign trips, vehicles and drivers |
| Opaque in-transit process | GPS reports vehicle position, tracks can be replayed, and deviation, overspeed or offline events raise an alarm |
| Opaque freight calculation, error-prone | Billing rules live in Drools, so changing a rule needs no code change and every calculation can be traced |
| Customers have no way to track, no POD evidence | The customer app shows shipment status; signing keeps an electronic receipt and POD photos |
| Data silos, manual statistics | Data lands in one place, and volume, service level and cost reports come out of it |

---

<a id="sec-ends"></a>

## 4. The Four Apps

| End | Name | Users | Core capabilities |
| --- | --- | --- | --- |
| Admin Console | Xinfei TMS Admin | Internal admins | Master data, order management, waybill management |
| Customer App | **Xinfei Logistics** | External customers | Booking, shipment tracking |
| Courier App | **Xinfei Logistics** | Internal couriers | Pickup &amp; delivery tasks |
| Driver App | **Xinfei Logistics** | Internal drivers | Transport tasks, location reporting |

---

<a id="sec-features"></a>

## 5. Feature Overview

### 5.1 End-to-End Business Flow

![Business flow](docs/business-flow.png)

```
Booking → Order creation → Intelligent dispatch (Drools) → Driver accepts
→ Operations → Tracking (Netty) → POD → Settlement
```

### 5.2 Core Modules

| Module | Description |
| --- | --- |
| **Order Management** | Booking, cargo management, full lifecycle status, freight estimation |
| **Intelligent Dispatch** | Order classification, route planning, transport task creation, trip/vehicle/driver assignment |
| **Transport Management** | Task execution, driver job sheets, in-transit status tracking |
| **GPS Tracking / Monitoring** | Real-time vehicle location, track replay, deviation &amp; anomaly alerts |
| **Delivery Execution** | Pickup/delivery tasks, waybill management, electronic POD |
| **Resource Management** | Fleet, vehicle, vehicle type, line, trip maintenance |
| **Personnel Management** | Driver, courier, position &amp; organization management |
| **Customer Portal** | Customer app: booking, tracking, logistics timeline |
| **POD &amp; Settlement** | POD evidence, cost settlement, reconciliation |
| **Data Reports** | Volume, service level, cost, performance statistics |
| **Master Data** | Organization, menu, permission, dictionary |
| **Unified Auth &amp; Permission** | Sa-Token based user / role / menu / multi-tenant auth |

---

<a id="sec-tech"></a>

## 6. Technical Approach

### 6.0 Project Structure

```
itxinfei-logistics/
├── Microservices (15)
│   ├── itxinfei-logistics-gateway/           # Unified gateway (Spring Cloud Gateway)
│   ├── itxinfei-logistics-auth/              # Auth center (Sa-Token + multi-tenant)
│   ├── itxinfei-logistics-base/              # Master data (org / vehicle / line / cargo)
│   ├── itxinfei-logistics-oms/               # Order management (OMS)
│   ├── itxinfei-logistics-dispatch/          # Intelligent dispatch (Drools + XXL-Job)
│   ├── itxinfei-logistics-work/              # Operations (pickup/delivery & transport tasks)
│   ├── itxinfei-logistics-user/              # Users & members
│   ├── itxinfei-logistics-file-server/       # Attachments (POD photos upload/view, no DB)
│   ├── itxinfei-logistics-netty/             # Tracking ingestion (Netty TCP)
│   ├── itxinfei-logistics-aggregation/       # Data aggregation
│   ├── itxinfei-logistics-optimizer/         # Load planning (OR-Tools + rule engine)
│   └── itxinfei-logistics-web/               # BFF layer (4-end APIs)
│       ├── itxinfei-logistics-web-manager/   #   Admin BFF
│       ├── itxinfei-logistics-web-courier/   #   Courier BFF
│       ├── itxinfei-logistics-web-customer/  #   Customer BFF
│       └── itxinfei-logistics-web-driver/    #   Driver BFF
├── Monolith (moved out 2026-12-16 → separate repo itxinfei-logistics-monolith; not in this repo)
├── Support libs (3 jars)
│   ├── itxinfei-logistics-common/            # Common components (utils / context / interceptors)
│   └── itxinfei-logistics-service-api/       # Inter-service API contracts (Feign)
├── Frontend (4 ends)
│   ├── itxinfei-logistics-admin-ui-vue3/     # Admin (Vue3 + Element Plus)
│   └── itxinfei-logistics-mobile/            # Mobile 3 ends (uni-app Vue 3.5 + Vite 8 + TS)
│       ├── customer/         #   Customer · Xinfei Logistics
│       ├── courier/          #   Courier · Xinfei Logistics
│       └── driver/           #   Driver · Xinfei Logistics
├── deploy/                   # Docker Compose orchestration & deployment scripts
└── docs/                     # Docs + screenshots + badges
```

### 6.1 System Architecture

![System architecture](docs/system-arch.png)

> The system has four layers. The presentation layer is the admin console (Vue 3) and the three mobile apps (uni-app). The gateway layer is Spring Cloud Gateway, which handles Sa-Token auth and Same-Token anti-direct-access. The service layer is 15 business microservices registered and configured through Nacos. The data layer is a single MySQL database split by domain, plus Redis and RabbitMQ.

### 6.2 Microservice Architecture

![Microservice architecture](docs/microservice-arch.png)

> Microservices split by business domain: `itxinfei-logistics-auth`, `itxinfei-logistics-gateway`, `itxinfei-logistics-base`, `itxinfei-logistics-oms`, `itxinfei-logistics-dispatch`, `itxinfei-logistics-work`, `itxinfei-logistics-netty`, `itxinfei-logistics-aggregation`, `itxinfei-logistics-optimizer`, etc., communicating via OpenFeign, registered and discovered through Nacos.

### 6.2.1 Monolith (moved out)

The monolith assembly layer was moved out of this repo on 2026-12-16 and now lives in its own repo: [itxinfei-logistics-monolith](https://gitee.com/itxinfei/itxinfei-logistics-monolith) (Gitee; the same history is mirrored to a GitHub repo of the same name). It holds only the assembly layer (19 Java classes + config) and depends on this repo's 11 service modules and 4 BFF ends — no business code is copied. Same APIs, same schema, one 8080 process. **Features stay in sync with this repo** (deployment form may differ, capabilities may not); front-end bundles (`web-admin`/`web-app`) and the `docs` site are synced on each release. This repo contains microservices only — there is no monolith module to build here.

### 6.3 Technology Architecture

![Technology architecture](docs/tech-arch.png)

#### Backend Stack

| Category | Technology | Version | Notes |
|---|---|---|---|
| **Core** | JDK | 25 (LTS) | Virtual threads |
| | Spring Boot | 4.0.10 | Jakarta EE 10 |
| | Spring Cloud | 2025.1.5 | Aligned with Boot 4.0 |
| | Spring Cloud Alibaba | 2025.1.0.0 | Nacos registry/config |
| | Spring Cloud Gateway | 5.0.2 | Reactive (WebFlux) |
| **Persistence** | MyBatis-Plus | 3.5.18.1 | boot4 starter, MyBatis-Spring 4.1.0 |
| | Druid | 1.2.28 | boot4 starter connection pool |
| | MySQL | 8.4.13 | utf8mb4, single-db-by-domain |
| **Auth** | Sa-Token | 1.46.0 | boot4 starter, multi-tenant |
| **Rule Engine** | Drools | 8.38.0.Final | Freight calculation & dispatch rules |
| **Scheduling** | XXL-Job | 3.5.0 | Distributed task scheduling |
| **Others** | FastJSON2 | 2.0.66 | JSON serialization |
| | springdoc-openapi | 3.2.1 | API docs (Boot4 compatible) |
| | MapStruct | 1.6.3 | DTO/Entity mapping |
| | Lombok | 1.18.48 | Annotation processor |
| | EasyExcel | 4.0.3 | Excel import/export |
| | EasyCaptcha | 1.6.2 | Login captcha |

#### Middleware

| Middleware | Version | Port | Purpose |
|---|---|---|---|
| MySQL | 8.4.13 | 3306 | Business database |
| Redis | 8.10.3 | 6379 | Cache + session |
| Nacos | 3.3.1 | 8848 / 9848 | Registry + config center |
| RabbitMQ | 4.4.1 | 5672 / 15672 | Message bus |
| XXL-Job | 3.5.0 | 8086 | Distributed scheduling (context path `/`; port corrected 2026-12-24, was 8090) |

#### Frontend Stack

| App | Technology | Notes |
|---|---|---|
| Admin | Vue 3.5 + Vite + Element Plus + Pinia + ECharts | Management console |
| Driver | uni-app Vue 3.5 + Vite 8 + TypeScript 6 + uview-plus | H5 mobile app |
| Courier | uni-app Vue 3.5 + Vite 8 + TypeScript 6 + uview-plus | H5 mobile app |
| Customer | uni-app Vue 3.5 + Vite 8 + TypeScript 6 + uview-plus | H5 mobile app |

### 6.4 Tech Highlights

#### 6.4.1 Landed

| Technology | Role in the system |
| --- | --- |
| **JDK 25 Virtual Threads** | Higher throughput on IO-heavy scenarios, lower thread overhead |
| **Drools 8.38 rule engine** | Configurable, hot-reloadable freight &amp; business rules |
| **XXL-Job 3.5.0 distributed scheduling** | Unified orchestration of dispatch &amp; periodic tasks (replaces Quartz) |
| **Sa-Token + JWT multi-tenant auth** | Unified login, stateless auth, multi-tenant &amp; captcha |
| **Spring Cloud Gateway** | Routing, login-state validation &amp; anti-direct-access |
| **Netty** | High-concurrency TCP channel for tracking reporting &amp; device access |
| **OR-Tools 9.12 (`itxinfei-logistics-optimizer`)** | Load-plan solving; falls back to the rule engine when OR-Tools is unavailable |
| **Baidu Map** | Address resolution, distance calculation, track display |
| **Druid connection pool** | Connection management &amp; SQL monitoring |

#### 6.4.2 Why These Choices

| Choice | Why not the alternative? |
| --- | --- |
| **Sa-Token** over Shiro | Lighter, native multi-tenancy, complete Chinese docs, no Boot 4 compatibility baggage |
| **XXL-Job** over Quartz | Distributed scheduling with built-in admin console; Quartz means building your own scheduler |
| **Drools** over if-else | Rules are visible, hot-reloadable, no redeploy needed |
| **Single-db-by-domain** over 8 databases | Lower dev/small-scale ops cost; evolve to time-series DB at scale |
| **Resilience4j** over Hystrix | Hystrix is archived; R4 is the Spring Cloud official direction (planned) |

#### 6.4.3 Code Snippets

**Drools dispatch rule** (`itxinfei-logistics-dispatch`) — rules are configuration, hot-reloaded without redeploy:

```java
rule "same-city order priority"
when
    $order : Order(distanceType == "LOCAL", priority >= 5)
    $driver : Driver(status == "IDLE", city == $order.pickupCity)
then
    $order.assignTo($driver);
end
```

**Netty tracking ingestion** (`itxinfei-logistics-netty`) — self-built TCP channel, no third-party SDK:

```java
@ChannelHandler.Sharable
public class LocationServerHandler extends SimpleChannelInboundHandler<ByteBuf> {
    @Override
    protected void channelRead0(ChannelHandlerContext ctx, ByteBuf in) {
        // parse location protocol → store track → push to dispatch / monitoring
    }
}
```

#### 6.4.4 Evolution Roadmap (Planned)

Reviewed and approved, not yet landed, grouped by priority:

| Technology | Purpose | Priority |
| --- | --- | --- |
| **RustFS object storage** | POD &amp; signature photos (S3 protocol) | P1 near-term |
| **Zipkin tracing** | Micrometer Tracing + Zipkin call-chain monitoring | P1 near-term |
| **Resilience4j** | Circuit breaker, fallback &amp; rate limiting | P1 near-term |
| **MapStruct** | Compile-time type-safe mapping instead of reflection copy | P1 near-term |
| **Debezium CDC** | binlog change capture, MySQL → RabbitMQ → ES / Doris sync | P2 mid-term |
| **Elasticsearch** | Waybill multi-condition &amp; fuzzy search | P2 mid-term |
| **Google OR-Tools** | VRP optimization (CVRP / VRPTW); load-plan solving already runs in `itxinfei-logistics-optimizer` | P2 mid-term |
| **Apache Doris OLAP** | Reports &amp; analytics, MySQL-protocol compatible | P2 mid-term |
| **Baidu Yingyan** | Track correction &amp; geofencing | P2 mid-term |
| **Spring AI 2.0** | LLM chat / RAG / agent orchestration for smart customer service | P3 long-term |
| **Kuaidi100** | Multi-carrier tracking, e-waybill printing, booking | P3 long-term |
| **Flowable workflow** | Approval flows: exception handling, re-dispatch, reconciliation | P3 long-term |
| **JimuReport** | Visual reports &amp; big-screen dashboards | P3 long-term |

### 6.5 Database Design

Business tables all live in **one MySQL database** (`xinfei_tms`), prefixed by business domain, and can be split per domain as volume grows:

| Domain | Main tables |
| --- | --- |
| Master data | cargo types, vehicles, fleets, lines, organizations, stations |
| Order (OMS) | orders, cargo info, order locations |
| Operations | pickup/delivery tasks, transport tasks, driver job sheets, waybills |
| Dispatch | order classification, route caches |
| Auth &amp; permission | tenants, users, roles, menus, resources |
| Tracking &amp; location | vehicle tracks &amp; locations (time-series DB planned at scale, see §6.4) |

---

<a id="sec-quickstart"></a>

## 7. Quick Start

### 7.1 Environment &amp; Stack

- **Backend**: JDK 25 + Spring Boot 4.0.10 + Spring Cloud 2025.1.5 (Spring Cloud Alibaba 2025.1.0.0), Nacos registry/config, OpenFeign, Spring Cloud Gateway auth, Sa-Token multi-tenant auth, XXL-Job, Drools.
- **Frontend**: Admin `itxinfei-logistics-admin-ui-vue3` (Vue 3 + Vite + Element Plus + Pinia + ECharts); Mobile uni-app (Vue 3.5 / Vite 8 / TypeScript 6 + uview-plus) for 3 apps.
- **Storage &amp; middleware**: MySQL (single-db-by-domain), Redis cache, RabbitMQ, Druid; RustFS &amp; ES are planned (see §6.4).
- **Support**: unified auth center (Sa-Token multi-tenant + captcha), gateway anti-direct-access, Netty tracking ingestion.

### 7.2 Run in Five Minutes

```bash
git clone https://gitee.com/itxinfei/itxinfei-logistics.git
cd itxinfei-logistics
docker compose -f deploy/middleware/docker-compose.infra.yml up -d   # start middleware: MySQL / Redis / RabbitMQ / Nacos
# ① Initialize the database: DDL & seed scripts are NOT shipped with the open-source repo.
#    Obtain them (129 tables + 13 views) from the author (commercial license or private deployment),
#    import into MySQL, then continue with the steps below. The VM image ships them pre-loaded (see "10. Pre-built VM Image").
# ② start itxinfei-logistics-auth → itxinfei-logistics-gateway → business microservices (mvn spring-boot:run or deploy scripts)
# ③ start admin (pnpm i && pnpm dev) and mobile (run uni-app in HBuilderX)
```

> Expected 5–10 minutes. Detailed deployment, config &amp; secondary-development docs: see 「9. Documents」; a pre-built VM image (middleware pre-installed) is available from the author — see 「10. Pre-built VM Image」.

### 7.3 Monolith

The monolith assembly layer was moved out of this repo on 2026-12-16 into [itxinfei-logistics-monolith](https://gitee.com/itxinfei/itxinfei-logistics-monolith). There is no monolith build in this repo; see that repo for its one-command startup. It reuses this repo's modules as Maven dependencies (no copied business code) and is kept feature-synchronised with it.

---

<a id="sec-screens"></a>

## 8. Screenshots

> Screenshots are from a real running environment (updated 2026-10-15). Admin core business pages and the 3 mobile apps are all captured.

### 8.1 Admin Console

<table>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-login.png" alt="Admin login"/>
  <br/><sub><b>Admin Login</b> · unified account + tenant + captcha</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-dashboard.png" alt="Admin dashboard"/>
  <br/><sub><b>Dashboard</b> · orders / alarms / todos &amp; charts</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-order.png" alt="Order management"/>
  <br/><sub><b>Order Management</b> · status filter / paginated list (60 records)</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-waybill.png" alt="Waybill management"/>
  <br/><sub><b>Waybill Management</b> · waybill status / line haul (45 records)</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-dispatch.png" alt="Transport tasks"/>
  <br/><sub><b>Transport Tasks</b> · dispatch-generated tasks (33 records)</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-pickup.png" alt="Pickup/delivery tasks"/>
  <br/><sub><b>Pickup/Delivery Tasks</b> · pickup &amp; delivery (44 records)</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-driver-job.png" alt="Driver jobs"/>
  <br/><sub><b>Driver Jobs</b> · driver pickup / unloading (13 records)</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-alarm.png" alt="Alarm center"/>
  <br/><sub><b>Alarm Center</b> · deviation / overspeed / offline alarms (22, 14 open)</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-truck.png" alt="Truck management"/>
  <br/><sub><b>Truck Management</b> · vehicle profiles &amp; status (22 records)</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-driver.png" alt="Driver management"/>
  <br/><sub><b>Driver Management</b> · driver profiles / Xinfei fleet (10 records)</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-line.png" alt="Line management"/>
  <br/><sub><b>Line Management</b> · trunk / feeder lines (22 records)</sub>
</td>
<td align="center" width="50%"></td>
</tr>
</table>

### 8.2 Mobile Apps

<table>
<tr>
<td align="center" width="100%">
<b>Customer · Xinfei Logistics</b> (H5, :8084)<br/><br/>
<img src="docs/screenshots/mobile-customer-home.png" alt="Customer home" style="width:23%;margin:0 4px;border:1px solid #e5e7eb;border-radius:6px;"/>
<img src="docs/screenshots/mobile-customer-order.png" alt="Book order" style="width:23%;margin:0 4px;border:1px solid #e5e7eb;border-radius:6px;"/>
<img src="docs/screenshots/mobile-customer-list.png" alt="My waybills" style="width:23%;margin:0 4px;border:1px solid #e5e7eb;border-radius:6px;"/>
<img src="docs/screenshots/mobile-customer-track.png" alt="Waybill detail" style="width:23%;margin:0 4px;border:1px solid #e5e7eb;border-radius:6px;"/>
<br/><sub>Home (in-progress orders) · Book a shipment · My waybills · Waybill detail / tracking</sub>
</td>
</tr>
<tr>
<td align="center" width="100%">
<b>Courier · Xinfei Logistics</b> (H5, :8083)<br/><br/>
<img src="docs/screenshots/mobile-courier-list.png" alt="Task list" style="width:23%;margin:0 4px;border:1px solid #e5e7eb;border-radius:6px;"/>
<img src="docs/screenshots/mobile-courier-detail.png" alt="Task detail" style="width:23%;margin:0 4px;border:1px solid #e5e7eb;border-radius:6px;"/>
<br/><sub>Pickup/delivery task list · Task detail (sign / inbound / handover / verify)</sub>
</td>
</tr>
<tr>
<td align="center" width="100%">
<b>Driver · Xinfei Logistics</b> (H5, :8082)<br/><br/>
<img src="docs/screenshots/mobile-driver-home.png" alt="Driver home" style="width:23%;margin:0 4px;border:1px solid #e5e7eb;border-radius:6px;"/>
<img src="docs/screenshots/mobile-driver-location.png" alt="Location report" style="width:23%;margin:0 4px;border:1px solid #e5e7eb;border-radius:6px;"/>
<br/><sub>Home / transport tasks · Location reporting toggle (enabled)</sub>
</td>
</tr>
</table>

### 8.3 Ops &amp; Middleware

<table>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/ops-deploy-status.png" alt="Deploy status overview"/>
  <br/><sub><b>Deploy Status</b> · all microservices health monitoring</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/ops-nacos.png" alt="Nacos console"/>
  <br/><sub><b>Nacos</b> · registry / config center</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/ops-rabbitmq.png" alt="RabbitMQ management"/>
  <br/><sub><b>RabbitMQ</b> · message queue monitoring</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/ops-xxljob.png" alt="XXL-Job console"/>
  <br/><sub><b>XXL-Job</b> · scheduled tasks &amp; reports</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/ops-docker.png" alt="Docker containers"/>
  <br/><sub><b>Docker</b> · microservice &amp; middleware container health</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/ops-gitea-workflow.png" alt="Gitea CI/CD workflow"/>
  <br/><sub><b>Gitea CI/CD</b> · ordered backend deployment + per-service health checks</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/ops-mysql.png" alt="MySQL database"/>
  <br/><sub><b>MySQL 8.4.13</b> · direct query · xinfei_tms all 129 tables (InnoDB)</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/ops-redis.png" alt="Redis keys"/>
  <br/><sub><b>Redis 8.10.3</b> · Sa-Token session cache &amp; TTL</sub>
</td>
</tr>
</table>

---

<a id="sec-docs"></a>

## 9. Documents

In-repo resources you can browse directly; internal design documents (requirements, API contracts, data dictionary) are **not distributed with the source repo** — contact the author if needed:

| Resource | Description |
| --- | --- |
| [deploy/](deploy/) | One-stop deployment assets: middleware & app Docker Compose, CI/CD workflows, deploy scripts, sanitized .env example |
| Administrative division data (CSV) + coordinate / pinyin toolchain | Not shipped in the open-source repo (provided with commercial license) |
| [docs/brand/](docs/brand/) | Brand assets (full-size logos / favicon) |
| [SECURITY.md](SECURITY.md) · [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) · [CONTRIBUTING.md](CONTRIBUTING.md) | Community files: vulnerability disclosure / code of conduct / contribution guide |
| [LICENSE](LICENSE) | AGPL-3.0, dual-licensed with a commercial option (free to use including commercially, provided the AGPL obligations are met; closed-source use requires a commercial license) |

**Design diagrams** (in `docs/`): `system-arch.png` (system), `microservice-arch.png` (microservices), `tech-arch.png` (technology), `business-flow.png` (business flow).

---

<a id="sec-vm"></a>

## 10. Pre-built VM Image

> Learning and deployment both depend on the pre-built VM image. Middleware, database data and the configuration each service needs are already inside it, so there is no separate environment to set up and no data to migrate.

### 10.1 What's inside the image

| Category | Component | State inside the image |
| --- | --- | --- |
| Database | MySQL 8.4.13 | Business DB `xinfei_tms` (all tables + demo data) and scheduler DB `xxl_job`, persisted on disk |
| Cache | Redis 8.10.3 | Sa-Token sessions / J2Cache L2 cache, `dump.rdb` persisted |
| Message queue | RabbitMQ | Exchanges / queues / accounts persisted |
| Registry / Config | Nacos | Namespace `xinfei-tms`; all microservice configs (per-service dataIds) are already published in the image |
| Job scheduling | XXL-Job | Scheduler center + executor config ready |
| Reverse proxy | Nginx | Frontend static assets + backend gateway proxy, pre-configured in the image |
| Source / CI | Gitea + Runner | Project source repo and CI/CD pipeline built-in |

### 10.2 Key points

- The data is in the image: MySQL / Redis / RabbitMQ business data, the Nacos configuration and each microservice's `.env` are all included, so nothing has to be loaded separately and nothing points at an external service.
- The VM's internal IP is `192.168.20.88` (VMware NAT segment); accessible right after import. To change the IP/segment, see the private deployment guide (provided with commercial license).
- Default accounts: `pdwl / 123456` (SSH), `MySQL root / 123456`; for the application admin login, see the `docs/` login notes or contact the author.

### 10.3 How to get it

The image is distributed via **Baidu Netdisk**; the link is **not public** — contact the author for the latest address (see Chapter 11).

---

<a id="sec-contact"></a>

## 11. Licensing, Services and Contact

<div align="center">

<table>
<tr>
<td align="center" width="50%">

### 11.1 Paid Technical Services

This project is licensed under **AGPL-3.0** and dual-licensed: free to use, modify and distribute, including commercially, provided the AGPL obligations are met; closed-source use (private delivery, closed-source SaaS, resale of derivatives) requires a commercial license from the author. The author also offers commercial support:

- **Secondary development / customization** (platform integration, new features, UI adjustments)
- **Private deployment delivery** (server, domain, environment, incl. VM image)
- **Project walkthrough / thesis Q&amp;A** (architecture, source code, interview topics)
- Daily technical Q&amp;A and long-term maintenance support

> Note: DDL and seed data are not part of the open-source repo; they are provided together with a commercial license or private deployment delivery.

<b>Business contact QQ: <code>747011882</code></b>

</td>
<td align="center" width="50%">

### 11.2 Join the Community

<img src="docs/心飞为你飞.jpg" width="170" alt="WeChat QR code" style="border-radius:8px;border:1px solid #e5e7eb;">

<sub>Scan to follow WeChat official account 「心飞为你飞」</sub>

<br>

Repo: [gitee.com/itxinfei/itxinfei-logistics](https://gitee.com/itxinfei/itxinfei-logistics)<br/>
Author: [gitee.com/itxinfei](https://gitee.com/itxinfei)

</td>
</tr>
</table>

<br>

### 11.3 If this project helps you

A Star is enough. If it saved you real work, sponsoring a little is also welcome — servers, domain, map keys and SMS credits cost money every month. See <a href="https://itxinfei.github.io/itxinfei-logistics/#support">Support</a> on the project site.

</div>

### 11.4 Sponsorship

> This project is developed with AI assistance, and further iteration takes both time and AI tool costs. If Xinfei TMS has been useful to you, sponsoring the author keeps it moving.

> **Sponsorship contact**: add QQ `747011882` to discuss (sponsors will be listed in this README); WeChat / Alipay QR codes are still being prepared.

---

<a id="sec-milestones"></a>

## 12. Milestones

| Time | Progress |
| --- | --- |
| 2026-09 | ✅ Project kickoff: 4-end skeleton + 15 microservices + full business closed loop |
| 2026-10 | ✅ Stack modernization: JDK 25 + SB 4.0.10 + Vue3 + Sa-Token multi-tenant + XXL-Job |
| 2026-12 | ✅ MCP server (read-only) + rate card & settlement pages (13) + scan-to-record (PC scan gun + offline OCR) + 3-level village outlets; requirement status re-audited item by item (117); monolith assembly moved out to its own repo |
| 2026-Q4 | 🔲 Tracking pipeline: TDengine / Yingyan + ES waybill search |
| 2027-H1 | 🔲 OR-Tools route planning + RustFS POD + Doris reports |
| 2027-H2 | 🔲 Spring AI assistant + POD OCR + dynamic ETA |

---

<a id="sec-faq"></a>

## 13. FAQ

**Q: Can I use it commercially?**
A: Yes. AGPL-3.0 permits commercial use at no cost as long as you meet its obligations — publish the complete modified source, including when you let users interact with the software over a network. Closed-source commercial use requires a commercial license (see [LICENSE-COMMERCIAL.md](LICENSE-COMMERCIAL.md)).

**Q: Can I keep my modifications private?**
A: Yes if you use the software internally or distribute it with source under AGPL-3.0. If you expose it to network users or deliver it closed-source, you need a commercial license (see [LICENSE-COMMERCIAL.md](LICENSE-COMMERCIAL.md)).

**Q: Why such a modern stack (JDK 25 + Spring Boot 4.0)?**
A: A new project in 2026 carries no legacy baggage; we adopt the latest LTS to avoid forced upgrades later.

**Q: Is there documentation?**
A: Yes. See "9. Documents": architecture view sources, deployment assets, brand assets and the full license text ship with the repo. Internal requirements and design documents are not distributed with the source; contact the author if you need them.

**Q: Does the mobile side support mini-programs?**
A: uni-app 3-end architecture (App / H5 / Mini-Program); currently H5-first. A real appid is required before publishing mini-programs.

---

<a id="sec-contrib"></a>

## 14. Contributing

Issues and Pull Requests are welcome! For environment setup, commit conventions, development rules and the PR workflow, see [CONTRIBUTING.md](CONTRIBUTING.md). Please discuss the direction in an Issue before submitting a PR. **Do NOT report security vulnerabilities via public Issues** — see [SECURITY.md](SECURITY.md) for the disclosure channel; community standards: [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

---

<p align="center"><sub>Xinfei Logistics TMS · Open-source transportation management system · Spring Cloud · JDK 25 · Vue 3 · uni-app</sub></p>

## Contact

Questions, bug reports, cooperation and commercial licensing — reach me directly:

- Email: [itxinfei@gmail.com](mailto:itxinfei@gmail.com)
- QQ: 747011882 · QQ group: [661543188](https://qm.qq.com/cgi-bin/qm/qr?k=gNgch-wCkfUu-QbI7DZSudrax2BN7vY0)
- WeChat official account: 心飞为你飞
- Gitee: [gitee.com/itxinfei](https://gitee.com/itxinfei) · GitHub: [github.com/itxinfei](https://github.com/itxinfei)
