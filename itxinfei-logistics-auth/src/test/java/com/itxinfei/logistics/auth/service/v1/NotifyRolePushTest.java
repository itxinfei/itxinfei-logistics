package com.itxinfei.logistics.auth.service.v1;

import com.itxinfei.logistics.auth.entity.AuthUserRole;
import com.itxinfei.logistics.auth.entity.Role;
import com.itxinfei.logistics.auth.entity.SysNotifyRecord;
import com.itxinfei.logistics.auth.mapper.AuthUserRoleMapper;
import com.itxinfei.logistics.auth.mapper.RoleMapper;
import com.itxinfei.logistics.auth.mapper.SysNotifyRecordMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 按角色广播站内信（111 §SPEC-3.2 补贴月结通知）的成员解析口径。
 *
 * <p>三条边界：财务有成员逐个投、财务无人回退 ADMIN、同账期重跑幂等不重复投。</p>
 */
@ExtendWith(MockitoExtension.class)
class NotifyRolePushTest {

    @Mock
    private SysNotifyRecordMapper notifyMapper;
    @Mock
    private RoleMapper roleMapper;
    @Mock
    private AuthUserRoleMapper userRoleMapper;

    @InjectMocks
    private NotifyService notifyService;

    private Role role(long id, String code) {
        Role r = new Role();
        r.setId(id);
        r.setCode(code);
        r.setStatus(1);
        r.setDeleted(0);
        return r;
    }

    private AuthUserRole link(long roleId, long userId) {
        AuthUserRole ur = new AuthUserRole();
        ur.setRoleId(roleId);
        ur.setUserId(userId);
        return ur;
    }

    private int pushMonthly() {
        return notifyService.pushToRoleCode("FINANCE", NotifyService.TYPE_SYSTEM,
                "SUBSIDY_SETTLEMENT", 202611L, "monthly", "补贴月结已完成", "内容", false);
    }

    @Test
    @DisplayName("财务角色有成员：逐个投递，返回投递条数")
    void deliversToEveryFinanceMember() {
        when(roleMapper.selectList(any())).thenReturn(List.of(role(7L, "FINANCE")));
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 1001L), link(7L, 1002L)));
        when(notifyMapper.selectCount(any())).thenReturn(0L);
        when(notifyMapper.insert(any(SysNotifyRecord.class))).thenReturn(1);

        assertEquals(2, pushMonthly());
        verify(notifyMapper, times(2)).insert(any(SysNotifyRecord.class));
    }

    @Test
    @DisplayName("财务角色存在但无人：回退 ADMIN 成员，通知不静默丢失")
    void fallsBackToAdminWhenFinanceEmpty() {
        when(roleMapper.selectList(any()))
                .thenReturn(List.of(role(7L, "FINANCE")))
                .thenReturn(List.of(role(1L, "ADMIN")));
        when(userRoleMapper.selectList(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(link(1L, 1L)));
        when(notifyMapper.selectCount(any())).thenReturn(0L);
        when(notifyMapper.insert(any(SysNotifyRecord.class))).thenReturn(1);

        assertEquals(1, pushMonthly());
        verify(notifyMapper, times(1)).insert(any(SysNotifyRecord.class));
    }

    @Test
    @DisplayName("同账期已投过：幂等命中返回 0，不再插记录")
    void idempotentHitsReturnZero() {
        when(roleMapper.selectList(any())).thenReturn(List.of(role(7L, "FINANCE")));
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 1001L)));
        when(notifyMapper.selectCount(any())).thenReturn(1L);

        assertEquals(0, pushMonthly());
        verify(notifyMapper, never()).insert(any(SysNotifyRecord.class));
    }

    @Test
    @DisplayName("财务与 ADMIN 都没有人：返回 0，不插记录")
    void returnsZeroWhenNobodyAnywhere() {
        when(roleMapper.selectList(any()))
                .thenReturn(List.of(role(7L, "FINANCE")))
                .thenReturn(List.of());
        when(userRoleMapper.selectList(any())).thenReturn(List.of());

        assertEquals(0, pushMonthly());
        verify(notifyMapper, never()).insert(any(SysNotifyRecord.class));
    }
}
