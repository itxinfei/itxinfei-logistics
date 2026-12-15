package com.itxinfei.logistics.enums;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 调度人工干预理由枚举（《79》卡 H-1 / FR-75 派单类决策留痕）
 *
 * <p>为什么用枚举而不是自由文本：FR-75（D-30）要求合规留痕的「理由本体」必须是白名单枚举，
 * 自由备注只能进 {@code reason_detail}。运营复盘时要按理由聚合统计（谁在什么原因下手动重跑了多少次），
 * 自由文本无法聚合，也没法在监管导出里交代清楚。</p>
 *
 * <p>本枚举是 dispatch 侧的单一真源：后端入参校验、前端下拉、oms 留痕白名单三处共用同一批 code。
 * <b>新增理由必须同时改 {@code com.itxinfei.logistics.service.impl.DecisionLogServiceImpl} 的
 * REASON_ENUMS（DISPATCH_INTERVENE 分支）</b>，否则落痕会被 oms 判「枚举理由非法」而拒绝，整笔干预失败。</p>
 */
public enum DispatchInterveneReason {

    /** 无可用司机：司机全部休假/离线，需人工指定或等司机上线 */
    NO_DRIVER("NO_DRIVER", "无可用司机"),
    /** 车辆故障：在途车辆抛锚或维修，需重排该机构配载 */
    VEHICLE_FAULT("VEHICLE_FAULT", "车辆故障"),
    /** 紧急插单：临时加急订单需要立刻重新配载 */
    URGENT_PRIORITY("URGENT_PRIORITY", "紧急插单"),
    /** 人工重排：调度结果不满足运营要求，人工推翻重跑 */
    MANUAL_REPLAN("MANUAL_REPLAN", "人工重排"),
    /** 数据纠错：基础数据（线路/机构/车型）修好后重跑 */
    DATA_CORRECTION("DATA_CORRECTION", "数据纠错");

    private final String code;
    private final String label;

    DispatchInterveneReason(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    /**
     * 校验 code 是否为合法理由（大小写敏感，避免前端传错字符串后静默落库）
     */
    public static boolean isValid(String code) {
        if (code == null) {
            return false;
        }
        for (DispatchInterveneReason reason : values()) {
            if (reason.code.equals(code)) {
                return true;
            }
        }
        return false;
    }

    /**
     * code → 中文名，未命中返回原值（前端展示兜底，不抛异常）
     */
    public static String labelOf(String code) {
        for (DispatchInterveneReason reason : values()) {
            if (reason.code.equals(code)) {
                return reason.label;
            }
        }
        return code;
    }

    /**
     * 全量选项（前端下拉用，顺序即枚举声明顺序）
     */
    public static List<Map<String, String>> options() {
        List<Map<String, String>> options = new ArrayList<>(values().length);
        for (DispatchInterveneReason reason : values()) {
            Map<String, String> option = new LinkedHashMap<>(2);
            option.put("code", reason.code);
            option.put("label", reason.label);
            options.add(option);
        }
        return options;
    }
}
