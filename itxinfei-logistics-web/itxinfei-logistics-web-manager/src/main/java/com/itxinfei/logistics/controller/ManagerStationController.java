package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.HandoverConfirmDTO;
import com.itxinfei.logistics.DTO.ReceiptQueryDTO;
import com.itxinfei.logistics.DTO.ReceiptUploadDTO;
import com.itxinfei.logistics.DTO.StationCheckinDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ReceiptSuspenseFeign;
import com.itxinfei.logistics.feign.StationFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
 * 场站作业管理端 API（FEAT-027/028）
 *
 * <p>薄转发：签到/交接/回单透传 WORK，回单挂账透传 OMS；一律原样返回下游 {@link Result}，
 * 不做「失败当成功」兜底。权限码与 sys_menu 按钮 perm、前端 v-hasPerm 逐字一致。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@RestController
@Tag(name = "场站作业API")
@RequestMapping("station")
public class ManagerStationController {

    private final StationFeign stationFeign;
    private final ReceiptSuspenseFeign receiptSuspenseFeign;

    public ManagerStationController(StationFeign stationFeign, ReceiptSuspenseFeign receiptSuspenseFeign) {
        this.stationFeign = stationFeign;
        this.receiptSuspenseFeign = receiptSuspenseFeign;
    }

    // ==================== 到场签到 ====================

    @Operation(summary = "到场签到")
    @PostMapping("/checkin")
    @SaCheckPermission("work:station:checkin")
    public Result checkin(@RequestBody StationCheckinDTO dto) {
        return stationFeign.checkin(dto);
    }

    @Operation(summary = "按方案查签到记录")
    @GetMapping("/checkin/{planId}")
    @SaCheckPermission("work:station:page")
    public Result findCheckin(@PathVariable("planId") Long planId) {
        return stationFeign.findCheckin(planId);
    }

    // ==================== 交接单 ====================

    @Operation(summary = "创建交接单")
    @PostMapping("/handover-order")
    @SaCheckPermission("work:station:handover")
    public Result createHandover(@RequestParam("planId") Long planId) {
        return stationFeign.createHandover(planId);
    }

    @Operation(summary = "交接确认（交方/接方签字）")
    @PostMapping("/handover-order/confirm")
    @SaCheckPermission("work:station:handover")
    public Result confirmHandover(@RequestBody HandoverConfirmDTO dto) {
        return stationFeign.confirmHandover(dto);
    }

    @Operation(summary = "按方案查交接单")
    @GetMapping("/handover-order/{planId}")
    @SaCheckPermission("work:station:page")
    public Result findHandover(@PathVariable("planId") Long planId) {
        return stationFeign.findHandover(planId);
    }

    // ==================== 回单 ====================

    @Operation(summary = "回单上传/补传")
    @PostMapping("/receipt/upload")
    @SaCheckPermission("work:station:receipt")
    public Result uploadReceipt(@RequestBody ReceiptUploadDTO dto) {
        return stationFeign.uploadReceipt(dto);
    }

    @Operation(summary = "回单分页")
    @PostMapping("/receipt/page")
    @SaCheckPermission("work:station:page")
    public Result pageReceipt(@RequestBody(required = false) ReceiptQueryDTO query,
                              @RequestParam(value = "page", required = false) Integer page,
                              @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        return stationFeign.pageReceipt(query, page, pageSize);
    }

    @Operation(summary = "按运输任务查回单")
    @GetMapping("/receipt/task/{taskTransportId}")
    @SaCheckPermission("work:station:page")
    public Result listReceiptByTask(@PathVariable("taskTransportId") Long taskTransportId) {
        return stationFeign.listReceiptByTask(taskTransportId);
    }

    @Operation(summary = "回单归档")
    @PostMapping("/receipt/{id}/archive")
    @SaCheckPermission("work:station:archive")
    public Result archiveReceipt(@PathVariable("id") Long id,
                                 @RequestParam(value = "operatorId", required = false) Long operatorId) {
        return stationFeign.archiveReceipt(id, operatorId);
    }

    @Operation(summary = "回单核销")
    @PostMapping("/receipt/{id}/verify")
    @SaCheckPermission("work:station:archive")
    public Result verifyReceipt(@PathVariable("id") Long id,
                                @RequestParam(value = "operatorId", required = false) Long operatorId) {
        return stationFeign.verifyReceipt(id, operatorId);
    }

    // ==================== 回单挂账（OMS） ====================

    @Operation(summary = "回单挂账分页")
    @GetMapping("/suspense/page")
    @SaCheckPermission("work:station:suspense")
    public Result suspensePage(@RequestParam(value = "page", required = false) Integer page,
                               @RequestParam(value = "pageSize", required = false) Integer pageSize,
                               @RequestParam(value = "status", required = false) Integer status,
                               @RequestParam(value = "orderId", required = false) Long orderId,
                               @RequestParam(value = "reason", required = false) String reason) {
        return receiptSuspenseFeign.page(page, pageSize, status, orderId, reason);
    }

    @Operation(summary = "回单挂账处理（已补传/已核销，解除结算阻断）")
    @PostMapping("/suspense/handle")
    @SaCheckPermission("work:station:suspense")
    public Result suspenseHandle(@RequestBody Map<String, Object> body) {
        return receiptSuspenseFeign.handle(body);
    }
}
