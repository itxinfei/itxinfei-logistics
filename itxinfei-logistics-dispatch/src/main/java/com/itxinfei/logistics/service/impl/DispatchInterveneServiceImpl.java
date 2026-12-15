package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.DispatchInterveneForm;
import com.itxinfei.logistics.DTO.ScheduleJobDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.ScheduleExceptionOrder;
import com.itxinfei.logistics.entity.ScheduleJobLogEntity;
import com.itxinfei.logistics.enums.DispatchInterveneReason;
import com.itxinfei.logistics.feign.DecisionLogFeign;
import com.itxinfei.logistics.service.IDispatchInterveneService;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.IScheduleJobLogService;
import com.itxinfei.logistics.service.IScheduleJobService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 调度人工干预 Service 实现（《79》卡 H-1 / FR-75 派单类留痕）
 *
 * <p>为什么干预要单独一层而不是让前端直接调 {@code /schedule/run/{id}} 或
 * {@code /scheduleExceptionOrder/retry/{orgId}}：那两个入口都是「裸重跑」，没有理由、没有操作人、
 * 没有留痕。运营高峰期一天手动重跑十几次，事后谁也说不清是数据错还是人乱按。
 * 本服务把「留痕 → 重跑 → 回执」绑成一次原子动作，留痕失败就不许重跑（合规优先于可用性）。</p>
 *
 * <p>关于「重跑某阶段」的取舍：调度链路（订单分类 → 路线规划 → 配载 → 确认落库)是内存对象逐级传递的，
 * 从中间阶段起跑需要把库里的分类记录反向重建为 {@code OrderClassifyGroupDTO} 再喂给路线规划，
 * 语义与原链路不等价（分类结果里的缓存命中信息、货量汇总都不在库）。所以这里只提供整链重跑，
 * 阶段卡片用于解释「上次各阶段选了什么」，不做断点续跑——宁可不做，也不做一个假的阶段开关。</p>
 */
@Slf4j
@Service
public class DispatchInterveneServiceImpl implements IDispatchInterveneService {

    /** 留痕业务类型：派单/调度干预（与 oms DecisionLog.TYPE_DISPATCH_INTERVENE 对齐） */
    private static final String BUSINESS_TYPE_DISPATCH_INTERVENE = "DISPATCH_INTERVENE";

    /** 留痕查询条数上限，避免运营一次拉爆 oms 分页 */
    private static final int MAX_RECORDS = 50;

    @Autowired
    private IScheduleJobService scheduleJobService;

    @Autowired
    private IScheduleJobLogService scheduleJobLogService;

    @Autowired
    private IScheduleExceptionOrderService scheduleExceptionOrderService;

    @Autowired
    private DecisionLogFeign decisionLogFeign;

    @Override
    public List<Map<String, String>> reasonOptions() {
        return DispatchInterveneReason.options();
    }

    @Override
    public Map<String, Object> rerun(DispatchInterveneForm form) {
        if (form == null || form.getOrgId() == null) {
            throw new XfException("机构ID不能为空");
        }
        Long orgId = form.getOrgId();
        if (!DispatchInterveneReason.isValid(form.getReasonEnum())) {
            throw new XfException("干预理由非法，须为白名单枚举：" + DispatchInterveneReason.options());
        }
        String scope = StringUtils.isBlank(form.getScope())
                ? DispatchInterveneForm.SCOPE_ALL
                : form.getScope().trim().toUpperCase();
        if (!DispatchInterveneForm.SCOPE_ALL.equals(scope) && !DispatchInterveneForm.SCOPE_EXCEPTION.equals(scope)) {
            throw new XfException("重跑范围非法，只支持 ALL / EXCEPTION");
        }

        ScheduleJobDTO job = scheduleJobService.getByOrgId(orgId);
        if (job == null || job.getId() == null) {
            throw new XfException("该机构未配置调度任务，无法重跑");
        }

        // EXCEPTION 范围是「真差异」而不是话术：该机构没有待处理异常单时直接拒绝，避免空跑刷日志、刷留痕
        long pendingBefore = countPendingException(orgId);
        if (DispatchInterveneForm.SCOPE_EXCEPTION.equals(scope) && pendingBefore == 0) {
            throw new XfException("该机构当前没有待处理异常调度单，无需按异常范围重跑");
        }

        // ① 先落留痕：oms 校验白名单 + 操作人（userid 头由 Feign 拦截器透传），失败即中止，不重跑
        Result applied;
        try {
            applied = decisionLogFeign.apply(BUSINESS_TYPE_DISPATCH_INTERVENE, job.getId(),
                    form.getReasonEnum(), StringUtils.trimToNull(form.getNote()));
        } catch (Exception e) {
            log.error("[调度干预] 留痕调用异常，机构[{}]重跑已阻止", orgId, e);
            throw new XfException("干预留痕调用失败，已阻止本次重跑：" + e.getMessage());
        }
        if (!isSuccess(applied)) {
            log.error("[调度干预] 留痕返回失败，机构[{}]重跑已阻止，返回={}", orgId, applied);
            throw new XfException("干预留痕失败，已阻止本次重跑：" + msgOf(applied));
        }
        Long decisionLogId = extractId(applied);

        // ② 整链重跑：run 内部含租户绑定 + 业务级重试 + 执行日志（失败不抛，落在日志表里给页面看）
        long start = System.currentTimeMillis();
        scheduleJobService.run(new Long[]{job.getId()});
        long cost = System.currentTimeMillis() - start;

        // ③ 回执：取该任务最新一条执行日志，让前端不用再轮询一次就能看到本次结果
        ScheduleJobLogEntity latestLog = latestLog(job.getId());
        Map<String, Object> receipt = new LinkedHashMap<>();
        receipt.put("orgId", orgId);
        receipt.put("jobId", job.getId());
        receipt.put("scope", scope);
        receipt.put("reasonEnum", form.getReasonEnum());
        receipt.put("reasonLabel", DispatchInterveneReason.labelOf(form.getReasonEnum()));
        receipt.put("decisionLogId", decisionLogId);
        receipt.put("pendingExceptionBefore", pendingBefore);
        receipt.put("pendingExceptionAfter", countPendingException(orgId));
        receipt.put("triggerCostMs", cost);
        if (latestLog != null) {
            receipt.put("logId", latestLog.getId());
            receipt.put("logStatus", latestLog.getStatus());
            receipt.put("logTimes", latestLog.getTimes());
            receipt.put("logError", latestLog.getError());
            receipt.put("logCreateTime", latestLog.getCreateTime());
        }
        log.warn("[调度干预] 机构[{}]任务[{}]已重跑，理由={}，范围={}，耗时{}ms，最新日志={}",
                orgId, job.getId(), form.getReasonEnum(), scope, cost, latestLog == null ? "无" : latestLog.getId());
        return receipt;
    }

