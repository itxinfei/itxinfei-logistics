package com.itxinfei.logistics.optimizer.config;

import com.itxinfei.logistics.optimizer.domain.EngineName;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * itxinfei-logistics-optimizer 本地配置。服务只做无状态计算，不连接业务库，也不持有任何客户 PII。
 */
@ConfigurationProperties(prefix = "itxinfei-logistics.optimizer")
public record OptimizerProperties(
        EngineName defaultEngine,
        Integer previewTimeLimitMs,
        Integer asyncTimeLimitMs,
        Integer maxOrderCount,
        Integer maxVehicleCount,
        Double weightSafetyFactor,
        Double volumeFillFactor,
        Integer fullThresholdPercent,
        Boolean compareRule,
        Engines engines
) {

    public static final int DEFAULT_PREVIEW_TIME_LIMIT_MS = 5_000;
    public static final int DEFAULT_ASYNC_TIME_LIMIT_MS = 30_000;
    public static final int DEFAULT_MAX_ORDER_COUNT = 500;
    public static final int DEFAULT_MAX_VEHICLE_COUNT = 80;
    public static final double DEFAULT_WEIGHT_SAFETY_FACTOR = 0.98d;
    public static final double DEFAULT_VOLUME_FILL_FACTOR = 0.85d;
    public static final int DEFAULT_FULL_THRESHOLD_PERCENT = 90;

    public OptimizerProperties {
        if (defaultEngine == null) {
            defaultEngine = EngineName.RULE;
        }
        if (previewTimeLimitMs == null || previewTimeLimitMs <= 0) {
            previewTimeLimitMs = DEFAULT_PREVIEW_TIME_LIMIT_MS;
        }
        if (asyncTimeLimitMs == null || asyncTimeLimitMs <= 0) {
            asyncTimeLimitMs = DEFAULT_ASYNC_TIME_LIMIT_MS;
        }
        if (maxOrderCount == null || maxOrderCount <= 0) {
            maxOrderCount = DEFAULT_MAX_ORDER_COUNT;
        }
        if (maxVehicleCount == null || maxVehicleCount <= 0) {
            maxVehicleCount = DEFAULT_MAX_VEHICLE_COUNT;
        }
        if (weightSafetyFactor == null || weightSafetyFactor <= 0 || weightSafetyFactor > 1) {
            weightSafetyFactor = DEFAULT_WEIGHT_SAFETY_FACTOR;
        }
        if (volumeFillFactor == null || volumeFillFactor <= 0 || volumeFillFactor > 1) {
            volumeFillFactor = DEFAULT_VOLUME_FILL_FACTOR;
        }
        if (fullThresholdPercent == null || fullThresholdPercent <= 0 || fullThresholdPercent > 100) {
            fullThresholdPercent = DEFAULT_FULL_THRESHOLD_PERCENT;
        }
        // 默认关闭：开启后每次 OR-Tools 求解都额外跑一遍规则引擎做车辆数对比（双倍耗时），
        // 属诊断能力，按需用请求参数 compareRule=true 或配置显式打开
        if (compareRule == null) {
            compareRule = Boolean.FALSE;
        }
        if (engines == null) {
            engines = new Engines(new OrTools(false, "9.12.4544", false, null, null),
                    new Timefold(false, "not-bundled"));
        }
    }

    public boolean ortoolsEnabled() {
        return engines != null && engines.ortools() != null && Boolean.TRUE.equals(engines.ortools().enabled());
    }

    public record Engines(OrTools ortools, Timefold timefold) {
        public Engines {
            if (ortools == null) {
                ortools = new OrTools(false, "9.12.4544", false, null, null);
            }
            if (timefold == null) {
                timefold = new Timefold(false, "not-bundled");
            }
        }
    }

    public record OrTools(Boolean enabled, String version, Boolean smokeOnStartup,
                          Objective objective, TimeWindow timeWindow) {

        public static final double DEFAULT_ENABLED_NEW_TRUCK_COST = 100_000d;
        public static final double DEFAULT_FIXED_COST_MULTIPLIER = 100d;
        public static final double DEFAULT_DUMMY_PENALTY = 200_000d;
        public static final boolean DEFAULT_SOFT_ORDER_ASSIGNMENT = true;

        public OrTools {
            if (enabled == null) {
                enabled = Boolean.FALSE;
            }
            if (version == null || version.isBlank()) {
                version = "9.12.4544";
            }
            if (smokeOnStartup == null) {
                smokeOnStartup = Boolean.FALSE;
            }
            if (objective == null) {
                objective = new Objective(DEFAULT_ENABLED_NEW_TRUCK_COST,
                        DEFAULT_FIXED_COST_MULTIPLIER, DEFAULT_DUMMY_PENALTY,
                        DEFAULT_SOFT_ORDER_ASSIGNMENT);
            }
            if (timeWindow == null) {
                timeWindow = new TimeWindow(TimeWindow.DEFAULT_LATE_PENALTY_PER_MINUTE,
                        TimeWindow.DEFAULT_SOFT_ARRIVAL);
            }
        }
    }

    /**
     * OR-Tools 时间窗软约束配置。
     *
     * <p>时间窗启用条件：departureTimeMinutes + estimatedTravelMinutes + maxArrivalMinutes 三字段全齐。
     * 其中 maxArrivalMinutes 可由调用方显式提供，也可在 OrTools 侧自动补算：
     * {@code maxArrival = departure + estimatedTravel + softBufferMinutes}。
     * 三字段不齐时自动跳过，MIP 退化为纯装箱模型。</p>
     *
     * @param latePenaltyPerMinute 每分钟迟到罚分；默认 500（远小于 dummyPenalty=200_000，
     *                             保证"偶尔迟到"比"甩货到虚拟车"更便宜）
     * @param softArrival true=迟到罚分（软约束）；false=硬约束 arrival[v] ≤ maxArrival[v]
     * @param softBufferMinutes P2-⑧ 自动补算 maxArrival 的缓冲分钟数；默认 60
     */
    public record TimeWindow(Double latePenaltyPerMinute, Boolean softArrival, Integer softBufferMinutes) {
        public static final double DEFAULT_LATE_PENALTY_PER_MINUTE = 500d;
        public static final boolean DEFAULT_SOFT_ARRIVAL = true;
        public static final int DEFAULT_SOFT_BUFFER_MINUTES = 60;

        public TimeWindow {
            if (latePenaltyPerMinute == null || latePenaltyPerMinute <= 0) {
                latePenaltyPerMinute = DEFAULT_LATE_PENALTY_PER_MINUTE;
            }
            if (softArrival == null) {
                softArrival = DEFAULT_SOFT_ARRIVAL;
            }
            if (softBufferMinutes == null) {
                softBufferMinutes = DEFAULT_SOFT_BUFFER_MINUTES;
            }
        }

        /** 向后兼容：旧调用点用两参数构造。 */
        public TimeWindow(Double latePenaltyPerMinute, Boolean softArrival) {
            this(latePenaltyPerMinute, softArrival, DEFAULT_SOFT_BUFFER_MINUTES);
        }
    }

    /**
     * OR-Tools 目标函数权重与软约束开关。
     *
     * <p>虚拟车（dummy）罚分必须显著高于"启用一辆真实车"的综合成本，
     * 否则 MIP 会倾向于"少启真车、多甩货到虚拟车"。默认 200_000 大于
     * 100_000 + fixedCost × 100 的典型量级。</p>
     *
     * @param enabledNewTruckCost 启用新车固定成本（y[v] 系数的第一部分）；默认 100_000
     * @param fixedCostMultiplier 每车 fixedCost 乘数（y[v] 系数的第二部分）；默认 100
     * @param dummyPenalty 虚拟车罚分（每件未分配订单的 penalty）；默认 200_000
     * @param softOrderAssignment true=订单分配软约束[0,1]（加虚拟车）；false=硬约束[1,1]（原有行为）
     */
    public record Objective(Double enabledNewTruckCost,
                            Double fixedCostMultiplier,
                            Double dummyPenalty,
                            Boolean softOrderAssignment) {
        public Objective {
            if (enabledNewTruckCost == null || enabledNewTruckCost <= 0) {
                enabledNewTruckCost = OrTools.DEFAULT_ENABLED_NEW_TRUCK_COST;
            }
            if (fixedCostMultiplier == null || fixedCostMultiplier < 0) {
                fixedCostMultiplier = OrTools.DEFAULT_FIXED_COST_MULTIPLIER;
            }
            if (dummyPenalty == null || dummyPenalty <= 0) {
                dummyPenalty = OrTools.DEFAULT_DUMMY_PENALTY;
            }
            if (softOrderAssignment == null) {
                softOrderAssignment = OrTools.DEFAULT_SOFT_ORDER_ASSIGNMENT;
            }
        }
    }

    public record Timefold(Boolean enabled, String version) {
        public Timefold {
            if (enabled == null) {
                enabled = Boolean.FALSE;
            }
            if (version == null || version.isBlank()) {
                version = "not-bundled";
            }
        }
    }
}
