/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 发运交接 Feign 契约（对接 itxinfei-logistics-oms /ems/handover）
 */
package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.EmsHandoverFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * EMS 发运交接 Feign（EMS-03），对接 itxinfei-logistics-oms /ems/handover。
 *
 * <p>交接单号/汇总数/总重由 itxinfei-logistics-oms 生成留痕，管理端只提交线路与交接网点。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = EmsHandoverFeignFallback.class, path = "/ems")
@Hidden
public interface EmsHandoverFeign {

    /** 发运交接：按线路汇总已分拣未交接运单，落交接单并回写交接状态 */
    @PostMapping("/handover")
    Result handover(@RequestParam("lineId") Long lineId,
                    @RequestParam("fromStationId") Long fromStationId,
                    @RequestParam("toStationId") Long toStationId,
                    @RequestParam(value = "handoverBy", required = false) Long handoverBy,
                    @RequestParam(value = "remark", required = false) String remark);

    /** 交接记录分页（EMS-03 留痕查询） */
    @GetMapping("/handover/page")
    Result handoverPage(@RequestParam(value = "page", defaultValue = "1") Integer page,
                        @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                        @RequestParam(value = "lineId", required = false) Long lineId);
}
