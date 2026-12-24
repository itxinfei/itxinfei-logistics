package com.itxinfei.logistics.common.config.dynamic;

/**
 * 隐私与合规策略配置键（2026-12-24 落地，依据《个人信息保护法》第 51 条、
 * GB/T 35273 §6.2/§6.3、GA/T 2380-2026「安全数据处理」核查域）。
 *
 * <p>全部存 {@code sys_config}（tenant_id=0），管理端「参数配置」页可改，
 * 经 {@link DynamicConfigService} 读取，库值优先、本地 TTL 缓存（默认 30s）后全网生效，
 * 未配置时回落 {@code xinfei.*} 环境变量或代码默认值。</p>
 *
 * <p><b>默认口径与实现一致</b>：脱敏开关默认 false＝保持明文（管理端要照号作业），
 * 留痕与机构隔离 fail-open 维持既有行为；需要收紧合规口径时在后台改键即可，不必发版。</p>
 */
public final class PrivacyConfigKeys {

    private PrivacyConfigKeys() {
    }

    /** 会员证件号展示是否脱敏（管理端 /member/page|detail 输出层）。 */
    public static final String MEMBER_IDCARD_MASK = "privacy.member.idcard.mask";

    /** 会员手机号展示是否脱敏。 */
    public static final String MEMBER_PHONE_MASK = "privacy.member.phone.mask";

    /** 会员姓名展示是否脱敏。 */
    public static final String MEMBER_NAME_MASK = "privacy.member.name.mask";

    /**
     * 查询留痕的 URL 前缀白名单（逗号分隔，服务内路径）。
     * 命中前缀的 GET 请求落一条「查询」操作日志，用于回答「谁查过某会员的证件号/手机号」。
     * 为空时使用代码内置默认值（{@code /member/detail/,/member/page}）。
     */
    public static final String AUDIT_QUERY_PREFIXES = "privacy.audit.query.prefixes";

    /** 查询留痕默认前缀（配置缺失时兜底，改动需同步 OperLogInterceptor 注释）。 */
    public static final String AUDIT_QUERY_PREFIXES_DEFAULT = "/member/detail/,/member/page";

    /**
     * 机构隔离降级策略：{@code open}＝解析失败放行（可用性优先，默认）；
     * {@code strict}＝解析失败直接报错拦住请求（数据越权优先，安全应急用）。
     */
    public static final String ORGSCOPE_FAIL_POLICY = "privacy.orgscope.fail-policy";

    /** 机构隔离严格模式取值。 */
    public static final String ORGSCOPE_FAIL_POLICY_STRICT = "strict";
}
