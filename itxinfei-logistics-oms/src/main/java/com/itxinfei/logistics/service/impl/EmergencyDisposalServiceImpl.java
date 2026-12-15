package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.EmergencyDisposalCreateDTO;
import com.itxinfei.logistics.DTO.EmergencyDisposalQueryDTO;
import com.itxinfei.logistics.entity.OmsEmergencyDisposal;
import com.itxinfei.logistics.entity.OrderCargo;
import com.itxinfei.logistics.mapper.OmsEmergencyDisposalMapper;
import com.itxinfei.logistics.service.IEmergencyDisposalService;
import com.itxinfei.logistics.service.IOrderCargoService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;

/**
 * 应急处置实现（《79》卡 H-7 / MON-01，FR-91/95）
 *
 * <p>三条口径不能松：</p>
 * <ol>
 *   <li><b>快照而不是引用</b>：货物清单、车牌、司机姓名一律落文本快照。
 *       事后运单可能被改/拆/作废，join 出来的是"现在"不是"当时"，证据链会断。</li>
 *   <li><b>货物清单由服务端取</b>：前端只给 orderIds，清单由后端查 oms_order_cargo 汇总，
 *       不接受前端传清单（防漏传/篡改导致追责时对不上账）。</li>
 *   <li><b>闭环必须写说明</b>：空说明的闭环记录追责时没有价值，直接拒绝。</li>
 * </ol>
 */
@Slf4j
@Service
public class EmergencyDisposalServiceImpl implements IEmergencyDisposalService {

    /** 状态：0 待处置 */
    private static final int STATUS_PENDING = 0;

    /** 状态：1 处置中 */
    private static final int STATUS_HANDLING = 1;

    /** 状态：2 已闭环 */
    private static final int STATUS_CLOSED = 2;

    /** 状态：3 已取消 */
    private static final int STATUS_CANCELLED = 3;

    /** 允许的异常类型：与前端下拉、告警文案统一，避免自由文本污染统计 */
    private static final Set<String> ALLOWED_TYPES =
            Set.of("BREAKDOWN", "ACCIDENT", "CARGO_DAMAGE", "CARGO_LOST", "OTHER");

    /** 处置单号日期段格式 */
    private static final DateTimeFormatter NO_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 情况描述最大长度（列 VARCHAR(500)） */
    private static final int DESCRIPTION_MAX = 500;

    /** 处置说明最大长度（列 VARCHAR(500)） */
    private static final int REMARK_MAX = 500;

    /** 货物清单快照最大长度（列 VARCHAR(1000)）：超长截断并提示，不能让公告/长单把整条记录写失败 */
    private static final int CARGO_SUMMARY_MAX = 1000;

    @Autowired
    private OmsEmergencyDisposalMapper emergencyDisposalMapper;

