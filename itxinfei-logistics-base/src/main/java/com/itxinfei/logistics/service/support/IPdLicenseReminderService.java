package com.itxinfei.logistics.service.support;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.support.XfLicenseReminder;

import java.time.LocalDate;
import java.util.List;

/**
 * 证照到期提醒服务（CMP-01）。
 *
 * @author itxinfei
 * @since 2026-12-09
 */
public interface IPdLicenseReminderService extends IService<XfLicenseReminder> {

    /**
     * 分页查询提醒记录。
     *
     * @param page       页码
     * @param pageSize   页尺寸
     * @param sourceType 来源（1 车辆 / 2 司机），可空
     * @param licenseType 证照类型，可空
     * @param level      预警档位（0/7/15/30），可空
     * @param status     状态，可空
     * @param ownerId    车辆/司机 id，可空
     */
    IPage<XfLicenseReminder> pageByCond(Integer page, Integer pageSize, Integer sourceType,
                                        String licenseType, Integer level, Integer status, Long ownerId);

    /**
     * 处理提醒：登记新到期日（换证）后自动消警，或仅人工标记已处理。
     *
     * <p>传入 {@code newDueDate} 时按来源与证照类型回写对应证照表的权威到期日字段，
     * 旧提醒保留原到期日留痕（《07》§11.9「换证登记新日期后自动消警」）。</p>
     *
     * @param id        提醒 id
     * @param operatorId 处理人，可空（系统处理）
     * @param remark    备注，可空
     * @param newDueDate 新到期日，可空（为空则只做人工标记）
     */
    void handle(Long id, Long operatorId, String remark, LocalDate newDueDate);

    /**
     * 查询某归属人（车辆/司机）尚未处理的提醒，按到期日升序。
     *
     * <p>供司机端「我的证照」与后续消息触达复用；租户隔离由插件注入。</p>
     *
     * @param sourceType 来源（1 车辆 / 2 司机）
     * @param ownerId    归属人 id
     */
    List<XfLicenseReminder> listActiveByOwner(Integer sourceType, Long ownerId);

    /**
     * 扫描全部证照并按阈值生成/更新提醒（供 XXL-Job 每日调用）。
     *
     * @param thresholds 预警档位阈值（如 {@code [7,15,30]}）
     */
    void scanAndRemind(List<Integer> thresholds);
}
