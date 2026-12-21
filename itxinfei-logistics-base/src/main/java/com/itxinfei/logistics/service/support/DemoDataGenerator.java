package com.itxinfei.logistics.service.support;

import lombok.extern.slf4j.Slf4j;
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
 * @author itxinfei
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

    /** 演示数据引用的基础档案（来自本机库现网基础数据，启动时从库里读，缺失则跳过对应字段） */
    private static final long[] FALLBACK_ORG_IDS = {702L, 711L, 712L, 713L, 714L, 715L, 716L};
    private static final long[] FALLBACK_TRUCK_IDS = {590L, 591L, 592L, 593L, 594L, 595L};
    private static final long[] FALLBACK_GOODS_TYPE_IDS = {611L, 613L, 614L, 617L, 618L, 620L};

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
        int need = targetCount - existing;
        if (need <= 0) {
            log.info("[演示数据] 当天已有 {} 条，达到目标 {} 条，跳过", existing, targetCount);
            return 0;
        }

        List<Long> memberIds = ensureDemoMembers(tenantId, today);
        List<Long> orgIds = loadLongIds("SELECT id FROM sys_org WHERE tenant_id = ? AND status = 1 ORDER BY id", FALLBACK_ORG_IDS, tenantId);
        List<Long> truckIds = loadLongIds("SELECT id FROM base_truck WHERE tenant_id = ? AND status = 1 ORDER BY id", FALLBACK_TRUCK_IDS, tenantId);
        List<Long> goodsTypeIds = loadLongIds("SELECT id FROM base_goods_type WHERE tenant_id = ? AND status = 1 ORDER BY id", FALLBACK_GOODS_TYPE_IDS, tenantId);
        List<Long> driverIds = loadDriverIds(tenantId);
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

        refreshDailySettlement(tenantId, today, driverIds);
        refreshDailyFreightBill(tenantId, today, memberIds);

        log.info("[演示数据] 新增 {} 条订单，运单 {} 条，任务 {} 个", created, transportOrderIds.size(), createdTasks);
        return created;
    }

    /** 主键是否已存在（补数时避免主键冲突）。 */
    private boolean existsById(String table, long id) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id = ?", Integer.class, id);
        return c != null && c > 0;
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
        o.orgId = orgIds.isEmpty() ? 100L : orgIds.get((seq - 1) % orgIds.size());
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
        long startOrg = orgIds.isEmpty() ? 702L : orgIds.get(0);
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
        long startOrg = orgIds.isEmpty() ? 702L : orgIds.get(0);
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
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM work_driver_settlement WHERE tenant_id = ? AND settle_no = ?",
                    Integer.class, tenantId, settleNo);
            if (exists != null && exists > 0) {
                continue;
            }
            Integer trips = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM work_driver_job WHERE tenant_id = ? AND driver_id = ? AND DATE(create_time) = ?",
                    Integer.class, tenantId, driverId, today);
            int tripCount = trips == null ? 0 : trips;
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
                    Long.parseLong(PREFIX_SETTLEMENT + datePart + String.format("%03d", i + 1)),
                    tenantId, settleNo, driverId, today, today, tripCount, baseWage, tripFee, allowance, deduction, total,
                    LocalDateTime.now());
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
        long orgId;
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
