package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.AppCourierQueryDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.service.CourierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 快递员取派件任务聚合查询（供 web-courier 经 AppCourierFeign 调用）。
 *
 * <p>2026-12-12 自 pd-aggregation（git 历史 024f568b）恢复迁移；出参契约保持不变，
 * BFF 侧无需改动。</p>
 */
@Tag(name = "快递员任务聚合")
@RestController
@RequestMapping("appCourier")
@RequiredArgsConstructor
public class AppCourierController {

    private final CourierService courierService;

    @Operation(summary = "分页查询快递员任务")
    @PostMapping("/page")
    public PageResponse<TaskPickupDispatchDTO> findByPage(@RequestBody AppCourierQueryDTO dto) {
        return courierService.findByPage(dto);
    }

    @Operation(summary = "分页查询抢单池（同网点待人工分配任务）")
    @PostMapping("/grabPool")
    public PageResponse<TaskPickupDispatchDTO> grabPool(@RequestBody AppCourierQueryDTO dto) {
        return courierService.grabPool(dto);
    }
}
