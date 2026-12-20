package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.ReceiptSuspense;
import org.apache.ibatis.annotations.Mapper;

/**
 * 回单缺失挂账清单 Mapper（FEAT-028）
 */
@Mapper
public interface ReceiptSuspenseMapper extends BaseMapper<ReceiptSuspense> {
}
