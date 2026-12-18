package com.itxinfei.logistics.util;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 取派任务归属收口（C4 Step 2.3）：快递员端所有「按 taskId / orderId 的读写」统一走这里。
 *
 * <p>判定口径：{@code work_pickup_dispatch_task.courier_id} 存的是快递员登录账号 id
 * （即 sys_user.id，与 {@link RequestContext#getUserId()} 同值域，见 TaskPickupDispatch 字段注释），
 * 二者不等或归属人为空一律拒绝；提示语全站只此两类：查看 / 操作。</p>
 *
 * <p>只做判定、不回落不静默：与 {@code OwnershipAssert} 同精神，但把「取任务 + 比对 + 文案」收敛到唯一入口。</p>
 */
@Slf4j
@Component
public class CourierTaskAccess {

    /** 查看类动作的统一拒绝文案 */
    public static final String VIEW_DENY = "无权查看他人任务";

    /** 操作类动作的统一拒绝文案 */
    public static final String OP_DENY = "无权操作他人任务";

    private final PickupDispatchTaskFeign pickupDispatchTaskFeign;

    public CourierTaskAccess(PickupDispatchTaskFeign pickupDispatchTaskFeign) {
        this.pickupDispatchTaskFeign = pickupDispatchTaskFeign;
    }

    /**
     * 校验资源归属快递员是否为当前登录用户；不一致或归属人为空一律抛 403。
     *
     * @param actualCourierId 资源上的 courier_id（Long/Integer/String 均可）
     * @param view            true=查看类动作文案，false=操作类动作文案
     */
    public void checkOwner(Object actualCourierId, boolean view) {
        String userId = RequestContext.getUserId();
        if (userId != null && userId.equals(toIdString(actualCourierId))) {
            return;
        }
        log.warn("[越权拦截] 任务归属人={}, 当前用户={}, 动作={}", actualCourierId, userId, view ? "查看" : "操作");
        throw new XfException(view ? VIEW_DENY : OP_DENY, 403);
    }

    /**
     * 按订单 + 任务类型定位任务并校验归属（订单维度入口，如运费试算）。
     *
     * <p>任务不存在时放行：未分配取派任务的订单仍需允许试算，是否越权由「任务存在才比归属」保证；
     * 订单号非法（非数字）同样放行，交由下游既有逻辑报「订单不存在」。</p>
     */
    public void checkOwnerByOrder(String orderId, Integer taskType, boolean view) {
        Long id;
        try {
            id = Long.valueOf(orderId.trim());
        } catch (RuntimeException e) {
            return;
        }
        TaskPickupDispatchDTO task = pickupDispatchTaskFeign.findByOrderId(id, taskType);
        if (task == null) {
            return;
        }
        checkOwner(task.getCourierId(), view);
    }

    /** Long/Integer/String 统一转字符串比较，null 安全 */
    private static String toIdString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
