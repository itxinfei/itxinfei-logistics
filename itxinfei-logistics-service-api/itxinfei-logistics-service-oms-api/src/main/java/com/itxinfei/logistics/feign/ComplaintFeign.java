package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.ComplaintCompensateDTO;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintRejectDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.ComplaintFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 客服工单（C19）内部 Feign，对接 itxinfei-logistics-oms /complaint。
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = ComplaintFeignFallback.class, path = "/complaint")
@Hidden
public interface ComplaintFeign {

    @PostMapping("")
    Result create(@RequestBody ComplaintCreateDTO dto);

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "orderId", required = false) Long orderId,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "source", required = false) Integer source,
                @RequestParam(value = "type", required = false) String type,
                @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                @RequestParam(value = "overdue", required = false) Boolean overdue,
                @RequestParam(value = "createBy", required = false) String createBy,
                @RequestParam(value = "complaintScene", required = false) String complaintScene,
                @RequestParam(value = "escalationLevel", required = false) Integer escalationLevel);

    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    @PutMapping("/{id}/accept")
    Result accept(@PathVariable("id") Long id);

    @PutMapping("/{id}/fault")
    Result fault(@PathVariable("id") Long id, @RequestBody ComplaintProcessDTO dto);

    @PutMapping("/{id}/process")
    Result process(@PathVariable("id") Long id, @RequestBody ComplaintProcessDTO dto);

    @PutMapping("/{id}/compensate")
    Result compensate(@PathVariable("id") Long id, @RequestBody ComplaintCompensateDTO dto);

    @PutMapping("/{id}/close")
    Result close(@PathVariable("id") Long id);

    @PutMapping("/{id}/reject")
    Result reject(@PathVariable("id") Long id, @RequestBody ComplaintRejectDTO dto);

    @PutMapping("/{id}/cancel")
    Result cancel(@PathVariable("id") Long id);

    @PostMapping("/{id}/to-claim")
    Result toClaim(@PathVariable("id") Long id);

    /** 按关闭时间归月，取司机投诉数（work KPI complaintCount 回写用）。 */
    @GetMapping("/count-by-driver")
    Result countByDriver(@RequestParam("month") String month);
}
