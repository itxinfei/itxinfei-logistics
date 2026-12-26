package com.itxinfei.logistics.enums.exception;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 客服工单 SLA 分级策略（C19，《86》§SPEC-3.3）。
 *
 * <p>村级 1h / 干线 4h / 跨境与增值 8h / 默认 2h；
 * 剩余 50% 升级一级主管（escalation_level=1），超时 100% 升级二级负责人（escalation_level=2）。
 * 升级通知链由 {@code complaint.escalation.chain} 配置，Job 幂等推进。</p>
 */
public enum ComplaintSlaPolicy {

    VILLAGE_OUTLET("村级网点", Duration.ofHours(1), "网点组长", "镇运营主管"),
    TRUNK_LINE("干线运输", Duration.ofHours(4), "调度主管", "运营总监"),
    CROSS_BORDER("跨境业务", Duration.ofHours(8), "跨境组组长", "总经理"),
    VALUE_ADDED("增值服务", Duration.ofHours(8), "增值服务主管", "运营总监"),
    DEFAULT("其他", Duration.ofHours(2), "客服组长", "客服总监");

    private final String label;
    private final Duration sla;
    private final String firstEscalationRole;
    private final String secondEscalationRole;

    ComplaintSlaPolicy(String label, Duration sla, String firstEscalationRole, String secondEscalationRole) {
        this.label = label;
        this.sla = sla;
        this.firstEscalationRole = firstEscalationRole;
        this.secondEscalationRole = secondEscalationRole;
    }

    public String getLabel() {
        return label;
    }

    public Duration getSla() {
        return sla;
    }

    public String getFirstEscalationRole() {
        return firstEscalationRole;
    }

    public String getSecondEscalationRole() {
        return secondEscalationRole;
    }

    private static final Map<String, ComplaintSlaPolicy> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(Enum::name, Function.identity()));

    public static ComplaintSlaPolicy lookup(String scene) {
        return scene == null ? null : CACHE.get(scene.trim().toUpperCase());
    }

    /** 未指定场景时，按投诉原因推断 SLA 场景。 */
    public static ComplaintSlaPolicy infer(String scene, String reasonType) {
        ComplaintSlaPolicy explicit = lookup(scene);
        if (explicit != null) {
            return explicit;
        }
        String type = reasonType == null ? "" : reasonType.trim().toUpperCase();
        if ("DELAY".equals(type) || "LOSS".equals(type) || "DAMAGE".equals(type)) {
            return TRUNK_LINE;
        }
        return DEFAULT;
    }

    /** 计算创建时刻对应的 SLA 截止时间。 */
    public LocalDateTime deadlineFrom(LocalDateTime createTime) {
        return createTime.plus(sla);
    }

    /**
     * 按场景总时长计算升级级别（幂等：只升不降）。
     *
     * @param now      当前时间
     * @param created  创建时间
     * @param deadline SLA 截止时间
     * @return 0 未升级 / 1 剩余50% / 2 已超时
     */
    public static int computeEscalationLevel(LocalDateTime now, LocalDateTime created, LocalDateTime deadline) {
        if (now == null || created == null || deadline == null) {
            return 0;
        }
        if (!now.isBefore(deadline)) {
            return 2;
        }
        long total = Duration.between(created, deadline).toMillis();
        long remaining = Duration.between(now, deadline).toMillis();
        return total > 0 && remaining * 2 <= total ? 1 : 0;
    }
}
