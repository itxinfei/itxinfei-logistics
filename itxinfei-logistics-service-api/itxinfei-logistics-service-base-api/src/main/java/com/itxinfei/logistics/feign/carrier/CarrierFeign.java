package com.itxinfei.logistics.feign.carrier;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.carrier.fallback.CarrierFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;

/**
 * 承运商/外协运力 Feign（DSP-2 第一期）
 */
@FeignClient(value = "itxinfei-logistics-base", fallback = CarrierFeignFallback.class, path = "/carrier")
@Hidden
public interface CarrierFeign {

    @PostMapping("")
    Result save(@RequestBody java.util.Map<String, Object> body);

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "code", required = false) String code,
                @RequestParam(value = "name", required = false) String name,
                @RequestParam(value = "status", required = false) Integer status);

    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    @PostMapping("/{id}/status")
    Result changeStatus(@PathVariable("id") Long id, @RequestParam("status") Integer status);

    @PostMapping("/truck")
    Result saveTruck(@RequestBody java.util.Map<String, Object> body);

    @PostMapping("/driver")
    Result saveDriver(@RequestBody java.util.Map<String, Object> body);

    @GetMapping("/capacity")
    Result capacity(@RequestParam(value = "keyword", required = false) String keyword,
                    @RequestParam(value = "truckTypeId", required = false) Long truckTypeId,
                    @RequestParam(value = "minLoad", required = false) BigDecimal minLoad);

    // ===== CAP-01 ④ 线路竞价 =====

    @PostMapping("/bid")
    Result bidSave(@RequestBody java.util.Map<String, Object> body);

    @GetMapping("/bid/page")
    Result bidPage(@RequestParam(value = "page", required = false) Integer page,
                   @RequestParam(value = "pageSize", required = false) Integer pageSize,
                   @RequestParam(value = "lineId", required = false) Long lineId,
                   @RequestParam(value = "carrierId", required = false) Long carrierId,
                   @RequestParam(value = "priceUnit", required = false) Integer priceUnit,
                   @RequestParam(value = "status", required = false) Integer status);

    @PostMapping("/bid/{id}/status")
    Result bidStatus(@PathVariable("id") Long id, @RequestParam("status") Integer status);

    @GetMapping("/bid/compare")
    Result bidCompare(@RequestParam("lineId") Long lineId,
                      @RequestParam(value = "priceUnit", required = false) Integer priceUnit,
                      @RequestParam(value = "maxHours", required = false) BigDecimal maxHours);

    @PostMapping("/bid/{id}/award")
    Result bidAward(@PathVariable("id") Long id);

    // ===== CAP-01 合同台账 =====

    @PostMapping("/contract")
    Result contractSave(@RequestBody java.util.Map<String, Object> body);

    @GetMapping("/contract/list")
    Result contractList(@RequestParam("carrierId") Long carrierId);

    @PostMapping("/contract/{id}/terminate")
    Result contractTerminate(@PathVariable("id") Long id, @RequestParam("reason") String reason);

    /**
     * 按车牌号反查承运商 id（《79》卡 D ① 承运商应付归集）。
     *
     * @return 承运商 id；车牌未挂靠外协承运商（自有车队）返回 null
     */
    @GetMapping("/by-plate/{licensePlate}")
    Long carrierIdByPlate(@PathVariable("licensePlate") String licensePlate);
}
