package com.itxinfei.logistics.auth.service.report;

import com.itxinfei.logistics.auth.common.BizException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * SpringReport 免登录票据编排。
 *
 * <p>报表引擎（独立部署，Boot 2.7）不认我们的 Sa-Token，官方对接方式是
 * 「iframe + 第三方票据」：主站签发一次性票据 → iframe URL 带 token 打开报表前端 →
 * 报表后端每个请求拿 token 回调本服务的校验接口 → 校验通过即放行。</p>
 *
 * <p>票据存 Redis（与报表引擎共用同一个 Redis 实例但不同库，key 前缀独立），
 * 不落库、不写日志明文；TTL 默认 300 秒，够 iframe 首屏与报表引擎自己缓存票据用。</p>
 *
 * <p><b>权限边界</b>：报表引擎对任何第三方票据登录的用户一律按管理员处理
 * （源码 MyRealm + CurrentUserMethodArgumentResolver 实测），因此本票据只发给平台超管，
 * 租户侧不能走 iframe，只能走 BFF 代理渲染。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportSsoService {

    /** Redis 键前缀：xinfei:report:sso:{ticket} */
    private static final String TICKET_PREFIX = "xinfei:report:sso:";

    private final StringRedisTemplate redisTemplate;

    /**
     * 报表前端地址（结尾带 /）——浏览器侧地址，iframe 由用户浏览器打开，必须写局域网 IP。
     * 默认值取 88 宿主宝塔 nginx 的统一入口，与 application.yml 的 ui-base-url 保持一致；
     * 18085 只绑 127.0.0.1（仅 88 本机能连），不能作为默认值，详见 yml 注释。
     */
    @Value("${xinfei.report.ui-base-url:http://192.168.20.88/report/}")
    private String uiBaseUrl;

    /** 与报表引擎 application.properties 的 thirdParty.type 保持一致 */
    @Value("${xinfei.report.third-party-type:xinfei}")
    private String thirdPartyType;

    /** 票据有效期（秒） */
    @Value("${xinfei.report.ticket-ttl-seconds:300}")
    private long ticketTtlSeconds;

    /** 总开关：报表引擎未部署时置 false，接口直接拒绝，避免前端拿到死链 */
    @Value("${xinfei.report.enabled:true}")
    private boolean enabled;

    public long ttlSeconds() {
        return ticketTtlSeconds;
    }

    public String thirdPartyType() {
        return thirdPartyType;
    }

    /**
     * 签发票据。payload 只用于事后追溯（谁在什么时候换了票），校验只判断 key 是否存在。
     *
     * @return 32 位十六进制票据
     */
    public String issue(Long tenantId, Long userId, String account, String name) {
        if (!enabled) {
            throw new BizException("报表服务未启用，请联系管理员");
        }
        String ticket = UUID.randomUUID().toString().replace("-", "");
        String payload = (tenantId == null ? "" : tenantId) + "|" + userId + "|"
                + (account == null ? "" : account) + "|" + (name == null ? "" : name)
                + "|" + System.currentTimeMillis();
        redisTemplate.opsForValue().set(TICKET_PREFIX + ticket, payload, Duration.ofSeconds(ticketTtlSeconds));
        log.info("签发报表票据: userId={}, tenantId={}, ttl={}s", userId, tenantId, ticketTtlSeconds);
        return ticket;
    }

    /**
     * 校验票据（供报表引擎回调）。票据不存在/过期返回 false，不抛异常——
     * 报表引擎只认 success 字段，抛异常会变成 500 且它按失败处理，日志更难查。
     */
    public boolean verify(String ticket) {
        if (!enabled || ticket == null || ticket.isBlank() || ticket.length() > 64) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(TICKET_PREFIX + ticket));
        } catch (Exception e) {
            log.warn("报表票据校验异常（按失败处理）: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 拼 iframe 地址：<base>?token=xxx&thirdPartyType=xinfei&userName=xxx
     *
     * <p>userName 是给报表前端「右上角用户名」用的：引擎前端只是在 setup 里
     * {@code ref(localStorage.getItem('userName'))} 读一次，而它的登录流程会先把
     * 这个键写成字符串 "undefined" 再写真实值，React 式的响应式 refresh 不会发生，
     * 于是页头永远停在 undefined。把主站账号放进 URL，由报表前端 index.html 的
     * 注入脚本在 app 启动前落进 localStorage，页头就能显示主站账号（admin / 姓名）。</p>
     */
    public String buildIframeUrl(String ticket, String displayName) {
        String base = uiBaseUrl == null ? "" : uiBaseUrl.trim();
        String sep = base.contains("?") ? "&" : "?";
        StringBuilder sb = new StringBuilder(base).append(sep)
                .append("token=").append(URLEncoder.encode(ticket, StandardCharsets.UTF_8))
                .append("&thirdPartyType=").append(URLEncoder.encode(thirdPartyType, StandardCharsets.UTF_8));
        if (displayName != null && !displayName.isBlank()) {
            sb.append("&userName=").append(URLEncoder.encode(displayName, StandardCharsets.UTF_8));
        }
        return sb.toString();
    }
}

