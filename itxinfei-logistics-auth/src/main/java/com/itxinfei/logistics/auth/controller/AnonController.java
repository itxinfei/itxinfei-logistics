package com.itxinfei.logistics.auth.controller;

import com.itxinfei.logistics.auth.common.ClientIps;
import com.itxinfei.logistics.auth.common.R;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.dto.LoginDTO;
import com.itxinfei.logistics.auth.dto.LoginParamDTO;
import com.itxinfei.logistics.common.operationlog.SysOperationLog;
import com.itxinfei.logistics.auth.service.AuthLoginService;
import com.itxinfei.logistics.auth.service.CaptchaService;
import com.itxinfei.logistics.auth.service.report.ReportSsoService;
import com.itxinfei.logistics.auth.service.v1.LogService;
import com.itxinfei.logistics.auth.service.v1.SiteSettingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 匿名访问入口：验证码、登录、登出。
 */
@Slf4j
@RestController
@RequestMapping("/anno")
@RequiredArgsConstructor
public class AnonController {

    private final CaptchaService captchaService;
    private final AuthLoginService loginService;
    private final LogService logService;
    private final SiteSettingService siteSettingService;
    private final ReportSsoService reportSsoService;

    /**
     * 报表引擎（SpringReport）票据校验回调。
     *
     * <p>契约由报表引擎源码固定，改不得：GET；token 既可能放在查询参数，也可能放在
     * {@code Authorization} 请求头（两处都会带）；响应必须是 JSON，成功给
     * {@code {"success":true}}，失败以 {@code errCode=50001} 开头即被判定为失败。
     * 报表引擎拿到 success 后会自行缓存到它 Redis 的 {@code THIRDPARTYTOKEN+token} 键。</p>
     *
     * <p>本接口在 {@code /anno} 下：网关白名单免登录放行，但仍校验 Same-Token，
     * 因此只能由网关转发到达，外部直连服务端口无效。</p>
     */
    @GetMapping("/report/sso/verify")
    public Map<String, Object> reportSsoVerify(
            @RequestParam(required = false) String token,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String ticket = StringUtils.hasText(token) ? token : authorization;
        Map<String, Object> body = new LinkedHashMap<>();
        if (reportSsoService.verify(ticket)) {
            body.put("success", true);
            body.put("thirdPartyType", reportSsoService.thirdPartyType());
            return body;
        }
        body.put("errCode", "50001");
        body.put("message", "票据无效或已过期");
        return body;
    }

    /**
     * 站点品牌配置（匿名）：登录页在未登录状态也要显示系统名与 logo。
     *
     * <p>只返回 {@code sys_config} 里启用的 {@code site.brand.*} 白名单项，未配置的键不出现，
     * 前端回落内置默认值；本接口异常不应阻断登录页渲染。</p>
     */
    @GetMapping("/site-profile")
    public R<Map<String, String>> siteProfile() {
        return R.success(siteSettingService.getPublicProfile());
    }

    /**
     * 图形（算术）验证码
     */
    @GetMapping("/captcha")
    public void captcha(@RequestParam String key, HttpServletResponse response) {
        captchaService.create(key, response);
    }

    /**
     * 账号登录（成功/失败均落 LOGIN 审计，SYS-06；失败原因取业务异常消息，不落密码等敏感入参）
     */
    @PostMapping("/login")
    public R<LoginDTO> login(@Valid @RequestBody LoginParamDTO param, HttpServletRequest request) {
        String ip = ClientIps.resolve(request);
        try {
            LoginDTO dto = loginService.login(param, ip);
            recordLogin(ip, param.getAccount(), dto.getUserId(), "登录", 1, null);
            return R.success(dto);
        } catch (BizException e) {
            recordLogin(ip, param.getAccount(), null, "登录", 0, e.getMessage());
            throw e;
        } catch (Exception e) {
            // 非业务异常（如 Redis 抖动）也要留痕，但对外不泄露细节
            log.error("登录异常: account={}", param.getAccount(), e);
            recordLogin(ip, param.getAccount(), null, "登录", 0, "系统异常，请稍后重试");
            throw e;
        }
    }

    /**
     * 登出（有登录态才留痕；匿名重复登出静默通过）
     */
    @PostMapping("/logout")
    public R<Void> logout(HttpServletRequest request) {
        Long userId = null;
        String account = null;
        try {
            if (cn.dev33.satoken.stp.StpUtil.isLogin()) {
                userId = cn.dev33.satoken.stp.StpUtil.getLoginIdAsLong();
                Object acc = cn.dev33.satoken.stp.StpUtil.getTokenSession().get("account");
                account = acc == null ? null : String.valueOf(acc);
            }
        } catch (Exception ignore) {
            // 无会话上下文
        }
        loginService.logout();
        if (userId != null) {
            recordLogin(ClientIps.resolve(request), account, userId, "登出", 1, null);
        }
        return R.success();
    }

    /** 登录/登出审计落库：失败不打断登录主流程。
     *  operatorName 存账号（2110 迁移口径 login_log.account→operator_name，前端按它检索）。 */
    private void recordLogin(String ip, String account, Long userId,
                             String action, int status, String errorMsg) {
        try {
            SysOperationLog row = new SysOperationLog();
            row.setLogType(SysOperationLog.TYPE_LOGIN);
            row.setModule("auth");
            row.setActionType(action);
            row.setTitle("用户" + action);
            row.setContent(action + (status == 1 ? "成功" : "失败"));
            row.setOperatorId(userId);
            row.setOperatorName(account == null ? "" : account);
            row.setRequestUri("/anno/" + (action.equals("登出") ? "logout" : "login"));
            row.setRequestMethod("POST");
            row.setIp(ip);
            row.setStatus(status);
            row.setErrorMsg(errorMsg == null ? "" : errorMsg);
            logService.record(row);
        } catch (Exception e) {
            log.warn("登录审计落库失败（不影响登录）: {}", e.getMessage());
        }
    }
}
