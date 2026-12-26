package com.itxinfei.logistics.auth.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.auth.dto.OutletNearbyVO;
import com.itxinfei.logistics.auth.entity.CoreOrg;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;

/**
 * 组织 Mapper。走租户插件自动隔离。
 */
@Mapper
public interface CoreOrgMapper extends BaseMapper<CoreOrg> {

    /**
     * 按组织ID反查其租户ID。绕过租户插件（系统态定时任务尚不知道租户时使用），
     * 仅暴露 tenant_id 单值，端点受 Same-Token 保护，不泄露其它租户数据。
     */
    @InterceptorIgnore(tenantLine = "1")
    @Select("SELECT tenant_id FROM sys_org WHERE id = #{orgId} LIMIT 1")
    Long selectTenantIdByOrgId(@Param("orgId") Long orgId);

    /**
     * 分页模糊查询附近组织：按与传入经纬度的距离（公里）升序。
     */
    @Select("""
            <script>
            SELECT
                   id, tenant_id, name, abbreviation,
                   parent_id, org_type, province_id, city_id,
                   county_id, village_id, address, contract_number,
                   manager_id, tree_path, sort_value, status,
                   longitude, latitude, business_hours, description,
                   create_by, create_time, update_by, update_time,
                   deleted, level, biz_mode, capacity,
                   current_stock, alert_threshold, service_radius_km, subsidy_rule_id,
                   weaknet, contact_name,
                   (ST_DISTANCE(POINT(CAST(latitude AS DECIMAL(10,6)),CAST(longitude AS DECIMAL(10,6))),
                    POINT(CAST(#{latitude} AS DECIMAL(10,6)),CAST(#{longitude} AS DECIMAL(10,6))))*111195/1000) AS jl
            FROM sys_org
            <where>
                deleted = 0
                <if test="cityId != null"> AND city_id = #{cityId} </if>
                <if test="keyword != null">
                    AND (address LIKE CONCAT('%',#{keyword},'%')
                      OR name LIKE CONCAT('%',#{keyword},'%')
                      OR abbreviation LIKE CONCAT('%',#{keyword},'%')
                      OR contract_number LIKE CONCAT('%',#{keyword},'%'))
                </if>
            </where>
            ORDER BY jl ASC
            </script>
            """)
    IPage<CoreOrg> pageLike(Page<CoreOrg> page,
                            @Param("cityId") Long cityId,
                            @Param("keyword") String keyword,
                            @Param("latitude") String latitude,
                            @Param("longitude") String longitude);

    /**
     * K1 村级网点：查距指定坐标最近、且有经纬度的网点，按距离升序。
     * 距离用 ST_DISTANCE（度）×111195/1000 折算为公里；无经纬度的网点不参与（弱网桩场景）。
     * 包一层子查询是为了把半径过滤放在 WHERE（而非 HAVING），避免与租户插件追加条件冲突。
     */
    @Select("""
            <script>
            SELECT t.id, t.name, t.address, t.longitude, t.latitude, t.level, t.biz_mode,
                   t.service_radius_km, t.business_hours, t.contact_name, t.contract_number, t.distance_km
            FROM (
                SELECT id, name, address, longitude, latitude, level, biz_mode, service_radius_km,
                       business_hours, contact_name, contract_number,
                       (ST_DISTANCE(POINT(CAST(latitude AS DECIMAL(10,6)), CAST(longitude AS DECIMAL(10,6))),
                        POINT(CAST(#{latitude} AS DECIMAL(10,6)), CAST(#{longitude} AS DECIMAL(10,6)))) * 111195 / 1000) AS distance_km
                FROM sys_org
                WHERE deleted = 0 AND latitude IS NOT NULL AND longitude IS NOT NULL
            ) t
            WHERE t.distance_km &lt;= #{radiusKm}
            ORDER BY t.distance_km ASC
            LIMIT #{limit}
            </script>
            """)
    List<OutletNearbyVO> listNearby(@Param("latitude") BigDecimal latitude,
                                   @Param("longitude") BigDecimal longitude,
                                   @Param("radiusKm") BigDecimal radiusKm,
                                   @Param("limit") int limit);

    /**
     * 原子增减网点当前库存（K1，《107》§SPEC-3.3）。
     *
     * <p>单条 UPDATE 完成读取—计算—写回，避免「先查后改」的并发丢失更新；
     * GREATEST 兜底不为负（异常多扣时钳到 0，不产生负库存）。</p>
     *
     * <p>绕过租户插件：调用方是 OMS 待发箱补偿任务线程（经 Feign 走 /internal/outlet/stock），
     * 无租户上下文，若让插件回落 tenant_id=0 将永远命中 0 行。端点受 Same-Token 保护，
     * 叠加 Redis 事件幂等与待发箱状态机，与 selectAlertList 同口径。</p>
     *
     * @param delta 变化量（+1 入库 / -1 出库）
     * @return 影响行数；0 表示网点不存在
     */
    @InterceptorIgnore(tenantLine = "1")
    @Update("UPDATE sys_org SET current_stock = GREATEST(current_stock + #{delta}, 0), "
            + "update_time = NOW() WHERE id = #{id} AND deleted = 0")
    int changeStock(@Param("id") Long id, @Param("delta") Integer delta);

    /**
     * K1 爆仓预警扫描：全表查「容量&gt;0 且使用率达到阈值」的网点，供系统态定时任务使用。
     *
     * <p>绕过租户插件（任务线程无租户上下文，调用方按 tenant_id 分组后逐组切换处理），
     * 只取网点自身字段，不关联用户/单据。</p>
     */
    @InterceptorIgnore(tenantLine = "1")
    @Select("""
            SELECT
                   id, tenant_id, name, abbreviation,
                   parent_id, org_type, province_id, city_id,
                   county_id, village_id, address, contract_number,
                   manager_id, tree_path, sort_value, status,
                   longitude, latitude, business_hours, description,
                   create_by, create_time, update_by, update_time,
                   deleted, level, biz_mode, capacity,
                   current_stock, alert_threshold, service_radius_km, subsidy_rule_id,
                   weaknet, contact_name
            FROM sys_org
            WHERE deleted = 0 AND capacity IS NOT NULL AND capacity > 0
              AND alert_threshold IS NOT NULL
              AND current_stock IS NOT NULL
              AND FLOOR(current_stock * 100 / capacity) >= alert_threshold
            ORDER BY tenant_id, id
            """)
    List<CoreOrg> selectAlertList();
}
