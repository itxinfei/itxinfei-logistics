/**
 * Copyright (c) 2019 联智合创 All rights reserved.
 * <p>
 * http://www.witlinked.com
 * <p>
 * 版权所有，侵权必究！
 */

package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.CacheLineUseEntity;

/**
 * 缓冲使用表
 *
 * @author itxinfei
 */
public interface ICacheLineUseService extends IService<CacheLineUseEntity> {

    /**
     * 按分类ID查线路使用记录
     */
    CacheLineUseEntity getByClassifyId(Long classifyId);
}
