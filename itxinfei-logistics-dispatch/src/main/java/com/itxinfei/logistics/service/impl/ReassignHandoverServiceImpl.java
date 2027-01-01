package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.service.IReassignHandoverService;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 在途改派宽限到期转人工服务实现（见接口注释）。
 *
 * <p>幂等与安全边界：登记接口按 orderId 幂等（同单已有待处理记录不重复登记），
 * 因此本服务可以反复重跑；只有「全部货单登记成功 + 清除宽限成功」才算该任务转人工完成。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReassignHandoverServiceImpl implements IReassignHandoverService {

    /** 挂起原因入 reason 前的截断长度，避免脏数据把异常单 reason 撑爆 */
    private static final int PAUSE_REASON_MAX = 64;

    private final TransportTaskFeign transportTaskFeign;
    private final IScheduleExceptionOrderService scheduleExceptionOrderService;

    @Override
    public int handoverOverdue(Integer limit) {
        List<Map<String, Object>> rows;
        try {
            rows = transportTaskFeign.reassignOverdue(limit);
        } catch (Exception e) {
            // Feign 降级返回空列表走不到这里；抛异常说明序列化/网络层出错，本轮不推进
            log.error("[改派转人工] 拉取到期任务失败", e);
            return 0;
        }
        if (rows == null || rows.isEmpty()) {
            return 0;
        }

        int ok = 0;
        for (Map<String, Object> row : rows) {
            Long taskId = toLong(row.get("taskId"));
            if (taskId == null) {
                log.warn("[改派转人工] 扫描结果缺 taskId，跳过该行");
                continue;
            }
            try {
                if (handoverOne(taskId, row)) {
                    ok++;
                }
            } catch (Exception e) {
                log.error("[改派转人工] 任务[{}]处理失败", taskId, e);
            }
        }
        if (ok > 0) {
            log.warn("[改派转人工] 到期任务 {} 条，本轮成功转人工 {} 个", rows.size(), ok);
        } else {
            log.info("[改派转人工] 到期任务 {} 条，本轮无成功转人工（保留宽限下轮重试）", rows.size());
        }
        return ok;
    }

    /**
     * 单个任务的转人工：逐单登记异常单，全部成功后清宽限。
     *
     * @return true=该任务已完整转人工（宽限已清）；false=保留宽限待下轮重试
     */
    private boolean handoverOne(Long taskId, Map<String, Object> row) {
        Object idsRaw = row.get("orderIds");
        if (!(idsRaw instanceof Collection<?> orderIds) || orderIds.isEmpty()) {
            // 无清单行可能是脏数据；不清宽限，让它持续暴露给人工
            log.warn("[改派转人工] 任务[{}]名下无货单，无法登记（保留宽限待人工核对）", taskId);
            return false;
        }
        Long orgId = toLong(row.get("startOrgId"));
        if (orgId == null) {
            log.warn("[改派转人工] 任务[{}]缺起始机构，无法登记（保留宽限待人工核对）", taskId);
            return false;
        }
        String reason = buildReason(row.get("pauseReason"));

        boolean allRegistered = true;
        for (Object orderObj : orderIds) {
            if (orderObj == null) {
                continue;
            }
            String orderId = String.valueOf(orderObj);
            try {
                // 返回 false 多为「已有待处理记录」，属正常幂等收敛，不算失败
                scheduleExceptionOrderService.registerExceptionOrder(orderId, orgId, reason);
            } catch (Exception e) {
                // 只要有一单没登记上就不清宽限：否则这单永远不会被登记，等于漏跟进
                log.error("[改派转人工] 任务[{}]货单[{}]登记失败，保留宽限", taskId, orderId, e);
                allRegistered = false;
            }
        }
        if (!allRegistered) {
            return false;
        }

        Result result = transportTaskFeign.reassignHandover(taskId);
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            // Feign 降级时 work 返回 503：视为未标记，保留宽限下轮重扫
            log.warn("[改派转人工] 任务[{}]清除宽限失败：{}（保留宽限，下轮重扫）",
                    taskId, result == null ? "无返回" : String.valueOf(result.get("msg")));
            return false;
        }
        log.info("[改派转人工] 任务[{}]已登记 {} 单并转人工", taskId, orderIds.size());
        return true;
    }

    /**
     * 拼登记原因（自由文本，不用枚举码）：说明「超 30 分钟未返岗 + 原始挂起原因」。
     */
    private String buildReason(Object pauseReasonRaw) {
        String pauseReason = pauseReasonRaw == null ? "" : String.valueOf(pauseReasonRaw);
        pauseReason = StringUtils.trimToEmpty(pauseReason);
        if (pauseReason.isEmpty()) {
            pauseReason = "司机离岗";
        }
        pauseReason = StringUtils.left(pauseReason, PAUSE_REASON_MAX);
        return "在途改派挂起超30分钟未处理，转人工（原因：" + pauseReason + "）";
    }

    /**
     * 宽松转 Long：Feign 反序列化后数字可能是 Integer/Long，字符串也要能吃下。
     */
    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = StringUtils.trimToNull(String.valueOf(value));
        if (text == null) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
