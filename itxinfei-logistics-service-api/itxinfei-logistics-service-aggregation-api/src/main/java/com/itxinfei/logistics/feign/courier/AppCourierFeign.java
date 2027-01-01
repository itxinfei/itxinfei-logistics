package com.itxinfei.logistics.feign.courier;

import com.itxinfei.logistics.DTO.AppCourierQueryDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import io.swagger.v3.oas.annotations.Hidden;

@FeignClient(name = "itxinfei-logistics-aggregation")
// 2026-10-10：Spring Cloud 2025 OpenFeign 禁止接口级 @RequestMapping，前缀下沉到方法路径（URL 不变）
@Hidden
public interface AppCourierFeign {
    /**
     * 分页查询快递员任务
     *
     * @param dto
     * @return
     */
    @PostMapping("appCourier/page")
    PageResponse<TaskPickupDispatchDTO> findByPage(@RequestBody AppCourierQueryDTO dto);

    /**
     * 分页查询抢单池（DIS-01 / D-56：同网点待人工分配任务；orgId 必填）
     */
    @PostMapping("appCourier/grabPool")
    PageResponse<TaskPickupDispatchDTO> grabPool(@RequestBody AppCourierQueryDTO dto);

}
