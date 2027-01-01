/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics
 */

package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.CacheLineUseEntity;

/**
 * 缓冲使用表
 *
 * @author itxinfei（心飞为你飞）
 */
public interface ICacheLineUseService extends IService<CacheLineUseEntity> {

    /**
     * 按分类ID查线路使用记录
     */
    CacheLineUseEntity getByClassifyId(Long classifyId);
}
