package com.itxinfei.logistics.vo.dispatch;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 配载预览入参（C8《77》§8.9）
 *
 * <p>调度看板选中一批待调度订单后，按线路聚合车辆资源并调用 common 引擎试算，结果不落库；
 * 用户确认后再调 {@code /dispatch/load-plan/confirm} 走 WORK confirm。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
public class LoadPlanPreviewForm implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待配载订单 id 列表（同一流向/线路） */
    private List<String> orderIds;

    /** 运输线路 id；为空时按订单当前机构自动匹配首条可用线路 */
    private String transportLineId;
}
