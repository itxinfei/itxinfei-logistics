package com.itxinfei.logistics.auth.dto;

import lombok.Data;

/**
 * 网点搬家入参（K1，《107》§SPEC-4.2 POST /outlet/{id}/relocate）。
 *
 * <p>只调整 parent_id，整棵子树的 tree_path 由组织域既有移动算法重算，
 * 层级口径沿用组织域规则，不在此另立。</p>
 */
@Data
public class OutletRelocateDTO {

    /** 目标上级机构ID；null 或 0 表示挂到根 */
    private Long parentId;
}
