import "axios";

declare module "axios" {
  interface AxiosRequestConfig {
    // 匿名请求：不注入访问令牌，也不触发令牌续期
    anonymous?: boolean;
    // 静默鉴权：收到 401 时不弹"登录过期"、不跳登录页，直接 reject 交业务层 catch。
    // 仅用于启动态/后台探测类非关键请求（如授权状态），避免登录页被误踢。
    silentAuth?: boolean;
    // 静默失败：不弹全局错误提示，由调用方自行处理（如站点品牌配置，失败回落内置默认值）
    silent?: boolean;
    // 原始响应：返回完整响应体（含 counts/pages/summary 等平级字段），不做 data 剥壳。
    // 用于后端把分页元信息与行数组平级返回的报表接口（kpi/driver、kpi/carrier 的分页）
    raw?: boolean;
  }
}
