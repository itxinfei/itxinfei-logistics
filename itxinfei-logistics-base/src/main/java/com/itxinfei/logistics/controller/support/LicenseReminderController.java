package com.itxinfei.logistics.controller.support;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.license.LicenseReminderDto;
import com.itxinfei.logistics.common.enums.LicenseTypes;
import com.itxinfei.logistics.common.license.LicenseDueCalculator;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.support.XfLicenseReminder;
import com.itxinfei.logistics.service.support.IPdLicenseReminderService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 证照到期提醒（CMP-01）。
 *
 * <p>权限：由网关注入租户；本服务接口沿用 base 域 Same-Token 校验，未额外挂资源级注解
 * （CLAUDE.md 硬事实 4：无资源级关卡）。管理端经 itxinfei-logistics-web-manager 薄转发访问。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@RestController
@RequestMapping("base/license-reminder")
public class LicenseReminderController {

    @Autowired
    private IPdLicenseReminderService licenseReminderService;

    /**
     * 分页查询证照到期提醒。
     */
    @GetMapping("/page")
    public PageResponse<LicenseReminderDto> page(@RequestParam(name = "page") Integer page,
                                                 @RequestParam(name = "pageSize") Integer pageSize,
                                                 @RequestParam(name = "sourceType", required = false) Integer sourceType,
                                                 @RequestParam(name = "licenseType", required = false) String licenseType,
                                                 @RequestParam(name = "level", required = false) Integer level,
                                                 @RequestParam(name = "status", required = false) Integer status,
                                                 @RequestParam(name = "ownerId", required = false) Long ownerId) {
        IPage<XfLicenseReminder> result = licenseReminderService.pageByCond(
                page, pageSize, sourceType, licenseType, level, status, ownerId);
        List<LicenseReminderDto> items = result.getRecords().stream().map(this::toDto).toList();
        return PageResponse.<LicenseReminderDto>builder()
                .items(items)
                .pagesize(pageSize)
                .page(page)
                .counts(result.getTotal())
                .pages(result.getPages())
                .build();
    }

    /**
     * 处理提醒：登记新到期日（换证）后自动消警，或仅人工标记已处理。
     *
     * @param id         提醒 id
     * @param operatorId 处理人（可选，缺省为系统）
     * @param body       {@code {"remark": "...", "newDueDate": "2027-01-31"}}
     */
    @PutMapping("/{id}/deal")
    public Result deal(@PathVariable(name = "id") Long id,
                       @RequestParam(name = "operatorId", required = false) Long operatorId,
                       @RequestBody(required = false) Map<String, String> body) {
        String remark = body == null ? null : body.get("remark");
        String newDueDateText = body == null ? null : body.get("newDueDate");
        try {
            LocalDate newDueDate = null;
            if (newDueDateText != null && !newDueDateText.trim().isEmpty()) {
                newDueDate = LocalDate.parse(newDueDateText.trim());
            }
            licenseReminderService.handle(id, operatorId, remark, newDueDate);
            return Result.ok();
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /**
     * 查询指定司机的未处理提醒（司机端「我的证照」用，仅传本人 id；租户隔离由插件注入）。
     *
     * @param driverId 司机 id（base_truck_driver.id）
     */
    @GetMapping("/driver")
    public List<LicenseReminderDto> listByDriver(@RequestParam(name = "ownerId") Long driverId) {
        return licenseReminderService.listActiveByOwner(LicenseTypes.SOURCE_DRIVER, driverId)
                .stream().map(this::toDto).toList();
    }

    /**
     * 提交换证申请：提醒进入「换证在途」临时态（Q-X40，2026-12-26 拍板）。
     *
     * <p>司机端调用须传 {@code ownerIdCheck=当前登录人}（服务端强校验归属，防越权）；
     * 管理端审核复用「处理提醒」动作，本接口只在需要挂起禁派时使用。</p>
     *
     * @param id          提醒 id
     * @param operatorId  操作人，可空
     * @param ownerIdCheck 归属人校验值，可空（为空则不校验，仅限受信内部/管理端调用）
     * @param body        {@code {"voucher": "受理凭证/审批单号"}}
     */
    @PutMapping("/{id}/renew-apply")
    public Result renewApply(@PathVariable(name = "id") Long id,
                             @RequestParam(name = "operatorId", required = false) Long operatorId,
                             @RequestParam(name = "ownerIdCheck", required = false) Long ownerIdCheck,
                             @RequestBody(required = false) Map<String, String> body) {
        String voucher = body == null ? null : body.get("voucher");
        try {
            licenseReminderService.applyRenewal(id, operatorId, voucher, ownerIdCheck);
            return Result.ok();
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /**
     * 全部「换证在途」记录（派车装配侧批量取数；租户隔离由插件注入）。
     */
    @GetMapping("/renewing")
    public List<LicenseReminderDto> renewing() {
        return licenseReminderService.listRenewing().stream().map(this::toDto).toList();
    }

    /**
     * 实体 → DTO：ID 转 String、剩余天数按当前日期实时计算（口径与扫描共用 LicenseDueCalculator）。
     */
    private LicenseReminderDto toDto(XfLicenseReminder entity) {
        LicenseReminderDto dto = new LicenseReminderDto();
        BeanUtils.copyProperties(entity, dto);
        dto.setId(IdConverter.toStr(entity.getId()));
        dto.setLicenseId(IdConverter.toStr(entity.getLicenseId()));
        dto.setOwnerId(IdConverter.toStr(entity.getOwnerId()));
        dto.setHandleBy(IdConverter.toStr(entity.getHandleBy()));
        dto.setRemainingDays((int) LicenseDueCalculator.remainingDays(
                entity.getDueDate(), LocalDate.now()));
        return dto;
    }
}
