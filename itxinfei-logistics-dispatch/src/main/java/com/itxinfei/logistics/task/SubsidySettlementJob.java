package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.SubsidySettlementFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 补贴月结任务（111《111》§SPEC-3.2；xxl-job handler {@code subsidySettlementJob}，执行器 xinfei-dispatch）。
 *
 * <p>为什么在 dispatch 而不是 work：XXL-Job 执行器只在 dispatch 注册（work 未接入 xxl-job），
 * 与既有 {@code outletReminderJob}/{@code reassignGraceScanTask} 同一口径，本任务经 Feign 调 work。</p>
 *
 * <p><b>任务参数</b>（必填 tenantIds，可多租户逗号分隔）：
 * <pre>tenantIds=1&amp;month=2026-11</pre>
 * month 留空=上一自然月。缺 tenantIds 直接 handleFail —— 系统任务线程没有请求头，
 * 多租户拦截器解析不出租户会回落 0，带着租户 0 扫全库写全库是明确禁止的
 * （见 {@link TenantJobSupport}），宁可让控制台红色告警。</p>
 *
 * <p>逐租户绑定 {@link TenantContextHolder} 后调用，Feign 出站拦截器会把 tenantId 透传到
 * web-manager 再到 work；每个租户结束都在 finally 清理，避免线程复用串租户。
 * 任一租户失败即 handleFail（部分失败必须可见，不能静默成功）。</p>
 *
 * <p>月结结果的站内信同样逐租户绑定后各发一条：{@code sys_notify_record} 是多租户表，
 * 不带上下文投递会落成 tenant_id=0，被本租户收件箱过滤掉，等于通知丢失
 * （详见 {@link #dispatchNotices}）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Slf4j
@Component
public class SubsidySettlementJob {

    private static final Pattern MONTH_PATTERN =
            Pattern.compile("(?:^|&)month\\s*=\\s*(\\d{4}-\\d{2})(?:&|$)", Pattern.CASE_INSENSITIVE);

    @Autowired
    private SubsidySettlementFeign subsidySettlementFeign;

    @Autowired
    private NotifyFeign notifyFeign;

    /**
     * 月结结果站内信的目标角色（逗号分隔多个角色 code，默认财务）。
     * 角色下没人时 auth 侧自动回退 ADMIN 成员，这里不需要判断人多人少。
     */
    @Value("${xinfei.subsidy.notice-role-codes:FINANCE}")
    private String noticeRoleCodes;

    /** 站内信业务类型（幂等键之一），与结算单区分 */
    private static final String NOTICE_BUSINESS_TYPE = "SUBSIDY_SETTLEMENT";
    /** 站内信类别：系统消息（NotifyService.TYPE_SYSTEM） */
    private static final int NOTICE_TYPE_SYSTEM = 3;

    @XxlJob("subsidySettlementJob")
    public void runJob() {
        if (!TenantJobSupport.canRun("subsidySettlementJob")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        String param = XxlJobHelper.getJobParam();
        List<Long> tenantIds = TenantJobSupport.parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[补贴月结] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1&month=2026-11）");
            return;
        }
        String month = parseMonth(param);

        int success = 0;
        List<String> failures = new ArrayList<>();
        Map<Long, String> failureByTenant = new LinkedHashMap<>();
        for (Long tenantId : tenantIds) {
            TenantContextHolder.setTenantId(tenantId);
            try {
                Result r = subsidySettlementFeign.calculate(month);
                if (r != null && Integer.valueOf(0).equals(r.get("code"))) {
                    Object data = r.get("data");
                    log.warn("[补贴月结] 租户{}完成: {}", tenantId, data);
                    success++;
                } else {
                    String msg = r == null ? "无响应" : String.valueOf(r.get("msg"));
                    failures.add("租户" + tenantId + ":" + msg);
                    failureByTenant.put(tenantId, msg);
                }
            } catch (Exception e) {
                log.error("[补贴月结] 租户{}执行异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
                failureByTenant.put(tenantId, e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = "补贴月结完成：成功 " + success + "/" + tenantIds.size()
                + " 租户，账期 " + (month == null ? "上月" : month);
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[补贴月结] {}", summary);
        } else {
            log.warn("[补贴月结] {}", summary);
        }
        dispatchNotices(month, tenantIds, failureByTenant);

        // 任一租户失败即整任务失败（部分失败必须可见，不能静默成功）
        if (!failures.isEmpty()) {
            XxlJobHelper.handleFail(summary);
            return;
        }
        XxlJobHelper.handleSuccess(summary);
    }

    /**
     * 逐租户投递月结结果站内信。
     *
     * <p><b>为什么必须逐租户</b>：{@code sys_notify_record} 是多租户表，auth 侧 insert 时按
     * {@link com.itxinfei.logistics.common.context.TenantResolver} 回落值补 tenant_id；本任务线程
     * 没有请求头也没有登录态，若不带上下文投递，记录会落成 tenant_id=0 —— 该租户的财务在收件箱里
     * 根本查不到这条消息（列表查询同样带 tenant_id 条件），通知等于静默丢失。反过来若绑了某一个租户，
     * 又会把含其它租户的结算结果发给这个租户（越权）。因此这里每个租户单独绑定、单独发一条，
     * 且正文只写本租户自己的结果。</p>
     */
    private void dispatchNotices(String month, List<Long> tenantIds, Map<Long, String> failureByTenant) {
        if (noticeRoleCodes == null || noticeRoleCodes.isBlank()) {
            log.warn("[补贴月结] 未配置通知角色，跳过站内信");
            return;
        }
        for (Long tenantId : tenantIds) {
            boolean ok = !failureByTenant.containsKey(tenantId);
            TenantContextHolder.setTenantId(tenantId);
            try {
                notifyFinance(month, tenantId, ok, failureByTenant.get(tenantId),
                        ok ? "monthly" : "monthly-fail");
            } catch (Exception e) {
                // 通知是附加动作：一个租户发不出去不能拖累其余租户与月结结论
                log.warn("[补贴月结] 租户{}站内信投递异常，不影响月结结果", tenantId, e);
            } finally {
                TenantContextHolder.clear();
            }
        }
    }

    /**
     * 单租户的月结结果站内信（111《111》§SPEC-3.2）：只发财务角色，成员由 auth 解析。
     *
     * <p>幂等键 = 租户 + 业务类型 + 账期数字 + node + 接收人，同一账期重跑不会重复打扰财务；
     * 成功与失败用不同 node（monthly / monthly-fail），互不幂等掉——修好后重跑仍能看到完成通知。
     * 投递失败只记日志，不改月结任务的成败结论。</p>
     *
     * @param tenantId    收件租户（调用方已绑定上下文）
     * @param ok          该租户本次是否成功
     * @param failMessage 失败原因，成功时传 null
     * @param node        monthly=该租户成功 / monthly-fail=该租户失败
     */
    private void notifyFinance(String month, Long tenantId, boolean ok, String failMessage, String node) {
        String period = (month == null || month.isBlank()) ? "上一自然月" : month;
        long bizId = monthToBizId(month);
        String title = (ok ? "补贴月结已完成" : "补贴月结执行失败") + "（" + period + "）";
        StringBuilder content = new StringBuilder().append("账期：").append(period).append("；");
        if (ok) {
            content.append("本租户补贴月结已执行完成。");
        } else {
            content.append("本租户补贴月结执行失败：").append(failMessage).append("。");
        }
        content.append("请到「财务结算 → 应付与结算 → 补贴月结」复核并审核（0 待审 → 1 已审）。");

        for (String raw : noticeRoleCodes.split(",")) {
            String roleCode = raw.trim();
            if (roleCode.isEmpty()) {
                continue;
            }
            try {
                Integer n = notifyFeign.pushToRole(roleCode, NOTICE_TYPE_SYSTEM, NOTICE_BUSINESS_TYPE,
                        bizId, node, title, content.toString(), Boolean.FALSE);
                log.info("[补贴月结] 租户{}站内信投递 roleCode={} 条数={}", tenantId, roleCode, n == null ? 0 : n);
            } catch (Exception e) {
                log.warn("[补贴月结] 租户{}站内信投递异常 roleCode={}，不影响月结结果", tenantId, roleCode, e);
            }
        }
    }

    /** yyyy-MM → yyyyMM 作为幂等业务主键；缺失或格式不对返回 0（此时只靠 node 区分） */
    private long monthToBizId(String month) {
        if (month == null || !month.matches("\\d{4}-\\d{2}")) {
            return 0L;
        }
        try {
            return Long.parseLong(month.replace("-", ""));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /**
     * 解析 month（yyyy-MM）；缺失返回 null，由 work 侧按上一自然月处理。
     */
    private String parseMonth(String jobParam) {
        if (jobParam == null || jobParam.isBlank()) {
            return null;
        }
        Matcher matcher = MONTH_PATTERN.matcher(jobParam.trim());
        return matcher.find() ? matcher.group(1) : null;
    }
}
