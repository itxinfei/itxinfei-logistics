package com.itxinfei.logistics.common.loadplan.constant;

import java.util.Set;

/**
 * P2-⑤ 货物类别硬约束判定（唯一真源）。
 *
 * <p>common.LoadCapacityCalculator.isCategoryAllowed 和 optimizer.OrToolsLoadPlanEngine.isCategoryAllowed
 * 原是两份独立实现（逐行语义等价），本类提取为纯数据判定，两边共同委托。
 * 以后规则变更（比如新增 EXPLOSIVE 类别、GENERAL 白名单调整）只改这一处。</p>
 *
 * <h3>判定规则</h3>
 * <ol>
 *   <li>车辆 allowedCategories 为 null/空 → 未配置分类约束 → 放行（向后兼容）</li>
 *   <li>货物 categoryCode 为 null/GENERAL → 通用货，通配所有车 → 放行</li>
 *   <li>都有配置 → 检查 allowedCategories 是否包含 categoryCode</li>
 * </ol>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-13
 */
public final class CategoryRule {

    private CategoryRule() {
    }

    /**
     * 货物类别是否在车辆允许范围内。
     *
     * @param allowedCategories 车辆允许的货物类别集合（null/空 = 未配置约束，放行所有）
     * @param categoryCode      货物类别代码（null/GENERAL = 通用货，通配所有车）
     * @return true=允许装载
     */
    public static boolean isAllowed(Set<String> allowedCategories, String categoryCode) {
        // 车辆未配置约束 → 放行
        if (allowedCategories == null || allowedCategories.isEmpty()) {
            return true;
        }
        // 货物 categoryCode 为空 / GENERAL → 通用货，通配
        if (categoryCode == null || GoodsCategoryCode.GENERAL.equals(categoryCode)) {
            return true;
        }
        return allowedCategories.contains(categoryCode);
    }
}
