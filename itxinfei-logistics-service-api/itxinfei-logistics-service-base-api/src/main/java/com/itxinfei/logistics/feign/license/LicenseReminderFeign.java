package com.itxinfei.logistics.feign.license;

import com.itxinfei.logistics.DTO.license.LicenseReminderDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 证照到期提醒 Feign（CMP-01，见《81-CMP 合规实施任务卡》T4）。
 *
 * @author itxinfei
 * @since 2026-12-09
 */
@FeignClient(name = "itxinfei-logistics-base")
// 2026-10-10：Spring Cloud 2025 OpenFeign 禁止接口级 @RequestMapping，前缀下沉到各方法路径（URL 不变）
@Hidden
public interface LicenseReminderFeign {

    /**
     * 分页查询证照到期提醒。
     */
    @GetMapping("base/license-reminder/page")
    PageResponse<LicenseReminderDto> page(
            @RequestParam(name = "page") Integer page,
            @RequestParam(name = "pageSize") Integer pageSize,
            @RequestParam(name = "sourceType", required = false) Integer sourceType,
            @RequestParam(name = "licenseType", required = false) String licenseType,
            @RequestParam(name = "level", required = false) Integer level,
            @RequestParam(name = "status", required = false) Integer status,
            @RequestParam(name = "ownerId", required = false) String ownerId);

    /**
     * 处理提醒（可登记新到期日自动消警）。
     */
    @PutMapping("base/license-reminder/{id}/deal")
    Result deal(@PathVariable(name = "id") String id,
                @RequestParam(name = "operatorId", required = false) String operatorId,
                @RequestBody(required = false) Map<String, String> body);

    /**
     * 查询某司机未处理的证照提醒（司机端「我的证照」用；调用方须确保传入本人 id）。
     */
    @GetMapping("base/license-reminder/driver")
    List<LicenseReminderDto> myReminders(@RequestParam(name = "ownerId") String ownerId);
}
