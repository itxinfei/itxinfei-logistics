package com.itxinfei.logistics.service.support;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 演示数据生成器：按天补齐后台各业务页所需的演示数据（订单→货物→费用→运单→任务→司机作业→异常→支付→结算→账单）。
 *
 * <p>设计约束：</p>
 * <ol>
 *   <li>只写 DEMO 前缀数据：订单号 {@code DEMOyyyyMMddNNN}、结算单 {@code DEMOJSyyyyMMddN}、账单 {@code DEMOBLyyyyMMddN}，
 *       与真实数据天然隔离，随时可按前缀清理；</li>
 *   <li>幂等：先统计当天已有的 DEMO 订单条数，只补差额，重复执行不会重复插入；</li>
 *   <li>主键手工指定，采用 {@code 前缀(2位) + yyyyMMdd(8位) + 序号(3位)} 号段，避开雪花 ID 与其他演示数据段；</li>
 *   <li>状态按比例分布，保证订单管理、运输任务、司机作业、异常、支付、结算、账单各页都有多状态数据。</li>
 * </ol>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-21
 */
@Slf4j
@Service
public class DemoDataGenerator {

    /** 演示客户固定 ID 前缀（不按天变化，避免每天重复建客户） */
    private static final long DEMO_MEMBER_BASE = 8620260101001L;
    /** 演示客户数量 */
    private static final int DEMO_MEMBER_COUNT = 5;

    /** 各表主键号段前缀（2 位） */
    private static final String PREFIX_ORDER = "96";
    private static final String PREFIX_CARGO = "95";
    private static final String PREFIX_FEE = "94";
    private static final String PREFIX_TRANSPORT_ORDER = "93";
    private static final String PREFIX_TASK = "92";
    private static final String PREFIX_DRIVER_JOB = "91";
    private static final String PREFIX_EXCEPTION = "90";
    private static final String PREFIX_PAYMENT = "89";
    private static final String PREFIX_SETTLEMENT = "88";
    private static final String PREFIX_FREIGHT_BILL = "87";

    // R-base-015（2026-12-25 拍板"删除兜底数组"）：原 FALLBACK_ORG_IDS/TRUCK_IDS/GOODS_TYPE_IDS 已移除。
    // 基础档案改为「库里有什么用什么」：查不到就返回空列表并 warn，由调用方的 isEmpty 分支跳过对应字段，
    // 不再拿写死的 ID 凑数（库结构变化后那些 ID 会指向无关实体，制造错关联演示数据）。

    /** 收件城市样例（省市区 ID 留空，地址串写全，后台按字符串展示） */
    private static final String[][] RECEIVER_CITIES = {
            {"宜昌市", "西陵区"}, {"襄阳市", "樊城区"}, {"荆州市", "沙市区"},
            {"黄石市", "黄石港区"}, {"十堰市", "茅箭区"}, {"孝感市", "孝南区"}
    };

    private static final String[] GOODS_NAMES = {"电子配件", "零食礼盒", "日用百货", "图书", "护肤品", "合同文件"};
    private static final String[] CARGO_UNITS = {"件", "箱", "包"};

    private final JdbcTemplate jdbc;

    public DemoDataGenerator(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /** 演示数据默认保留天数：只保留最近 7 天，更早的自动清掉，避免列表无限膨胀 */
    public static final int DEFAULT_KEEP_DAYS = 7;

    /**
     * 按天补齐演示数据（保留最近 {@link #DEFAULT_KEEP_DAYS} 天）。
     *
     * @param tenantId    租户 ID
     * @param targetCount 当天目标订单条数
     * @return 本次实际新增的订单条数
     */
    @Transactional(rollbackFor = Exception.class)
    public int generate(long tenantId, int targetCount) {
        return generate(tenantId, targetCount, DEFAULT_KEEP_DAYS);
    }

    /**
     * 按天补齐演示数据，并清理 keepDays 天之前的演示数据。
     *
     * @param tenantId    租户 ID
     * @param targetCount 当天目标订单条数
     * @param keepDays    演示数据保留天数，小于等于 0 表示只生成不清理
     * @return 本次实际新增的订单条数
     */
    @Transactional(rollbackFor = Exception.class)
    public int generate(long tenantId, int targetCount, int keepDays) {
        cleanup(tenantId, keepDays);
        LocalDate today = LocalDate.now();
        String datePart = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        String orderNoPattern = "DEMO" + datePart + "%";

        int existing = countOrders(tenantId, orderNoPattern);
        // 档案类演示数据（报价单/价格协议/费率卡/客户授信/公告）与当天订单量无关，每次执行都检查补齐
        List<Long> memberIds = ensureDemoMembers(tenantId, today);
        ensureBusinessArchives(tenantId, memberIds, today);
        // 运营类档案（承运商对账单/付款单/人工排线/应急处置）同样只建一次，与当天订单量无关
        ensureOperationsArchives(tenantId, today);
        // 场站与作业类档案（配载方案/签到/交接单/回单/挂账/任务成本/运费审批/承运商司机/签收补偿）同样只建一次
        ensureStationArchives(tenantId, today);
        // 司机结算单与明细按天补齐，与当天订单是否已达标无关（结算单幂等，明细缺失会自愈）
        List<Long> driverIds = loadDriverIds(tenantId);
        refreshDailySettlement(tenantId, today, driverIds);
        int need = targetCount - existing;
        if (need <= 0) {
            log.info("[演示数据] 当天已有 {} 条，达到目标 {} 条，跳过", existing, targetCount);
            return 0;
        }

        List<Long> orgIds = loadLongIds("SELECT id FROM sys_org WHERE tenant_id = ? AND status = 1 ORDER BY id", new long[0], tenantId);
        List<Long> truckIds = loadLongIds("SELECT id FROM base_truck WHERE tenant_id = ? AND status = 1 ORDER BY id", new long[0], tenantId);
        List<Long> goodsTypeIds = loadLongIds("SELECT id FROM base_goods_type WHERE tenant_id = ? AND status = 1 ORDER BY id", new long[0], tenantId);
        List<Long> carrierIds = loadLongIds("SELECT id FROM base_carrier WHERE tenant_id = ? AND deleted = 0 ORDER BY id", new long[0], tenantId);

        // 同一批数据用当天日期做随机种子，同一天重复生成结果一致，便于复盘
        Random random = new Random(today.toEpochDay());
        // 订单主键同时充当前台展示的"订单号"，沿用现网 6 位可读号段（915008 之后接 92xxxx）
        long startId = nextDemoOrderId();
        List<OrderSeed> orders = new ArrayList<>();
        for (int i = 0; i < need; i++) {
            int seq = existing + i + 1;
            orders.add(buildOrder(tenantId, today, seq, startId + i, random, memberIds, orgIds));
        }

        int created = 0;
        List<Long> transportOrderIds = new ArrayList<>();
        for (OrderSeed order : orders) {
            insertOrder(order);
            insertCargo(tenantId, order, goodsTypeIds, random);
            insertFees(tenantId, order);
            // 已取件之后的状态才有运单
            if (order.status >= 2 && order.status != 12) {
                long transportOrderId = Long.parseLong(snowId(PREFIX_TRANSPORT_ORDER, today, order.seq));
                insertTransportOrder(tenantId, transportOrderId, order);
                transportOrderIds.add(transportOrderId);
            }
            created++;
        }

        // 每 4 单组一个干线运输任务 + 一条司机作业。
        // 分组序号取当天全局序号（第 1~4 单→任务 001，第 5~8 单→任务 002…），
        // 这样"当天先造 20 条、后面再补 1 条"时补出来的任务号不会从 001 重排撞已存在的任务；
        // 同一组被多次补数命中时，任务已存在则跳过，只补订单本身。
        Map<Integer, List<OrderSeed>> taskGroups = new LinkedHashMap<>();
        for (OrderSeed order : orders) {
            taskGroups.computeIfAbsent((order.seq - 1) / 4 + 1, k -> new ArrayList<>()).add(order);
        }
        int createdTasks = 0;
        for (Map.Entry<Integer, List<OrderSeed>> entry : taskGroups.entrySet()) {
            if (orgIds.isEmpty()) {
                log.warn("[演示数据] 无启用机构，跳过运输任务/司机作业演示（不写死机构 ID）");
                break;
            }
            int taskSeq = entry.getKey();
            List<OrderSeed> group = entry.getValue();
            long taskId = Long.parseLong(snowId(PREFIX_TASK, today, taskSeq));
            if (existsById("work_task_transport", taskId)) {
                log.info("[演示数据] 运输任务 {} 当天已存在，跳过", taskId);
                continue;
            }
            insertTask(tenantId, taskId, group, truckIds, carrierIds, orgIds, today, random);
            createdTasks++;
            if (!driverIds.isEmpty()) {
                insertDriverJob(tenantId, taskId, driverIds.get((taskSeq - 1) % driverIds.size()), orgIds, today, random);
            }
        }

        // 异常：每 7 单一条，覆盖 4 种异常类型
        for (int i = 0; i < orders.size(); i += 7) {
            OrderSeed order = orders.get(i);
            insertException(tenantId, order, (i / 7) % 4 + 1, today);
        }

        // 支付：已签收的订单生成支付单
        for (OrderSeed order : orders) {
            if (order.status == 10) {
                insertPayment(tenantId, order, today);
            }
        }

        refreshDailyFreightBill(tenantId, today, memberIds);

        log.info("[演示数据] 新增 {} 条订单，运单 {} 条，任务 {} 个", created, transportOrderIds.size(), createdTasks);
        return created;
    }

    /** 主键是否已存在（补数时避免主键冲突）。 */
    private boolean existsById(String table, long id) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id = ?", Integer.class, id);
        return c != null && c > 0;
    }