    @Autowired
    private IOrderCargoService orderCargoService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmsEmergencyDisposal create(EmergencyDisposalCreateDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("登记内容不能为空");
        }
        String emergencyType = StringUtils.trimToEmpty(dto.getEmergencyType()).toUpperCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(emergencyType)) {
            // 类型是统计与应急预案分流的依据，不接受自由文本
            throw new IllegalArgumentException("异常类型不合法，可选：" + ALLOWED_TYPES);
        }
        if (StringUtils.isBlank(dto.getDescription())) {
            throw new IllegalArgumentException("情况描述不能为空（要能还原事件经过）");
        }
        if (dto.getTruckId() == null && StringUtils.isBlank(dto.getTruckPlate())) {
            throw new IllegalArgumentException("至少要能定位到具体车辆（车辆ID或车牌号）");
        }

        LocalDateTime now = LocalDateTime.now();
        OmsEmergencyDisposal entity = new OmsEmergencyDisposal();
        entity.setDisposalNo(generateDisposalNo(now));
        entity.setTransportTaskId(dto.getTransportTaskId());
        entity.setTransportOrderIds(joinIds(dto.getTransportOrderIds()));
        entity.setTruckId(dto.getTruckId());
        entity.setTruckPlate(dto.getTruckPlate());
        entity.setDriverId(dto.getDriverId());
        entity.setDriverName(dto.getDriverName());
        entity.setLongitude(dto.getLongitude());
        entity.setLatitude(dto.getLatitude());
        entity.setLocationDesc(dto.getLocationDesc());
        entity.setEmergencyType(emergencyType);
        entity.setDescription(truncate(dto.getDescription(), DESCRIPTION_MAX));
        entity.setCargoSummary(buildCargoSummary(dto.getTransportOrderIds()));
        entity.setStatus(STATUS_PENDING);
        entity.setCreateBy(dto.getOperatorId());
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        emergencyDisposalMapper.insert(entity);
        log.info("[应急处置] 登记成功 no={} truck={} type={} operator={}",
                entity.getDisposalNo(), entity.getTruckPlate(), emergencyType, dto.getOperatorId());
        return entity;
    }

    @Override
    public IPage<OmsEmergencyDisposal> page(EmergencyDisposalQueryDTO query) {
        EmergencyDisposalQueryDTO safe = query == null ? new EmergencyDisposalQueryDTO() : query;
        int page = safe.getPage() == null || safe.getPage() < 1 ? 1 : safe.getPage();
        int pageSize = safe.getPageSize() == null ? 20 : Math.min(Math.max(safe.getPageSize(), 1), 200);
        LambdaQueryWrapper<OmsEmergencyDisposal> wrapper = new LambdaQueryWrapper<>();
        if (safe.getStatus() != null) {
            wrapper.eq(OmsEmergencyDisposal::getStatus, safe.getStatus());
        }
        if (StringUtils.isNotBlank(safe.getTruckPlate())) {
            wrapper.like(OmsEmergencyDisposal::getTruckPlate, safe.getTruckPlate().trim());
        }
        if (StringUtils.isNotBlank(safe.getEmergencyType())) {
            wrapper.eq(OmsEmergencyDisposal::getEmergencyType, safe.getEmergencyType().trim().toUpperCase(Locale.ROOT));
        }
        wrapper.orderByDesc(OmsEmergencyDisposal::getCreateTime);
        return emergencyDisposalMapper.selectPage(new Page<>(page, pageSize), wrapper);
    }

    @Override
    public OmsEmergencyDisposal detail(Long id) {
        return id == null ? null : emergencyDisposalMapper.selectById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean close(Long id, String handleRemark, Long handlerId, String handlerName) {
        if (id == null || StringUtils.isBlank(handleRemark)) {
            return false;
        }
        OmsEmergencyDisposal exist = emergencyDisposalMapper.selectById(id);
        if (exist == null) {
            return false;
        }
        if (exist.getStatus() != null
                && (exist.getStatus() == STATUS_CLOSED || exist.getStatus() == STATUS_CANCELLED)) {
            // 已闭环/已取消不允许二次闭环：处置结论一旦落定就不能被覆盖
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<OmsEmergencyDisposal> wrapper = new LambdaUpdateWrapper<>();
        // 条件更新兜住并发：两个调度同时点闭环，只有第一条生效
        wrapper.eq(OmsEmergencyDisposal::getId, id)
                .in(OmsEmergencyDisposal::getStatus, STATUS_PENDING, STATUS_HANDLING)
                .set(OmsEmergencyDisposal::getStatus, STATUS_CLOSED)
                .set(OmsEmergencyDisposal::getHandleRemark, truncate(handleRemark, REMARK_MAX))
                .set(OmsEmergencyDisposal::getHandlerId, handlerId)
                .set(OmsEmergencyDisposal::getHandlerName, handlerName)
                .set(OmsEmergencyDisposal::getHandleTime, now)
                .set(OmsEmergencyDisposal::getUpdateTime, now);
        boolean updated = emergencyDisposalMapper.update(null, wrapper) > 0;
        if (updated) {
            log.info("[应急处置] 闭环 no={} handler={}", exist.getDisposalNo(), handlerName);
        }
        return updated;
    }

    /**
     * 生成处置单号：ED + yyyyMMdd + 6 位毫秒尾数。
     *
     * <p>不查库取序号（并发下要加锁/查最大号，代价高且易冲突）；
     * 毫秒尾数已足够区分同一天的量级，且单号只用于口头指代，不做业务外键。</p>
     */
    private String generateDisposalNo(LocalDateTime now) {
        String tail = String.format("%06d", now.getNano() / 1000 % 1000000);
        return "ED" + now.format(NO_DATE_FORMAT) + tail;
    }

    /**
     * 汇总装载货物清单快照：按运单取 oms_order_cargo，输出"品名×件数（重量）"逐行文本。
     *
     * <p>取不到运单（未传/查无货物）时给明确文案，而不是留空——
     * 事后看到空清单会分不清"当时真没货"还是"系统没记"。</p>
     */
    private String buildCargoSummary(List<Long> transportOrderIds) {
        if (transportOrderIds == null || transportOrderIds.isEmpty()) {
            return "未关联运单（按车辆维度处置，无清单可取）";
        }
        LambdaQueryWrapper<OrderCargo> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(OrderCargo::getTransportOrderId, transportOrderIds);
        List<OrderCargo> cargos = orderCargoService.list(wrapper);
        if (cargos == null || cargos.isEmpty()) {
            return "关联运单下无货物明细（共 " + transportOrderIds.size() + " 张运单）";
        }
        StringJoiner joiner = new StringJoiner("；");
        BigDecimal totalWeight = BigDecimal.ZERO;
        int totalQuantity = 0;
        for (OrderCargo cargo : cargos) {
            String name = StringUtils.defaultIfBlank(cargo.getName(), "未命名货物");
            int quantity = cargo.getQuantity() == null ? 0 : cargo.getQuantity();
            BigDecimal weight = cargo.getTotalWeight() != null ? cargo.getTotalWeight()
                    : (cargo.getWeight() == null ? BigDecimal.ZERO : cargo.getWeight());
            totalQuantity += quantity;
            totalWeight = totalWeight.add(weight);
            joiner.add(name + "×" + quantity + "（" + weight.stripTrailingZeros().toPlainString() + "kg）");
        }
        String detail = joiner.toString();
        String summary = "合计 " + totalQuantity + " 件 / " + totalWeight.stripTrailingZeros().toPlainString()
                + "kg；明细：" + detail;
        return truncate(summary, CARGO_SUMMARY_MAX);
    }

    /**
     * 运单ID集合 → 逗号分隔快照
     */
    private String joinIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        StringJoiner joiner = new StringJoiner(",");
        for (Long id : ids) {
            if (id != null) {
                joiner.add(String.valueOf(id));
            }
        }
        String joined = joiner.toString();
        return joined.isEmpty() ? null : joined;
    }

    /**
     * 按列宽截断，null 安全
     */
    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
