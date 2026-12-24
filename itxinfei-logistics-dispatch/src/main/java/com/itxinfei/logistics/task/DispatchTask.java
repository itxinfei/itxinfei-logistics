package com.itxinfei.logistics.task;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderLineSimpleDTO;
import com.itxinfei.logistics.DTO.OrderLineTripsTruckDriverDTO;
import com.itxinfei.logistics.service.IBusinessOperationService;
import com.itxinfei.logistics.service.IScheduleJobService;
import com.itxinfei.logistics.service.ITaskOrderClassifyService;
import com.itxinfei.logistics.service.ITaskRoutePlanningService;
import com.itxinfei.logistics.service.ITaskTripsSchedulingService;
import com.itxinfei.logistics.utils.IdConvert;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import java.util.List;
/**
 * 调度任务，每个机构都有一个任务
 */
@Slf4j
@Component("dispatchTask")
public class DispatchTask {
    @Autowired
    private ITaskOrderClassifyService orderClassifyService;
    @Autowired
    private ITaskTripsSchedulingService truckSchedulingService;
    @Autowired
    private ITaskRoutePlanningService routePlanningService;
    @Autowired
    private IBusinessOperationService businessOperationService;
    /**
     * ScheduleJobServiceImpl 已注入本类，此处反向注入用 @Lazy 打破循环依赖
     */
    @Autowired
    @Lazy
    private IScheduleJobService scheduleJobService;

    /**
     * 分片闸门开关（R-dispatch-004）：XXL-Job admin 路由策略决定本段是否必要。
     * <p>true（默认）= 分片数 &gt; 1 时只由 0 号分片执行，防止「分片广播」下同一机构被多实例重复调度；
     * 若 admin 明确配的是「第一个/故障转移」，本段冗余可置 false 关闭。</p>
     */
    @Value("${xxl.job.dispatch.shard-index-check:true}")
    private boolean shardIndexCheck;

    /**
     * 执行单个机构的智能调度全链路（订单分类 → 路线规划 → 运输任务 → 车次车辆司机）
     */
    public void run(Long businessId, String params, Long jobId, Long logId) {
        String LOGID = businessId + "" + System.currentTimeMillis();
        log.info("[{}]TestTask定时任务正在执行，参数为：{},{},{},{}", LOGID, businessId, params, jobId, logId);

        // 订单分类
        List<OrderClassifyGroupDTO> orderClassifys = orderClassifyService.execute(businessId, jobId, logId);
        log.info("[{}] 订单分类完成:{}", LOGID, orderClassifys);

        // 路线规划
        List<OrderLineSimpleDTO> orderLineSimpleDTOS = routePlanningService.execute(orderClassifys, businessId, jobId, logId, params);
        log.info("[{}] 路线规划完成:{}", LOGID, orderLineSimpleDTOS);

        // 配载调度：货量汇总 → 候选车辆（含 GPS/占用过滤）→ 规则引擎多车拆分（C8《77》§8.8）
        List<OrderLineTripsTruckDriverDTO> assignments = truckSchedulingService.execute(
                orderLineSimpleDTOS, businessId, jobId, logId, businessId);
        log.info("[{}] 配载分配项:{}", LOGID, assignments);

        // WORK confirm 落库（本地事务）+ OMS 回写 + 任务 enrichment；缺资源已在调度阶段登记异常单
        businessOperationService.confirmLoadPlans(assignments, businessId);
        log.info("[{}] 配载确认完成,当前机构调度结束！！！！！", LOGID);
    }

    /**
     * XXL-Job 调度入口：xxl-job-admin 控制台按机构配置任务，任务参数为机构ID。
     * 租户绑定/失败重试/执行日志统一在 ScheduleJobServiceImpl#executeWithRetry 中处理。
     */
    @XxlJob("dispatchTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("dispatchTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        // P1 #8：XXL-Job 路由策略若配成「分片广播」，同一 jobParam 会推给所有执行器实例，
        // 每个实例都会完整跑一遍同一机构的调度（重复分类/排线/配载）。
        // 约定：分片数 > 1 时只由 0 号分片执行，其余直接成功返回；分片数 = 1（含未配分片的常规部署）维持现状。
        // 闸门可由 xxl.job.dispatch.shard-index-check 关闭（默认开）：待确认 admin 侧路由策略后按需调整。
        int shardIndex = XxlJobHelper.getShardIndex();
        int shardTotal = XxlJobHelper.getShardTotal();
        if (shardIndexCheck && shardTotal > 1 && shardIndex != 0) {
            log.info("[XXL-Job] dispatchTask 当前分片 {}/{}，非主分片，跳过本轮", shardIndex, shardTotal);
            XxlJobHelper.handleSuccess("非主分片，跳过");
            return;
        }

        String param = XxlJobHelper.getJobParam();
        Long orgId = IdConvert.toLong(param);
        if (orgId == null) {
            log.error("[XXL-Job] dispatchTask 参数非法（需要机构ID），param={}", param);
            XxlJobHelper.handleFail("机构ID参数非法: " + param);
            return;
        }
        scheduleJobService.runByOrgId(orgId);
    }
}
