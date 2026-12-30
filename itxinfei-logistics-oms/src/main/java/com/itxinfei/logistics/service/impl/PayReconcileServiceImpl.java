package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.PayReconcileBatch;
import com.itxinfei.logistics.entity.PayReconcileDetail;
import com.itxinfei.logistics.entity.PaymentOrder;
import com.itxinfei.logistics.enums.PayReconcileMatchStatus;
import com.itxinfei.logistics.mapper.PayReconcileBatchMapper;
import com.itxinfei.logistics.mapper.PayReconcileDetailMapper;
import com.itxinfei.logistics.service.IPayReconcileService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IPaymentOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 渠道对账文件导入与差异比对服务实现（PAY-04，《138》）。
 *
 * <p>实现要点：
 * <ol>
 *   <li><b>只做登记态</b>（D-65 + Q-X46）：导入渠道账单流水、与我方已付支付单逐笔匹配、
 *       把差异落成可追溯的明细行；<b>不产生任何资金动作</b>，不调用任何线上对账/退款 API。
 *       差异处置复用已有线下/对公核销入口（POD-09），本服务不提供新的核销能力。</li>
 *   <li><b>两级匹配</b>：先按 {@code channel_trade_no} 命中 {@code payment_order}，未命中再按
 *       {@code pay_no}；命中后金额相等＝已匹配，否则＝金额不符；都未命中＝渠道有我方无。
 *       反向「我方有渠道无」＝对账日该渠道已付支付单中，两个单号都不在本批账单里的那些。</li>
 *   <li><b>批次状态只看状态机</b>：确认核对走
 *       {@link StateTransitionValidator#validatePayReconcileBatchTransition}。</li>
 *   <li><b>并发安全用条件更新</b>：确认核对带 {@code id + status=期望值} 条件，影响行数 0 即提示刷新。</li>
 *   <li><b>坏行不整批回滚</b>：逐行校验、坏行收集返回，合法行照常入库（同成本票据导入口径）。</li>
 * </ol>
 * </p>
 */
@Slf4j
@Service
public class PayReconcileServiceImpl extends ServiceImpl<PayReconcileBatchMapper, PayReconcileBatch>
        implements IPayReconcileService {

    /** 批次号前缀 */
    private static final String BATCH_NO_PREFIX = "RC";

    /** 日序号位数 */
    private static final int SEQ_DIGITS = 4;

    /** 生成批次号的最多尝试次数（撞唯一键时重试换号） */
    private static final int BATCH_NO_MAX_RETRY = 3;

    /** 允许的对账渠道（真实通道挂起期间仅这三个，含模拟渠道） */
    private static final Set<String> SUPPORTED_CHANNELS = Set.of(
            PaymentOrder.CHANNEL_WECHAT, PaymentOrder.CHANNEL_ALIPAY, PaymentOrder.CHANNEL_MOCK);

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Autowired
    private IPaymentOrderService paymentOrderService;

    @Autowired
    private IOrderService orderService;

    @Autowired
    private PayReconcileDetailMapper detailMapper;

    // ------------------------------------------------------------------
    // 导入 + 匹配
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importRows(Map<String, Object> body, Long operatorId) {
        if (body == null) {
            throw new XfException("请求体不能为空", 400);
        }
        Object rowsObj = body.get("rows");
        if (!(rowsObj instanceof List<?> rawRows) || rawRows.isEmpty()) {
            throw new XfException("账单数据为空", 400);
        }

        String dateStr = strValue(body.get("reconcileDate"));
        if (dateStr == null) {
            throw new XfException("对账日期必填", 400);
        }
        LocalDate reconcileDate = parseDate(dateStr);
        if (reconcileDate == null) {
            throw new XfException("对账日期格式应为 yyyy-MM-dd", 400);
        }
        String channel = normalizeChannel(strValue(body.get("channel")));
        if (!SUPPORTED_CHANNELS.contains(channel)) {
            throw new XfException("不支持的对账渠道（仅限 wechat/alipay/mock）", 400);
        }
        String fileName = strValue(body.get("fileName"));

        // 1) 逐行解析校验（Excel 第 1 行表头，数据行从第 2 行起）；空行跳过，坏行收集
        List<PayReconcileDetail> parsed = new ArrayList<>();
        List<Map<String, Object>> failRows = new ArrayList<>();
        Set<String> billTradeKeys = new HashSet<>();
        Set<String> billPayKeys = new HashSet<>();
        for (int i = 0; i < rawRows.size(); i++) {
            int excelRowNo = i + 2;
            try {
                Map<String, Object> row = asMap(rawRows.get(i));
                PayReconcileDetail detail = buildDetailFromRow(row);
                if (detail == null) {
                    continue;
                }
                detail.setRowNo(i + 1);
                if (StringUtils.isNotBlank(detail.getChannelTradeNo())) {
                    billTradeKeys.add(normalizeKey(detail.getChannelTradeNo()));
                }
                if (StringUtils.isNotBlank(detail.getPayNo())) {
                    billPayKeys.add(normalizeKey(detail.getPayNo()));
                }
                parsed.add(detail);
            } catch (Exception ex) {
                failRows.add(failRow(excelRowNo, ex.getMessage()));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", rawRows.size());
        result.put("failCount", failRows.size());
        result.put("failRows", failRows);

        if (parsed.isEmpty()) {
            result.put("batchId", null);
            result.put("batchNo", null);
            result.put("matchedCount", 0);
            result.put("diffCount", 0);
            return result;
        }

        // 2) 建批次（批次号撞唯一键时换号重试）
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (PayReconcileDetail item : parsed) {
            totalAmount = totalAmount.add(item.getAmount());
        }
        PayReconcileBatch batch = new PayReconcileBatch();
        batch.setReconcileDate(reconcileDate);
        batch.setChannel(channel);
        batch.setFileName(fileName);
        batch.setTotalCount(parsed.size());
        batch.setTotalAmount(totalAmount);
        batch.setMatchedCount(0);
        batch.setDiffCount(0);
        batch.setStatus(PayReconcileBatch.STATUS_PENDING);
        batch.setCreateBy(operatorId);
        batch.setCreateTime(LocalDateTime.now());
        batch.setUpdateBy(operatorId);
        batch.setUpdateTime(LocalDateTime.now());

        DuplicateKeyException last = null;
        for (int attempt = 0; attempt < BATCH_NO_MAX_RETRY; attempt++) {
            batch.setBatchNo(nextBatchNo(reconcileDate));
            try {
                save(batch);
                last = null;
                break;
            } catch (DuplicateKeyException e) {
                last = e;
            }
        }
        if (last != null) {
            throw new XfException("对账批次号生成冲突，请重试", 409);
        }

        // 3) 取候选：对账当日、状态已付的支付单（pay_channel 大小写不统一，渠道过滤放到内存里做归一化）
        LocalDateTime begin = reconcileDate.atStartOfDay();
        LocalDateTime end = reconcileDate.plusDays(1).atStartOfDay();
        List<PaymentOrder> candidates = paymentOrderService.list(new LambdaQueryWrapper<PaymentOrder>()
                .select(PaymentOrder::getId, PaymentOrder::getChannelTradeNo, PaymentOrder::getPayNo,
                        PaymentOrder::getAmount, PaymentOrder::getOrderId, PaymentOrder::getPayChannel,
                        PaymentOrder::getPayTime)
                .eq(PaymentOrder::getStatus, PaymentOrder.STATUS_PAID)
                .ge(PaymentOrder::getPayTime, begin)
                .lt(PaymentOrder::getPayTime, end));

        Map<String, PaymentOrder> tradeMap = new HashMap<>();
        Map<String, PaymentOrder> payMap = new HashMap<>();
        for (PaymentOrder order : candidates) {
            if (StringUtils.isNotBlank(order.getChannelTradeNo())) {
                tradeMap.putIfAbsent(normalizeKey(order.getChannelTradeNo()), order);
            }
            if (StringUtils.isNotBlank(order.getPayNo())) {
                payMap.putIfAbsent(normalizeKey(order.getPayNo()), order);
            }
        }

        // 4) 命中过的订单批量取订单号，避免明细页 N+1
        Set<Long> orderIds = new HashSet<>();
        for (PayReconcileDetail item : parsed) {
            PaymentOrder hit = hitOrder(item, tradeMap, payMap);
            if (hit != null && hit.getOrderId() != null) {
                orderIds.add(hit.getOrderId());
            }
        }
        Map<Long, String> orderNoMap = loadOrderNos(orderIds);

        // 5) 落明细：先账单行（渠道有），再我方多出来的行（我方有渠道无）
        LocalDateTime now = LocalDateTime.now();
        List<PayReconcileDetail> details = new ArrayList<>(parsed.size());
        int matched = 0;
        int diff = 0;
        for (PayReconcileDetail detail : parsed) {
            detail.setId(null);
            detail.setBatchId(batch.getId());
            PaymentOrder hit = hitOrder(detail, tradeMap, payMap);
            if (hit == null) {
                detail.setMatchStatus(PayReconcileDetail.MATCH_CHANNEL_ONLY);
                diff++;
            } else {
                applyHit(detail, hit, orderNoMap);
                if (PayReconcileMatchStatus.MATCHED.getStatus().equals(detail.getMatchStatus())) {
                    matched++;
                } else {
                    diff++;
                }
            }
            detail.setCreateTime(now);
            detail.setUpdateTime(now);
            details.add(detail);
        }
        for (PaymentOrder order : candidates) {
            if (!channel.equals(normalizeChannel(order.getPayChannel()))) {
                continue;
            }
            boolean covered = (StringUtils.isNotBlank(order.getChannelTradeNo())
                        && billTradeKeys.contains(normalizeKey(order.getChannelTradeNo())))
                    || (StringUtils.isNotBlank(order.getPayNo())
                        && billPayKeys.contains(normalizeKey(order.getPayNo())));
            if (covered) {
                continue;
            }
            PayReconcileDetail detail = new PayReconcileDetail();
            detail.setBatchId(batch.getId());
            detail.setChannelTradeNo(order.getChannelTradeNo());
            detail.setPayNo(order.getPayNo());
            detail.setAmount(order.getAmount());
            detail.setPayTime(order.getPayTime());
            detail.setMatchStatus(PayReconcileDetail.MATCH_OURS_ONLY);
            detail.setOurPayOrderId(order.getId());
            detail.setOurPayNo(order.getPayNo());
            detail.setOurAmount(order.getAmount());
            detail.setOrderId(order.getOrderId());
            detail.setOrderNo(orderNoMap.get(order.getOrderId()));
            detail.setCreateTime(now);
            detail.setUpdateTime(now);
            details.add(detail);
            diff++;
        }
        for (PayReconcileDetail detail : details) {
            detailMapper.insert(detail);
        }

        // 6) 回写批次统计
        batch.setMatchedCount(matched);
        batch.setDiffCount(diff);
        batch.setUpdateTime(now);
        updateById(batch);

        result.put("batchId", batch.getId());
        result.put("batchNo", batch.getBatchNo());
        result.put("matchedCount", matched);
        result.put("diffCount", diff);
        log.info("[渠道对账] 导入完成 batchNo={}, date={}, channel={}, 账单行={}, 匹配={}, 差异={}, 坏行={}, operator={}",
                batch.getBatchNo(), reconcileDate, channel, parsed.size(), matched, diff, failRows.size(), operatorId);
        return result;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    @Override
    public Page<PayReconcileBatch> page(Integer page, Integer pageSize, String channel, Integer status,
                                        String beginDate, String endDate, String keyword) {
        String ch = StringUtils.trimToNull(channel);
        String kw = StringUtils.trimToNull(keyword);
        LambdaQueryWrapper<PayReconcileBatch> wrapper = new LambdaQueryWrapper<PayReconcileBatch>()
                .eq(ch != null, PayReconcileBatch::getChannel, ch)
                .eq(status != null, PayReconcileBatch::getStatus, status)
                .like(kw != null, PayReconcileBatch::getBatchNo, kw)
                .ge(StringUtils.trimToNull(beginDate) != null,
                        PayReconcileBatch::getReconcileDate, parseDateOrFloor(beginDate))
                .le(StringUtils.trimToNull(endDate) != null,
                        PayReconcileBatch::getReconcileDate, parseDateOrCeil(endDate))
                .orderByDesc(PayReconcileBatch::getReconcileDate)
                .orderByDesc(PayReconcileBatch::getId);
        return page(new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    @Override
    public PayReconcileBatch detail(Long id) {
        return mustGet(id);
    }

    @Override
    public Page<PayReconcileDetail> detailPage(Long batchId, Integer page, Integer pageSize,
                                               Integer matchStatus, String keyword) {
        if (batchId == null) {
            throw new XfException("批次ID必填", 400);
        }
        String kw = StringUtils.trimToNull(keyword);
        LambdaQueryWrapper<PayReconcileDetail> wrapper = new LambdaQueryWrapper<PayReconcileDetail>()
                .eq(PayReconcileDetail::getBatchId, batchId)
                .eq(matchStatus != null, PayReconcileDetail::getMatchStatus, matchStatus)
                .and(kw != null, w -> w.like(PayReconcileDetail::getChannelTradeNo, kw)
                        .or().like(PayReconcileDetail::getPayNo, kw)
                        .or().like(PayReconcileDetail::getOrderNo, kw))
                .orderByAsc(PayReconcileDetail::getRowNo)
                .orderByAsc(PayReconcileDetail::getId);
        return detailMapper.selectPage(new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    // ------------------------------------------------------------------
    // 确认核对
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PayReconcileBatch confirm(Long id, String remark, Long operatorId) {
        PayReconcileBatch entity = mustGet(id);
        requireTransition(entity.getStatus(), PayReconcileBatch.STATUS_CONFIRMED);
        LocalDateTime now = LocalDateTime.now();
        PayReconcileBatch patch = new PayReconcileBatch();
        patch.setId(id);
        patch.setStatus(PayReconcileBatch.STATUS_CONFIRMED);
        patch.setConfirmBy(operatorId);
        patch.setConfirmTime(now);
        patch.setRemark(remark);
        patch.setUpdateBy(operatorId);
        patch.setUpdateTime(now);
        boolean updated = baseMapper.update(patch, new LambdaUpdateWrapper<PayReconcileBatch>()
                .eq(PayReconcileBatch::getId, id)
                .eq(PayReconcileBatch::getStatus, PayReconcileBatch.STATUS_PENDING)) == 1;
        if (!updated) {
            throw new XfException("批次状态已变更，请刷新重试", 409);
        }
        log.info("[渠道对账] 已确认核对 batchNo={}, operator={}", entity.getBatchNo(), operatorId);
        return mustGet(id);
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /**
     * 账单行 → 明细实体；整行为空返回 null（跳过）
     */
    private PayReconcileDetail buildDetailFromRow(Map<String, Object> row) {
        String tradeNo = strValue(row.get("channelTradeNo"));
        String payNo = strValue(row.get("payNo"));
        BigDecimal amount = decimalValue(row.get("amount"), "账单金额");
        if (tradeNo == null && payNo == null && amount == null) {
            return null;
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new XfException("账单金额必须大于 0");
        }
        PayReconcileDetail detail = new PayReconcileDetail();
        detail.setChannelTradeNo(tradeNo);
        detail.setPayNo(payNo);
        detail.setAmount(amount);
        detail.setPayTime(parseDateTime(row.get("payTime")));
        detail.setMatchStatus(PayReconcileDetail.MATCH_UNMATCHED);
        return detail;
    }

    private PaymentOrder hitOrder(PayReconcileDetail detail, Map<String, PaymentOrder> tradeMap,
                                  Map<String, PaymentOrder> payMap) {
        if (StringUtils.isNotBlank(detail.getChannelTradeNo())) {
            PaymentOrder hit = tradeMap.get(normalizeKey(detail.getChannelTradeNo()));
            if (hit != null) {
                return hit;
            }
        }
        if (StringUtils.isNotBlank(detail.getPayNo())) {
            return payMap.get(normalizeKey(detail.getPayNo()));
        }
        return null;
    }

    private void applyHit(PayReconcileDetail detail, PaymentOrder hit, Map<Long, String> orderNoMap) {
        detail.setOurPayOrderId(hit.getId());
        detail.setOurPayNo(hit.getPayNo());
        detail.setOurAmount(hit.getAmount());
        detail.setOrderId(hit.getOrderId());
        if (hit.getOrderId() != null) {
            detail.setOrderNo(orderNoMap.get(hit.getOrderId()));
        }
        boolean amountEqual = hit.getAmount() != null
                && hit.getAmount().compareTo(detail.getAmount()) == 0;
        detail.setMatchStatus(amountEqual
                ? PayReconcileDetail.MATCH_MATCHED
                : PayReconcileDetail.MATCH_AMOUNT_MISMATCH);
    }

    private Map<Long, String> loadOrderNos(Set<Long> orderIds) {
        Map<Long, String> map = new HashMap<>();
        if (orderIds.isEmpty()) {
            return map;
        }
        List<Order> orders = orderService.list(new LambdaQueryWrapper<Order>()
                .select(Order::getId, Order::getOrderNo)
                .in(Order::getId, orderIds));
        for (Order order : orders) {
            map.put(order.getId(), order.getOrderNo());
        }
        return map;
    }

    private PayReconcileBatch mustGet(Long id) {
        PayReconcileBatch entity = id == null ? null : getById(id);
        if (entity == null) {
            throw new XfException("对账批次不存在", 404);
        }
        return entity;
    }

    private void requireTransition(Integer current, int target) {
        if (!stateTransitionValidator.validatePayReconcileBatchTransition(current, target)) {
            throw new XfException("当前状态不允许该操作，请刷新重试", 400);
        }
    }

    /** 生成 RC + yyyyMMdd + 4 位日序号；并发撞号由唯一索引兜住并重试 */
    private String nextBatchNo(LocalDate date) {
        String prefix = BATCH_NO_PREFIX + date.format(DATE_FMT);
        List<PayReconcileBatch> today = list(new LambdaQueryWrapper<PayReconcileBatch>()
                .likeRight(PayReconcileBatch::getBatchNo, prefix));
        int max = 0;
        for (PayReconcileBatch item : today) {
            String no = item.getBatchNo();
            if (no == null || no.length() != prefix.length() + SEQ_DIGITS) {
                continue;
            }
            try {
                max = Math.max(max, Integer.parseInt(no.substring(prefix.length())));
            } catch (NumberFormatException ignored) {
                // 非本规则生成的批次号（历史数据）不参与计数
            }
        }
        int seq = max + 1;
        if (seq > 9999) {
            throw new XfException("当日对账批次已达上限，请明日再导入", 409);
        }
        return prefix + StringUtils.leftPad(String.valueOf(seq), SEQ_DIGITS, '0');
    }

    private String normalizeChannel(String value) {
        return value == null ? null : value.trim().toLowerCase();
    }

    /** 单号归一化：去空白并转小写，兼容账单里的空格/大小写差异 */
    private String normalizeKey(String value) {
        return value == null ? null : value.trim().toLowerCase();
    }

    private LocalDate parseDateOrFloor(String value) {
        LocalDate date = parseDate(value);
        return date == null ? LocalDate.MIN : date;
    }

    private LocalDate parseDateOrCeil(String value) {
        LocalDate date = parseDate(value);
        return date == null ? LocalDate.MAX : date;
    }

    private LocalDate parseDate(String value) {
        String v = StringUtils.trimToNull(value);
        if (v == null) {
            return null;
        }
        v = v.replace('/', '-');
        try {
            if (v.length() == 8 && v.chars().allMatch(Character::isDigit)) {
                return LocalDate.parse(v, DATE_FMT);
            }
            return LocalDate.parse(v);
        } catch (Exception e) {
            return null;
        }
    }

    private LocalDateTime parseDateTime(Object value) {
        String v = strValue(value);
        if (v == null) {
            return null;
        }
        try {
            if (v.length() == 10) {
                return LocalDate.parse(v).atStartOfDay();
            }
            return LocalDateTime.parse(v.replace('T', ' '), TIME_FMT);
        } catch (Exception e) {
            // 账单时间格式不受控：解析失败不阻断导入，留空由财务人工辨认
            return null;
        }
    }

    private String strValue(Object value) {
        return value == null ? null : StringUtils.trimToNull(value.toString());
    }

    private BigDecimal decimalValue(Object value, String field) {
        String v = strValue(value);
        if (v == null) {
            return null;
        }
        try {
            return new BigDecimal(v.replace(",", ""));
        } catch (NumberFormatException e) {
            throw new XfException(field + "格式不正确");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object row) {
        if (row instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new XfException("账单行格式不正确");
    }

    private Map<String, Object> failRow(int rowNo, String reason) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("row", rowNo);
        item.put("reason", reason);
        return item;
    }
}
