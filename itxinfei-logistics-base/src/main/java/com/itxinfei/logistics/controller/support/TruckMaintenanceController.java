package com.itxinfei.logistics.controller.support;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.truck.TruckMaintenanceDto;
import com.itxinfei.logistics.DTO.truck.TruckMaintenanceDueDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.entity.support.XfTruckMaintenance;
import com.itxinfei.logistics.service.support.IPdTruckMaintenanceService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 车辆维保/保险/违章登记（CMP，见《81》T3）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@RestController
@RequestMapping("base/truck-maintenance")
public class TruckMaintenanceController {

    @Autowired
    private IPdTruckMaintenanceService truckMaintenanceService;

    /**
     * 分页查询登记记录。
     */
    @GetMapping("/page")
    public PageResponse<TruckMaintenanceDto> page(
            @RequestParam(name = "page") Integer page,
            @RequestParam(name = "pageSize") Integer pageSize,
            @RequestParam(name = "truckId", required = false) String truckId,
            @RequestParam(name = "type", required = false) Integer type,
            @RequestParam(name = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(name = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        IPage<XfTruckMaintenance> result = truckMaintenanceService.pageByCond(page, pageSize,
                IdConverter.toLong(truckId), type, startDate, endDate);
        // 车牌冗余展示：一次批量取本页车辆，避免逐条查询
        Map<Long, String> plateMap = loadPlateMap(result.getRecords());
        List<TruckMaintenanceDto> items = result.getRecords().stream()
                .map(entity -> toDto(entity, plateMap.get(entity.getTruckId())))
                .toList();
        return PageResponse.<TruckMaintenanceDto>builder()
                .items(items)
                .pagesize(pageSize)
                .page(page)
                .counts(result.getTotal())
                .pages(result.getPages())
                .build();
    }

    /**
     * 新增登记记录。
     */
    @PostMapping("")
    public TruckMaintenanceDto save(@RequestBody TruckMaintenanceDto dto) {
        XfTruckMaintenance record = toEntity(dto);
        XfTruckMaintenance saved = truckMaintenanceService.saveRecord(record);
        return toDto(saved, loadPlate(saved.getTruckId()));
    }

    /**
     * 修改登记记录。
     */
    @PutMapping("/{id}")
    public TruckMaintenanceDto update(@PathVariable(name = "id") String id,
                                      @RequestBody TruckMaintenanceDto dto) {
        XfTruckMaintenance record = toEntity(dto);
        record.setId(IdConverter.toLong(id));
        truckMaintenanceService.updateRecord(record);
        return toDto(record, loadPlate(record.getTruckId()));
    }

    /**
     * 删除登记记录（逻辑删除）。
     */
    @DeleteMapping("/{id}")
    public Result delete(@PathVariable(name = "id") String id) {
        truckMaintenanceService.deleteRecord(IdConverter.toLong(id));
        return Result.ok();
    }

    /**
     * 车辆维保频次统计（《79》卡 E ④ RPT-06 的"维修频次"数据源）。
     *
     * <p>只统计 {@code type=1 维保}：保险到期、违章处理不属于维修频次，混进来会让指标失真。
     * 返回按车辆的记录数与费用合计，供 web-manager 与趟次数据合并成利用率报表。</p>
     *
     * @param startDate 记录日期起（含），可空
     * @param endDate   记录日期止（含），可空
     */
    @GetMapping("/frequency")
    public Result frequency(
            @RequestParam(name = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(name = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        List<XfTruckMaintenance> records = truckMaintenanceService.list(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<XfTruckMaintenance>()
                        .eq(XfTruckMaintenance::getType, 1)
                        .ge(startDate != null, XfTruckMaintenance::getRecordDate, startDate)
                        .le(endDate != null, XfTruckMaintenance::getRecordDate, endDate));
        Map<Long, Map<String, Object>> byTruck = new java.util.LinkedHashMap<>();
        for (XfTruckMaintenance record : records) {
            if (record.getTruckId() == null) {
                continue;
            }
            Map<String, Object> row = byTruck.computeIfAbsent(record.getTruckId(), k -> {
                Map<String, Object> m = new java.util.HashMap<>();
                m.put("truckId", k);
                m.put("count", 0);
                m.put("amount", java.math.BigDecimal.ZERO);
                return m;
            });
            row.put("count", (Integer) row.get("count") + 1);
            if (record.getAmount() != null) {
                row.put("amount", ((java.math.BigDecimal) row.get("amount")).add(record.getAmount()));
            }
        }
        return Result.ok(Map.of("rows", new java.util.ArrayList<>(byTruck.values()), "collected", !records.isEmpty()));
    }

    private XfTruckMaintenance toEntity(TruckMaintenanceDto dto) {
        XfTruckMaintenance entity = new XfTruckMaintenance();
        BeanUtils.copyProperties(dto, entity);
        entity.setTruckId(IdConverter.toLong(dto.getTruckId()));
        return entity;
    }

    /**
     * 车辆 id → 车牌号（走租户插件，与当前登录租户一致）。
     */
    private Map<Long, String> loadPlateMap(List<XfTruckMaintenance> records) {
        return truckMaintenanceService.loadPlateMap(records);
    }

    /**
     * 单个车辆的车牌号（写接口回显用；查不到返回 null）。
     */
    private String loadPlate(Long truckId) {
        return truckMaintenanceService.loadPlate(truckId);
    }

    private TruckMaintenanceDto toDto(XfTruckMaintenance entity) {
        return toDto(entity, null);
    }

    private TruckMaintenanceDto toDto(XfTruckMaintenance entity, String truckPlate) {
        TruckMaintenanceDto dto = new TruckMaintenanceDto();
        BeanUtils.copyProperties(entity, dto);
        dto.setId(IdConverter.toStr(entity.getId()));
        dto.setTruckId(IdConverter.toStr(entity.getTruckId()));
        dto.setTruckPlate(truckPlate);
        // CMP-03④：保险单号属敏感信息，展示层统一脱敏（库内明文，写入端录入完整值）
        if (Integer.valueOf(2).equals(entity.getType())) {
            dto.setPolicyNo(SensitiveMasker.maskCertNo(entity.getPolicyNo()));
        }
        return dto;
    }

    /**
     * 按车辆ID批量取每车最近一条维保/保险的下次到期日（CMP-03③ 配载禁派装配用）。
     *
     * <p>type：1 维保 / 2 保险；每车每类型只返回最新登记的一条；
     * 无登记的车辆不出现在结果中（装配侧视为未登记，不拦截）。</p>
     */
    @GetMapping("/latest-due")
    public List<TruckMaintenanceDueDto> latestDue(@RequestParam(name = "truckIds") List<String> truckIds) {
        Map<Long, Map<Integer, LocalDate>> dueMap =
                truckMaintenanceService.latestDueByTruckIds(IdConverter.toLongList(truckIds));
        List<TruckMaintenanceDueDto> rows = new java.util.ArrayList<>();
        for (Map.Entry<Long, Map<Integer, LocalDate>> entry : dueMap.entrySet()) {
            for (Map.Entry<Integer, LocalDate> due : entry.getValue().entrySet()) {
                TruckMaintenanceDueDto row = new TruckMaintenanceDueDto();
                row.setTruckId(IdConverter.toStr(entry.getKey()));
                row.setType(due.getKey());
                row.setNextDate(due.getValue());
                rows.add(row);
            }
        }
        return rows;
    }
}
