package com.itxinfei.logistics.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.auth.entity.WfModel;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 审批流程模型 Mapper。
 *
 * <p>物理删除方法供「重置演示流程」使用：逻辑删除会留下同键行，
 * 再插入同 model_key 会撞唯一键，所以演示数据必须真删。</p>
 */
@Mapper
public interface WfModelMapper extends BaseMapper<WfModel> {

    /** 按流程标识物理删除（演示数据重置专用） */
    @Delete("DELETE FROM wf_model WHERE model_key = #{key}")
    int deleteByKey(@Param("key") String key);
}