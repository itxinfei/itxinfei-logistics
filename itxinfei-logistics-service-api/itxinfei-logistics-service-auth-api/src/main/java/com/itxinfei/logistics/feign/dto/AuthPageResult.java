package com.itxinfei.logistics.feign.dto;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * auth v1 分页结果的 Feign 侧投影（对齐 auth PageResult 的 JSON 形状：list/total）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class AuthPageResult<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 当前页数据 */
    private List<T> list;

    /** 总条数 */
    private long total;
}