    /** 档案类演示数据主键基数（97 开头 13 位，与订单 92 段、雪花 19 位都隔离，不参与按天清理） */
    private static final long ARCHIVE_ID_BASE = 9700000000000L;

    /**
     * 补齐财务与档案类演示数据：报价单、客户价格协议、费率卡、客户授信额度、通知公告。
     *
     * <p>这几张表后台都有对应菜单，但订单造数覆盖不到，页面打开是空白。它们属于长期有效的档案数据：
     * 单号/卡片编号/公告标题固定，主键按固定号段分配，已存在就跳过，只建一次、不随天累积，
     * 也不参与 7 天清理。</p>
     */
    private void ensureBusinessArchives(long tenantId, List<Long> memberIds, LocalDate today) {
        LocalDateTime now = LocalDateTime.now();

        // ---------- 1. 报价单 3 张（1 草稿 / 2 已转协议 / 3 已作废），每张 2 行明细 ----------
        String[] qNos = {"DEMOQ2026001", "DEMOQ2026002", "DEMOQ2026003"};
        int[] qStatus = {1, 2, 3};
        for (int i = 0; i < qNos.length; i++) {
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM oms_quotation WHERE tenant_id = ? AND quotation_no = ?",
                    Integer.class, tenantId, qNos[i]);
            if (exists != null && exists > 0) {
                continue;
            }
            long qid = ARCHIVE_ID_BASE + 100L * (i + 1);
            BigDecimal basePrice = new BigDecimal(80 + i * 30).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal insured = new BigDecimal("15.00");
            try {
                jdbc.update("INSERT INTO oms_quotation (id, tenant_id, quotation_no, member_id, member_name, price_type, "
                                + "price, discount, effective_from, effective_to, total_amount, status, remark, "
                                + "create_by, create_time, update_by, update_time, deleted) "
                                + "VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?, ?, '演示报价单', 0, ?, 0, ?, 0)",
                        qid, tenantId, qNos[i], String.valueOf(memberIdAt(memberIds, i)),
                        memberNameAt(memberIds, i), basePrice, new BigDecimal("0.9500"),
                        today.minusDays(10), today.plusDays(80), basePrice.add(insured), qStatus[i], now, now);
            } catch (DuplicateKeyException e) {
                // 幂等：预检与插入之间的并发/重跑窗口，重复即已存在，跳过且不让整批演示数据回滚
                log.info("[演示数据] 报价单已存在，跳过: quotation_no={}", qNos[i]);
                continue;
            }
            jdbc.update("INSERT INTO oms_quotation_item (id, tenant_id, quotation_id, item_name, fee_type, amount, sort_no, remark, deleted) "
                            + "VALUES (?, ?, ?, '基础运费', 1, ?, 1, '演示明细', 0)",
                    qid + 1, tenantId, qid, basePrice);
            jdbc.update("INSERT INTO oms_quotation_item (id, tenant_id, quotation_id, item_name, fee_type, amount, sort_no, remark, deleted) "
                            + "VALUES (?, ?, ?, '保价费', 2, ?, 2, '演示明细', 0)",
                    qid + 2, tenantId, qid, insured);
        }

