package com.itxinfei.logistics.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 司机端改道通知载荷（M3《113》§SPEC-3.2.1，口径：站内信 + Redis 待推箱）。
 *
 * <p>一次路线重算生效后产出，两个用途共用同一份数据，避免两处各拼一套文案：</p>
 * <ol>
 *   <li>dispatch 投站内信时把 {@link #titleText()} / {@link #contentText()} 作为标题正文；</li>
 *   <li>dispatch 写 Redis 待推箱（key 见 {@link RouteRecalcKeys#LAST_ROUTE_UPDATE_KEY_PREFIX}），
 *       司机端断线重连/再次进 App 时拉最后一次改道，用于「新的调度指令」弹窗补发，
 *       站内信本身持久化未读，两者不冲突。</li>
 * </ol>
 *
 * @param routePlanId         排线id
 * @param planNo              排线编号（展示用）
 * @param routeVersion        生效后的路线版本号
 * @param oldLineId           原线路id
 * @param newLineId           新生效线路id
 * @param distanceReductionKm 节省里程(km)，正数表示更短，可空
 * @param timeReductionMinutes 节省时间(分钟)，正数表示更快，可空
 * @param reason              触发原因码
 * @param effectiveTime       生效时间
 */
public record DriverRouteChangeNotice(
        Long routePlanId,
        String planNo,
        Integer routeVersion,
        Long oldLineId,
        Long newLineId,
        BigDecimal distanceReductionKm,
        Integer timeReductionMinutes,
        String reason,
        LocalDateTime effectiveTime
) {

    /** 站内信标题 */
    public String titleText() {
        return "路线已自动优化";
    }

    /**
     * 站内信正文：与《113》§SPEC-3.2.1 弹窗口径一致——「节省距离 X km · 时间 Y min」，
     * 缺哪项就只说哪项，两项都缺时回落到版本号说明。
     */
    public String contentText() {
        StringBuilder sb = new StringBuilder("排线 ");
        sb.append(planNo == null ? routePlanId : planNo).append(" 已改道为线路版本 ")
                .append(routeVersion == null ? "-" : routeVersion).append("：");
        boolean hasDistance = distanceReductionKm != null && distanceReductionKm.signum() > 0;
        boolean hasTime = timeReductionMinutes != null && timeReductionMinutes > 0;
        if (hasDistance) {
            sb.append("节省距离 ").append(distanceReductionKm.stripTrailingZeros().toPlainString()).append(" km");
        }
        if (hasTime) {
            if (hasDistance) {
                sb.append(" · ");
            }
            sb.append("节省时间 ").append(timeReductionMinutes).append(" min");
        }
        if (!hasDistance && !hasTime) {
            sb.append("请按新路线执行");
        }
        return sb.toString();
    }
}
