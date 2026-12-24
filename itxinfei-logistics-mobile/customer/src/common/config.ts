// 全局配置：网关地址、三端前缀、token 头、角色
// 修改点：三端前缀 / 角色 各不相同，courier、driver 复制本文件后改这两处即可。
// 修改点：GATEWAY 用条件编译（构建期静态处理）。运行时读 process.env.UNI_PLATFORM
// 会被 vite define 漏掉（as any 转型破坏替换匹配），导致 H5 产物直连绝对网关触发 CORS。
// #ifdef H5
// 必须用「origin + 绝对路径」：三端产物挂在 /app/customer/ 这类子路径时，uni.request 与 image
// 会把以 / 开头的地址再拼一次当前目录，接口会打到 /app/customer/prod-api/... 直接 404。
// 生产由容器 nginx 把 /prod-api/* 重写为网关 /api/*，口径不变。
export const GATEWAY =
  (typeof window !== 'undefined' ? window.location.origin : '') + '/prod-api'
// #endif
// #ifndef H5
// App / 小程序原生包：网关地址由构建期环境变量 VITE_GATEWAY 注入，缺省回落本机占位；
// 内网部署在 .env 或构建参数中显式指定，源码不写死内网地址。
export const GATEWAY = import.meta.env.VITE_GATEWAY || 'http://localhost:8760/api'
// #endif

// 客户端前缀（快递员端 /web-courier、司机端 /web-driver）
export const BASE_URL = GATEWAY + '/web-customer'
// 鉴权前缀（登录 / 验证码 / 登出），三端共用（实测网关为 /auth，非 /authority）
export const AUTH_BASE = GATEWAY + '/auth'
// 轨迹 / 定位前缀（免鉴权）
export const NETTY_BASE = GATEWAY + '/netty-service'

// 本地存储键（2026-12-24 品牌统一：xfwl_* → itxinfei_logistics_*；旧键由 @shared/storage/legacyKeys 一次性迁移）
export const TOKEN_KEY = 'itxinfei_logistics_token'
export const USER_INFO_KEY = 'itxinfei_logistics_user_info'
export const TOKEN_HEADER = 'token'
// 企业编码（登录必填，后端 LoginParamDTO 校验 @NotBlank；种子租户见 pd_auth_多租户重建_20261009.sql）
export const TENANT_CODE = 'xinfei'
// 角色：CUSTOMER / COURIER / DRIVER（资源表已建，用于权限与展示区分）
export const ROLE = 'CUSTOMER'

export const CAPTCHA_URL = AUTH_BASE + '/anno/captcha'
export const LOGIN_URL = AUTH_BASE + '/anno/login'
export const LOGOUT_URL = AUTH_BASE + '/anno/logout'
export const LOGIN_PAGE = '/pages/customer/login/index'

/**
 * 演示账号入口开关：只在演示构建打开（构建时注入 VITE_DEMO_ACCOUNT=true）。
 *
 * <p>单体版/演示站的三端产物按这个开关构建，登录页会显示"演示登录"按钮与账号提示；
 * 生产构建不注入该变量，页面上不会出现任何演示账号或密码。</p>
 */
export const SHOW_DEMO_ACCOUNT = import.meta.env.VITE_DEMO_ACCOUNT === 'true'

/**
 * 演示账号：客户端 customer01（本机演示库 sys_user 里的客户账号，密码统一 123456）。
 * 与管理端登录页"演示账号 admin / 123456"同一口径，只用于一键填充，不做任何绕过登录的处理。
 */
export const DEMO_ACCOUNT = { account: 'customer01', password: '123456' }
