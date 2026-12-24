package com.itxinfei.logistics.auth.service.internal;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.auth.config.StpInterfaceImpl;
import com.itxinfei.logistics.common.satoken.SaSessionAuthKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * token-session 授权刷新 / 强制下线。
 *
 * <p>背景：下游 BFF 的 {@code SharedSessionStpInterface} 只读 token-session 中的 roles/perms
 * （同一 Redis 共享），auth 侧的 {@code @CacheEvict} 只能清掉 auth 进程内缓存，触达不到 BFF 会话副本。
 * 角色/菜单授权变更后若不重写会话，撤权与授权对 BFF 不即时生效。</p>
 *
 * <p>token 列举采用「全局搜索 + loginId 过滤」（与 {@code OnlineService} 同口径）：
 * Sa-Token 未开放按 loginId 直查 token 列表的稳定 API；当前在线量小可接受，
 * 若未来在线规模显著增长，应改为 Sa-Token 按 loginId 列举或维护 loginId→token 索引。</p>
 *
 * <p>仅在管理端低频授权操作中同步调用，不在请求热路径使用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenSessionRefresher {

    private final StpInterfaceImpl stpInterface;

    /** 重算并写回指定用户全部会话的 roles/perms，使授权变更即时生效。 */
    public void refreshUsers(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        for (Long userId : userIds) {
            for (String token : tokensOf(userId)) {
                try {
                    SaSession session = StpUtil.getTokenSessionByToken(token);
                    if (session == null) {
                        continue;
                    }
                    session.set(SaSessionAuthKeys.ROLES, stpInterface.getRoleList(userId, "login"));
                    session.set(SaSessionAuthKeys.PERMS, stpInterface.getPermissionList(userId, "login"));
                } catch (Exception e) {
                    log.warn("刷新会话授权失败: userId={}", userId, e);
                }
            }
        }
    }

    /** 强制下线：禁用/删除用户时立即失效其全部会话（含各端）。 */
    public void kickout(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            StpUtil.logout(userId);
        } catch (Exception e) {
            log.warn("强制下线失败: userId={}", userId, e);
        }
    }

    /** 该 loginId 名下全部有效 token（key 形如 {@code <prefix>login:token:<value>}）。 */
    private List<String> tokensOf(Long userId) {
        List<String> tokens = new ArrayList<>();
        String target = String.valueOf(userId);
        for (String key : StpUtil.searchTokenValue("", 0, -1, false)) {
            String token = key.substring(key.lastIndexOf(':') + 1);
            Object loginId = StpUtil.getLoginIdByToken(token);
            if (loginId != null && target.equals(String.valueOf(loginId))) {
                tokens.add(token);
            }
        }
        return tokens;
    }
}
