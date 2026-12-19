package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.license.LicenseReminderDto;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.license.LicenseReminderFeign;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;

/**
 * 司机端「我的证照」预警（CMP-01，见《81》T5）。
 *
 * <p>只返回当前登录人自己的未处理提醒：ownerId 一律取 {@link RequestContext#getUserId()}，
 * 不接受前端传参，避免越权查看他人证照；租户隔离由 base 侧插件注入。</p>
 *
 * @author itxinfei
 * @since 2026-12-09
 */
@Controller
@RequestMapping("license-reminder")
public class DriverLicenseController {

    @Autowired
    private LicenseReminderFeign licenseReminderFeign;

    /**
     * 我的证照到期预警列表（仅本人）。
     */
    @GetMapping("my")
    @ResponseBody
    public Result my() {
        String driverId = RequestContext.getUserId();
        List<LicenseReminderDto> list = licenseReminderFeign.myReminders(driverId);
        return Result.ok().put("data", list == null ? List.of() : list);
    }
}
