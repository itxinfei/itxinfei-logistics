package com.itxinfei.logistics.service.carrier;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.carrier.CarrierKpiDto;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.carrier.CarrierKpiMonth;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.mapper.carrier.CarrierKpiMonthMapper;
import com.itxinfei.logistics.mapper.carrier.XfCarrierMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 承运商月度绩效快照实现（《79》卡 F ②）。
 *
 * <p>写入是整批覆盖：同 (租户, 月份, 承运商) 已存在则更新，不存在则插入。
 * 重跑同一月份不会产生重复行（表上有 uk_tenant_carrier_month 兜底）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@Slf4j
@Service
public class CarrierKpiServiceImpl extends ServiceImpl<CarrierKpiMonthMapper, CarrierKpiMonth>
        implements ICarrierKpiService {

    @Autowired
    private XfCarrierMapper carrierMapper;

    /** 单批行数上限（与分页每页上限同口径，防超大 List 造成长事务/DB 压力，R-base-004） */
    private static final int MAX_BATCH_ROWS = 500;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchSave(List<CarrierKpiDto> rows, Long operatorId) {
        if (rows == null || rows.isEmpty()) {
            return 0;
        }
        if (rows.size() > MAX_BATCH_ROWS) {
            throw new IllegalArgumentException("单批最多 " + MAX_BATCH_ROWS + " 行");
        }
        // 先做全量校验，任一非法即整体不落（覆盖式写入的既有口径）
        for (CarrierKpiDto dto : rows) {
            if (dto == null || dto.getCarrierId() == null) {
                throw new IllegalArgumentException("承运商id不能为空");
            }
            if (StringUtils.isBlank(dto.getStatMonth())) {
                throw new IllegalArgumentException("统计月份不能为空");
            }
            try {
                YearMonth.parse(dto.getStatMonth().trim());
            } catch (Exception e) {
                throw new IllegalArgumentException("月份格式应为 yyyy-MM");
            }
        }

        LocalDateTime now = LocalDateTime.now();

        // 批量预载，消除循环内逐行 selectOne/selectById 的 N+1（R-base-004）：
        // 1) 既有快照行：按 (月份, 承运商) 装 Map；2) 承运商名称：一次 selectBatchIds
        List<String> months = rows.stream().map(d -> YearMonth.parse(d.getStatMonth().trim()).toString()).distinct().toList();
        List<Long> carrierIds = rows.stream().map(CarrierKpiDto::getCarrierId).distinct().toList();
        Map<String, CarrierKpiMonth> existingMap = new LinkedHashMap<>();
        for (CarrierKpiMonth row : baseMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CarrierKpiMonth>()
                .in(CarrierKpiMonth::getStatMonth, months)
                .in(CarrierKpiMonth::getCarrierId, carrierIds))) {
            existingMap.put(row.getStatMonth() + "|" + row.getCarrierId(), row);
        }
        Map<Long, String> carrierNames = new LinkedHashMap<>();
        for (XfCarrier carrier : carrierMapper.selectByIds(carrierIds)) {
            carrierNames.put(carrier.getId(), carrier.getName());
        }

        int saved = 0;
        for (CarrierKpiDto dto : rows) {
            String statMonth = YearMonth.parse(dto.getStatMonth().trim()).toString();
            CarrierKpiMonth existing = existingMap.get(statMonth + "|" + dto.getCarrierId());
            CarrierKpiMonth entity = existing == null ? new CarrierKpiMonth() : existing;
            entity.setStatMonth(statMonth);
            entity.setCarrierId(dto.getCarrierId());
            entity.setCarrierName(resolveCarrierName(dto.getCarrierId(), dto.getCarrierName(), carrierNames));
            entity.setTaskCount(nvl(dto.getTaskCount()));
            entity.setOnTimeCount(nvl(dto.getOnTimeCount()));
            entity.setLateCount(nvl(dto.getLateCount()));
            entity.setOnTimeRate(dto.getOnTimeRate());
            entity.setExceptionCount(nvl(dto.getExceptionCount()));
            entity.setExceptionRate(dto.getExceptionRate());
            entity.setClaimAmount(dto.getClaimAmount() == null ? BigDecimal.ZERO : dto.getClaimAmount());
            entity.setSigmaFlag(dto.getSigmaFlag() == null ? CarrierKpiMonth.SIGMA_NORMAL : dto.getSigmaFlag());
            entity.setSigmaZ(dto.getSigmaZ());
            entity.setComputeTime(now);
            entity.setUpdateBy(operatorId);
            entity.setUpdateTime(now);
            if (existing == null) {
                entity.setCreateBy(operatorId);
                entity.setCreateTime(now);
                try {
                    save(entity);
                } catch (DuplicateKeyException e) {
                    // 并发批量写入撞 uk_tenant_carrier_month：另一事务已落行，转更新既有行
                    CarrierKpiMonth concurrent = lambdaQuery()
                            .eq(CarrierKpiMonth::getStatMonth, statMonth)
                            .eq(CarrierKpiMonth::getCarrierId, dto.getCarrierId())
                            .one();
                    if (concurrent != null) {
                        entity.setId(concurrent.getId());
                        updateById(entity);
                    }
                }
            } else {
                updateById(entity);
            }
            saved++;
        }
        log.info("[承运商绩效] 批量写入完成: 行数={}, operator={}", saved, operatorId);
        return saved;
    }

    @Override
    public IPage<CarrierKpiMonth> page(Integer page, Integer pageSize, String month, Long carrierId) {
        return lambdaQuery()
                .eq(StringUtils.isNotBlank(month), CarrierKpiMonth::getStatMonth, month)
                .eq(carrierId != null, CarrierKpiMonth::getCarrierId, carrierId)
                .orderByDesc(CarrierKpiMonth::getStatMonth)
                .orderByDesc(CarrierKpiMonth::getTaskCount)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)));
    }

    @Override
    public Map<String, Object> summary(String month) {
        // 非法月份必须转 400 语义，不能抛 DateTimeParseException 让全局兜底成 500（R-base-003）
        String statMonth;
        try {
            statMonth = StringUtils.isBlank(month)
                    ? YearMonth.now().toString()
                    : YearMonth.parse(month.trim()).toString();
        } catch (Exception e) {
            throw new IllegalArgumentException("月份格式应为 yyyy-MM");
        }
        List<CarrierKpiMonth> rows = lambdaQuery()
                .eq(CarrierKpiMonth::getStatMonth, statMonth)
                .list();

        int taskCount = 0;
        int onTime = 0;
        int late = 0;
        int exceptionCount = 0;
        int flagged = 0;
        BigDecimal claimAmount = BigDecimal.ZERO;
        for (CarrierKpiMonth row : rows) {
            taskCount += row.getTaskCount() == null ? 0 : row.getTaskCount();
            onTime += row.getOnTimeCount() == null ? 0 : row.getOnTimeCount();
            late += row.getLateCount() == null ? 0 : row.getLateCount();
            exceptionCount += row.getExceptionCount() == null ? 0 : row.getExceptionCount();
            claimAmount = claimAmount.add(row.getClaimAmount() == null ? BigDecimal.ZERO : row.getClaimAmount());
            if (row.getSigmaFlag() != null && row.getSigmaFlag() != CarrierKpiMonth.SIGMA_NORMAL) {
                flagged++;
            }
        }
        int arrived = onTime + late;

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("month", statMonth);
        vo.put("carrierCount", rows.size());
        vo.put("taskCount", taskCount);
        vo.put("onTimeRate", arrived == 0 ? null
                : BigDecimal.valueOf(onTime * 100.0 / arrived).setScale(2, RoundingMode.HALF_UP));
        vo.put("exceptionCount", exceptionCount);
        vo.put("claimAmount", claimAmount);
        vo.put("flaggedCount", flagged);
        vo.put("collected", !rows.isEmpty());
        return vo;
    }

    private int nvl(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * 承运商名称：调用方没给就按 id 回查档案。
     *
     * <p>快照要冗余名称，是为了承运商改名/归档后历史月份仍能显示当时的名字；
     * 但调用方（web-manager）拿 name 需要额外一次远程查询，所以这里兜底补。</p>
     */
    private String resolveCarrierName(Long carrierId, String provided, Map<Long, String> preloaded) {
        if (StringUtils.isNotBlank(provided)) {
            return provided;
        }
        String name = preloaded.get(carrierId);
        if (name != null) {
            return name;
        }
        // 预载未命中（档案缺失）时回查一次，保持既有兜底语义
        XfCarrier carrier = carrierMapper.selectById(carrierId);
        return carrier == null ? null : carrier.getName();
    }
}
