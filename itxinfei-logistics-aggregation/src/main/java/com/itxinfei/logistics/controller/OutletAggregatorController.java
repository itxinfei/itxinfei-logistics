package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OutletSummaryVO;
import com.itxinfei.logistics.service.OutletAggregatorService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 网点库存汇总聚合（K1，《107》§SPEC-4.1）。
 *
 * <p>本模块无网关路由，对外一律经 BFF web-manager 的 Manager 控制器暴露并收口权限码
 * （与 WebManagerController 同范式），因此本控制器不设 @SaCheckPermission。</p>
 */
@Slf4j
@Tag(name = "网点库存汇总")
@RestController
@RequestMapping("outlet")
public class OutletAggregatorController {

    @Autowired
    private OutletAggregatorService outletAggregatorService;

    /** 三级网点库存汇总树（大屏用） */
    @GetMapping("summary")
    List<OutletSummaryVO> summary() {
        return outletAggregatorService.summary();
    }
}
