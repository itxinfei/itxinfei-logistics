package com.itxinfei.logistics.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.file.entity.Attachment;
import org.apache.ibatis.annotations.Mapper;

/**
 * 附件元数据 Mapper。
 */
@Mapper
public interface AttachmentMapper extends BaseMapper<Attachment> {
}
