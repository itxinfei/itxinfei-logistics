package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 调度执行与人工干预内部 Feign（《79》卡 H-1）
 *
 * <p>itxinfei-logistics-dispatch 没有独立的 *-api 模块（调度能力只对管理端聚合暴露，
 * 业务服务之间不直接调调度），所以按本仓既有做法（同 {@code MessageTemplateFeign}）在
 * web-manager 内声明本地 Feign 接口，路径与 dispatch 控制器逐一对应。</p>
 *
 * <p>接口分组：</p>
 * <ul>
 *   <li>执行记录与阶段结果：{@code /scheduleLog/page}、{@code /scheduleLog/{id}}（分组/线路/车次/车辆/司机）</li>
 *   <li>被排除订单：{@code /scheduleExceptionOrder/page}</li>
 *   <li>人工干预：{@code /dispatch-intervene/reasons|rerun|records}</li>
 * </ul>
 */
@FeignClient(name = "itxinfei-logistics-dispatch")
public interface DispatchOpsFeign {

    /**
     * 执行记录分页（按机构查；不传 jobId 时 dispatch 侧按 orgId 反查任务）
     *
     * <p>dispatch 侧返回 {@code PageResponse}（page/pagesize/pages/counts/items）而不是 {@code Result}，
     * 这里用 Map 接住，由控制器统一包成 {@code Result.ok().put("data", ...)}——
     * 否则前端 request 拦截器读不到 {@code code} 字段，会把正常响应当失败。</p>
     */
    @GetMapping("/scheduleLog/page")
    Map<String, Object> logPage(@RequestParam(value = "page", required = false) Integer page,
                                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                                @RequestParam(value = "orgId", required = false) Long orgId,
                                @RequestParam(value = "jobId", required = false) Long jobId);

    /**
     * 单次执行详情：订单分组 + 采用的线路 + 车次/车辆/司机。
     *
     * <p>同样返回裸 DTO（{@code ScheduleJobLogDTO}），用 Map 接住后由控制器统一包装。</p>
     */
    @GetMapping("/scheduleLog/{id}")
    Map<String, Object> logDetail(@PathVariable("id") Long id);

    /** 异常调度单分页（被排除的订单及原因） */
    @GetMapping("/scheduleExceptionOrder/page")
    Result exceptionPage(@RequestParam(value = "page", required = false) Integer page,
                         @RequestParam(value = "pageSize", required = false) Integer pageSize,
                         @RequestParam(value = "status", required = false) Integer status,
                         @RequestParam(value = "orgId", required = false) Long orgId);

    /** 干预理由枚举 */
    @GetMapping("/dispatch-intervene/reasons")
    Result interveneReasons();

    /** 人工干预并重跑 */
    @PostMapping("/dispatch-intervene/rerun")
    Result interveneRerun(@RequestBody Map<String, Object> form);

    /** 干预留痕 */
    @GetMapping("/dispatch-intervene/records")
    Result interveneRecords(@RequestParam("orgId") Long orgId,
                            @RequestParam(value = "limit", required = false) Integer limit);

    // ---------- FEAT-006 人工排线 / 波次 ----------
    // 口径：一张排线即一波，生成时定执行顺序 seq + 预计里程；整批指派/撤回复用配载链路（批3）。

    /** 生成排线（订单ids + 线路id可空 + 备注） */
    @PostMapping("/routePlan/generate")
    Result routePlanGenerate(@RequestBody Map<String, Object> body);

    /** 排线分页 */
    @GetMapping("/routePlan/page")
    Result routePlanPage(@RequestParam(value = "page", required = false) Integer page,
                         @RequestParam(value = "pageSize", required = false) Integer pageSize,
                         @RequestParam(value = "status", required = false) Integer status,
                         @RequestParam(value = "lineId", required = false) Long lineId);

    /** 排线详情（含按 seq 升序的执行顺序） */
    @GetMapping("/routePlan/{id}")
    Result routePlanDetail(@PathVariable("id") Long id);

    /** 取消排线（仅草稿态） */
    @PutMapping("/routePlan/{id}/cancel")
    Result routePlanCancel(@PathVariable("id") Long id,
                           @RequestParam(value = "reason", required = false) String reason);

