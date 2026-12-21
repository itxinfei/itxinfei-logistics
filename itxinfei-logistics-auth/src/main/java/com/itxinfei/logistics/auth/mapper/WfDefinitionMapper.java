package com.itxinfei.logistics.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.auth.entity.WfDefinition;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 审批流程定义 Mapper。
 *
 * <p>物理删除方法供「重置演示流程」使用：逻辑删除会留下同键行，
 * 再插入同 model_key 会撞唯一键，所以演示数据必须真删。</p>
 */
@Mapper
public interface WfDefinitionMapper extends BaseMapper<WfDefinition> {

    /** 按流程定义标识物理删除（演示数据重置专用） */
    @Delete("DELETE FROM wf_definition WHERE definition_key = #{key}")
    int deleteByDefinitionKey(@Param("key") String key);
}