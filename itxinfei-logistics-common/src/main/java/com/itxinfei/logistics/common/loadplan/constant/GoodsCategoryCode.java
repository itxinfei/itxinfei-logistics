package com.itxinfei.logistics.common.loadplan.constant;

/**
 * 货物类别常量（P2-⑤ 混装约束）
 * <p>用常量而非 ENUM：避免新增类别（如 COLD_CHAIN_MEDICAL）时改代码+重新部署；
 * 引擎按字符串字面量直接比较，DB 层 DEFAULT 保证不会出现脏数据。</p>
 *
 * <p>严格度（从高到低）：HAZARDOUS > REFRIGERATED > FRESH / FRAGILE > GENERAL</p>
 */
public final class GoodsCategoryCode {

    /** 通用货（绝大多数货物类型的默认值，通配所有车辆、同车可与任何类别混装） */
    public static final String GENERAL      = "GENERAL";

    /** 危险品（最高严格度，必须由 HAZMAT 车型运输，禁止与任何非 HAZARDOUS 类别同车） */
    public static final String HAZARDOUS    = "HAZARDOUS";

    /** 冷藏货（需要制冷控温，REFRIGERATED 车型） */
    public static final String REFRIGERATED = "REFRIGERATED";

    /** 生鲜（需要保鲜或短时限，与 REFRIGERATED 同属控温类但严格度略低） */
    public static final String FRESH        = "FRESH";

    /** 易碎品（需要缓冲包装，运输时需特别注意） */
    public static final String FRAGILE      = "FRAGILE";

    private GoodsCategoryCode() {}
}
