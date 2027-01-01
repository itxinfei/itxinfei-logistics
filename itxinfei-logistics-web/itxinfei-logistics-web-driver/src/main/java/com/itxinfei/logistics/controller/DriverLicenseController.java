package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.license.LicenseReminderDto;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.license.LicenseReminderFeign;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;
import java.util.Map;

/**
 * 司机端「我的证照」预警（CMP-01，见《81》T5）。
 *
 * <p>只返回当前登录人自己的未处理提醒：ownerId 一律取 {@link RequestContext#getUserId()}，
 * 不接受前端传参，避免越权查看他人证照；租户隔离由 base 侧插件注入。</p>
 *
 * @author itxinfei（心飞为你飞）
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

    /**
     * 提交换证申请（Q-X40，2026-12-26 拍板）：该提醒进入「换证在途」临时态，
     * 派车侧对对应证照放行；超过原到期日仍未补录新证则回退按过期禁派。
     *
     * <p>只允许操作本人名下提醒：{@code ownerIdCheck} 一律取当前登录人，不接受前端传参；
     * 管理端审核复用既有「处理提醒」动作（登记新到期日即完成）。</p>
     *
     * @param id  提醒 id
     * @param body {@code {"voucher": "受理凭证/审批单号"}}，可空
     */
    @PutMapping("my/{id}/renew-apply")
    @ResponseBody
    public Result renewApply(@PathVariable(name = "id") String id,
                             @RequestBody(required = false) Map<String, String> body) {
        String driverId = RequestContext.getUserId();
        try {
            Result result = licenseReminderFeign.renewApply(id, driverId, driverId, body);
            if (result != null && !Integer.valueOf(0).equals(result.get("code"))) {
                return Result.error(400, String.valueOf(result.get("msg")));
            }
            return Result.ok();
        } catch (Exception e) {
            return Result.error(500, "提交换证申请失败：" + e.getMessage());
        }
    }
}
