package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.waybill.WaybillFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 司机端电子面单（A-5 /《104》§4.2）—— 转发 itxinfei-logistics-base，
 * 网关前缀 {@code /api/web-driver}（网关 StripPrefix=2，故对外
 * {@code /api/web-driver/waybill/{orderId}/print}）。
 *
 * <p>本人校验：面单记录的签收派送员（work_pickup_dispatch_task.courier_id）必须等于当前登录用户，
 * 否则 403「只能查看或打印本人派件的电子面单」。历史脏数据中 courier_id 为空的面单无法校验归属，
 * 此时放行并打警告审计（面单内容已按 PI-01 脱敏，泄露面有限），不做静默放行也不一刀切禁打。</p>
 */
@Slf4j
@RestController
@RequestMapping("waybill")
@RequiredArgsConstructor
@Tag(name = "电子面单（司机端）")
public class DriverWaybillController {

    private static final String DENY_MSG = "只能查看或打印本人派件的电子面单";

    private final WaybillFeign waybillFeign;

    @Operation(summary = "查看本人订单面单（含脱敏 HTML，不改打印状态）")
    @GetMapping("/{orderId}")
    public Result detail(@PathVariable("orderId") Long orderId) {
        Result owned = requireOwned(orderId);
        if (!isOk(owned)) {
            return owned;
        }
        return Result.ok().put("data", dataMap(owned));
    }

    @Operation(summary = "打印本人订单面单（置 PRINTED，次数+1，返回含 HTML 的记录）")
    @PostMapping("/{orderId}/print")
    public Result print(@PathVariable("orderId") Long orderId) {
        Result owned = requireOwned(orderId);
        if (!isOk(owned)) {
            return owned;
        }
        Long recordId = recordIdOf(dataMap(owned));
        if (recordId == null) {
            return Result.error(400, "面单记录缺少主键，无法打印");
        }
        return waybillFeign.print(recordId);
    }

    /**
     * 取面单并做本人校验。
     *
     * @return 成功：{@code code=0} 且 data 为面单；失败：400 无面单 / 403 非本人
     */
    private Result requireOwned(Long orderId) {
        String userId = StringUtils.trimToEmpty(RequestContext.getUserId());
        Result result = waybillFeign.byOrderId(orderId);
        Map<?, ?> data = dataMap(result);
        if (data == null) {
            return Result.error(400, "该订单暂无电子面单");
        }
        if (StringUtils.isBlank(userId)) {
            log.warn("[面单] 未取到当前登录用户，拒绝访问: orderId={}", orderId);
            return Result.error(403, DENY_MSG);
        }
        Object courierId = data.get("courierId");
        if (courierId == null || StringUtils.isBlank(String.valueOf(courierId))) {
            // courier_id 缺失（历史脏数据）：无法证明归属，放行但高声审计
            log.warn("[面单] courier_id 为空，无法校验归属，放行并审计: orderId={}, userId={}", orderId, userId);
            return Result.ok().put("data", data);
        }
        if (!String.valueOf(courierId).equals(userId)) {
            log.warn("[面单] 越权访问被拒绝: orderId={}, userId={}, owner={}", orderId, userId, courierId);
            return Result.error(403, DENY_MSG);
        }
        return Result.ok().put("data", data);
    }

    private boolean isOk(Result result) {
        return result != null && Integer.valueOf(0).equals(result.get("code"));
    }

    private Map<?, ?> dataMap(Result result) {
        Object data = result == null ? null : result.get("data");
        return data instanceof Map ? (Map<?, ?>) data : null;
    }

    private Long recordIdOf(Map<?, ?> data) {
        if (data == null) {
            return null;
        }
        Object id = data.get("id");
        return id instanceof Number ? ((Number) id).longValue() : null;
    }
}