        // ---------- 2. 客户价格协议 3 条（按票 / 按吨 / 重量段封顶） ----------
        for (int i = 0; i < 3 && i < memberIds.size(); i++) {
            String memberId = String.valueOf(memberIds.get(i));
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM oms_price_agreement WHERE tenant_id = ? AND member_id = ? AND deleted = 0",
                    Integer.class, tenantId, memberId);
            if (exists != null && exists > 0) {
                continue;
            }
            boolean byTon = i == 1;
            jdbc.update("INSERT INTO oms_price_agreement (id, tenant_id, member_id, weight_min, weight_max, price_type, "
                            + "price, discount, effective_from, status, remark, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, '演示价格协议', 0, ?, 0)",
                    ARCHIVE_ID_BASE + 200L + i, tenantId, memberId,
                    byTon ? new BigDecimal("0.00") : null,
                    byTon ? new BigDecimal("5000.00") : null,
                    byTon ? 2 : 1,
                    byTon ? new BigDecimal("260.00") : new BigDecimal("120.00").add(new BigDecimal(i * 20)),
                    new BigDecimal("0.9000"), today.minusDays(30), now);
        }

        // ---------- 3. 费率卡 2 张（2 已发布 / 1 草稿），每张 3 个重量段 ----------
        String[] cardNos = {"DEMORC001", "DEMORC002"};
        int[] cardStatus = {2, 1};
        String[] cardNames = {"武汉同城标准费率（演示）", "湖北省内城际费率（演示）"};
        for (int i = 0; i < cardNos.length; i++) {
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM oms_rate_card WHERE tenant_id = ? AND card_no = ?",
                    Integer.class, tenantId, cardNos[i]);
            if (exists != null && exists > 0) {
                continue;
            }
            long cardId = ARCHIVE_ID_BASE + 300L + i;
            jdbc.update("INSERT INTO oms_rate_card (id, tenant_id, card_no, card_name, effective_from, status, remark, "
                            + "create_by, create_time, deleted) VALUES (?, ?, ?, ?, ?, ?, '演示费率卡', 0, ?, 0)",
                    cardId, tenantId, cardNos[i], cardNames[i], today.minusDays(30), cardStatus[i], now);
            BigDecimal[][] bands = {
                    {new BigDecimal("0.000"), new BigDecimal("30.000"), new BigDecimal("25.00")},
                    {new BigDecimal("30.001"), new BigDecimal("100.000"), new BigDecimal("45.00")},
                    {new BigDecimal("100.001"), null, new BigDecimal("75.00")}
            };
            for (int j = 0; j < bands.length; j++) {
                jdbc.update("INSERT INTO oms_rate_card_item (id, tenant_id, card_id, item_type, seq, weight_min, weight_max, "
                                + "price_type, price, discount, remark, create_by, create_time, deleted) "
                                + "VALUES (?, ?, ?, 1, ?, ?, ?, 1, ?, ?, '演示重量段', 0, ?, 0)",
                        cardId * 100L + j + 1, tenantId, cardId, j + 1, bands[j][0], bands[j][1], bands[j][2],
                        new BigDecimal("1.0000"), now);
            }
        }

        // ---------- 4. 客户授信额度 3 条（正常 / 正常低额 / 冻结） ----------
        for (int i = 0; i < 3 && i < memberIds.size(); i++) {
            String clientId = String.valueOf(memberIds.get(i));
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM oms_customer_credit_limit WHERE tenant_id = ? AND client_id = ? AND deleted = 0",
                    Integer.class, tenantId, clientId);
            if (exists != null && exists > 0) {
                continue;
            }
            BigDecimal credit = i == 0 ? new BigDecimal("100000.00")
                    : (i == 1 ? new BigDecimal("20000.00") : new BigDecimal("0.00"));
            jdbc.update("INSERT INTO oms_customer_credit_limit (id, tenant_id, client_id, credit_amount, term_days, status, "
                            + "remark, create_by, create_time, deleted) VALUES (?, ?, ?, ?, ?, ?, '演示授信', 0, ?, 0)",
                    ARCHIVE_ID_BASE + 400L + i, tenantId, clientId, credit, i == 1 ? 15 : 30, i == 2 ? 0 : 1, now);
        }

        // ---------- 5. 通知公告 3 条（已发布，覆盖三种等级） ----------
        String[][] notices = {
                {"关于系统升级维护的通知（演示）", "本周日凌晨 2:00-4:00 进行数据库升级，期间后台暂不可用。", "M"},
                {"冬季运价调整公告（演示）", "自下月起湖北省内城际线路基础运价上调 5%，已生效价格协议不受影响。", "H"},
                {"网点作业规范提醒（演示）", "请各网点按规范完成入库扫码与交接签字，异常件当班登记。", "L"}
        };
        for (int i = 0; i < notices.length; i++) {
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_notice WHERE tenant_id = ? AND title = ?",
                    Integer.class, tenantId, notices[i][0]);
            if (exists != null && exists > 0) {
                continue;
            }
            jdbc.update("INSERT INTO sys_notice (id, tenant_id, title, content, type, level, status, target_type, "
                            + "publisher_id, publisher_name, publish_time, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, 1, 1, 1000, '演示管理员', ?, 0, ?, 0)",
                    ARCHIVE_ID_BASE + 500L + i, tenantId, notices[i][0], notices[i][1], i == 2 ? 1 : 2, notices[i][2],
                    now.minusDays(i), now.minusDays(i));
        }
        log.info("[演示数据] 报价单 / 价格协议 / 费率卡 / 客户授信 / 公告 已就绪（已存在的跳过）");
    }

    // ================= 运营类档案数据（承运商对账单 / 付款单 / 人工排线 / 应急处置） =================

    /** 运营类档案主键基数（98 开头 13 位，与 97 档案段、92 订单段、19 位雪花隔离，不参与按天清理） */
    private static final long OPS_ID_BASE = 9800000000000L;

    /**
     * 补齐运营类演示数据：承运商月度对账单 + 差异行、应付付款单、人工排线、应急处置。
     *
     * <p>这些表后台都有菜单（承运商应付 / 承运商对账单 / 应付付款单 / 人工排线 / 应急处置），
     * 但订单造数覆盖不到，页面打开是空白。全部按单号幂等，只建一次。</p>
     */
    private void ensureOperationsArchives(long tenantId, LocalDate today) {
        List<Long> carrierIds = loadLongIds(
                "SELECT id FROM base_carrier WHERE tenant_id = ? AND deleted = 0 AND status = 1 ORDER BY id",
                new long[0], tenantId);
        if (!carrierIds.isEmpty()) {
            ensureCarrierPayables(tenantId, carrierIds, today);
        } else {
            log.warn("[演示数据] 没有可用承运商，跳过承运商应付/付款单演示数据");
        }
        ensureRoutePlans(tenantId, today);
        ensureEmergencyDisposals(tenantId, today);
        log.info("[演示数据] 承运商对账单 / 应付付款单 / 人工排线 / 应急处置 已就绪（已存在的跳过）");
    }

    /** 承运商月度对账单（上月 3 家：已付款/已确认/待确认，本月 3 家：全待确认）+ 差异行 + 付款单 */
    private void ensureCarrierPayables(long tenantId, List<Long> carrierIds, LocalDate today) {
        LocalDateTime now = LocalDateTime.now();
        String[] months = {"2026-11", "2026-12"};
        int seq = 0;
        for (int m = 0; m < months.length; m++) {
            for (int i = 0; i < carrierIds.size() && i < 3; i++) {
                seq++;
                String billNo = "DEMOPB" + months[m].replace("-", "") + String.format("%02d", i + 1);
                Integer exists = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM oms_carrier_payable_bill WHERE tenant_id = ? AND bill_no = ?",
                        Integer.class, tenantId, billNo);
                if (exists != null && exists > 0) {
                    continue;
                }
                long billId = OPS_ID_BASE + seq;
                // 上月：第 1 家已付款、第 2 家已确认、第 3 家待确认；本月：全部待确认
                int status = m == 0 ? (i == 0 ? 2 : (i == 1 ? 1 : 0)) : 0;
                BigDecimal total = new BigDecimal(m == 0 ? 12800 + i * 3200 : 9600 + i * 2600)
                        .setScale(2, java.math.RoundingMode.HALF_UP);
                BigDecimal diffAmount = m == 0 && i == 1 ? new BigDecimal("40.00") : BigDecimal.ZERO;
                jdbc.update("INSERT INTO oms_carrier_payable_bill (id, tenant_id, bill_no, carrier_id, period_month, "
                                + "total_amount, diff_amount, status, confirm_by, confirm_time, remark, create_by, create_time, deleted) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '演示月度对账单', 0, ?, 0)",
                        billId, tenantId, billNo, carrierIds.get(i), months[m], total, diffAmount, status,
                        status >= 1 ? 1000L : null, status >= 1 ? now.minusDays(m == 0 ? 20 : 3) : null, now);

                // 已确认的账单挂 2 条差异（正数补付、负数扣回），对应 diff_amount = +120 - 80
                if (m == 0 && i == 1) {
                    jdbc.update("INSERT INTO oms_carrier_payable_bill_diff (id, tenant_id, bill_id, amount, reason, remark, "
                                    + "create_by, create_time) VALUES (?, ?, ?, ?, 'PRICE_DIFF', '单价口径差异：实际按 0.35 元/吨公里结算', 0, ?)",
                            OPS_ID_BASE + 100 + 1, tenantId, billId, new BigDecimal("120.00"), now);
                    jdbc.update("INSERT INTO oms_carrier_payable_bill_diff (id, tenant_id, bill_id, amount, reason, remark, "
                                    + "create_by, create_time) VALUES (?, ?, ?, ?, 'CLAIM_OPEN', '理赔未结案先扣回', 0, ?)",
                            OPS_ID_BASE + 100 + 2, tenantId, billId, new BigDecimal("-80.00"), now);
                }
                if (m == 0 && i == 0) {
                    jdbc.update("INSERT INTO oms_carrier_payable_bill_diff (id, tenant_id, bill_id, amount, reason, remark, "
                                    + "create_by, create_time) VALUES (?, ?, ?, ?, 'PAYABLE_MISSING', '任务完成后漏触发，事后补录', 0, ?)",
                            OPS_ID_BASE + 100 + 3, tenantId, billId, new BigDecimal("-150.00"), now);
                }
            }
        }

        // 应付付款单：已付款账单 1 张已支付、已确认账单 1 张已批准、本月账单 1 张待审批
        Object[][] payments = {
                {1, "DEMOPP202611001", 2},
                {2, "DEMOPP202611002", 1},
                {4, "DEMOPP202612001", 0}
        };
        for (int k = 0; k < payments.length; k++) {
            int billSeq = (Integer) payments[k][0];
            String paymentNo = (String) payments[k][1];
            int status = (Integer) payments[k][2];
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM oms_payable_payment WHERE tenant_id = ? AND payment_no = ?",
                    Integer.class, tenantId, paymentNo);
            if (exists != null && exists > 0) {
                continue;
            }
            long billId = OPS_ID_BASE + billSeq;
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT carrier_id, total_amount FROM oms_carrier_payable_bill WHERE id = ?", billId);
            if (rows.isEmpty()) {
                continue;
            }
            long carrierId = ((Number) rows.get(0).get("carrier_id")).longValue();
            BigDecimal amount = (BigDecimal) rows.get(0).get("total_amount");
            jdbc.update("INSERT INTO oms_payable_payment (id, tenant_id, payment_no, bill_id, carrier_id, amount, status, "
                            + "apply_by, apply_time, approve_by, approve_time, pay_by, pay_time, pay_voucher, remark, "
                            + "create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, 1000, ?, ?, ?, ?, ?, ?, '演示付款单', 0, ?, 0)",
                    OPS_ID_BASE + 200 + k, tenantId, paymentNo, billId, carrierId, amount, status,
                    now.minusDays(5),
                    status >= 1 ? 1000L : null,
                    status >= 1 ? now.minusDays(4) : null,
                    status >= 2 ? 1000L : null,
                    status >= 2 ? now.minusDays(2) : null,
                    status >= 2 ? "DEMO-PAY-VOUCHER-" + (k + 1) : null,
                    now);
        }
    }

    /** 人工排线：2 个计划（1 已指派 / 1 草稿），各带 3 张当天演示订单 */
    private void ensureRoutePlans(long tenantId, LocalDate today) {
        LocalDateTime now = LocalDateTime.now();
        String[] planNos = {"DEMORP202612001", "DEMORP202612002"};
        int[] planStatus = {2, 1};
        List<Long> orgIds = loadLongIds("SELECT id FROM sys_org WHERE tenant_id = ? AND status = 1 ORDER BY id",
                new long[0], tenantId);
        if (orgIds.isEmpty()) {
            log.warn("[演示数据] 无启用机构，跳过人工排线演示（不写死机构 ID）");
            return;
        }
        List<Long> truckIds = loadLongIds("SELECT id FROM base_truck WHERE tenant_id = ? AND status = 1 ORDER BY id",
                new long[0], tenantId);
        List<Map<String, Object>> orders = jdbc.queryForList(
                "SELECT id, order_no, receiver_name, receiver_address FROM oms_order "
                        + "WHERE tenant_id = ? AND order_no LIKE 'DEMO%' AND deleted = 0 ORDER BY id DESC LIMIT 6",
                tenantId);
        if (orders.size() < 3) {
            return;
        }
        for (int p = 0; p < planNos.length; p++) {
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM disp_route_plan WHERE tenant_id = ? AND plan_no = ?",
                    Integer.class, tenantId, planNos[p]);
            if (exists != null && exists > 0) {
                continue;
            }
            long planId = OPS_ID_BASE + 300 + p;
            long startOrg = orgIds.get(0);
            long endOrg = orgIds.size() > 1 ? orgIds.get(Math.min(1 + p, orgIds.size() - 1)) : startOrg;
            jdbc.update("INSERT INTO disp_route_plan (id, tenant_id, plan_no, start_org_id, end_org_id, status, order_count, "
                            + "total_distance, assign_truck_id, assign_time, remark, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, 3, ?, ?, ?, '演示人工排线', 0, ?, 0)",
                    planId, tenantId, planNos[p], startOrg, endOrg, planStatus[p],
                    new BigDecimal("186.50").add(new BigDecimal(p * 42)), truckIds.isEmpty() ? null : truckIds.get(p % truckIds.size()),
                    planStatus[p] == 2 ? now.minusHours(6) : null, now);
            for (int s = 0; s < 3; s++) {
                Map<String, Object> order = orders.get(p * 3 + s);
                jdbc.update("INSERT INTO disp_route_plan_order (id, tenant_id, plan_id, seq, order_id, order_no, "
                                + "receiver_name, receiver_address, create_time, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
                        OPS_ID_BASE + 3100 + p * 10 + s, tenantId, planId, s + 1,
                        ((Number) order.get("id")).longValue(), (String) order.get("order_no"),
                        (String) order.get("receiver_name"), (String) order.get("receiver_address"), now);
            }
        }
    }

    /** 应急处置：3 条（待处置 / 处置中 / 已闭环），关联当天已有的运输任务与司机作业 */
    private void ensureEmergencyDisposals(long tenantId, LocalDate today) {
        LocalDateTime now = LocalDateTime.now();
        String[][] cases = {
                {"DEMOED202612001", "BREAKDOWN", "0", "G4 京港澳高速 K1234 附近", "右后轮爆胎，车辆无法继续行驶，已联系高速救援", "待处置"},
                {"DEMOED202612002", "CARGO_DAMAGE", "1", "襄阳市樊城区货运站", "卸货发现 2 箱电子配件外箱压塌，内件待清点", "处置中"},
                {"DEMOED202612003", "ACCIDENT", "2", "宜昌市西陵区沿江大道", "轻微追尾，无人员受伤，货物完好", "已闭环"}
        };
        List<Map<String, Object>> tasks = jdbc.queryForList(
                "SELECT t.id AS task_id, t.truck_id, bk.license_plate, j.driver_id "
                        + "FROM work_task_transport t "
                        + "LEFT JOIN work_driver_job j ON j.task_transport_id = t.id "
                        + "LEFT JOIN base_truck bk ON bk.id = t.truck_id "
                        + "WHERE t.tenant_id = ? AND t.deleted = 0 ORDER BY t.id DESC LIMIT 3", tenantId);
        for (int i = 0; i < cases.length; i++) {
            String disposalNo = cases[i][0];
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM oms_emergency_disposal WHERE tenant_id = ? AND disposal_no = ?",
                    Integer.class, tenantId, disposalNo);
            if (exists != null && exists > 0) {
                continue;
            }
            int status = Integer.parseInt(cases[i][2]);
            Map<String, Object> task = tasks.isEmpty() ? null : tasks.get(i % tasks.size());
            jdbc.update("INSERT INTO oms_emergency_disposal (id, tenant_id, disposal_no, transport_task_id, truck_id, "
                            + "truck_plate, driver_id, driver_name, longitude, latitude, location_desc, emergency_type, "
                            + "description, cargo_summary, status, handle_remark, handler_id, handler_name, handle_time, "
                            + "create_by, create_time, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, 0)",
                    OPS_ID_BASE + 400 + i, tenantId, disposalNo,
                    task == null ? null : ((Number) task.get("task_id")).longValue(),
                    task == null ? null : (task.get("truck_id") == null ? null : ((Number) task.get("truck_id")).longValue()),
                    task == null ? null : (String) task.get("license_plate"),
                    task == null ? null : (task.get("driver_id") == null ? null : ((Number) task.get("driver_id")).longValue()),
                    task == null ? null : "演示司机",
                    new BigDecimal("114.30539200").add(new BigDecimal(i).multiply(new BigDecimal("0.12000000"))),
                    new BigDecimal("30.59309900").add(new BigDecimal(i).multiply(new BigDecimal("0.31000000"))),
                    cases[i][3], cases[i][1], cases[i][4],
                    "电子配件 12 件 / 日用百货 8 箱 / 共 1.8 吨", status,
                    status == 2 ? cases[i][5] + "：现场已处理完毕，货物转运至就近网点" : null,
                    status >= 1 ? 1000L : null,
                    status >= 1 ? "演示调度" : null,
                    status == 2 ? now.minusHours(2) : null,
                    now.minusHours(8 - i));
        }
    }

    /** 场站与作业类演示主键基数（99 开头 13 位，按表错开，不参与按天清理） */
    private static final long STATION_ID_BASE = 9900000000000L;

    /**
     * 补齐场站与作业类演示数据：配载方案、到场签到、货物交接单、回单、回单挂账、
     * 运输任务成本、运费审批、承运商司机、签收补偿。
     *
     * <p>场站作业页是按 planId 查签到与交接单的，所以先建演示配载方案再往下挂；
     * 回单 / 任务成本 / 挂账 / 签收补偿挂到演示运输任务、运单、订单上。
     * 全部按主键或单号幂等，只建一次。</p>
     */
    private void ensureStationArchives(long tenantId, LocalDate today) {
        LocalDateTime now = LocalDateTime.now();
        String datePart = today.format(DateTimeFormatter.BASIC_ISO_DATE);

        List<Map<String, Object>> tasks = jdbc.queryForList(
                "SELECT t.id AS task_id, t.truck_id, t.start_org_id, t.end_org_id, t.carrier_id, bk.license_plate, "
                        + "j.id AS job_id, j.driver_id "
                        + "FROM work_task_transport t "
                        + "LEFT JOIN work_driver_job j ON j.task_transport_id = t.id "
                        + "LEFT JOIN base_truck bk ON bk.id = t.truck_id "
                        + "WHERE t.tenant_id = ? AND t.deleted = 0 ORDER BY t.id DESC LIMIT 3", tenantId);
        List<Map<String, Object>> transportOrders = jdbc.queryForList(
                "SELECT id, order_id FROM work_transport_order WHERE tenant_id = ? AND deleted = 0 "
                        + "ORDER BY id DESC LIMIT 3", tenantId);
        List<Map<String, Object>> demoBills = jdbc.queryForList(
                "SELECT id, bill_no, customer_id, total_amount FROM oms_freight_bill "
                        + "WHERE tenant_id = ? AND deleted = 0 AND bill_no LIKE 'DEMOBL%' ORDER BY id LIMIT 3", tenantId);
        List<Long> carrierIds = loadLongIds(
                "SELECT id FROM base_carrier WHERE tenant_id = ? AND deleted = 0 AND status = 1 ORDER BY id",
                new long[0], tenantId);
        // 演示任务上的 truck_id 可能是空，配载方案要一辆真实车辆才能显示车牌
        List<Long> truckIds = loadLongIds(
                "SELECT id FROM base_truck WHERE tenant_id = ? AND deleted = 0 ORDER BY id",
                new long[0], tenantId);
        List<Long> orgIds = loadLongIds(
                "SELECT id FROM sys_org WHERE tenant_id = ? AND status = 1 ORDER BY id",
                new long[0], tenantId);
        // 起止机构优先取任务自带（真实档案）；任务缺失时回落到启用机构；两者都缺则置 null，由下方跳过写入，不写死 ID
        Long startOrgId = tasks.isEmpty()
                ? (orgIds.isEmpty() ? null : orgIds.get(0))
                : (((Number) tasks.get(0).get("start_org_id")).longValue());
        Long endOrgId = tasks.isEmpty()
                ? (orgIds.isEmpty() ? null : orgIds.get(Math.min(1, orgIds.size() - 1)))
                : (((Number) tasks.get(0).get("end_org_id")).longValue());

        // 1. 演示配载方案：001 已封签（可演示签到/交接/发运），002 已确认（待装车）
        int[][] planStates = {{1, 4}, {2, 2}};
        for (int[] ps : planStates) {
            if (startOrgId == null || endOrgId == null) {
                log.warn("[演示数据] 无启用机构，跳过配载方案演示（不写死机构 ID）");
                break;
            }
            long planId = STATION_ID_BASE + 1000000L + ps[0];
            String planNo = "DEMOPL" + datePart + String.format("%03d", ps[0]);
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM work_load_plan WHERE tenant_id = ? AND plan_no = ?",
                    Integer.class, tenantId, planNo);
            if (exists != null && exists > 0) {
                continue;
            }
            Map<String, Object> task = tasks.isEmpty() ? null : tasks.get((ps[0] - 1) % tasks.size());
            Object taskTruckId = task == null ? null : task.get("truck_id");
            Object planTruckId = taskTruckId != null || truckIds.isEmpty()
                    ? taskTruckId : truckIds.get((ps[0] - 1) % truckIds.size());
            jdbc.update("INSERT INTO work_load_plan (id, tenant_id, plan_no, truck_id, driver_id, start_org_id, end_org_id, "
                            + "status, source, weight_safety_factor, volume_fill_factor, planned_quantity, planned_weight, "
                            + "planned_volume, loaded_quantity, loaded_weight, loaded_volume, unloaded_quantity, "
                            + "weight_utilization, volume_utilization, loading_status, dock_code, seal_no, "
                            + "plan_departure_time, carrier_id, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, 0.900, 0.850, 12, 4800.000, 12.0000, 12, 4800.000, "
                            + "12.0000, 0, 92.30, 88.10, 3, ?, ?, ?, ?, 0, ?, 0)",
                    planId, tenantId, planNo,
                    planTruckId,
                    task == null ? null : task.get("driver_id"),
                    startOrgId, endOrgId, ps[1],
                    ps[0] == 1 ? "D02月台" : "D05月台",
                    ps[1] == 4 ? "DEMOSEAL" + datePart + "01" : null,
                    now.plusHours(2),
                    task == null ? null : task.get("carrier_id"),
                    now.minusHours(3));
        }

        // 2. 到场签到：已封签方案一条
        long sealedPlanId = STATION_ID_BASE + 1000001L;
        long checkinId = STATION_ID_BASE + 2000001L;
        if (!existsById("work_station_checkin", checkinId) && !tasks.isEmpty()) {
            jdbc.update("INSERT INTO work_station_checkin (id, tenant_id, plan_id, task_transport_id, truck_id, "
                            + "checkin_time, checkin_by, dock_code, remark, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, 1000, ?, '车辆已到场，月台已分配，开始装车', 0, ?, 0)",
                    checkinId, tenantId, sealedPlanId,
                    tasks.get(0).get("task_id"), truckIds.isEmpty() ? null : truckIds.get(0),
                    now.minusHours(2).minusMinutes(35), "D02月台", now.minusHours(2).minusMinutes(35));
        }

        // 3. 货物交接单：001 双方已确认、002 待交接
        long[] handoverPlans = {sealedPlanId, STATION_ID_BASE + 1000002L};
        int[] handoverStatuses = {2, 1};
        for (int i = 0; i < handoverPlans.length; i++) {
            if (startOrgId == null || endOrgId == null) {
                log.warn("[演示数据] 无启用机构，跳过交接单演示（不写死机构 ID）");
                break;
            }
            long handoverId = STATION_ID_BASE + 3000000L + (i + 1);
            if (existsById("work_handover_order", handoverId)) {
                continue;
            }
            Map<String, Object> task = tasks.isEmpty() ? null : tasks.get(Math.min(i, tasks.size() - 1));
            boolean confirmed = handoverStatuses[i] == 2;
            jdbc.update("INSERT INTO work_handover_order (id, tenant_id, handover_no, plan_id, task_transport_id, status, "
                            + "from_org_id, from_user_id, from_sign_img, from_confirm_time, to_org_id, to_user_id, "
                            + "to_sign_img, to_confirm_time, damaged_quantity, damage_remark, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, 1000, ?, ?, ?, 1001, ?, ?, ?, ?, 0, ?, 0)",
                    handoverId, tenantId, "DEMOHO" + datePart + String.format("%03d", i + 1),
                    handoverPlans[i], task == null ? null : task.get("task_id"), handoverStatuses[i],
                    startOrgId, null,
                    confirmed ? now.minusHours(2).minusMinutes(20) : null,
                    endOrgId, null,
                    confirmed ? now.minusHours(2).minusMinutes(18) : null,
                    confirmed ? 0 : null,
                    confirmed ? "件数清点一致，外包装完好" : null,
                    now.minusHours(2).minusMinutes(40));
        }

        // 4. 回单：已传 / 已归档 / 已核销各一条，来源覆盖 POD / 司机凭证 / 管理端补传
        int[][] receipts = {{1, 2, 1}, {2, 3, 2}, {3, 4, 3}};
        for (int[] r : receipts) {
            long receiptId = STATION_ID_BASE + 4000000L + r[0];
            if (existsById("work_receipt", receiptId) || tasks.isEmpty()) {
                continue;
            }
            Map<String, Object> task = tasks.get((r[0] - 1) % tasks.size());
            Map<String, Object> to = transportOrders.isEmpty() ? null : transportOrders.get((r[0] - 1) % transportOrders.size());
            jdbc.update("INSERT INTO work_receipt (id, tenant_id, task_transport_id, transport_order_id, order_id, source, "
                            + "file_url, state, upload_by, upload_time, archive_by, archive_time, verify_by, verify_time, "
                            + "remark, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, '/images/preview/pc-03.png', ?, 1000, ?, ?, ?, ?, ?, '演示回单（示例凭证图，file_url 非空约束必须给值）', 0, ?, 0)",
                    receiptId, tenantId, task.get("task_id"),
                    to == null ? null : to.get("id"),
                    to == null ? null : to.get("order_id"),
                    r[2], r[1],
                    now.minusHours(6 - r[0]),
                    r[1] >= 3 ? 1000L : null,
                    r[1] >= 3 ? now.minusHours(5) : null,
                    r[1] >= 4 ? 1000L : null,
                    r[1] >= 4 ? now.minusHours(4) : null,
                    now.minusHours(6 - r[0]));
        }

        // 5. 回单缺失挂账：一条阻断结算待补传、一条已核销
        Object[][] suspenses = {
                {1, 1, 1, "缺回单，结算已阻断，等待补传"},
                {2, 3, 0, "管理端已补传并核销，结算解除阻断"}
        };
        for (Object[] s : suspenses) {
            int seq = (Integer) s[0];
            int status = (Integer) s[1];
            int blocked = (Integer) s[2];
            long suspenseId = STATION_ID_BASE + 5000000L + seq;
            if (existsById("oms_receipt_suspense", suspenseId) || transportOrders.isEmpty()) {
                continue;
            }
            Map<String, Object> to = transportOrders.get((seq - 1) % transportOrders.size());
            jdbc.update("INSERT INTO oms_receipt_suspense (id, tenant_id, order_id, transport_task_id, reason, status, "
                            + "file_url, settle_blocked, register_by, register_time, handle_by, handle_time, remark, "
                            + "create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, 'RECEIPT_MISSING', ?, ?, ?, 1000, ?, ?, ?, ?, 0, ?, 0)",
                    suspenseId, tenantId, to.get("order_id"),
                    tasks.isEmpty() ? null : tasks.get(0).get("task_id"),
                    status,
                    null,
                    blocked,
                    now.minusDays(1),
                    status >= 3 ? 1000L : null,
                    status >= 3 ? now.minusHours(3) : null,
                    (String) s[3],
                    now.minusDays(1));
        }

        // 6. 运输任务成本：油费 / 过路费 / 维修费
        Object[][] costs = {
                {1, "FUEL", "860.00", "柴油 180 升，加满出发"},
                {2, "TOLL", "235.50", "高速通行费"},
                {3, "REPAIR", "480.00", "更换右后轮胎一条"}
        };
        for (Object[] c : costs) {
            int seq = (Integer) c[0];
            long costId = STATION_ID_BASE + 6000000L + seq;
            if (existsById("work_task_cost", costId) || tasks.isEmpty()) {
                continue;
            }
            Map<String, Object> task = tasks.get((seq - 1) % tasks.size());
            jdbc.update("INSERT INTO work_task_cost (id, tenant_id, task_transport_id, truck_id, driver_id, cost_type, "
                            + "amount, occur_time, voucher, operator, remark, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, '演示司机', ?, 0, ?, 0)",
                    costId, tenantId, task.get("task_id"),
                    task.get("truck_id") != null ? task.get("truck_id") : (truckIds.isEmpty() ? null : truckIds.get(0)),
                    task.get("driver_id"),
                    c[1], new BigDecimal((String) c[2]), now.minusHours(5 - seq),
                    null,
                    c[3], now.minusHours(5 - seq));
        }

        // 7. 客户运费审批：待审批 / 已通过 / 已驳回（驳回理由走白名单 AMOUNT_ERROR）
        // 每行：序号、状态、审批意见、驳回理由（白名单枚举名）、申请说明
        Object[][] approvals = {
                {1, 0, null, null, "本月账单申请结算，附对账明细"},
                {2, 1, "金额核对无误，同意付款", null, "月度账单提交审批"},
                {3, 2, "账单金额与报价单不符，请财务重算后再提交", "AMOUNT_ERROR", "月度账单提交审批"}
        };
        for (Object[] a : approvals) {
            int seq = (Integer) a[0];
            int status = (Integer) a[1];
            long approvalId = STATION_ID_BASE + 7000000L + seq;
            if (existsById("oms_freight_approval", approvalId) || demoBills.isEmpty()) {
                continue;
            }
            Map<String, Object> bill = demoBills.get((seq - 1) % demoBills.size());
            long billId = ((Number) bill.get("id")).longValue();
            // pending_bill_id 是库里的生成列（由 status + bill_id 推导），不能显式写入
            jdbc.update("INSERT INTO oms_freight_approval (id, tenant_id, bill_id, bill_no, customer_id, apply_amount, "
                            + "status, apply_note, apply_by, apply_time, audit_by, audit_time, audit_note, reject_reason, "
                            + "create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1000, ?, ?, ?, ?, ?, 0, ?, 0)",
                    approvalId, tenantId, billId, bill.get("bill_no"), bill.get("customer_id"),
                    bill.get("total_amount"), status, a[4],
                    now.minusDays(2),
                    status == 0 ? null : 1000L,
                    status == 0 ? null : now.minusDays(1),
                    a[2],
                    a[3],
                    now.minusDays(2));
        }

        // 8. 承运商司机档案：每家承运商 2 名
        for (int i = 0; i < carrierIds.size(); i++) {
            for (int k = 0; k < 2; k++) {
                long driverRowId = STATION_ID_BASE + 8000000L + i * 10L + k;
                if (existsById("base_carrier_driver", driverRowId)) {
                    continue;
                }
                jdbc.update("INSERT INTO base_carrier_driver (id, tenant_id, carrier_id, name, phone, license_no, "
                                + "status, create_by, create_time, deleted) VALUES (?, ?, ?, ?, ?, ?, 1, 0, ?, 0)",
                        driverRowId, tenantId, carrierIds.get(i),
                        "承运司机" + String.format("%02d", i + 1) + (k == 0 ? "A" : "B"),
                        "139" + String.format("%08d", 10000000 + i * 10 + k),
                        "4201" + String.format("%015d", i * 10L + k + 1),
                        now.minusDays(30));
            }
        }

        // 9. 妥投补偿：一条重试中待处理、一条已成功
        Object[][] compensations = {
                {1, 0, 1, 1, "oms 状态回写超时，等待下一轮重试"},
                {2, 1, 3, 0, null}
        };
        for (Object[] c : compensations) {
            int seq = (Integer) c[0];
            long compId = STATION_ID_BASE + 9000000L + seq;
            if (existsById("work_sign_compensation", compId) || transportOrders.isEmpty() || tasks.isEmpty()) {
                continue;
            }
            Map<String, Object> to = transportOrders.get((seq - 1) % transportOrders.size());
            int status = (Integer) c[1];
            jdbc.update("INSERT INTO work_sign_compensation (id, tenant_id, request_no, order_id, transport_order_id, "
                            + "task_id, signed, sign_pictures, sign_signature, sign_remark, sign_lng, sign_lat, sign_time, "
                            + "courier_id, status, step, retry_count, next_retry_time, error_msg, create_time, update_time, "
                            + "finish_time) "
                            + "VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, '本人签收', '114.305392', '30.593099', ?, '1001', ?, ?, ?, ?, ?, ?, ?, ?)",
                    compId, tenantId, "DEMOSIGNC" + datePart + String.format("%03d", seq),
                    String.valueOf(to.get("order_id")),
                    ((Number) to.get("id")).longValue(),
                    ((Number) tasks.get(0).get("task_id")).longValue(),
                    null,
                    null,
                    now.minusHours(3),
                    status,
                    (Integer) c[2],
                    (Integer) c[3],
                    status == 0 ? now.plusMinutes(5) : null,
                    c[4],
                    now.minusHours(3),
                    now.minusHours(3).plusMinutes(1),
                    status == 1 ? now.minusHours(3).plusMinutes(1) : null);
        }

        log.info("[演示数据] 配载方案 / 到场签到 / 交接单 / 回单 / 回单挂账 / 任务成本 / 运费审批 / 承运商司机 / 签收补偿 已就绪（已存在的跳过）");
    }

    private long memberIdAt(List<Long> memberIds, int i) {
        return memberIds.isEmpty() ? 8620260101001L : memberIds.get(i % memberIds.size());
    }

    private String memberNameAt(List<Long> memberIds, int i) {
        int idx = memberIds.isEmpty() ? 0 : i % memberIds.size();
        return "DEMO客户" + String.format("%02d", idx + 1);
    }

    /**
     * 清理 keepDays 天之前生成的演示数据。
     *
     * <p>判定只靠主键/单号里的日期号段，绝不按 create_time 等业务时间删，避免误伤真实数据：
     * 演示主键 = 前缀(2 位) + yyyyMMdd(8 位) + 序号，长度固定（任务/运单/订单 13 位、货物/费用 12 位、
     * 异常/支付 10 位）；真实数据是 19 位雪花 ID 或 6 位现网号段，长度对不上，不会被命中。</p>
     *
     * @param tenantId 租户 ID
     * @param keepDays 保留天数，小于等于 0 时不做清理
     * @return 删除的总行数
     */
    private int cleanup(long tenantId, int keepDays) {
        if (keepDays <= 0) {
            return 0;
        }
        String limit = LocalDate.now().minusDays(keepDays).format(DateTimeFormatter.BASIC_ISO_DATE);
        int total = 0;
        // 先子表、后主表，避免留下悬挂引用
        total += jdbc.update("DELETE FROM work_driver_job WHERE tenant_id = ? AND CHAR_LENGTH(CAST(id AS CHAR)) = 13 "
                + "AND CAST(id AS CHAR) LIKE '91%' AND CAST(id AS CHAR) < ?", tenantId, PREFIX_DRIVER_JOB + limit);
        total += jdbc.update("DELETE FROM work_task_transport WHERE tenant_id = ? AND CHAR_LENGTH(CAST(id AS CHAR)) = 13 "
                + "AND CAST(id AS CHAR) LIKE '92%' AND CAST(id AS CHAR) < ?", tenantId, PREFIX_TASK + limit);
        total += jdbc.update("DELETE FROM work_transport_order WHERE tenant_id = ? AND CHAR_LENGTH(CAST(id AS CHAR)) = 13 "
                + "AND CAST(id AS CHAR) LIKE '93%' AND CAST(id AS CHAR) < ?", tenantId, PREFIX_TRANSPORT_ORDER + limit);
        total += jdbc.update("DELETE FROM oms_order_cargo WHERE tenant_id = ? AND CHAR_LENGTH(CAST(id AS CHAR)) = 12 "
                + "AND CAST(id AS CHAR) LIKE '95%' AND CAST(id AS CHAR) < ?", tenantId, PREFIX_CARGO + limit);
        total += jdbc.update("DELETE FROM oms_order_fee WHERE tenant_id = ? AND CHAR_LENGTH(CAST(id AS CHAR)) = 12 "
                + "AND CAST(id AS CHAR) LIKE '94%' AND CAST(id AS CHAR) < ?", tenantId, PREFIX_FEE + limit);
        total += jdbc.update("DELETE FROM oms_order_exception WHERE tenant_id = ? AND CHAR_LENGTH(CAST(id AS CHAR)) = 10 "
                + "AND CAST(id AS CHAR) LIKE '90%' AND CAST(id AS CHAR) < ?", tenantId, PREFIX_EXCEPTION + limit);
        total += jdbc.update("DELETE FROM payment_order WHERE tenant_id = ? AND CHAR_LENGTH(CAST(id AS CHAR)) = 10 "
                + "AND CAST(id AS CHAR) LIKE '89%' AND CAST(id AS CHAR) < ?", tenantId, PREFIX_PAYMENT + limit);
        total += jdbc.update("DELETE FROM work_driver_settlement_detail WHERE tenant_id = ? "
                + "AND CHAR_LENGTH(CAST(id AS CHAR)) = 15 AND CAST(id AS CHAR) LIKE '88%' "
                + "AND CAST(id AS CHAR) < ?", tenantId, PREFIX_SETTLEMENT + limit);
        total += jdbc.update("DELETE FROM work_driver_settlement WHERE tenant_id = ? AND settle_no LIKE 'DEMOJS%' "
                + "AND settle_no < ?", tenantId, "DEMOJS" + limit);
        total += jdbc.update("DELETE FROM oms_freight_bill WHERE tenant_id = ? AND bill_no LIKE 'DEMOBL%' "
                + "AND bill_no < ?", tenantId, "DEMOBL" + limit);
        total += jdbc.update("DELETE FROM oms_order WHERE tenant_id = ? AND order_no LIKE 'DEMO%' "
                + "AND order_no < ?", tenantId, "DEMO" + limit);
        if (total > 0) {
            log.info("[演示数据] 已清理 {} 天前（早于 {}）的演示数据，共 {} 行", keepDays, limit, total);
        }
        return total;
    }

    private int countOrders(long tenantId, String pattern) {
        Integer c = jdbc.queryForObject(
                "SELECT COUNT(*) FROM oms_order WHERE tenant_id = ? AND order_no LIKE ? AND deleted = 0",
                Integer.class, tenantId, pattern);
        return c == null ? 0 : c;
    }

    /**
     * 确保演示客户存在，返回客户 ID 列表（已存在的跳过）。
     */
    private List<Long> ensureDemoMembers(long tenantId, LocalDate today) {
        List<Long> ids = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (int i = 1; i <= DEMO_MEMBER_COUNT; i++) {
            long id = DEMO_MEMBER_BASE + i;
            ids.add(id);
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM member_info WHERE id = ?", Integer.class, id);
            if (exists != null && exists > 0) {
                continue;
            }
            jdbc.update("INSERT INTO member_info (id, tenant_id, phone, nickname, id_card_verify, status, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, 0, 1, 0, ?, 0)",
                    id, tenantId, String.format("1390000%04d", i), "DEMO客户" + String.format("%02d", i), now);
        }
        return ids;
    }

    /**
     * 演示订单主键取 92xxxx 号段内当前最大值 +1，避免与雪花 ID、现网 915xxx 号段冲突。
     */
    private long nextDemoOrderId() {
        Long max = jdbc.queryForObject(
                "SELECT COALESCE(MAX(id), 920000) FROM oms_order WHERE id BETWEEN 920000 AND 929999", Long.class);
        return max == null ? 920001L : max + 1;
    }

    private OrderSeed buildOrder(long tenantId, LocalDate today, int seq, long id, Random random,
                                 List<Long> memberIds, List<Long> orgIds) {
        OrderSeed o = new OrderSeed();
        o.seq = seq;
        o.tenantId = tenantId;
        o.id = id;
        o.orderNo = "DEMO" + today.format(DateTimeFormatter.BASIC_ISO_DATE) + String.format("%03d", seq);
        // 状态按比例分布：已签收 30%、待派送 20%、运输中 10%、网点入库 20%、待取件 10%、已取消 10%
        int mod = seq % 10;
        if (mod <= 2) {
            o.status = 10;
        } else if (mod <= 4) {
            o.status = 8;
        } else if (mod == 5) {
            o.status = 6;
        } else if (mod <= 7) {
            o.status = 4;
        } else if (mod == 8) {
            o.status = 1;
        } else {
            o.status = 12;
        }
        o.memberId = memberIds.isEmpty() ? null : memberIds.get((seq - 1) % memberIds.size());
        // oms_order.current_org_id/pickup_org_id 可空；无启用机构时置 null，不写死 ID
        o.orgId = orgIds.isEmpty() ? null : orgIds.get((seq - 1) % orgIds.size());
        String[] city = RECEIVER_CITIES[(seq - 1) % RECEIVER_CITIES.length];
        o.senderName = "T7发件" + cnNum(seq) + "·" + String.format("139%08d", 9000 + seq);
        o.senderPhone = String.format("139%08d", 9000 + seq);
        o.senderAddress = "武汉市武昌区中南路" + (100 + seq) + "号";
        o.receiverName = "T7收件" + cnNum(seq + 20) + "·" + String.format("139%08d", 9500 + seq);
        o.receiverPhone = String.format("139%08d", 9500 + seq);
        o.receiverAddress = city[0] + city[1] + "解放大道" + (200 + seq) + "号";
        o.amount = BigDecimal.valueOf(50 + random.nextInt(750) + random.nextInt(100) / 100.0)
                .setScale(2, java.math.RoundingMode.HALF_UP);
        o.distance = BigDecimal.valueOf(120 + random.nextInt(880));
        o.createTime = today.atTime(8, 0).plusMinutes(seq * 7L);
        return o;
    }

    private void insertOrder(OrderSeed o) {
        jdbc.update("INSERT INTO oms_order (id, tenant_id, order_no, order_type, pickup_type, status, member_id, "
                        + "sender_name, sender_phone, sender_address, receiver_name, receiver_phone, receiver_address, "
                        + "current_org_id, payment_method, delivery_mode, pickup_org_id, payment_status, amount, distance, "
                        + "create_by, create_time, update_by, update_time, deleted) "
                        + "VALUES (?, ?, ?, 2, 2, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 2, ?, ?, ?, ?, 0, ?, 0, ?, 0)",
                o.id, o.tenantId, o.orderNo, o.status, o.memberId,
                o.senderName, o.senderPhone, o.senderAddress, o.receiverName, o.receiverPhone, o.receiverAddress,
                o.orgId, o.orgId, o.status == 10 ? 2 : 1, o.amount, o.distance,
                o.createTime, o.createTime);
    }

    private void insertCargo(long tenantId, OrderSeed o, List<Long> goodsTypeIds, Random random) {
        int lines = 1 + random.nextInt(2);
        for (int i = 0; i < lines; i++) {
            long id = Long.parseLong(PREFIX_CARGO + o.orderNo.substring(4) + String.format("%02d", i + 1));
            Long goodsTypeId = goodsTypeIds.isEmpty() ? null : goodsTypeIds.get(random.nextInt(goodsTypeIds.size()));
            String name = GOODS_NAMES[random.nextInt(GOODS_NAMES.length)];
            int qty = 1 + random.nextInt(20);
            BigDecimal weight = BigDecimal.valueOf(0.5 + random.nextInt(20) / 2.0).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal volume = BigDecimal.valueOf(0.1 + random.nextInt(10) / 10.0).setScale(2, java.math.RoundingMode.HALF_UP);
            jdbc.update("INSERT INTO oms_order_cargo (id, tenant_id, order_id, goods_type_id, name, unit, quantity, "
                            + "volume, weight, total_volume, total_weight, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
                    id, tenantId, o.id, goodsTypeId, name, CARGO_UNITS[random.nextInt(CARGO_UNITS.length)], qty,
                    volume, weight, volume.multiply(BigDecimal.valueOf(qty)), weight.multiply(BigDecimal.valueOf(qty)),
                    o.createTime);
        }
    }

    private void insertFees(long tenantId, OrderSeed o) {
        BigDecimal freight = o.amount.multiply(new BigDecimal("0.8")).setScale(2, java.math.RoundingMode.HALF_UP);
        BigDecimal delivery = o.amount.subtract(freight);
        String base = o.orderNo.substring(4) + "01";
        jdbc.update("INSERT INTO oms_order_fee (id, tenant_id, order_id, fee_code, fee_name, amount, source, create_time) "
                        + "VALUES (?, ?, ?, 'FREIGHT', '运费', ?, 1, ?)",
                Long.parseLong(PREFIX_FEE + base), tenantId, o.orderNo, freight, o.createTime);
        jdbc.update("INSERT INTO oms_order_fee (id, tenant_id, order_id, fee_code, fee_name, amount, source, create_time) "
                        + "VALUES (?, ?, ?, 'DELIVERY', '送货上门费', ?, 1, ?)",
                Long.parseLong(PREFIX_FEE + o.orderNo.substring(4) + "02"), tenantId, o.orderNo, delivery, o.createTime);
    }

    private void insertTransportOrder(long tenantId, long id, OrderSeed o) {
        jdbc.update("INSERT INTO work_transport_order (id, tenant_id, order_id, status, scheduling_status, create_time, deleted) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 0)",
                id, tenantId, o.id, o.status, o.status >= 6 ? 2 : 1, o.createTime);
    }

    private void insertTask(long tenantId, long taskId, List<OrderSeed> group, List<Long> truckIds, List<Long> carrierIds,
                            List<Long> orgIds, LocalDate today, Random random) {
        OrderSeed first = group.get(0);
        // 调用方已保证 orgIds 非空（无启用机构时整组任务跳过），这里直接取真实机构
        long startOrg = orgIds.get(0);
        long endOrg = orgIds.size() > 1 ? orgIds.get(1 + (int) (taskId % (orgIds.size() - 1))) : startOrg;
        Long truckId = truckIds.isEmpty() ? null : truckIds.get(random.nextInt(truckIds.size()));
        Long carrierId = carrierIds.isEmpty() ? null : carrierIds.get(random.nextInt(carrierIds.size()));
        LocalDateTime depart = today.atTime(9, 0).plusHours(random.nextInt(8));
        jdbc.update("INSERT INTO work_task_transport (id, tenant_id, carrier_id, start_org_id, end_org_id, status, "
                        + "assigned_status, loading_status, planned_quantity, planned_weight, planned_volume, truck_id, "
                        + "plan_departure_time, plan_arrival_time, create_time, deleted) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 1, 1, ?, ?, ?, ?, ?, ?, ?, 0)",
                taskId, tenantId, carrierId, startOrg, endOrg,
                first.status >= 10 ? 4 : (first.status >= 6 ? 3 : 2),
                group.size(), group.size() * 2, group.size() * 0.5, truckId,
                depart, depart.plusHours(6), first.createTime);
    }

    private void insertDriverJob(long tenantId, long taskId, Long driverId, List<Long> orgIds,
                                 LocalDate today, Random random) {
        // 与 insertTask 同口径：orgIds 非空由调用方保证
        long startOrg = orgIds.get(0);
        long endOrg = orgIds.size() > 1 ? orgIds.get(1) : startOrg;
        LocalDateTime depart = today.atTime(9, 0).plusHours(random.nextInt(8));
        jdbc.update("INSERT INTO work_driver_job (id, tenant_id, driver_id, task_transport_id, start_org_id, end_org_id, "
                        + "status, plan_departure_time, plan_arrival_time, create_time, deleted) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 2, ?, ?, ?, 0)",
                Long.parseLong(PREFIX_DRIVER_JOB + String.valueOf(taskId).substring(2)),
                tenantId, driverId, taskId, startOrg, endOrg, depart, depart.plusHours(6), depart);
    }

    private void insertException(long tenantId, OrderSeed o, int type, LocalDate today) {
        jdbc.update("INSERT INTO oms_order_exception (id, tenant_id, order_id, exception_type, description, "
                        + "handle_status, create_time, deleted) "
                        + "VALUES (?, ?, ?, ?, ?, 1, ?, 0)",
                Long.parseLong(PREFIX_EXCEPTION + o.orderNo.substring(4)),
                tenantId, o.id, type, exceptionDesc(type) + "（演示数据）", o.createTime.plusHours(2));
    }

    private void insertPayment(long tenantId, OrderSeed o, LocalDate today) {
        jdbc.update("INSERT INTO payment_order (id, tenant_id, order_id, pay_no, pay_channel, amount, status, pay_time, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, 'WECHAT', ?, 2, ?, ?, ?)",
                PREFIX_PAYMENT + o.orderNo.substring(4), tenantId, o.id, "DEMOPAY" + o.orderNo.substring(4),
                o.amount, o.createTime.plusHours(1), o.createTime.plusHours(1), o.createTime.plusHours(1));
    }

    /**
     * 当天司机结算：按司机汇总当天任务数，已有当天记录则跳过。
     */
    private void refreshDailySettlement(long tenantId, LocalDate today, List<Long> driverIds) {
        String datePart = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        for (int i = 0; i < driverIds.size(); i++) {
            long driverId = driverIds.get(i);
            String settleNo = "DEMOJS" + datePart + (i + 1);
            long settleId = Long.parseLong(PREFIX_SETTLEMENT + datePart + String.format("%03d", i + 1));
            Integer trips = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM work_driver_job WHERE tenant_id = ? AND driver_id = ? AND DATE(create_time) = ?",
                    Integer.class, tenantId, driverId, today);
            int tripCount = trips == null ? 0 : trips;
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM work_driver_settlement WHERE tenant_id = ? AND settle_no = ?",
                    Integer.class, tenantId, settleNo);
            if (exists != null && exists > 0) {
                // 结算单已在：明细可能是只建了主单的旧数据，缺就补一次
                Integer details = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM work_driver_settlement_detail WHERE tenant_id = ? AND settlement_id = ?",
                        Integer.class, tenantId, settleId);
                if ((details == null || details == 0) && tripCount > 0) {
                    insertSettlementDetails(tenantId, settleId, driverId, today, tripCount);
                }
                continue;
            }
            if (tripCount == 0) {
                continue;
            }
            BigDecimal baseWage = new BigDecimal("120.00");
            BigDecimal tripFee = new BigDecimal("35.00").multiply(BigDecimal.valueOf(tripCount));
            BigDecimal allowance = new BigDecimal("20.00");
            BigDecimal deduction = BigDecimal.ZERO;
            BigDecimal total = baseWage.add(tripFee).add(allowance).subtract(deduction);
            jdbc.update("INSERT INTO work_driver_settlement (id, tenant_id, settle_no, driver_id, period_start, period_end, "
                            + "trip_count, base_wage, trip_fee, allowance, deduction, total_amount, status, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, 0)",
                    settleId,
                    tenantId, settleNo, driverId, today, today, tripCount, baseWage, tripFee, allowance, deduction, total,
                    LocalDateTime.now());
            insertSettlementDetails(tenantId, settleId, driverId, today, tripCount);
        }
    }

    /**
     * 补司机结算明细：按当天该司机的司机作业逐条落，金额合计等于结算单的行程补贴。
     *
     * <p>明细主键 = 结算单主键 × 100 + 序号（15 位，仍在 88 段内），随结算单一同按天清理。</p>
     */
    private void insertSettlementDetails(long tenantId, long settleId, long driverId, LocalDate today, int tripCount) {
        List<Map<String, Object>> jobs = jdbc.queryForList(
                "SELECT id, task_transport_id FROM work_driver_job WHERE tenant_id = ? AND driver_id = ? "
                        + "AND DATE(create_time) = ? ORDER BY id", tenantId, driverId, today);
        if (jobs.isEmpty() || tripCount <= 0) {
            return;
        }
        BigDecimal perTrip = new BigDecimal("35.00");
        int rows = Math.min(tripCount, jobs.size());
        LocalDateTime now = LocalDateTime.now();
        for (int j = 0; j < rows; j++) {
            Map<String, Object> job = jobs.get(j);
            jdbc.update("INSERT INTO work_driver_settlement_detail (id, tenant_id, settlement_id, task_transport_id, "
                            + "driver_job_id, amount, remark, create_by, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, ?, ?, '演示结算明细', 0, ?, 0)",
                    settleId * 100L + j + 1, tenantId, settleId,
                    ((Number) job.get("task_transport_id")).longValue(),
                    ((Number) job.get("id")).longValue(), perTrip, now);
        }
    }

    /**
     * 当天客户账单：按客户汇总当天 DEMO 订单金额，已有当天记录则跳过。
     */
    private void refreshDailyFreightBill(long tenantId, LocalDate today, List<Long> memberIds) {
        String datePart = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        for (int i = 0; i < memberIds.size(); i++) {
            long memberId = memberIds.get(i);
            String billNo = "DEMOBL" + datePart + String.format("%03d", i + 1);
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM oms_freight_bill WHERE tenant_id = ? AND bill_no = ?",
                    Integer.class, tenantId, billNo);
            if (exists != null && exists > 0) {
                continue;
            }
            List<java.util.Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT COUNT(*) AS cnt, COALESCE(SUM(amount), 0) AS total FROM oms_order "
                            + "WHERE tenant_id = ? AND member_id = ? AND order_no LIKE ? AND deleted = 0",
                    tenantId, memberId, "DEMO" + datePart + "%");
            if (rows.isEmpty()) {
                continue;
            }
            Number cnt = (Number) rows.get(0).get("cnt");
            BigDecimal total = new BigDecimal(String.valueOf(rows.get(0).get("total")));
            if (cnt == null || cnt.intValue() == 0) {
                continue;
            }
            jdbc.update("INSERT INTO oms_freight_bill (id, tenant_id, bill_no, customer_id, bill_type, counterparty, "
                            + "period_start, period_end, due_date, order_count, total_amount, freight_amount, status, create_time, deleted) "
                            + "VALUES (?, ?, ?, ?, 'MONTHLY', ?, ?, ?, ?, ?, ?, ?, 1, ?, 0)",
                    Long.parseLong(PREFIX_FREIGHT_BILL + datePart + String.format("%03d", i + 1)),
                    tenantId, billNo, String.valueOf(memberId), "DEMO客户" + String.format("%02d", i + 1),
                    today, today, today.plusDays(30), cnt.intValue(), total,
                    total.multiply(new BigDecimal("0.8")).setScale(2, java.math.RoundingMode.HALF_UP),
                    LocalDateTime.now());
        }
    }

    private List<Long> loadLongIds(String sql, long[] fallback, Object... args) {
        List<Long> ids = new ArrayList<>();
        try {
            ids.addAll(jdbc.queryForList(sql, Long.class, args));
        } catch (Exception e) {
            log.warn("[演示数据] 查询基础档案失败，使用兜底号段: {}", e.getMessage());
        }
        if (ids.isEmpty()) {
            for (long f : fallback) {
                ids.add(f);
            }
        }
        return ids;
    }

    private List<Long> loadDriverIds(long tenantId) {
        List<Long> ids = new ArrayList<>();
        try {
            ids.addAll(jdbc.queryForList(
                    "SELECT id FROM base_truck_driver WHERE tenant_id = ? AND deleted = 0 ORDER BY id", Long.class, tenantId));
        } catch (Exception e) {
            log.warn("[演示数据] 查询司机失败: {}", e.getMessage());
        }
        return ids;
    }

    private static String snowId(String prefix, LocalDate day, int seq) {
        return prefix + day.format(DateTimeFormatter.BASIC_ISO_DATE) + String.format("%03d", seq);
    }

    private static String exceptionDesc(int type) {
        switch (type) {
            case 1:
                return "快件滞留网点超过 24 小时";
            case 2:
                return "外包装破损，内件待核实";
            case 3:
                return "收件人拒收，需退回发件网点";
            default:
                return "地址不详，联系不上收件人";
        }
    }

    private static String cnNum(int n) {
        String[] digits = {"零", "一", "二", "三", "四", "五", "六", "七", "八", "九"};
        if (n < 10) {
            return digits[n];
        }
        int tens = n / 10;
        int ones = n % 10;
        String prefix = tens == 1 ? "十" : digits[tens] + "十";
        return ones == 0 ? prefix : prefix + digits[ones];
    }

    /**
     * 单条订单的生成上下文。
     */
    private static class OrderSeed {
        long id;
        long tenantId;
        int seq;
        String orderNo;
        int status;
        Long memberId;
        Long orgId;
        String senderName;
        String senderPhone;
        String senderAddress;
        String receiverName;
        String receiverPhone;
        String receiverAddress;
        BigDecimal amount;
        BigDecimal distance;
        LocalDateTime createTime;
    }
}
