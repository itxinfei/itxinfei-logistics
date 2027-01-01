package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OfflinePaymentRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * 对公到账登记 Mapper（C18-POD-09）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@Mapper
public interface OfflinePaymentRecordMapper extends BaseMapper<OfflinePaymentRecord> {
}
