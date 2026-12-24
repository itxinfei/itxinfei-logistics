package com.itxinfei.logistics.service.support;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.support.XfTruckFuel;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 车辆油耗登记与油耗报表服务（《79》卡 E ① RPT-02）。
 *
 * <p>核心口径：百公里油耗 = Σ油量 / Σ里程 × 100。按车辆/车队汇总时先累加再相除，
 * 不对单条油耗取平均——短途小样本会把均值带偏。</p>
 */
public interface IPdTruckFuelService extends IService<XfTruckFuel> {

    /**
     * 分页查询油耗登记。
     *
     * @param page      页码
     * @param pageSize  页尺寸
     * @param truckId   车辆id，可空
     * @param startDate 统计日期起（含），可空
     * @param endDate   统计日期止（含），可空
     */
    IPage<XfTruckFuel> pageByCond(Integer page, Integer pageSize, Long truckId,
                                 LocalDate startDate, LocalDate endDate);

    /**
     * 新增登记（里程必须 > 0，否则百公里油耗无法计算）。
     *
     * @throws IllegalArgumentException 里程 <= 0 或油量为负
     */
    XfTruckFuel saveRecord(XfTruckFuel record);

    /** 修改登记（同样的入参校验，避免把里程改成 0）。 */
    void updateRecord(XfTruckFuel record);

    /** 删除登记（逻辑删除）。 */
    void deleteRecord(Long id);

    /**
     * 油耗报表：按车辆聚合 {@code [startDate, endDate]} 区间内的登记数据。
     *
     * @param startDate 起（含），必填
     * @param endDate   止（含），必填
     * @param truckId   只看某车，可空
     * @param fleetId   只看某车队（按 base_truck.fleet_id 过滤），可空
     * @return { rows: 按车辆聚合明细, total: 区间总体汇总, unit: "L/100km" }
     *         无登记数据时 rows 为空数组、total 各值为 0，由前端显示"未采集"
     */
    Map<String, Object> report(LocalDate startDate, LocalDate endDate, Long truckId, Long fleetId);

    /**
     * 批量取车辆车牌（报表与列表回显用，避免逐条查询）。
     */
    Map<Long, String> loadPlateMap(List<XfTruckFuel> records);

    /**
     * 取单车车牌（单条新增/修改回显用）；车辆不存在或无车牌时返回 null。
     */
    String loadPlate(Long truckId);
}
