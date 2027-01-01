package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 停靠序列全量保存请求（FTL-01 整车多点装卸）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class LoadPlanStopSaveDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 排好序的停靠点（按提交顺序落 seq 1..N） */
    private List<LoadPlanStopDTO> stops;
}
