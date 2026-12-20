package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.entity.RoutePlanOrderEntity;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 人工排线详情（FEAT-006）：排线头 + 按 seq 升序的明细
 */
@Data
public class RoutePlanDetailDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 排线头
     */
    private RoutePlanEntity plan;

    /**
     * 排线明细（已按 seq 升序）
     */
    private List<RoutePlanOrderEntity> orders;
}
