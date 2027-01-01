/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics
 */

package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.CacheLineEntity;

/**
 * 缓冲线路
 *
 * @author itxinfei（心飞为你飞）
 */
public interface ICacheLineService extends IService<CacheLineEntity> {

    /**
     * 按校验 key 查当前生效线路ID，不存在返回 null
     */
    Long check(String verifyKey);

    int saveAndUpdate(CacheLineEntity cacheLineEntity);

    /**
     * 作废两机构间的当前版本线路，返回新版本号
     */
    Integer deleteOldAndGetNewVersion(Long notEqualsLineStart, Long notEqualsLineEnd);
}
