package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CostExpense;
import com.itxinfei.logistics.feign.CostFeign;
import com.itxinfei.logistics.mapper.CostExpenseMapper;
import com.itxinfei.logistics.service.ICostExpenseService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 加油/ETC 成本票据采集、审核与归集实现（C23，《133》AC-6）。
 *
 * <p>关键口径：</p>
 * <ul>
 *   <li>{@code bill_no} 同租户唯一做导入/登记幂等；无单号时按票据自然键生成确定性 {@code AUTO-} 键，
 *       同一文件重复导入不重复入账。</li>
 *   <li>审核通过用 {@code status=PENDING} 条件更新（CAS），并发/重复审核只有一方成功；
 *       有趟次的同事务经 {@link CostFeign#save} 回写 {@code work_task_cost}，
 *       无趟次置「待归集」，补关联趟次后再回写。</li>
 *   <li>类型映射：GAS→FUEL、ETC→TOLL，PICKUP/TIME_SLOT/OTHER→OTHER（work 侧成本类型仅 6 种）。</li>
 *   <li>驳回必须填原因，只改票据状态，不产生趟成本。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@Slf4j
@Service
public class CostExpenseServiceImpl extends ServiceImpl<CostExpenseMapper, CostExpense>
        implements ICostExpenseService {

    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final Set<String> VALID_TYPES = Set.of(
            CostExpense.TYPE_GAS, CostExpense.TYPE_ETC, CostExpense.TYPE_PICKUP,
            CostExpense.TYPE_TIME_SLOT, CostExpense.TYPE_OTHER);

    /** work_task_cost.cost_type 仅 FUEL/TOLL/REPAIR/FINE/LABOR/OTHER，票据类型向其归并 */
    private static String toWorkCostType(String expenseType) {
        if (CostExpense.TYPE_GAS.equals(expenseType)) {
            return "FUEL";
        }
        if (CostExpense.TYPE_ETC.equals(expenseType)) {
            return "TOLL";
        }
        return "OTHER";
    }

    /** 允许无 Bean/单测场景注入 null；正常运行由 work-api Feign 装配 */
    @Autowired(required = false)
    private CostFeign costFeign;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CostExpense submit(Map<String, Object> body, Long operatorId) {
        if (body == null) {
            throw new XfException("请求体不能为空", 400);
        }
        CostExpense entity = buildEntity(body, CostExpense.SOURCE_MANUAL, operatorId);
        if (StringUtils.isBlank(entity.getBillNo())) {
            entity.setBillNo(generateBillNo(entity));
        }
        CostExpense existing = findByBillNo(entity.getBillNo());
        if (existing != null) {
            log.info("[成本票据] 单号[{}]已登记，手工登记幂等返回: id={}, status={}",
                    entity.getBillNo(), existing.getId(), existing.getStatus());
            return existing;
        }
        try {
            save(entity);
        } catch (DuplicateKeyException e) {
            CostExpense raced = findByBillNo(entity.getBillNo());
            if (raced != null) {
                log.info("[成本票据] 单号[{}]并发登记，返回既有记录: id={}", entity.getBillNo(), raced.getId());
                return raced;
            }
            throw e;
        }
        log.info("[成本票据] 手工登记成功 id={} 单号={} 金额={} 类型={}",
                entity.getId(), entity.getBillNo(), entity.getAmount(), entity.getCostType());
        return entity;
    }

    @Override
    public Map<String, Object> importRows(List<Map<String, Object>> rows, Long operatorId) {
        Map<String, Object> result = new LinkedHashMap<>();
        List<String> duplicateBillNos = new ArrayList<>();
        List<Map<String, Object>> failRows = new ArrayList<>();
        int successCount = 0;
        int duplicateCount = 0;
        int failCount = 0;

        if (rows == null || rows.isEmpty()) {
            result.put("total", 0);
            result.put("successCount", 0);
            result.put("duplicateCount", 0);
            result.put("failCount", 0);
            result.put("duplicateBillNos", duplicateBillNos);
            result.put("failRows", failRows);
            return result;
        }

        // 1) 逐行转换校验（Excel 第 1 行表头，数据行从第 2 行起），坏行收集不影响其他行
        List<ParsedRow> parsed = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            int rowNo = i + 2;
            try {
                CostExpense entity = buildEntity(rows.get(i), CostExpense.SOURCE_EXCEL, operatorId);
                if (StringUtils.isBlank(entity.getBillNo())) {
                    entity.setBillNo(generateBillNo(entity));
                }
                parsed.add(new ParsedRow(rowNo, entity));
            } catch (Exception ex) {
                failCount++;
                failRows.add(failRow(rowNo, ex.getMessage()));
            }
        }

        // 2) 批量查重（in 分片，避免超长 IN）
        Set<String> existingBills = new HashSet<>();
        List<String> bills = parsed.stream().map(p -> p.entity().getBillNo()).distinct().toList();
        for (List<String> chunk : partition(bills, 500)) {
            List<CostExpense> exists = list(new LambdaQueryWrapper<CostExpense>()
                    .select(CostExpense::getBillNo)
                    .in(CostExpense::getBillNo, chunk));
            exists.forEach(x -> existingBills.add(x.getBillNo()));
        }

        // 3) 逐条落库：导入为部分成功语义，单行失败/重复不回滚整批
        for (ParsedRow p : parsed) {
            CostExpense entity = p.entity();
            if (existingBills.contains(entity.getBillNo())) {
                duplicateCount++;
                addCapped(duplicateBillNos, entity.getBillNo());
                continue;
            }
            try {
                save(entity);
                successCount++;
            } catch (DuplicateKeyException dup) {
                duplicateCount++;
                addCapped(duplicateBillNos, entity.getBillNo());
            } catch (Exception ex) {
                failCount++;
                failRows.add(failRow(p.rowNo(), "落库失败：" + ex.getMessage()));
            }
        }

        result.put("total", rows.size());
        result.put("successCount", successCount);
        result.put("duplicateCount", duplicateCount);
        result.put("failCount", failCount);
        result.put("duplicateBillNos", duplicateBillNos);
        result.put("failRows", failRows);
        log.info("[成本票据] Excel 导入完成 total={} success={} duplicate={} fail={} 操作人={}",
                rows.size(), successCount, duplicateCount, failCount, operatorId);
        return result;
    }

    @Override
    public Page<CostExpense> page(Integer page, Integer pageSize, String status, String costType,
                                  String collectStatus, String plateNo, String keyword,
                                  String beginTime, String endTime) {
        String st = StringUtils.trimToNull(status);
        String type = StringUtils.trimToNull(costType);
        String collect = StringUtils.trimToNull(collectStatus);
        String plate = StringUtils.trimToNull(plateNo);
        String kw = StringUtils.trimToNull(keyword);
        LambdaQueryWrapper<CostExpense> wrapper = new LambdaQueryWrapper<CostExpense>()
                .eq(st != null, CostExpense::getStatus, st)
                .eq(type != null, CostExpense::getCostType, type)
                .eq(collect != null, CostExpense::getCollectStatus, collect)
                .like(plate != null, CostExpense::getPlateNo, plate)
                .and(kw != null, w -> w.like(CostExpense::getBillNo, kw)
                        .or().like(CostExpense::getPlateNo, kw)
                        .or().like(CostExpense::getDriverName, kw))
                .ge(StringUtils.trimToNull(beginTime) != null,
                        CostExpense::getExpenseTime, parseTime(beginTime))
                .le(StringUtils.trimToNull(endTime) != null,
                        CostExpense::getExpenseTime, parseEndTime(endTime))
                .orderByDesc(CostExpense::getCreateTime)
                .orderByDesc(CostExpense::getId);
        return page(new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CostExpense approve(Long id, Long operatorId, String remark) {
        CostExpense entity = mustGetPending(id);
        LocalDateTime now = LocalDateTime.now();
        String auditRemark = StringUtils.trimToNull(remark);

        // CAS：仅 PENDING 可通过，并发/重复审核只有一方成功
        LambdaUpdateWrapper<CostExpense> update = new LambdaUpdateWrapper<CostExpense>()
                .eq(CostExpense::getId, id)
                .eq(CostExpense::getStatus, CostExpense.STATUS_PENDING)
                .set(CostExpense::getStatus, CostExpense.STATUS_APPROVED)
                .set(CostExpense::getApproveId, operatorId)
                .set(CostExpense::getApproveTime, now)
                .set(CostExpense::getApproveRemark, auditRemark)
                .set(CostExpense::getUpdateBy, operatorId)
                .set(CostExpense::getUpdateTime, now);
        if (baseMapper.update(null, update) == 0) {
            throw new XfException("该票据已审核，请勿重复操作", 400);
        }

        entity.setStatus(CostExpense.STATUS_APPROVED);
        entity.setApproveId(operatorId);
        entity.setApproveTime(now);
        entity.setApproveRemark(auditRemark);

        if (entity.getTaskTransportId() != null) {
            // 有趟次：同事务回写趟成本，失败抛异常整体回滚（票据不会停留在已通过）
            Long taskCostId = collectToTaskCost(entity);
            entity.setTaskCostId(taskCostId);
            entity.setCollectStatus(CostExpense.COLLECT_DONE);
            baseMapper.update(null, new LambdaUpdateWrapper<CostExpense>()
                    .eq(CostExpense::getId, id)
                    .set(CostExpense::getTaskCostId, taskCostId)
                    .set(CostExpense::getCollectStatus, CostExpense.COLLECT_DONE)
                    .set(CostExpense::getUpdateBy, operatorId)
                    .set(CostExpense::getUpdateTime, now));
        } else {
            // 无趟次：审核通过但待归集，等补关联趟次
            entity.setCollectStatus(CostExpense.COLLECT_PENDING);
            log.info("[成本票据] id={} 审核通过但未关联趟次，置待归集", id);
        }
        log.info("[成本票据] id={} 审核通过 操作人={} 趟次={} 归集态={}",
                id, operatorId, entity.getTaskTransportId(), entity.getCollectStatus());
        return entity;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int reject(Long id, Long operatorId, String remark) {
        String reason = StringUtils.trimToNull(remark);
        if (reason == null) {
            throw new XfException("驳回必须填写审核备注（原因）", 400);
        }
        mustGetPending(id);
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<CostExpense> update = new LambdaUpdateWrapper<CostExpense>()
                .eq(CostExpense::getId, id)
                .eq(CostExpense::getStatus, CostExpense.STATUS_PENDING)
                .set(CostExpense::getStatus, CostExpense.STATUS_REJECTED)
                .set(CostExpense::getApproveId, operatorId)
                .set(CostExpense::getApproveTime, now)
                .set(CostExpense::getApproveRemark, reason)
                .set(CostExpense::getCollectStatus, CostExpense.COLLECT_SKIPPED)
                .set(CostExpense::getUpdateBy, operatorId)
                .set(CostExpense::getUpdateTime, now);
        int rows = baseMapper.update(null, update);
        if (rows > 0) {
            log.warn("[成本票据] id={} 审核驳回 操作人={} 原因={}", id, operatorId, reason);
        }
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CostExpense linkTask(Long id, Long taskTransportId, Long truckId, Long driverId, Long operatorId) {
        if (taskTransportId == null) {
            throw new XfException("请填写关联趟次ID", 400);
        }
        CostExpense entity = getById(id);
        if (entity == null) {
            throw new XfException("成本票据不存在", 404);
        }
        if (!CostExpense.STATUS_APPROVED.equals(entity.getStatus())) {
            throw new XfException("仅审核通过的票据可补关联趟次", 400);
        }
        if (CostExpense.COLLECT_DONE.equals(entity.getCollectStatus()) || entity.getTaskCostId() != null) {
            throw new XfException("该票据已归集到趟成本，请勿重复操作", 400);
        }

        entity.setTaskTransportId(taskTransportId);
        if (truckId != null) {
            entity.setTruckId(truckId);
        }
        if (driverId != null) {
            entity.setDriverId(driverId);
        }
        Long taskCostId = collectToTaskCost(entity);

        LocalDateTime now = LocalDateTime.now();
        baseMapper.update(null, new LambdaUpdateWrapper<CostExpense>()
                .eq(CostExpense::getId, id)
                .set(CostExpense::getTaskTransportId, taskTransportId)
                .set(truckId != null, CostExpense::getTruckId, truckId)
                .set(driverId != null, CostExpense::getDriverId, driverId)
                .set(CostExpense::getTaskCostId, taskCostId)
                .set(CostExpense::getCollectStatus, CostExpense.COLLECT_DONE)
                .set(CostExpense::getUpdateBy, operatorId)
                .set(CostExpense::getUpdateTime, now));
        entity.setTaskCostId(taskCostId);
        entity.setCollectStatus(CostExpense.COLLECT_DONE);
        log.info("[成本票据] id={} 补关联趟次={} 并归集成功 taskCostId={}", id, taskTransportId, taskCostId);
        return entity;
    }

    // ============================== 内部方法 ==============================

    /** 调 work 模块 CostFeign 回写 work_task_cost，返回生成的趟成本ID（取不到为 null） */
    private Long collectToTaskCost(CostExpense entity) {
        if (costFeign == null) {
            throw new XfException("趟成本服务未装配，无法归集", 500);
        }
        String workCostType = toWorkCostType(entity.getCostType());
        String occurTime = entity.getExpenseTime().format(DATETIME_FMT);
        String remark = "成本票据#" + entity.getId()
                + (StringUtils.isNotBlank(entity.getApproveRemark()) ? "：" + entity.getApproveRemark() : "");
        Result result;
        try {
            result = costFeign.save(entity.getTaskTransportId(), entity.getTruckId(), entity.getDriverId(),
                    workCostType, entity.getAmount(), occurTime, entity.getBillNo(), remark);
        } catch (Exception ex) {
            log.error("[成本票据] 回写趟成本调用异常 id={} taskId={}",
                    entity.getId(), entity.getTaskTransportId(), ex);
            throw new XfException("回写趟成本失败：" + ex.getMessage(), 502);
        }
        if (result == null || !(result.get("code") instanceof Number code) || code.intValue() != 0) {
            String msg = result == null ? "趟成本服务无响应" : String.valueOf(result.get("msg"));
            log.error("[成本票据] 回写趟成本失败 id={} msg={}", entity.getId(), msg);
            throw new XfException("回写趟成本失败：" + msg, 502);
        }
        Object data = result.get("data");
        if (data instanceof Map<?, ?> map && map.get("id") != null
                && StringUtils.isNotBlank(map.get("id").toString())) {
            return IdConverter.toLong(map.get("id").toString());
        }
        return null;
    }

    /** Map 行 → 实体，含必填/枚举/金额/时间校验；非法抛 XfException（导入逐行捕获） */
    private CostExpense buildEntity(Map<String, Object> row, String source, Long operatorId) {
        CostExpense e = new CostExpense();
        e.setBillNo(StringUtils.trimToNull(asString(row.get("billNo"))));
        e.setPlateNo(StringUtils.trimToNull(asString(row.get("plateNo"))));
        e.setTruckId(toLong(row.get("truckId")));
        e.setDriverId(toLong(row.get("driverId")));
        e.setDriverName(StringUtils.trimToNull(asString(row.get("driverName"))));
        e.setTaskTransportId(toLong(row.get("taskTransportId")));

        String type = StringUtils.trimToNull(asString(row.get("costType")));
        if (type == null) {
            throw new XfException("票据类型不能为空", 400);
        }
        type = type.toUpperCase();
        if (!VALID_TYPES.contains(type)) {
            throw new XfException("票据类型非法：" + type, 400);
        }
        e.setCostType(type);

        Object amountObj = row.get("amount");
        if (amountObj == null || StringUtils.isBlank(amountObj.toString())) {
            throw new XfException("金额不能为空", 400);
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(amountObj.toString().trim());
        } catch (NumberFormatException ex) {
            throw new XfException("金额格式非法：" + amountObj, 400);
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new XfException("金额必须大于0", 400);
        }
        e.setAmount(amount);

        LocalDateTime expenseTime = parseTime(asString(row.get("expenseTime")));
        if (expenseTime == null) {
            throw new XfException("费用发生时间不能为空，格式应为 yyyy-MM-dd HH:mm:ss", 400);
        }
        e.setExpenseTime(expenseTime);

        e.setPhotoUrl(StringUtils.trimToNull(asString(row.get("photoUrl"))));
        e.setRemark(StringUtils.trimToNull(asString(row.get("remark"))));
        e.setSource(source);
        e.setStatus(CostExpense.STATUS_PENDING);
        e.setCollectStatus(CostExpense.COLLECT_PENDING);
        e.setCreateBy(operatorId);
        e.setCreateTime(LocalDateTime.now());
        return e;
    }

    /** 无单号时按票据自然键生成确定性幂等键，重复导入同文件得到同一 bill_no */
    private String generateBillNo(CostExpense e) {
        String raw = String.join("|",
                nz(e.getPlateNo()), nz(e.getCostType()),
                e.getAmount().stripTrailingZeros().toPlainString(),
                e.getExpenseTime().format(DATETIME_FMT), nz(e.getDriverName()));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return "AUTO-" + hex.substring(0, 20).toUpperCase();
        } catch (NoSuchAlgorithmException ex) {
            return "AUTO-" + Integer.toHexString(raw.hashCode()).toUpperCase();
        }
    }

    private CostExpense findByBillNo(String billNo) {
        return getOne(new LambdaQueryWrapper<CostExpense>()
                .eq(CostExpense::getBillNo, billNo)
                .last("limit 1"));
    }

    private CostExpense mustGetPending(Long id) {
        if (id == null) {
            throw new XfException("票据ID不能为空", 400);
        }
        CostExpense entity = getById(id);
        if (entity == null) {
            throw new XfException("成本票据不存在", 404);
        }
        if (!CostExpense.STATUS_PENDING.equals(entity.getStatus())) {
            throw new XfException("该票据已审核，不可重复操作", 400);
        }
        return entity;
    }

    private LocalDateTime parseTime(String value) {
        String v = StringUtils.trimToNull(value);
        if (v == null) {
            return null;
        }
        try {
            if (v.length() == 10) {
                return LocalDate.parse(v, DATE_FMT).atStartOfDay();
            }
            if (v.contains("T")) {
                return LocalDateTime.parse(v);
            }
            return LocalDateTime.parse(v, DATETIME_FMT);
        } catch (Exception first) {
            try {
                return LocalDateTime.parse(v.replace('/', '-'), DATETIME_FMT);
            } catch (Exception second) {
                throw new XfException("时间格式非法：" + v + "（应为 yyyy-MM-dd HH:mm:ss）", 400);
            }
        }
    }

    private LocalDateTime parseEndTime(String value) {
        String v = StringUtils.trimToNull(value);
        if (v == null) {
            return null;
        }
        LocalDateTime time = parseTime(v);
        return v.length() == 10 ? time.toLocalDate().atTime(23, 59, 59) : time;
    }

    private Long toLong(Object value) {
        if (value == null || StringUtils.isBlank(value.toString())) {
            return null;
        }
        try {
            return IdConverter.toLong(value.toString().trim());
        } catch (Exception ex) {
            throw new XfException("ID格式非法：" + value, 400);
        }
    }

    private String asString(Object value) {
        return value == null ? null : value.toString();
    }

    private String nz(String value) {
        return value == null ? "" : value.trim();
    }

    private Map<String, Object> failRow(int rowNo, String reason) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("row", rowNo);
        row.put("reason", reason);
        return row;
    }

    private void addCapped(List<String> list, String value) {
        if (list.size() < 200) {
            list.add(value);
        }
    }

    private static <T> List<List<T>> partition(List<T> source, int size) {
        List<List<T>> chunks = new ArrayList<>();
        for (int i = 0; i < source.size(); i += size) {
            chunks.add(source.subList(i, Math.min(i + size, source.size())));
        }
        return chunks;
    }

    /** 导入转换后的行号与实体 */
    private record ParsedRow(int rowNo, CostExpense entity) {
    }
}
