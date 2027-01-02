package com.itxinfei.logistics.service.loadplan;

import com.itxinfei.logistics.DTO.LoadPlanStopDTO;

import java.util.List;
import java.util.Map;

/**
 * 整车多点装卸（FTL-01）：配载方案停靠序列的维护与现场执行。
 *
 * <p>口径：一趟车（一个配载方案）＝一条有序停靠序列。每个停靠点有类型（装/卸/装卸）、
 * 机构、地址、联系人、时间窗，并挂该点的装卸明细；现场按 seq 顺序到达、完成或跳过。
 * 已完成点的装卸量自动汇总回写 {@code work_load_plan} 的 loaded_* / unloaded_*，
 * 使方案装载量与现场一致（重算幂等，跳点不影响已发生事实）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface ILoadPlanStopService {

    /**
     * 查该方案的停靠序列（含每点明细、汇总、当前应执行点、完成度）。
     *
     * @param planId 配载方案ID
     * @return stops + 汇总视图
     */
    Map<String, Object> list(Long planId);

    /**
     * 按方案起点/终点生成一装一卸的初始停靠序列（已全部订单挂点），供调度在此基础上增点拆分。
     *
     * @param planId    配载方案ID
     * @param overwrite 已有序列时是否覆盖重建（已产生打卡记录的一律拒绝）
     * @param operatorId 操作人
     * @return 生成后的序列视图
     */
    Map<String, Object> generate(Long planId, boolean overwrite, Long operatorId);

    /**
     * 全量覆盖保存停靠序列（重排 + 明细重建）。
     *
     * <p>校验：seq 从 1 连续、每订单必有装点与卸点且装点先于卸点、装货合计重量不超过允许载重。
     * 已有打卡记录（status&gt;0）的方案不允许重排，避免抹掉现场事实。</p>
     */
    Map<String, Object> save(Long planId, List<LoadPlanStopDTO> stops, Long operatorId);

    /**
     * 到达打卡：待执行 → 已到达，写实际到达时间。
     *
     * @param picture 到达凭证（逗号分隔的多张图片 URL，可空）
     */
    Map<String, Object> arrive(Long planId, Long stopId, String picture, Long operatorId);

    /**
     * 完成打卡：写实际离开时间，并按已完成点重算方案装载/卸货汇总。
     *
     * <p>必须按顺序执行：前面还有未完成且未跳过的点时拒绝。
     * 未到达直接完成时，内部先补一次「待执行 → 已到达」再流转到「已完成」，
     * 两步都过状态机校验，保证不出现越过 ARRIVED 的跳变。</p>
     *
     * @param picture 离点凭证（逗号分隔的多张图片 URL，可空）
     */
    Map<String, Object> complete(Long planId, Long stopId, String picture, Long operatorId);

    /**
     * 跳过停靠点（现场无法送达等），必须填写原因；跳过的点不计入装卸汇总。
     */
    Map<String, Object> skip(Long planId, Long stopId, String reason, Long operatorId);
}
