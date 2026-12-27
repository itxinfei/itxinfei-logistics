package com.itxinfei.logistics.controller.waybill;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;
import com.itxinfei.logistics.service.waybill.IWaybillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 电子面单内部接口（A-5 /《104》§4.1、§4.2）—— base 域，网关无 /api/base 路由，
 * 只经服务发现被各 BFF（web-manager / web-driver / web-customer）调用。
 *
 * <p>权限码在各 BFF 的对外端点上校验（base 不重复鉴权，与 carrier 等内部接口同口径）。</p>
 */
@Slf4j
@RestController
@RequestMapping("waybill")
@Tag(name = "电子面单（内部）")
public class WaybillController {

    private final IWaybillService waybillService;

    public WaybillController(IWaybillService waybillService) {
        this.waybillService = waybillService;
    }

    @Operation(summary = "签收后生成面单（幂等；供 MQ 之外的主动重生成入口）")
    @PostMapping("/generate/{orderId}")
    public Result generate(@PathVariable("orderId") Long orderId,
                           @RequestParam(value = "transportOrderNo", required = false) String transportOrderNo,
                           @RequestParam(value = "dispatchTaskId", required = false) Long dispatchTaskId) {
        WaybillRecord record = waybillService.generateOnDispatch(orderId, transportOrderNo, dispatchTaskId, currentUserId());
        return Result.ok().put("data", record);
    }

    @Operation(summary = "面单分页列表")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", defaultValue = "1") int page,
                       @RequestParam(value = "pageSize", defaultValue = "10") int pageSize,
                       @RequestParam(value = "orderNo", required = false) String orderNo,
                       @RequestParam(value = "status", required = false) Integer status) {
        IPage<WaybillRecord> result = waybillService.page(page, pageSize, orderNo, status);
        return Result.ok().put("data", result.getRecords())
                .put("total", result.getTotal())
                .put("pages", result.getPages())
                .put("current", result.getCurrent())
                .put("size", result.getSize());
    }

    @Operation(summary = "面单详情（含脱敏 HTML）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        return Result.ok().put("data", waybillService.getById(id));
    }

    @Operation(summary = "按订单号查最近一条面单")
    @GetMapping("/by-order/{orderNo}")
    public Result byOrder(@PathVariable("orderNo") String orderNo) {
        return Result.ok().put("data", waybillService.getLatestByOrderNo(orderNo));
    }

    /**
     * 按订单 ID 查最近一条面单（司机端/客户端入口）。
     * 返回体含非表字段 courierId（签收派送员），供 BFF 做本人校验。
     */
    @Operation(summary = "按订单ID查最近一条面单（含 courierId，供越权校验）")
    @GetMapping("/by-order-id/{orderId}")
    public Result byOrderId(@PathVariable("orderId") Long orderId) {
        return Result.ok().put("data", waybillService.getLatestByOrderId(orderId));
    }

    @Operation(summary = "打印面单（状态置 PRINTED，次数+1）")
    @PostMapping("/{id}/print")
    public Result print(@PathVariable("id") Long id) {
        return Result.ok().put("data", waybillService.print(id, currentUserId()));
    }

    @Operation(summary = "下载面单 PDF（application/pdf）")
    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable("id") Long id) {
        byte[] bytes = waybillService.loadPdf(id);
        String filename = URLEncoder.encode("waybill-" + id + ".pdf", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(bytes);
    }

    /** 当前操作人：请求头注入；解析失败按空处理（MQ/系统链路本来就是 null） */
    private Long currentUserId() {
        String userId = RequestContext.getUserId();
        if (userId == null || userId.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(userId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