    /**
     * 回填整批指派结果（配载方案已确认、OMS 订单已回写后调用）。
     *
     * <p>body：{@code {workPlanId, workTaskId, truckId}}。dispatch 侧只更新排线自身状态
     * （草稿→已指派 + 产出回写），不碰配载与订单，失败时由 BFF 抛业务异常提示重试。</p>
     */
    @PutMapping("/routePlan/{id}/assign-status")
    Result routePlanAssignStatus(@PathVariable("id") Long id, @RequestBody Map<String, Object> body);

    /** 整批撤回（排线侧回退为草稿并清空指派产出；配载/作业单由 BFF 先处理完） */
    @PutMapping("/routePlan/{id}/withdraw")
    Result routePlanWithdraw(@PathVariable("id") Long id,
                             @RequestParam(value = "reason", required = false) String reason);

    // ---------- M3 智能路径重算（《113》§SPEC-3）----------
    // 口径：机构级线路重选 + 人工确认闭环；端点与 dispatch RoutePlanController 一一对应，BFF 只做薄转发。

    /** 手动触发路径重算（仅已指派排线） */
    @PostMapping("/routePlan/{id}/recalculate")
    Result routePlanRecalculate(@PathVariable("id") Long id,
                                @RequestParam(value = "operatorId", required = false) Long operatorId);

    /** 确认路线建议（切生效，版本+1） */
    @PostMapping("/routePlan/{id}/recalc/confirm")
    Result routePlanRecalcConfirm(@PathVariable("id") Long id,
                                  @RequestParam(value = "operatorId", required = false) Long operatorId);

    /** 驳回路线建议（保留原线路） */
    @PostMapping("/routePlan/{id}/recalc/reject")
    Result routePlanRecalcReject(@PathVariable("id") Long id,
                                 @RequestParam(value = "operatorId", required = false) Long operatorId,
                                 @RequestParam(value = "reason", required = false) String reason);

    /** 路线历史版本（最近变更在前） */
    @GetMapping("/routePlan/{id}/versions")
    Result routePlanVersions(@PathVariable("id") Long id);

    // ---------- 末端 TSP 重算（《109》§SPEC-3 / M3 缺口 6）----------
    // 口径：与干线重算不同，末端改的是快递员手上取派件任务的执行顺序（route_seq），直接生效无需确认。

    /**
     * 手动重排某快递员的剩余末端路线。
     *
     * <p>dispatch 侧 {@code TerminalRouteController#recalculate} 返回裸 {@code TerminalRouteResult}
     * （非 {@code Result}），这里用 Map 接住、由控制器统一包成 {@code Result.ok().put("data", ...)}，
     * 口径同 {@link #logPage}——直接用 {@code Result} 解码会因缺 code/msg 得到空壳。</p>
     */
    @PostMapping("/terminalRoute/recalculate")
    Map<String, Object> terminalRouteRecalculate(@RequestParam("courierId") Long courierId,
                                                 @RequestParam(value = "reason", required = false) String reason);

    /**
     * 查某快递员当前末端路线（按 route_seq 升序）。
     *
     * <p>dispatch 侧 {@code TerminalRouteController#todayRoute} 返回裸 {@code List<CourierRoutePointDTO>}
     * （顶层是 JSON 数组），这里必须用 List 接住；声明成 {@code Result} 会在解码时报
     * {@code Cannot deserialize value of type Result from Array value}，BFF 侧直接 500。</p>
     */
    @GetMapping("/terminalRoute/today")
    List<Map<String, Object>> terminalRouteToday(@RequestParam("courierId") Long courierId);

    /**
     * 人工调序：按管理端拖拽排定的任务顺序回写末端路线（《109》§4.2 人工微调）。
     *
     * <p>body：{@code {courierId, taskIds:[...]}}；dispatch 侧同样返回裸 {@code TerminalRouteResult}，
     * 仍用 Map 接住由控制器包成 {@code Result.ok().put("data", ...)}。</p>
     */
    @PostMapping("/terminalRoute/adjust")
    Map<String, Object> terminalRouteAdjust(@RequestBody Map<String, Object> body);
}
