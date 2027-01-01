package com.itxinfei.logistics.service.loadplan;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.LoadPlanAdjustDTO;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.LoadPlanDTO;
import com.itxinfei.logistics.DTO.LoadPlanQueryDTO;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.LoadPlanSealDTO;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;

import java.util.List;
import java.util.Map;

/**
 * 配载方案服务（C8《77》§8.3~§8.8）
 *
 * <p>所有写操作均在 WORK 本地事务内推进运输任务/运单/清单/方案，
 * 状态校验统一走 {@code StateTransitionValidator}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
public interface ILoadPlanService {

    /**
     * 确认配载方案：WORK 本地事务内创建/复用运单、运输任务、关联、方案、清单、司机作业单
     *
     * @param dto 确认入参（后端按真实货量重算并重做容量硬约束）
     * @return 方案 DTO
     * @throws IllegalArgumentException 参数或容量硬约束不满足
     */
    LoadPlanDTO confirm(LoadPlanConfirmDTO dto);

    /**
     * 方案详情（头 + 装车清单）
     */
    LoadPlanDTO detail(Long id);

    /**
     * 分页查询
     */
    Page<WorkLoadPlan> page(Integer page, Integer pageSize, LoadPlanQueryDTO query);

    /**
     * 按运输任务查方案（每个任务有且只有一个有效方案）
     */
    WorkLoadPlan findByTaskId(Long taskId);

    /**
     * 查询车辆/司机未完成占用（进行中任务数）
     *
     * @param truckId  车辆ID（可空）
     * @param driverId 司机ID（可空）
     * @return {truckId, driverId, count}
     */
    Map<String, Object> activeOccupancy(Long truckId, Long driverId);

    /**
     * 发车前调整清单（仅 CONFIRMED 状态允许；重算容量）
     */
    boolean adjust(Long id, LoadPlanAdjustDTO dto);

    /**
     * 装车/卸车扫码：幂等重复返回成功，全部事件追加落库
     */
    boolean scan(Long id, LoadPlanScanDTO dto);

    /**
     * 封签：所有清单行已装或人工豁免才可执行
     */
    boolean seal(Long id, LoadPlanSealDTO dto);

    /**
     * 发车前解封：SEALED → LOADING
     */
    boolean unseal(Long id, String remark);

    /**
     * 异常件人工豁免（补异常码与说明）
     */
    boolean manualConfirm(Long id, Long transportOrderId, String exceptionCode, String exceptionRemark);

    /**
     * 取消方案并释放资源
     */
    boolean cancel(Long id, String reason);

    /**
     * 发运：校验 SEALED → 运输任务进行中 + 司机作业单进行中 + 实际发车时间
     */
    boolean departure(Long id);

    /**
     * 到车卸车核验：校验卸车扫码 → 运输任务到达 + 方案 UNLOADED
     */
    boolean arrival(Long id);

    /**
     * 生成配载方案号（PL + yyyyMMdd + 6 位序列）
     */
    String generatePlanNo();

    /**
     * 批量查询在途占用（供调度侧装配候选车辆去重）
     */
    List<Long> listOccupiedTruckIds(List<Long> truckIds);
}