    @Override
    public List<Map<String, Object>> records(Long orgId, Integer limit) {
        if (orgId == null) {
            throw new XfException("机构ID不能为空");
        }
        ScheduleJobDTO job = scheduleJobService.getByOrgId(orgId);
        if (job == null || job.getId() == null) {
            return Collections.emptyList();
        }
        int size = limit == null || limit <= 0 ? 10 : Math.min(limit, MAX_RECORDS);
        Result page = decisionLogFeign.page(1, size, BUSINESS_TYPE_DISPATCH_INTERVENE, job.getId());
        if (!isSuccess(page) || page.get("data") == null) {
            // 留痕查询失败不阻断页面其余部分（阶段结果来自本地库），返回空列表即可，前端会提示「留痕暂不可用」
            log.warn("[调度干预] 留痕查询失败，机构[{}]，返回={}", orgId, page);
            return Collections.emptyList();
        }
        List<Map<String, Object>> records = new ArrayList<>();
        Object data = page.get("data");
        if (data instanceof Map<?, ?> dataMap) {
            Object rows = dataMap.get("records");
            if (rows instanceof List<?> list) {
                for (Object row : list) {
                    if (row instanceof Map<?, ?> item) {
                        Map<String, Object> view = new LinkedHashMap<>();
                        view.put("id", item.get("id"));
                        view.put("operateTime", item.get("operateTime"));
                        view.put("reasonEnum", item.get("reasonEnum"));
                        view.put("reasonLabel", DispatchInterveneReason.labelOf(asString(item.get("reasonEnum"))));
                        view.put("reasonDetail", item.get("reasonDetail"));
                        view.put("operator", item.get("operator"));
                        records.add(view);
                    }
                }
            }
        }
        return records;
    }

    /**
     * 该机构待处理异常调度单条数（status=0）
     */
    private long countPendingException(Long orgId) {
        return scheduleExceptionOrderService.count(new LambdaQueryWrapper<ScheduleExceptionOrder>()
                .eq(ScheduleExceptionOrder::getOrgId, orgId)
                .eq(ScheduleExceptionOrder::getStatus, ScheduleExceptionOrder.STATUS_PENDING));
    }

    /**
     * 某个调度任务最新一条执行日志（雪花 id 单调递增，按 id 倒序取第一条即可）
     */
    private ScheduleJobLogEntity latestLog(Long jobId) {
        List<ScheduleJobLogEntity> list = scheduleJobLogService.list(new LambdaQueryWrapper<ScheduleJobLogEntity>()
                .eq(ScheduleJobLogEntity::getJobId, jobId)
                .orderByDesc(ScheduleJobLogEntity::getId)
                .last("limit 1"));
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    private boolean isSuccess(Result result) {
        if (result == null) {
            return false;
        }
        Object code = result.get("code");
        return code instanceof Number number && number.intValue() == 0;
    }

    private String msgOf(Result result) {
        if (result == null) {
            return "无返回";
        }
        Object msg = result.get("msg");
        return msg == null ? "无返回" : String.valueOf(msg);
    }

    /** 从 oms 返回的 data（DecisionLog 序列化后的 Map）里取留痕 id */
    private Long extractId(Result result) {
        Object data = result.get("data");
        if (data instanceof Map<?, ?> map) {
            Object id = map.get("id");
            if (id instanceof Number number) {
                return number.longValue();
            }
            if (id != null) {
                try {
                    return Long.valueOf(String.valueOf(id));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
