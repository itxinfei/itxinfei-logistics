package com.itxinfei.logistics.service.support.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.support.XfTruckFuel;
import com.itxinfei.logistics.entity.truck.XfTruck;
import com.itxinfei.logistics.mapper.support.XfTruckFuelMapper;
import com.itxinfei.logistics.mapper.truck.XfTruckMapper;
import com.itxinfei.logistics.service.support.IPdTruckFuelService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 车辆油耗登记与报表实现（《79》卡 E ① RPT-02）。
 *
 * <p>实现取舍：聚合在内存里做（按登记区间取列表再分组），因为油耗登记是人工录入、
 * 量级有限（车队规模 × 月份 × 若干次加油）；等接入 OBD 日级数据后再下沉为 SQL 聚合。</p>
 */
@Service
public class XfTruckFuelServiceImpl extends ServiceImpl<XfTruckFuelMapper, XfTruckFuel>
        implements IPdTruckFuelService {

    @Autowired
    private XfTruckMapper truckMapper;

    @Override
    public IPage<XfTruckFuel> pageByCond(Integer page, Integer pageSize, Long truckId,
                                         LocalDate startDate, LocalDate endDate) {
        LambdaQueryWrapper<XfTruckFuel> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(truckId != null, XfTruckFuel::getTruckId, truckId)
                .ge(startDate != null, XfTruckFuel::getFuelDate, startDate)
                .le(endDate != null, XfTruckFuel::getFuelDate, endDate)
                .orderByDesc(XfTruckFuel::getFuelDate)
                .orderByDesc(XfTruckFuel::getId);
        return page(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)),
                wrapper);
    }

    @Override
    public XfTruckFuel saveRecord(XfTruckFuel record) {
        validate(record);
        if (record.getSource() == null) {
            record.setSource(XfTruckFuel.SOURCE_MANUAL);
        }
        save(record);
        return record;
    }

    @Override
    public void updateRecord(XfTruckFuel record) {
        if (record.getId() == null) {
            throw new IllegalArgumentException("油耗登记 id 不能为空");
        }
        validate(record);
        updateById(record);
    }

    @Override
    public void deleteRecord(Long id) {
        removeById(id);
    }

    /**
     * 入参校验：里程必须为正、油量不得为负。
     *
     * <p>表上还有 CHECK 兜底，这里提前拦是为了给出可读报错，而不是让用户看数据库约束异常。</p>
     */
    private void validate(XfTruckFuel record) {
        if (record.getTruckId() == null) {
            throw new IllegalArgumentException("车辆不能为空");
        }
        if (record.getFuelDate() == null) {
            throw new IllegalArgumentException("统计日期不能为空");
        }
        if (record.getMileage() == null || record.getMileage().signum() <= 0) {
            throw new IllegalArgumentException("行驶里程必须大于 0（百公里油耗的分母）");
        }
        if (record.getFuelVolume() == null) {
            throw new IllegalArgumentException("加油量不能为空");
        }
        if (record.getFuelVolume().signum() < 0) {
            throw new IllegalArgumentException("加油量不能为负");
        }
        if (record.getAmount() != null && record.getAmount().signum() < 0) {
            throw new IllegalArgumentException("油费金额不能为负");
        }
    }

    @Override
    public Map<String, Object> report(LocalDate startDate, LocalDate endDate, Long truckId, Long fleetId) {
        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException("报表区间不能为空");
        }
        if (endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("区间起止不合法（结束早于开始）");
        }

        // 车队过滤：先拿到该车队车辆 id 集合；车队为空时直接返回空报表，避免误报全量
        List<Long> fleetTruckIds = null;
        if (fleetId != null) {
            fleetTruckIds = truckMapper.selectList(new LambdaQueryWrapper<XfTruck>()
                            .eq(XfTruck::getFleetId, fleetId))
                    .stream().map(XfTruck::getId).filter(Objects::nonNull).toList();
            if (fleetTruckIds.isEmpty()) {
                return buildResult(List.of(), new BigDecimal("0"), new BigDecimal("0"), BigDecimal.ZERO);
            }
        }

        LambdaQueryWrapper<XfTruckFuel> wrapper = new LambdaQueryWrapper<XfTruckFuel>()
                .ge(XfTruckFuel::getFuelDate, startDate)
                .le(XfTruckFuel::getFuelDate, endDate)
                .eq(truckId != null, XfTruckFuel::getTruckId, truckId)
                .in(fleetTruckIds != null, XfTruckFuel::getTruckId, fleetTruckIds);
        List<XfTruckFuel> records = list(wrapper);

        // 按车辆聚合：先分别累加里程与油量，最后统一相除
        Map<Long, List<XfTruckFuel>> byTruck = records.stream()
                .filter(r -> r.getTruckId() != null)
                .collect(Collectors.groupingBy(XfTruckFuel::getTruckId, LinkedHashMap::new, Collectors.toList()));

        Map<Long, String> plateMap = records.isEmpty() ? Map.of() : loadPlateMap(records);
        List<Map<String, Object>> rows = new ArrayList<>(byTruck.size());
        BigDecimal allMileage = BigDecimal.ZERO;
        BigDecimal allVolume = BigDecimal.ZERO;
        BigDecimal allAmount = BigDecimal.ZERO;

        for (Map.Entry<Long, List<XfTruckFuel>> entry : byTruck.entrySet()) {
            BigDecimal mileage = BigDecimal.ZERO;
            BigDecimal volume = BigDecimal.ZERO;
            BigDecimal amount = BigDecimal.ZERO;
            for (XfTruckFuel r : entry.getValue()) {
                mileage = mileage.add(nullToZero(r.getMileage()));
                volume = volume.add(nullToZero(r.getFuelVolume()));
                amount = amount.add(nullToZero(r.getAmount()));
            }
            allMileage = allMileage.add(mileage);
            allVolume = allVolume.add(volume);
            allAmount = allAmount.add(amount);

            Map<String, Object> row = new HashMap<>();
            row.put("truckId", entry.getKey());
            row.put("truckPlate", plateMap.get(entry.getKey()));
            row.put("recordCount", entry.getValue().size());
            row.put("mileage", mileage);
            row.put("fuelVolume", volume);
            row.put("amount", amount);
            row.put("fuelPer100km", fuelPer100km(volume, mileage));
            rows.add(row);
        }
        // 油耗从高到低排，最费油的车排最前
        rows.sort((a, b) -> compareFuelDesc(a.get("fuelPer100km"), b.get("fuelPer100km")));
        return buildResult(rows, allMileage, allVolume, allAmount);
    }

    private Map<String, Object> buildResult(List<Map<String, Object>> rows, BigDecimal mileage,
                                           BigDecimal volume, BigDecimal amount) {
        Map<String, Object> total = new HashMap<>();
        total.put("recordCount", rows.stream()
                .mapToInt(r -> (Integer) r.getOrDefault("recordCount", 0)).sum());
        total.put("mileage", mileage);
        total.put("fuelVolume", volume);
        total.put("amount", amount);
        total.put("fuelPer100km", fuelPer100km(volume, mileage));

        Map<String, Object> vo = new HashMap<>();
        vo.put("rows", rows);
        vo.put("total", total);
        vo.put("unit", "L/100km");
        // 空数据由前端显示"未采集"，这里不返回 0 去冒充真实值
        vo.put("collected", !rows.isEmpty());
        return vo;
    }

    /** 百公里油耗 = 油量 / 里程 × 100，保留两位；里程为 0 返回 null（不返回 0 冒充） */
    private BigDecimal fuelPer100km(BigDecimal volume, BigDecimal mileage) {
        if (mileage == null || mileage.signum() <= 0) {
            return null;
        }
        return volume.multiply(new BigDecimal("100")).divide(mileage, 2, RoundingMode.HALF_UP);
    }

    private int compareFuelDesc(Object a, Object b) {
        BigDecimal va = a instanceof BigDecimal d ? d : null;
        BigDecimal vb = b instanceof BigDecimal d ? d : null;
        if (va == null && vb == null) {
            return 0;
        }
        // 无油耗值的排最后
        if (va == null) {
            return 1;
        }
        if (vb == null) {
            return -1;
        }
        return vb.compareTo(va);
    }

    private BigDecimal nullToZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    @Override
    public Map<Long, String> loadPlateMap(List<XfTruckFuel> records) {
        List<Long> truckIds = records.stream()
                .map(XfTruckFuel::getTruckId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (truckIds.isEmpty()) {
            return Map.of();
        }
        return truckMapper.selectBatchIds(truckIds).stream()
                .filter(t -> t.getId() != null && StringUtils.isNotBlank(t.getLicensePlate()))
                .collect(Collectors.toMap(XfTruck::getId, XfTruck::getLicensePlate, (a, b) -> a));
    }

    @Override
    public String loadPlate(Long truckId) {
        if (truckId == null) {
            return null;
        }
        XfTruck truck = truckMapper.selectById(truckId);
        return truck == null ? null : truck.getLicensePlate();
    }
}
