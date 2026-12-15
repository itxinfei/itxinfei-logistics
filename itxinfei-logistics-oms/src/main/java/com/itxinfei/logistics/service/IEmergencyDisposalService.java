package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.EmergencyDisposalCreateDTO;
import com.itxinfei.logistics.DTO.EmergencyDisposalQueryDTO;
import com.itxinfei.logistics.entity.OmsEmergencyDisposal;

/**
 * 应急处置（《79》卡 H-7 / MON-01，FR-91/95）
 *
 * <p>三件事：<b>登记</b>（冻结当时定位与货物清单快照）、<b>查询</b>（列表/详情，供追溯）、
 * <b>闭环</b>（写处置说明与处置人；只允许从 待处置/处置中 → 已闭环，且必须带说明）。</p>
 *
 * <p>为什么闭环必须写说明：突发事件事后一定要能回答"当时怎么处理的、货怎么转运的、
 * 损失谁承担"。允许空说明等于允许留一条只有时间的空壳记录，追责时毫无价值。</p>
 */
public interface IEmergencyDisposalService {

    /**
     * 登记应急处置：按运单集合快照装载货物清单，同时固化车辆/司机/定位。
     *
     * @param dto 登记入参（货物清单不接受前端传值）
     * @return 落库后的处置单（含处置单号）
     */
    OmsEmergencyDisposal create(EmergencyDisposalCreateDTO dto);

    /**
     * 分页查询处置单（按状态/车牌/类型过滤，按创建时间倒序）
     *
     * @param query 查询条件
     * @return 分页结果
     */
    IPage<OmsEmergencyDisposal> page(EmergencyDisposalQueryDTO query);

    /**
     * 按 id 查处置单（详情）
     */
    OmsEmergencyDisposal detail(Long id);

    /**
     * 闭环处置：写处置说明 + 处置人 + 处置时间。
     *
     * @param id          处置单ID
     * @param handleRemark 处置说明（必填）
     * @param handlerId   处置人ID
     * @param handlerName 处置人姓名
     * @return true=闭环成功；false=不存在/已闭环/已取消/说明为空
     */
    boolean close(Long id, String handleRemark, Long handlerId, String handlerName);
}
