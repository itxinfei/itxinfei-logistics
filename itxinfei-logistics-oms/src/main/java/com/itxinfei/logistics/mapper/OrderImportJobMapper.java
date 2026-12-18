/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入任务 Mapper
 */
package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OrderImportJob;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.stereotype.Component;

/**
 * 批量导入批次 Mapper（FEAT-002）
 */
@Component
@Mapper
public interface OrderImportJobMapper extends BaseMapper<OrderImportJob> {
}
