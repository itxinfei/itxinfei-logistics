package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CarrierPayableBillFeign;
import com.itxinfei.logistics.feign.FreightBillFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自动化月结 Job（批 2.2）。
 *
 * <p>每月按账期批量出账：应收走 oms {@code POST /freight-bill/generate-by-period}、
 * 应付走 {@code POST /carrier-payable-bill/generate-by-period}——两者都在服务端扫描
 * 「该账期内可归集」的客户/承运商，逐个复用既有 generate（幂等、锁定期拒绝）。
 * 本 Job 只做触发与留痕，不重算任何金额，口径与人工点「生成」完全一致。</p>
 *
 * <p>任务参数：<b>tenantIds 必填</b>（逗号分隔，可多租户）；账期两种写法
 * （{@code period=2026-12} 或整串 {@code 2026-12}），不填默认上一个自然月。
 * 缺 tenantIds 直接 handleFail：oms 侧结算单/应付行查询受多租户拦截器约束，
 * Job 线程无请求头会回落租户 0，扫出来恒为空还报成功（2027-01-01 核查发现并修复）。</p>
 *
 * <p>执行明细（每客户/每承运商的生成、跳过、失败）由 oms 侧日志与返回汇总记录，
 * 本任务把两侧汇总打进 XXL-Job 执行日志，不新建留痕表。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class MonthCloseGenerateTask {

    private static final Pattern PERIOD_PATTERN =
            Pattern.compile("period\\s*=\\s*(\\d{4}-\\d{2})", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_PERIOD_PATTERN = Pattern.compile("\\s*(\\d{4}-\\d{2})\\s*");

    private final FreightBillFeign freightBillFeign;
    private final CarrierPayableBillFeign carrierPayableBillFeign;

    public MonthCloseGenerateTask(FreightBillFeign freightBillFeign,
                                  CarrierPayableBillFeign carrierPayableBillFeign) {
        this.freightBillFeign = freightBillFeign;
        this.carrierPayableBillFeign = carrierPayableBillFeign;
    }

    @XxlJob("monthCloseGenerateTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("monthCloseGenerateTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        String param = jobParam();
        List<Long> tenantIds = TenantJobSupport.parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[月结] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1）");
            return;
        }

        YearMonth period = resolvePeriod(param);
        if (period == null) {
            XxlJobHelper.handleFail("账期参数非法（应为 period=yyyy-MM 或 yyyy-MM），实际: " + param);
            return;
        }
        LocalDate start = period.atDay(1);
        LocalDate end = period.atEndOfMonth();

        XxlJobHelper.log("[月结] 开始 period={}（应收+应付），租户={}", period, tenantIds);
        int failed = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            // 出站 Feign 的 tenantId 头取自 TenantContextHolder；oms 侧再据此过滤结算单/应付行，
            // 不逐租户绑定会一路回落租户 0，两个端点都扫不到真实数据。
            TenantContextHolder.setTenantId(tenantId);
            try {
                failed += runReceivable(period, start, end, failures);
                failed += runPayable(period, start, end, failures);
            } catch (Exception e) {
                log.error("[月结] 租户{}执行异常 period={}", tenantId, period, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
                failed++;
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = String.format("月结完成 period=%s（应收+应付），租户=%s", period, tenantIds);
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[月结] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        if (failed > 0) {
            XxlJobHelper.handleFail(String.format("月结存在失败项 period=%s，失败=%d", period, failed));
            return;
        }
        log.warn("[月结] {}", summary);
        XxlJobHelper.handleSuccess(summary);
    }

    /** 读任务参数：单独抽方法便于单测覆写注入，避免测试依赖 XxlJobHelper 运行时。 */
    String jobParam() {
        return XxlJobHelper.getJobParam();
    }

    /**
     * 解析账期：优先 {@code period=yyyy-MM}，其次整串 {@code yyyy-MM}（兼容既有注册只写月份），
     * 都没有则取上一个自然月；有值但认不出返回 null 交给调用方报错。
     */
    YearMonth resolvePeriod(String param) {
        if (param != null && !param.isBlank()) {
            Matcher named = PERIOD_PATTERN.matcher(param);
            if (named.find()) {
                return YearMonth.parse(named.group(1));
            }
            Matcher bare = BARE_PERIOD_PATTERN.matcher(param);
            if (bare.matches()) {
                return YearMonth.parse(bare.group(1));
            }
            return null;
        }
        return YearMonth.now().minusMonths(1);
    }

    /** 应收批量出账；返回 1 表示本轮该侧计入失败。 */
    private int runReceivable(YearMonth period, LocalDate start, LocalDate end, List<String> failures) {
        try {
            Result receivable = freightBillFeign.generateByPeriod(start.toString(), end.toString());
            if (!isSuccess(receivable)) {
                failures.add("应收:" + receivable.get("msg"));
                XxlJobHelper.log("[月结] 应收批量出账失败: {}", receivable.get("msg"));
                return 1;
            }
            XxlJobHelper.log("[月结] 应收批量出账完成: {}", receivable.get("data"));
            return 0;
        } catch (Exception e) {
            failures.add("应收:" + e.getMessage());
            log.error("[月结] 应收批量出账异常 period={}", period, e);
            XxlJobHelper.log("[月结] 应收批量出账异常: {}", e.getMessage());
            return 1;
        }
    }

    /** 应付批量出账；返回 1 表示本轮该侧计入失败。 */
    private int runPayable(YearMonth period, LocalDate start, LocalDate end, List<String> failures) {
        try {
            Result payable = carrierPayableBillFeign.generateByPeriod(start.toString(), end.toString());
            if (!isSuccess(payable)) {
                failures.add("应付:" + payable.get("msg"));
                XxlJobHelper.log("[月结] 应付批量出账失败: {}", payable.get("msg"));
                return 1;
            }
            XxlJobHelper.log("[月结] 应付批量出账完成: {}", payable.get("data"));
            return 0;
        } catch (Exception e) {
            failures.add("应付:" + e.getMessage());
            log.error("[月结] 应付批量出账异常 period={}", period, e);
            XxlJobHelper.log("[月结] 应付批量出账异常: {}", e.getMessage());
            return 1;
        }
    }

    /** Result 约定 code=0 为成功（Result 是 Map 结构，code 见 common/utils/Result）。 */
    private boolean isSuccess(Result result) {
        if (result == null) {
            return false;
        }
        Object code = result.get("code");
        return code instanceof Number number && number.intValue() == 0;
    }
}
