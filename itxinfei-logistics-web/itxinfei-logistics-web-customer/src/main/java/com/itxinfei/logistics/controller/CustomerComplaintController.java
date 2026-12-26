package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.feign.ComplaintFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 货主端「客服工单」自助发起 + 我的工单（C19）。
 *
 * <p>只开放「发起」与「查自己的工单」；受理/处理/定责/关闭/取消是后台动作，不在货主端出现
 * （与 {@code CustomerClaimController} 同纪律）。发起时若带 orderId 一律先过
 * {@link OrderAccess#requireOwned(String)}，无单投诉（客服态度等）允许 orderId 为空放行。
 * 工单发起人 createBy 由 oms 侧按透传登录态记录，「我的」按同一 userId 过滤。</p>
 */
@Slf4j
@RestController
@RequestMapping("complaint")
@RequiredArgsConstructor
@Tag(name = "货主端-客服工单")
public class CustomerComplaintController {

    private final OrderAccess orderAccess;
    private final ComplaintFeign complaintFeign;

    /** 发起工单（有单必须本人，无单放行；来源固定客户端） */
    @Operation(summary = "发起客服工单")
    @PostMapping("")
    public Result create(@RequestBody ComplaintCreateDTO dto) {
        if (dto == null) {
            return Result.error(400, "参数不能为空");
        }
        if (dto.getOrderId() != null) {
            orderAccess.requireOwned(String.valueOf(dto.getOrderId()));
        }
        dto.setSource(1); // 客户端固定 1
        Result r = complaintFeign.create(dto);
        return r == null ? Result.error("工单提交失败，请稍后重试") : r;
    }

    /** 我的工单列表（按当前登录用户 createBy 过滤） */
    @Operation(summary = "我的工单")
    @GetMapping("/my")
    public Result my(@RequestParam(value = "page", required = false) Integer page,
                     @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        String userId = RequestContext.getUserId();
        Result r = complaintFeign.page(
                page == null ? 1 : page,
                pageSize == null ? 10 : pageSize,
                null, null, null, null, null, null, userId, null, null);
        return r == null ? Result.error("工单查询失败，请稍后重试") : r;
    }

    /** 工单详情（《86》§SPEC-7 G-4）：仅本人发起的工单可看 */
    @Operation(summary = "我的工单详情")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        String userId = RequestContext.getUserId();
        Result r = complaintFeign.detail(id);
        if (r == null) {
            return Result.error("工单查询失败，请稍后重试");
        }
        // Feign 反序列化 Result extends HashMap，data 实际是 Map，按 Map 取 createBy 做归属校验
        Object data = r.get("data");
        if (data instanceof Map<?, ?> map) {
            Object owner = map.get("createBy");
            if (owner != null && userId != null && !String.valueOf(owner).equals(userId.trim())) {
                return Result.error(403, "无权查看他人客服工单");
            }
        }
        return r;
    }
}
