package com.itxinfei.logistics.common.gps;

/**
 * 轨迹停留点类型（《93》§SPEC-3.6 五级决策树推断结果，落 {@code iot_track_stay_point.stay_type}）。
 *
 * <p><b>与告警枚举的关系</b>：M7 的 FAULT（故障停）不是新增 GPS 告警码，而是消费既有一线上报的
 * 「车辆故障」告警（netty {@code AlarmTypeEnum.VEHICLE_BREAKDOWN(13)}）。规格 §SPEC-3.6 写的
 * 「alarm_type = FAULT(2)」与现状不符——码 2 是 STAY_TOO_LONG（长时停留），照抄会把每次停留都判成故障。
 * 本枚举的 FAULT 判定取码 13，规格文档已同步订正。</p>
 *
 * <p>放在 common 的原因：在线识别（netty）与夜间回填（base）必须用同一套类型口径，
 * 两边各留一份枚举迟早漂移。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public enum StayTypeEnum {

    /** 装货（停留期间有揽收状态任务，且订单地址距停留中心 ≤500m） */
    LOADING("R1_LOAD", "装货"),

    /** 卸货（停留期间有送达状态任务，且订单地址距停留中心 ≤500m） */
    UNLOADING("R1_UNLOAD", "卸货"),

    /** 夜间（22:00~06:00）连续停留 ≥2 小时，判休息 */
    REST("R3_REST", "休息"),

    /** 夜间连续停留 1~2 小时，判短休/吃夜饭 */
    SHORT_REST("R3_SHORT_REST", "短休"),

    /** 停留区间内有一线上报的车辆故障告警 */
    FAULT("R2_FAULT", "故障停"),

    /** 停留 ≥1 小时且位于县城乡镇站点覆盖范围，可能在等装货（不确定，不给确定结论） */
    POSSIBLE_LOAD("R4_POSSIBLE_LOAD", "疑似等装货"),

    /** 以上都不命中：不自动归类，留给运营手动标注（manual_override=1） */
    UNKNOWN("R9_UNKNOWN", "未知");

    /** 命中规则码（落 inference_rule 列） */
    private final String ruleCode;

    private final String description;

    StayTypeEnum(String ruleCode, String description) {
        this.ruleCode = ruleCode;
        this.description = description;
    }

    public String getRuleCode() {
        return ruleCode;
    }

    public String getDescription() {
        return description;
    }

    /** 字符串 → 枚举（大小写不敏感），未知返回 {@link #UNKNOWN} */
    public static StayTypeEnum ofName(String name) {
        if (name == null || name.isBlank()) {
            return UNKNOWN;
        }
        for (StayTypeEnum type : values()) {
            if (type.name().equalsIgnoreCase(name.trim())) {
                return type;
            }
        }
        return UNKNOWN;
    }
}
