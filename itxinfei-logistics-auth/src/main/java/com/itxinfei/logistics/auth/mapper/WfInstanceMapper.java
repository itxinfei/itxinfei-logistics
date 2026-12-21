package com.itxinfei.logistics.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.auth.entity.WfInstance;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 审批流程实例 Mapper。
 *
 * <p>物理删除方法供「重置演示流程」使用（逻辑删除会留同键行，重置后重复数据）。</p>
 */
@Mapper
public interface WfInstanceMapper extends BaseMapper<WfInstance> {

    /** 按流程定义标识物理删除（演示数据重置专用） */
    @Delete("DELETE FROM wf_instance WHERE definition_key = #{key}")
    int deleteByDefinitionKey(@Param("key") String key);
}