package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.RoutePlanDetailDTO;
import com.itxinfei.logistics.DTO.RoutePlanGenerateDTO;
import com.itxinfei.logistics.entity.RoutePlanEntity;

/**
 * 人工排线 / 波次服务（FEAT-006）
 *
 * <p>一张排线即一波：{@link #generate} 产出「执行顺序 seq + 预计里程」，
 * 整批指派/撤回见 {@code RoutePlanController} 与批3实现。</p>
 */
public interface IRoutePlanService extends IService<RoutePlanEntity> {

    /**
     * 生成排线（状态=草稿），顺序规则：时效优先 → 大件优先 → 订单id。
     *
     * @param dto 订单id列表 + 线路id（可空）+ 备注
     * @return 排线详情（含按 seq 升序明细）
     */
    RoutePlanDetailDTO generate(RoutePlanGenerateDTO dto);

    /**
     * 排线详情：排线头 + 按 seq 升序明细
     */
    RoutePlanDetailDTO detail(Long id);

    /**
     * 分页查询排线
     */
    Page<RoutePlanEntity> page(Page<RoutePlanEntity> page, Integer status, Long lineId);

    /**
     * 取消排线（仅草稿态；已指派走整批撤回）
     */
    void cancel(Long id, String reason);

    /**
     * 回填整批指派结果（仅草稿态可指派）：状态→已指派，记录车辆/方案/任务 id。
     *
     * <p>由管理端聚合层在完成配载确认后回调；重复指派被拒（状态不为草稿），避免一物多派。</p>
     *
     * @param id          排线id
     * @param workPlanId  配载方案id（work_load_plan.id）
     * @param workTaskId  运输任务id（task_transport.id）
     * @param truckId     承运车辆id
     */
    void markAssigned(Long id, Long workPlanId, Long workTaskId, Long truckId);

    /**
     * 整批撤回（仅已指派态）：状态回草稿，清空指派产出，使排线可重新指派。
     *
     * <p>配载方案的取消与司机作业单作废由调用方（管理端聚合层）完成，本方法只负责排线侧状态与产出清理。</p>
     *
     * @param id     排线id
     * @param reason 撤回原因（写进备注）
     */
    void markWithdrawn(Long id, String reason);
}
