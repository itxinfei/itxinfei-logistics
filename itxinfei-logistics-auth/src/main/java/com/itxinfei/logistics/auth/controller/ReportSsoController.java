package com.itxinfei.logistics.auth.controller;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.R;
import com.itxinfei.logistics.auth.config.MybatisPlusConfigure;
import com.itxinfei.logistics.auth.config.StpInterfaceImpl;
import com.itxinfei.logistics.auth.service.report.ReportSsoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 报表中心入口：为已登录的平台超管签发 SpringReport 免登录票据。
 *
 * <p>挂在 {@code /report} 下（网关 {@code /api/auth/**} 转发后到达本服务即 {@code /report/**}），
 * 不走 {@code /anno}，因此沿用 Sa-Token 登录校验。</p>
 *
 * <p><b>为什么只给超管</b>：报表引擎把任何第三方票据用户都当管理员
 * （MyRealm 跳过库校验 + 解析器硬编码 isAdmin=1，已实测），票据一旦发给租户账号，
 * 对方就能打开设计器改数据源。租户看报表走 BFF 代理，不经 iframe。</p>
 */
@Slf4j
@RestController
@RequestMapping("/report")
@RequiredArgsConstructor
public class ReportSsoController {

    private final ReportSsoService reportSsoService;
    private final StpInterfaceImpl stpInterface;

    /**
     * 签发票据，返回可直接塞进 iframe 的地址。
     *
     * <p>返回值用 LinkedHashMap 而不是 Map.of：Map.of 不接受 null，SaSession 里的 account/name
     * 在历史会话上可能缺失，避免因此 500。</p>
     */
    @PostMapping("/sso-ticket")
    public R<Map<String, Object>> ssoTicket() {
        long userId = StpUtil.getLoginIdAsLong();
        if (!stpInterface.isSuperAdmin(userId)) {
            throw new BizException("仅平台管理员可使用报表设计器");
        }
        SaSession session = StpUtil.getTokenSession();
        Object tenantId = session.get(MybatisPlusConfigure.SESSION_TENANT_ID);
        Object account = session.get("account");
        Object name = session.get("name");

        String ticket = reportSsoService.issue(
                tenantId == null ? null : Long.valueOf(String.valueOf(tenantId)),
                userId,
                account == null ? null : String.valueOf(account),
                name == null ? null : String.valueOf(name));

        Map<String, Object> data = new LinkedHashMap<>();
        String displayName = name != null ? String.valueOf(name)
                : (account == null ? null : String.valueOf(account));
        data.put("ticket", ticket);
        data.put("url", reportSsoService.buildIframeUrl(ticket, displayName));
        data.put("thirdPartyType", reportSsoService.thirdPartyType());
        data.put("expireSeconds", reportSsoService.ttlSeconds());
        log.info("报表中心打开: userId={}", userId);
        return R.success(data);
    }
}
