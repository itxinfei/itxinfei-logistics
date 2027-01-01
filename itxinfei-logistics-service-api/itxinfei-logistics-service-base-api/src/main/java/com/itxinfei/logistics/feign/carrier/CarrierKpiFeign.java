package com.itxinfei.logistics.feign.carrier;

import com.itxinfei.logistics.DTO.carrier.CarrierKpiDto;
import com.itxinfei.logistics.common.utils.Result;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 承运商月度绩效内部 Feign（《79》卡 F ②），对接 itxinfei-logistics-base /base/carrier-kpi。
 *
 * <p>写入口径由 web-manager 算好后整批提交，base 只落库；读侧同结构返回。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@FeignClient(name = "itxinfei-logistics-base")
@Hidden
public interface CarrierKpiFeign {

    /** 整批写入（覆盖式，幂等）。 */
    @PostMapping("base/carrier-kpi/batch")
    Result batch(@RequestBody List<CarrierKpiDto> rows,
                 @RequestParam(value = "operatorId", required = false) String operatorId);

    /** 分页读快照。 */
    @GetMapping("base/carrier-kpi/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "month", required = false) String month,
                @RequestParam(value = "carrierId", required = false) Long carrierId);
}
