package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CarrierPayableBillFeign;
import com.itxinfei.logistics.feign.FreightBillFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * 自动化月结 Job（批 2.2）。
 *
 * <p>每月按账期批量出账：应收走 oms {@code POST /freight-bill/generate-by-period}、
 * 应付走 {@code POST /carrier-payable-bill/generate-by-period}——两者都在服务端扫描
 * 「该账期内可归集」的客户/承运商，逐个复用既有 generate（幂等、锁定期拒绝）。
 * 本 Job 只做触发与留痕，不重算任何金额，口径与人工点「生成」完全一致。</p>
 *
 * <p>默认补<b>上一个自然月</b>（每月 1 日跑）；需要重跑某月时参数填 {@code yyyy-MM}。
 * 执行明细（每客户/每承运商的生成、跳过、失败）由 oms 侧日志与返回汇总记录，
 * 本任务把两侧汇总打进 XXL-Job 执行日志，不新建留痕表。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class MonthCloseGenerateTask {

    private final FreightBillFeign freightBillFeign;
    private final CarrierPayableBillFeign carrierPayableBillFeign;

    public MonthCloseGenerateTask(FreightBillFeign freightBillFeign,
                                  CarrierPayableBillFeign carrierPayableBillFeign) {
        this.freightBillFeign = freightBillFeign;
        this.carrierPayableBillFeign = carrierPayableBillFeign;
    }

    @XxlJob("monthCloseGenerateTask")
    public void runJob() {
        String param = XxlJobHelper.getJobParam();
        YearMonth period;
        if (param != null && !param.trim().isEmpty()) {
            try {
                period = YearMonth.parse(param.trim());
            } catch (Exception e) {
                XxlJobHelper.handleFail("参数格式应为 yyyy-MM，实际: " + param);
                return;
            }
        } else {
            period = YearMonth.now().minusMonths(1);
        }
        LocalDate start = period.atDay(1);
        LocalDate end = period.atEndOfMonth();

        XxlJobHelper.log("[月结] 开始 period={}（应收+应付）", period);
        int failed = 0;
        try {
            Result receivable = freightBillFeign.generateByPeriod(start.toString(), end.toString());
            if (!isSuccess(receivable)) {
                failed++;
                XxlJobHelper.log("[月结] 应收批量出账失败: {}", receivable.get("msg"));
            } else {
                XxlJobHelper.log("[月结] 应收批量出账完成: {}", receivable.get("data"));
            }
        } catch (Exception e) {
            failed++;
            log.error("[月结] 应收批量出账异常 period={}", period, e);
            XxlJobHelper.log("[月结] 应收批量出账异常: {}", e.getMessage());
        }

        try {
            Result payable = carrierPayableBillFeign.generateByPeriod(start.toString(), end.toString());
            if (!isSuccess(payable)) {
                failed++;
                XxlJobHelper.log("[月结] 应付批量出账失败: {}", payable.get("msg"));
            } else {
                XxlJobHelper.log("[月结] 应付批量出账完成: {}", payable.get("data"));
            }
        } catch (Exception e) {
            failed++;
            log.error("[月结] 应付批量出账异常 period={}", period, e);
            XxlJobHelper.log("[月结] 应付批量出账异常: {}", e.getMessage());
        }

        if (failed > 0) {
            XxlJobHelper.handleFail(String.format("月结存在失败项 period=%s，失败=%d", period, failed));
            return;
        }
        XxlJobHelper.handleSuccess(String.format("月结完成 period=%s（应收+应付）", period));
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
