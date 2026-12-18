package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.PayablePayment;
import org.apache.ibatis.annotations.Mapper;

/**
 * 应付付款单 Mapper（FEAT-015）
 */
@Mapper
public interface PayablePaymentMapper extends BaseMapper<PayablePayment> {
}
