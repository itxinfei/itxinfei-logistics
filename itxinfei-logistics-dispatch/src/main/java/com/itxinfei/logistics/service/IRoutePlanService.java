package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.RoutePlanDetailDTO;
import com.itxinfei.logistics.DTO.RoutePlanGenerateDTO;
import com.itxinfei.logistics.entity.RoutePlanEntity;

/**
 * 人工排线 / 波次服务（FEAT-006）
 *
 * <p>一张排线即一波：{@link #generate} 产出「执行顺序 seq + 预计里程」，
 * 整批指派/撤回见 {@code RoutePlanController} 与批3实现。</p>
 */
public interface IRoutePlanService extends IService<RoutePlanEntity> {

    /**
     * 生成排线（状态=草稿），顺序规则：时效优先 → 大件优先 → 订单id。
     *
     * @param dto 订单id列表 + 线路id（可空）+ 备注
     * @return 排线详情（含按 seq 升序明细）
     */
    RoutePlanDetailDTO generate(RoutePlanGenerateDTO dto);

    /**
     * 排线详情：排线头 + 按 seq 升序明细
     */
    RoutePlanDetailDTO detail(Long id);

    /**
     * 分页查询排线
     */
    Page<RoutePlanEntity> page(Page<RoutePlanEntity> page, Integer status, Long lineId);

    /**
     * 取消排线（仅草稿态；已指派走整批撤回）
     */
    void cancel(Long id, String reason);
}
