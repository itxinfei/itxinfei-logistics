---
layout: home

hero:
  name: 心飞物流 TMS
  text: 从寄件下单到签收结算
  tagline: 管理端 + 客户端 + 快递员端 + 司机端，四个端共用同一套后端
  image:
    src: /logo-mark.png
    alt: 心飞物流 TMS
  actions:
    - theme: brand
      text: 快速开始
      link: /guide/quick-start
    - theme: alt
      text: 架构设计
      link: /design/architecture
    - theme: alt
      text: 在线演示
      link: https://itxinfei-logistics.pages.dev/demo/admin/

features:
  - title: 全链路打通
    details: 下单 → 调度 → 运输 → 轨迹 → 签收 → 结算，一条链路跑通，不是拼起来的页面壳。
  - title: 规则外置
    details: 订单分类与运费计费走 Drools 规则，改规则不用改 Java 代码、不用重新发版。
  - title: 轨迹自己扛
    details: Netty 长连接承接设备 GPS 上报，位置可查、轨迹可回放，偏航超速离线自动告警。
  - title: 四端同仓
    details: 管理端 + 客户端 + 快递员端 + 司机端共用一套 API 契约与领域模型。
  - title: 当前技术栈
    details: JDK 25 + Spring Boot 4.0.10 + Spring Cloud 2025.1.5 + Vue 3.5，没有 JDK 8 历史包袱。
  - title: 单库分域
    details: 单库多租户起步，域前缀清晰，量上去可以按域垂直拆库。
  - title: 全域扫码录单
    details: PC 扫码枪即扫即录，面单拍照本地 OCR 预填；三端统一解析运单号与取件码。
---

## 30 秒了解

运输行业四种业态（快递、快运、专线、三方）形态不同，麻烦是一样的：车、司机、线路散在各处，运输过程看不见，调度和计费靠人，成本时效没法考核。

| 你头疼的事 | 这套系统怎么处理 |
| --- | --- |
| 车、司机、线路分散，考核没有口径 | 运输资源进统一基础数据，运输量、时效、成本按同一套口径出报表 |
| 调度靠经验，配载凭手感 | Drools 规则引擎做订单分类与配载，XXL-Job 定时生成运输任务，再分车次、车辆、司机 |
| 在途是黑盒，客户问"货到哪了"答不上来 | 车上报位置，Netty 承接 TCP 轨迹，位置可查、轨迹可回放，偏航/超速/离线自动出告警 |
| 运费算错、算不清 | 计费规则写在 Drools 里，改规则不改代码，算过的费用留痕可查 |
| 客户端只能打电话问 | 客户端 App 自己下单、查单、看物流动态，签收留电子回单和 POD 照片 |
| 数据各自成岛 | 单库分域聚到一起，报表自动生成，不用手工拼 Excel |

## 文档怎么读

- 第一次接触：先看 [这是什么](/guide/what-is)，再看 [快速开始](/guide/quick-start) 把环境跑起来
- 要评估选型、了解各角色怎么用：看 [项目功能说明书](/guide/manual)
- 要学日常操作（怎么下单、派车、签收、对账）：按角色看 [使用指南](/guide/use/admin)
- 要二次开发：直接看 [架构设计](/design/architecture) → [服务划分](/design/modules) → [二次开发指南](/guide/development)
- 要做集成：看 [API 与鉴权](/guide/api)
- 要部署上线：看 [部署](/guide/deploy)

## 仓库

- GitHub：[itxinfei/itxinfei-logistics](https://github.com/itxinfei/itxinfei-logistics)
- Gitee：[itxinfei/itxinfei-logistics](https://gitee.com/itxinfei/itxinfei-logistics)
- 协议：AGPL-3.0 与商业许可双许可
