/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入错误记录 Mapper
 */
package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OrderImportError;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.stereotype.Component;

/**
 * 批量导入失败行 Mapper（FEAT-002）
 */
@Component
@Mapper
public interface OrderImportErrorMapper extends BaseMapper<OrderImportError> {
}
