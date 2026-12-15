package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OmsShareLink;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 运单分享链接 Mapper（《79》卡 H-5）
 */
@Mapper
public interface OmsShareLinkMapper extends BaseMapper<OmsShareLink> {

    /**
     * 按 token 查链接（分享页免登录打开时用）。
     *
     * <p>必须跳过租户插件：匿名访问既没有登录态也没有 tenantId 头，插件会把条件写成
     * tenant_id = 0，任何真实租户的链接都查不到（表现为「链接一直提示无效」）。
     * token 本身是 32 位随机串且走唯一索引，不构成越权入口；
     * 调用方拿到记录后按记录里的 tenantId 绑定上下文，再查订单。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM oms_share_link WHERE token = #{token} AND deleted = 0 LIMIT 1")
    OmsShareLink selectByTokenIgnoreTenant(@Param("token") String token);
}
