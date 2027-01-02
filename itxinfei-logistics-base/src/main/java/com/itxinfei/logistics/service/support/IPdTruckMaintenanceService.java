package com.itxinfei.logistics.service.support;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.support.XfTruckMaintenance;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 车辆维保/保险/违章登记服务（CMP，见《81》T3）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
public interface IPdTruckMaintenanceService extends IService<XfTruckMaintenance> {

    /**
     * 分页查询登记记录。
     *
     * @param page      页码
     * @param pageSize  页尺寸
     * @param truckId   车辆ID，可空
     * @param type      类型（1 维保 / 2 保险 / 3 违章），可空
     * @param startDate 记录日期起（含），可空
     * @param endDate   记录日期止（含），可空
     */
    IPage<XfTruckMaintenance> pageByCond(Integer page, Integer pageSize, Long truckId, Integer type,
                                         LocalDate startDate, LocalDate endDate);

    /**
     * 新增登记记录。
     */
    XfTruckMaintenance saveRecord(XfTruckMaintenance record);

    /**
     * 修改登记记录（按 id 全字段覆盖）。
     */
    void updateRecord(XfTruckMaintenance record);

    /**
     * 删除登记记录（逻辑删除）。
     */
    void deleteRecord(Long id);

    /**
     * 批量取车辆车牌（列表回显用，避免逐条查询）。
     */
    Map<Long, String> loadPlateMap(List<XfTruckMaintenance> records);

    /**
     * 取单车车牌（单条新增/修改回显用）；车辆不存在或无车牌时返回 null。
     */
    String loadPlate(Long truckId);

    /**
     * 按车辆ID批量取每车「最近一条」维保/保险登记的下次到期日（CMP-03③ 配载禁派装配用）。
     *
     * <p>口径：每车每类型（1 维保 / 2 保险）取 record_date、id 最大的一条的 {@code nextDate}
     * ——下次到期日以最新登记为准（最新一次保养决定了下次保养日；续保同理）。
     * 车辆无对应类型登记时 Map 中不含该键（装配侧视为未登记，不拦截）。</p>
     *
     * @param truckIds 车辆ID列表
     * @return truckId → (type=1 → maintenanceDue, type=2 → insuranceExpire)
     */
    Map<Long, Map<Integer, LocalDate>> latestDueByTruckIds(List<Long> truckIds);
}
