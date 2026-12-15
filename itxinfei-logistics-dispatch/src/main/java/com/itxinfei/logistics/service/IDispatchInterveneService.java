package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.DispatchInterveneForm;

import java.util.List;
import java.util.Map;

/**
 * 调度人工干预（《79》卡 H-1）
 *
 * <p>职责边界：本服务只做「合规留痕 + 触发重跑 + 回读留痕」，
 * 阶段结果的可视化直接复用已有的 {@code /scheduleLog/{id}}（分组/线路/车次/车辆/司机）与
 * {@code /scheduleExceptionOrder/page}（被排除订单），不重复造一套聚合视图。</p>
 */
public interface IDispatchInterveneService {

    /**
     * 理由枚举选项（白名单唯一真源，前端下拉直接吃这个接口，避免前后端各写一份导致漂移）
     */
    List<Map<String, String>> reasonOptions();

    /**
     * 人工干预并重跑该机构调度任务。
     *
     * <p>顺序固定为「先留痕、后重跑」：留痕失败必须阻断重跑（FR-75 合规要求，
     * 不允许出现无留痕的调度改写）。</p>
     *
     * @return 干预回执：jobId、留痕id、重跑后的最新执行日志（logId/status/times/error）
     */
    Map<String, Object> rerun(DispatchInterveneForm form);

    /**
     * 该机构调度任务的干预留痕（按 jobId 查 oms_decision_log，倒序）
     *
     * @param orgId 机构ID
     * @param limit 条数上限（1~50，缺省 10）
     */
    List<Map<String, Object>> records(Long orgId, Integer limit);
}
