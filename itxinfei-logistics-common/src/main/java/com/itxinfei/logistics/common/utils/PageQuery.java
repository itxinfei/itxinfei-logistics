package com.itxinfei.logistics.common.utils;

/**
 * 分页参数规范化（《12》§8.4 / D-05）。
 *
 * <p>基准取 itxinfei-logistics-netty 既有防御式校验口径：{@code page} 下限 1、上限 {@value #MAX_PAGE}，
 * {@code pageSize} 区间 [1, 500]。null 或非法入参回退默认值（1 / 10），
 * 不再静默透传 {@code page=0}、{@code pageSize=100000}（会原样回显打穿前端分页器、
 * 并与空集富化叠加放大伤害）。</p>
 *
 * <p>新写分页接口禁止裸接收 {@code page}/{@code size}/{@code limit}/{@code offset}
 * 后直传下游，必须先过本工具。</p>
 */
public final class PageQuery {

    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_PAGE_SIZE = 10;
    public static final int MAX_PAGE_SIZE = 500;
    /** 页码上限：防 page=999999 之类的深分页把 offset 打爆，同时兜住超大 long 转 int 溢出 */
    public static final int MAX_PAGE = 100_000;

    private PageQuery() {
    }

    /**
     * 规范化分页入参。
     *
     * @return {@code int[]{page, pageSize}}，已 clamp 到合法区间
     */
    public static int[] normalize(Number page, Number pageSize) {
        // 入参放宽到 Number：各服务分页形参有 Integer/int/long/Long 多种，统一在此收口
        long p = (page == null || page.longValue() < 1) ? DEFAULT_PAGE : page.longValue();
        if (p > MAX_PAGE) {
            p = MAX_PAGE;
        }
        long s = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize.longValue();
        if (s < 1) {
            s = DEFAULT_PAGE_SIZE;
        } else if (s > MAX_PAGE_SIZE) {
            s = MAX_PAGE_SIZE;
        }
        return new int[]{(int) p, (int) s};
    }

    /**
     * 规范化后的页码，供 {@code new Page<>(...)} 内联使用（避免为分页参数单独声明临时变量）。
     * 例：{@code new Page<>(PageQuery.normalizePage(page, size), PageQuery.normalizeSize(page, size))}
     */
    public static int normalizePage(Number page, Number pageSize) {
        return normalize(page, pageSize)[0];
    }

    /**
     * 规范化后的每页条数（含 {@value #MAX_PAGE_SIZE} 上限），供 {@code new Page<>(...)} 内联使用。
     */
    public static int normalizeSize(Number page, Number pageSize) {
        return normalize(page, pageSize)[1];
    }
}
