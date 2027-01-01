package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.SysDictItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 字典项 Mapper（卡 A-2 / C24）。
 *
 * <p>只提供「按字典 code 取启用档位」这一只读查询；{@code sort_value} 升序保证
 * 「多档命中取优先级最高者」的判定在调用方按列表顺序取首个即可。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Mapper
public interface SysDictItemMapper extends BaseMapper<SysDictItem> {

    /**
     * 按字典 code 查启用档位（status=1、未删除），按 sort_value、id 升序。
     *
     * @param dictCode sys_dict_type.code
     * @return 启用档位列表；无配置返回空列表
     */
    @Select("SELECT i.id AS id, i.label AS label, i.value AS value, i.tag_type AS tagType, "
            + "i.sort_value AS sortValue, i.status AS status "
            + "FROM sys_dict_item i JOIN sys_dict_type t ON i.dict_type_id = t.id "
            + "WHERE t.code = #{dictCode} AND t.deleted = 0 AND i.deleted = 0 AND i.status = 1 "
            + "ORDER BY i.sort_value ASC, i.id ASC")
    List<SysDictItem> listEnabledByDictCode(@Param("dictCode") String dictCode);
}
