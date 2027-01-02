package com.itxinfei.logistics.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * 轨迹归属链只读查询（C4 Step 2.1）。
 *
 * <p>用途：netty 收到「按运输任务批量查轨迹」时，判定这些任务是不是当前登录用户本人的。
 * 归属链为 {@code 运输任务 → 运单 → 订单.member_id}；司机维度则取任务上的 truck_id，
 * 再与 work 返回的「本人车辆集合」比对。</p>
 *
 * <p><b>为什么用 JdbcTemplate 而不是 MyBatis-Plus</b>：MP 的多租户插件会改写它拦截到的语句，
 * 而本查询是跨模块只读 join（work_/oms_/sys_user/member_info），表结构不由本模块拥有，
 * 交给插件改写容易出错；这里 SQL 自带显式 tenant_id 条件，口径可控。
 * 只做 SELECT，不写任何业务表，符合《CONTRIBUTING》"跨模块不写业务"。</p>
 */
@Slf4j
@Component
public class TraceOwnershipQuery {

    /** 一条任务的归属信息 */
    public record TaskOwner(Long taskId, Long truckId, Long memberId) {
    }

    private final JdbcTemplate jdbcTemplate;

    public TraceOwnershipQuery(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 批量取任务归属（同租户内，按 task_id 去重）。
     *
     * @param tenantId 当前租户
     * @param taskIds  运输任务ID集合（非空）
     * @return 命中链路的任务归属列表；无链路（任务未挂运单）不出现在结果里
     */
    public List<TaskOwner> listTaskOwners(Long tenantId, Collection<Long> taskIds) {
        if (tenantId == null || taskIds == null || taskIds.isEmpty()) {
            return Collections.emptyList();
        }
        String placeholders = String.join(",", Collections.nCopies(taskIds.size(), "?"));
        String sql = "SELECT tt.task_id AS task_id, t.truck_id AS truck_id, o.member_id AS member_id "
                + "FROM work_transport_order_task tt "
                + "JOIN work_task_transport t ON t.id = tt.task_id AND t.deleted = 0 AND t.tenant_id = ? "
                + "JOIN work_transport_order wo ON wo.id = tt.transport_order_id AND wo.deleted = 0 AND wo.tenant_id = ? "
                + "JOIN oms_order o ON o.id = wo.order_id AND o.deleted = 0 AND o.tenant_id = ? "
                + "WHERE tt.tenant_id = ? AND tt.task_id IN (" + placeholders + ")";
        Object[] args = new Object[taskIds.size() + 4];
        args[0] = tenantId;
        args[1] = tenantId;
        args[2] = tenantId;
        args[3] = tenantId;
        int i = 4;
        for (Long taskId : taskIds) {
            args[i++] = taskId;
        }
        try {
            return jdbcTemplate.query(sql, (rs, rowNum) -> new TaskOwner(
                    rs.getLong("task_id"),
                    rs.getObject("truck_id", Long.class),
                    rs.getObject("member_id", Long.class)), args);
        } catch (Exception e) {
            // 从严：查不到归属链就等于判不了归属，调用方按拒绝处理
            log.warn("[轨迹归属] 查询任务归属链失败，按拒绝处理", e);
            return Collections.emptyList();
        }
    }

    /**
     * 解析订单归属的 member_id（按订单号查停留点/轨迹时的客户判权）。
     *
     * <p>口径：{@code oms_order.order_no}（同租户、未删除）。订单号不存在时返回 null，
     * 调用方从严拒绝——与 {@link #listTaskOwners}「查不到链路就不放行」一致。</p>
     *
     * @return 下单会员 member_id；查不到返回 null
     */
    public Long resolveOrderOwner(Long tenantId, String orderNo) {
        if (tenantId == null || orderNo == null || orderNo.isBlank()) {
            return null;
        }
        String sql = "SELECT o.member_id FROM oms_order o "
                + "WHERE o.order_no = ? AND o.tenant_id = ? AND o.deleted = 0 LIMIT 1";
        try {
            List<Long> ids = jdbcTemplate.query(sql,
                    (rs, rowNum) -> rs.getObject("member_id", Long.class),
                    orderNo.trim(), tenantId);
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception e) {
            log.warn("[轨迹归属] 解析订单[{}]归属失败，按拒绝处理", orderNo, e);
            return null;
        }
    }

    /**
     * 解析当前登录用户在会员侧的 member_id（客户端角色判归属用）。
     *
     * <p>口径：{@code sys_user.mobile = member_info.phone}（同租户、未删除）。
     * 客户小程序登录的就是 sys_user，会员档案按手机号关联——与 web-customer 的
     * {@code MemberIdentityResolver} 同一口径。</p>
     *
     * @return member_id；解析不到返回 null（调用方从严拒绝）
     */
    public Long resolveMemberId(Long tenantId, Long userId) {
        if (tenantId == null || userId == null) {
            return null;
        }
        String sql = "SELECT m.id FROM sys_user u "
                + "JOIN member_info m ON m.phone = u.mobile AND m.tenant_id = u.tenant_id AND m.deleted = 0 "
                + "WHERE u.id = ? AND u.tenant_id = ? AND u.deleted = 0 LIMIT 1";
        try {
            List<Long> ids = jdbcTemplate.query(sql,
                    (rs, rowNum) -> rs.getLong("id"), userId, tenantId);
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception e) {
            log.warn("[轨迹归属] 解析用户[{}]的 member_id 失败，按拒绝处理", userId, e);
            return null;
        }
    }
}
