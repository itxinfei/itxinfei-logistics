package com.itxinfei.logistics.controller.support;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.truck.TruckFuelDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.support.XfTruckFuel;
import com.itxinfei.logistics.entity.truck.XfTruck;
import com.itxinfei.logistics.mapper.truck.XfTruckMapper;
import com.itxinfei.logistics.service.support.IPdTruckFuelService;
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
 * 车辆油耗登记 + 油耗报表（《79》卡 E ① RPT-02）。
 *
 * <p>页面在管理端"报表 / 油耗"下，经 web-manager 聚合；本控制器只负责 base 域数据。</p>
 *
 * @author itxinfei
 * @since 2026-12-15
 */
@RestController
@RequestMapping("base/truck-fuel")
public class TruckFuelController {

    @Autowired
    private IPdTruckFuelService truckFuelService;

    @Autowired
    private XfTruckMapper truckMapper;

    /**
     * 分页查询油耗登记。
     */
    @GetMapping("/page")
    public PageResponse<TruckFuelDto> page(
            @RequestParam(name = "page") Integer page,
            @RequestParam(name = "pageSize") Integer pageSize,
            @RequestParam(name = "truckId", required = false) String truckId,
            @RequestParam(name = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(name = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        IPage<XfTruckFuel> result = truckFuelService.pageByCond(page, pageSize,
                IdConverter.toLong(truckId), startDate, endDate);
        Map<Long, String> plateMap = truckFuelService.loadPlateMap(result.getRecords());
        List<TruckFuelDto> items = result.getRecords().stream()
                .map(entity -> toDto(entity, plateMap.get(entity.getTruckId())))
                .toList();
        return PageResponse.<TruckFuelDto>builder()
                .items(items)
                .pagesize(pageSize)
                .page(page)
                .counts(result.getTotal())
                .pages(result.getPages())
                .build();
    }

    /**
     * 新增油耗登记。
     */
    @PostMapping("")
    public TruckFuelDto save(@RequestBody TruckFuelDto dto) {
        XfTruckFuel record = toEntity(dto);
        XfTruckFuel saved = truckFuelService.saveRecord(record);
        return toDto(saved, loadPlate(saved.getTruckId()));
    }

    /**
     * 修改油耗登记。
     */
    @PutMapping("/{id}")
    public TruckFuelDto update(@PathVariable(name = "id") String id, @RequestBody TruckFuelDto dto) {
        XfTruckFuel record = toEntity(dto);
        record.setId(IdConverter.toLong(id));
        truckFuelService.updateRecord(record);
        return toDto(record, loadPlate(record.getTruckId()));
    }

    /**
     * 删除油耗登记（逻辑删除）。
     */
    @DeleteMapping("/{id}")
    public Result delete(@PathVariable(name = "id") String id) {
        truckFuelService.deleteRecord(IdConverter.toLong(id));
        return Result.ok();
    }

    /**
     * 油耗报表：按车辆聚合区间数据，附区间总体汇总。
     *
     * <p>返回 {@code { rows, total, unit, collected }}；无登记时 {@code collected=false}，
     * 前端显示"未采集"，不用 0 冒充。</p>
     *
     * @param startDate 起（含），必填
     * @param endDate   止（含），必填
     * @param truckId   只看某车，可空
     * @param fleetId   只看某车队，可空
     */
    @GetMapping("/report")
    public Result report(
            @RequestParam(name = "startDate") @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(name = "endDate") @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate,
            @RequestParam(name = "truckId", required = false) String truckId,
            @RequestParam(name = "fleetId", required = false) String fleetId) {
        Map<String, Object> data = truckFuelService.report(startDate, endDate,
                IdConverter.toLong(truckId), IdConverter.toLong(fleetId));
        return Result.ok(data);
    }

    private XfTruckFuel toEntity(TruckFuelDto dto) {
        XfTruckFuel entity = new XfTruckFuel();
        BeanUtils.copyProperties(dto, entity);
        entity.setTruckId(IdConverter.toLong(dto.getTruckId()));
        return entity;
    }

    private String loadPlate(Long truckId) {
        if (truckId == null) {
            return null;
        }
        XfTruck truck = truckMapper.selectById(truckId);
        return truck == null ? null : truck.getLicensePlate();
    }

    private TruckFuelDto toDto(XfTruckFuel entity, String truckPlate) {
        TruckFuelDto dto = new TruckFuelDto();
        BeanUtils.copyProperties(entity, dto);
        dto.setId(IdConverter.toStr(entity.getId()));
        dto.setTruckId(IdConverter.toStr(entity.getTruckId()));
        dto.setTruckPlate(truckPlate);
        return dto;
    }
}
