package com.itxinfei.logistics.util;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.feign.DriverJobFeign;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 司机作业单/运输任务归属收口（C4 Step 2.4）：司机端按 taskId 的读写统一走这里。
 *
 * <p>判定口径（与设计文档 §2.4 一致）：{@code work_driver_job.driver_id} 存的是司机登录账号 id
 * （sys_user.id，与 {@link RequestContext#getUserId()} 同值域）；{@code transportTaskId} → 该运输任务
 * 下的司机作业单 → 任一作业单的 driverId 等于当前用户才放行。</p>
 *
 * <p>写入类动作 fail-close：任务存在但查不到作业单、或作业单属于别人，一律 403——
 * 判定不了归属时从严拒绝，绝不留下越权写入缺口。</p>
 */
@Slf4j
@Component
public class DriverTaskAccess {

    /** 统一拒绝文案 */
    public static final String DENY_MSG = "无权操作他人运输任务";

    private final DriverJobFeign driverJobFeign;

    public DriverTaskAccess(DriverJobFeign driverJobFeign) {
        this.driverJobFeign = driverJobFeign;
    }

    /**
     * 校验运输任务是否归属当前登录司机；不一致或判定不了归属抛 403。
     *
     * <p>transportTaskId 为空时放行：异常上报允许不带任务维度（D-46 三要素=类型+照片+备注），
     * 此时没有可判定的归属资源。</p>
     *
     * @param transportTaskId 运输任务 id（字符串，来自前端）
     */
    public void checkTaskOwned(String transportTaskId) {
        if (StringUtils.isBlank(transportTaskId)) {
            return;
        }
        Long id;
        try {
            id = Long.valueOf(transportTaskId.trim());
        } catch (RuntimeException e) {
            log.warn("[越权拦截] 非法运输任务ID: {}", transportTaskId);
            throw new XfException(DENY_MSG, 403);
        }
        List<DriverJobDTO> jobs = driverJobFeign.findAllByTaskTransportIds(Collections.singletonList(id));
        String userId = RequestContext.getUserId();
        boolean owned = jobs != null && jobs.stream()
                .anyMatch(job -> job.getDriverId() != null && String.valueOf(job.getDriverId()).equals(userId));
        if (!owned) {
            log.warn("[越权拦截] 运输任务归属人={}, 当前用户={}", jobs == null ? null : jobs.stream().map(DriverJobDTO::getDriverId).toList(), userId);
            throw new XfException(DENY_MSG, 403);
        }
    }
}
