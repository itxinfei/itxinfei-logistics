import{_ as s,o as n,c as t,a2 as e}from"./chunks/framework.BHmCrYzF.js";const b=JSON.parse('{"title":"核心链路","description":"","frontmatter":{},"headers":[],"relativePath":"design/flows.md","filePath":"design/flows.md","lastUpdated":1798107547000}'),p={name:"design/flows.md"};function l(i,a,d,o,c,r){return n(),t("div",null,[...a[0]||(a[0]=[e(`<h1 id="核心链路" tabindex="-1">核心链路 <a class="header-anchor" href="#核心链路" aria-label="Permalink to &quot;核心链路&quot;">​</a></h1><h2 id="主干链路" tabindex="-1">主干链路 <a class="header-anchor" href="#主干链路" aria-label="Permalink to &quot;主干链路&quot;">​</a></h2><div class="language-text vp-adaptive-theme"><button title="Copy Code" class="copy"></button><span class="lang">text</span><pre class="shiki shiki-themes github-light github-dark vp-code" tabindex="0"><code><span class="line"><span>客户下单</span></span>
<span class="line"><span>  └─▶ oms(:8186) 创建订单，状态=待取件</span></span>
<span class="line"><span>        │</span></span>
<span class="line"><span>        ├─ 取件完成 → 状态=已取件</span></span>
<span class="line"><span>        │</span></span>
<span class="line"><span>        └─ XXL-Job 定时触发调度（dispatch :8190）</span></span>
<span class="line"><span>              │ ①订单分类 → ②路线规划 → ③创建运输任务</span></span>
<span class="line"><span>              │ ④分配车次/车辆/司机 → ⑤生成司机作业单</span></span>
<span class="line"><span>              ▼</span></span>
<span class="line"><span>          work(:8187) 运单与运输任务</span></span>
<span class="line"><span>              │ 发车 / 到达 / 交付（乐观锁状态机）</span></span>
<span class="line"><span>              ▼</span></span>
<span class="line"><span>          netty(:8194) 轨迹上报 → RabbitMQ → 落库 iot_</span></span>
<span class="line"><span>              │ 位置可查、轨迹可回放、异常告警</span></span>
<span class="line"><span>              ▼</span></span>
<span class="line"><span>          末端派送（快递员端）→ 签收 → POD 回传 file-server(:8195)</span></span>
<span class="line"><span>              │</span></span>
<span class="line"><span>              ▼</span></span>
<span class="line"><span>          回写 oms 订单状态=已签收 → 计费与对账</span></span></code></pre></div><h2 id="下单链路" tabindex="-1">下单链路 <a class="header-anchor" href="#下单链路" aria-label="Permalink to &quot;下单链路&quot;">​</a></h2><table tabindex="0"><thead><tr><th>步骤</th><th>做什么</th><th>服务</th></tr></thead><tbody><tr><td>1</td><td>客户端 / 管理端提交寄件信息</td><td>web-customer(:8164) / web-manager(:8161)</td></tr><tr><td>2</td><td>校验地址、货物、时效</td><td>oms</td></tr><tr><td>3</td><td>调用 Drools 试算运费</td><td>oms</td></tr><tr><td>4</td><td>落库订单，状态置为「待取件」</td><td>oms</td></tr><tr><td>5</td><td>发订单创建事件</td><td>RabbitMQ</td></tr></tbody></table><h2 id="调度链路" tabindex="-1">调度链路 <a class="header-anchor" href="#调度链路" aria-label="Permalink to &quot;调度链路&quot;">​</a></h2><div class="language-text vp-adaptive-theme"><button title="Copy Code" class="copy"></button><span class="lang">text</span><pre class="shiki shiki-themes github-light github-dark vp-code" tabindex="0"><code><span class="line"><span>XXL-Job 触发（可手动触发）</span></span>
<span class="line"><span>  → 拉取待调度订单</span></span>
<span class="line"><span>  → Drools 分类打标</span></span>
<span class="line"><span>  → 路径规划（DFS / optimizer 求解器）</span></span>
<span class="line"><span>  → 生成运输任务（含起止网点与时窗）</span></span>
<span class="line"><span>  → 按载重体积准驾匹配资源</span></span>
<span class="line"><span>  → 分配车次、车辆、司机</span></span>
<span class="line"><span>  → 生成司机作业单，推送到司机端</span></span></code></pre></div><p>关键约束：</p><ul><li>调度是<strong>幂等</strong>的：同一订单同一批次不会重复生成任务</li><li>资源冲突时按优先级排队，不强塞</li><li>每次调度留批次记录，可回查&quot;为什么这么分&quot;</li></ul><h2 id="执行链路" tabindex="-1">执行链路 <a class="header-anchor" href="#执行链路" aria-label="Permalink to &quot;执行链路&quot;">​</a></h2><p>司机端按作业单执行，每个节点都触发状态机变更：</p><div class="language-text vp-adaptive-theme"><button title="Copy Code" class="copy"></button><span class="lang">text</span><pre class="shiki shiki-themes github-light github-dark vp-code" tabindex="0"><code><span class="line"><span>接单 → 到达取件点 → 装车 → 发车 → 到达中转 → 卸车 → 到达派送点 → 交付</span></span></code></pre></div><ul><li>状态变更走 <code>service-state</code> 的校验器，非法跃迁直接拒绝</li><li>每次变更带位置与时间，形成可追溯的节点流水</li><li>节点超时触发告警，不静默</li></ul><h2 id="轨迹链路" tabindex="-1">轨迹链路 <a class="header-anchor" href="#轨迹链路" aria-label="Permalink to &quot;轨迹链路&quot;">​</a></h2><div class="language-text vp-adaptive-theme"><button title="Copy Code" class="copy"></button><span class="lang">text</span><pre class="shiki shiki-themes github-light github-dark vp-code" tabindex="0"><code><span class="line"><span>车载设备 / 手机 ──TCP──▶ netty(:8194)</span></span>
<span class="line"><span>                          ├─ 协议解析</span></span>
<span class="line"><span>                          ├─ 位置落库（iot_）</span></span>
<span class="line"><span>                          └─ 发 RabbitMQ 事件</span></span>
<span class="line"><span>                                ├─▶ 实时位置（aggregation 查询）</span></span>
<span class="line"><span>                                ├─▶ 轨迹回放（按时间段聚合）</span></span>
<span class="line"><span>                                └─▶ 告警判定</span></span>
<span class="line"><span>                                      ├─ 偏航：偏离规划路线</span></span>
<span class="line"><span>                                      ├─ 超速：超过阈值</span></span>
<span class="line"><span>                                      ├─ 停留：长时间不动</span></span>
<span class="line"><span>                                      └─ 离线：超时无上报</span></span></code></pre></div><h2 id="签收链路" tabindex="-1">签收链路 <a class="header-anchor" href="#签收链路" aria-label="Permalink to &quot;签收链路&quot;">​</a></h2><table tabindex="0"><thead><tr><th>步骤</th><th>内容</th></tr></thead><tbody><tr><td>1</td><td>快递员端提交签收（签收人、时间、位置、照片）</td></tr><tr><td>2</td><td>照片走 file-server 上传，返回文件地址</td></tr><tr><td>3</td><td>work 更新运单签收状态</td></tr><tr><td>4</td><td>事件通知 oms 回写订单状态=已签收</td></tr><tr><td>5</td><td>触发结算与对账流程</td></tr></tbody></table><p>部分签收与拒收都走同一状态机，拒收需登记原因。</p><h2 id="鉴权链路" tabindex="-1">鉴权链路 <a class="header-anchor" href="#鉴权链路" aria-label="Permalink to &quot;鉴权链路&quot;">​</a></h2><div class="language-text vp-adaptive-theme"><button title="Copy Code" class="copy"></button><span class="lang">text</span><pre class="shiki shiki-themes github-light github-dark vp-code" tabindex="0"><code><span class="line"><span>前端 ──▶ gateway(:8760)</span></span>
<span class="line"><span>            ├─ 白名单：登录、验证码、健康检查</span></span>
<span class="line"><span>            ├─ 取 token（header: token）</span></span>
<span class="line"><span>            ├─ 校验 Sa-Token 会话</span></span>
<span class="line"><span>            ├─ Same-Token 防绕过网关直连</span></span>
<span class="line"><span>            └─ 转发到目标服务（StripPrefix=2）</span></span></code></pre></div><ul><li>登录：<code>POST /api/auth/anno/login</code>，body 含 <code>tenantCode / account / password / key / code</code></li><li>验证码：<code>GET /api/auth/anno/captcha?key=&lt;随机串&gt;</code>，答案落 Redis，TTL 120 秒</li><li>登录成功后所有请求带 <code>token: &lt;token&gt;</code> 头</li><li>业务服务不重复做鉴权，只认网关注入的身份</li></ul><h2 id="结算链路" tabindex="-1">结算链路 <a class="header-anchor" href="#结算链路" aria-label="Permalink to &quot;结算链路&quot;">​</a></h2><div class="language-text vp-adaptive-theme"><button title="Copy Code" class="copy"></button><span class="lang">text</span><pre class="shiki shiki-themes github-light github-dark vp-code" tabindex="0"><code><span class="line"><span>签收完成</span></span>
<span class="line"><span>  → oms 触发计费（Drools 规则）</span></span>
<span class="line"><span>  → 生成应收费用（留痕：输入 + 命中规则 + 金额）</span></span>
<span class="line"><span>  → 客户对账 / 承运商对账</span></span>
<span class="line"><span>  → 回款登记 → 应收账龄报表</span></span></code></pre></div>`,23)])])}const u=s(p,[["render",l]]);export{b as __pageData,u as default};
