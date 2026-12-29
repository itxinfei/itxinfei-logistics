import axios, { type InternalAxiosRequestConfig, type AxiosResponse } from "axios";
import qs from "qs";

import { ApiCodeEnum } from "@/enums/api";
import { appConfig } from "@/settings";
import { usePermissionStoreHook } from "@/stores/permission";
import { AuthStorage } from "@/utils/auth";
import type { ApiResult } from "@/api/common";
import { installTokenRefresh } from "@/utils/token-refresh";
import { bigIntSafeTransformResponse } from "@/utils/json-safe";

// 403 提示的翻译函数由入口（main.ts）在 i18n 初始化后注入：本模块若静态依赖
// @/lang 会形成 request → lang → stores → request 循环依赖，rolldown 打包后
// 模块求值顺序改变，stores chunk 顶层拿到的 pinia 实例为 undefined 启动即崩（_s 报错）
let translate: (key: string) => string = (key) => key;

/** 注册请求层文案翻译函数（main.ts 在 setupI18n 后调用） */
export function registerRequestTranslator(fn: (key: string) => string) {
  translate = fn;
}

const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE,
  timeout: 50000,
  headers: { "Content-Type": "application/json;charset=utf-8" },
  // 数组参数序列化为 ids=1&ids=2，而非 ids[]=1&ids=2
  paramsSerializer: (params) => qs.stringify(params, { arrayFormat: "repeat" }),
});

// 大数安全解析：Long 主键超过 2^53 时不丢精度（详见 utils/json-safe.ts 背景说明）
http.defaults.transformResponse = [bigIntSafeTransformResponse];

// 注入访问令牌
http.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    if (!config.anonymous) {
      const token = AuthStorage.getAccessToken();
      if (token) {
        // 心飞网关用 token 头，不是 Authorization: Bearer
        config.headers.token = token;
      }
    }
    return config;
  },
  (error) => Promise.reject(error)
);

// 令牌续期拦截器：响应拦截器按注册顺序执行，先于业务拦截器接管 401，业务拦截器只负责业务错误的提示
installTokenRefresh(http);

// 解包业务数据
http.interceptors.response.use(
  (response: AxiosResponse<ApiResult>): AxiosResponse | any => {
    const { responseType } = response.config;

    // 二进制数据直接透传
    if (responseType === "blob" || responseType === "arraybuffer") {
      return response;
    }

    const payload = response.data;

    // 后端部分聚合/报表接口直接返回裸 JSON（对象或数组，无 code/msg/data 外壳，如 dashboard 四接口）：
    // HTTP 2xx 即成功，原样返回，避免 code=undefined 被误判成“系统出错”并 reject。
    // 先判空：null 没有 code 字段，直接用 in 会抛 TypeError；数组对象自身也没有 code 属性。
    if (
      payload === null ||
      payload === undefined ||
      typeof payload !== "object" ||
      !("code" in payload)
    ) {
      return payload;
    }

    const { code, data, msg } = payload;

    // 兼容两种成功码：前端模板的 "00000" 和心飞的 0
    if (code === ApiCodeEnum.SUCCESS || code === 0) {
      // raw：调用方声明要完整响应体。分页接口把 counts/pages/summary 与行数组 data 平级返回，
      // 剥壳会丢掉这些兄弟字段，这类接口在 api 层显式传 raw: true
      if (response.config?.raw) return response.data;

      // 报表类接口按业务口径直接返回顶层结构（total/rows/items 等，无 data 包裹）；
      // 统一在这里兜底，避免页面拿到 undefined 而误显示"未采集"
      return "data" in response.data ? data : response.data;
    }

    if (!response.config?.silent) ElMessage.error(msg || "系统出错");
    return Promise.reject(new Error(msg || "系统出错"));
  },

  async (error) => {
    // 令牌续期拦截器已终结的错误（Token Invalid 等）不再提示
    if (!axios.isAxiosError(error)) {
      return Promise.reject(error);
    }

    const { response } = error;
    // 调用方声明 silent 的请求（如站点品牌配置）失败时静默，交业务层 catch 处理
    const isSilent = Boolean(error.config?.silent);

    if (!response) {
      if (!isSilent) ElMessage.error("网络连接失败");
      return Promise.reject(error);
    }

    const { code, msg } = response.data as ApiResult;

    // 令牌失效：透传原始响应给续期拦截器处理，不在此提示
    if (code === ApiCodeEnum.ACCESS_TOKEN_INVALID || code === ApiCodeEnum.REFRESH_TOKEN_INVALID) {
      return Promise.reject(error);
    }

    // 端级角色闸拒绝（HTTP 403，如非 ADMIN 账号登录管理端）：引导切换管理员账号
    if (response.status === 403) {
      const message = translate("request.forbidden");
      if (!isSilent) ElMessage.error(message);
      return Promise.reject(new Error(message));
    }

    // 权限不足：D-42 权限下发未落地前无真实用户信息端点可刷新，跳过（避免再发必 404 请求）
    if (code === ApiCodeEnum.PERMISSION_DENIED) {
      if (appConfig.userInfoEndpointEnabled) {
        const permissionStore = usePermissionStoreHook();
        await permissionStore.refreshPermissions();
      }
      if (!isSilent) ElMessage.error(msg || "权限不足");
      return Promise.reject(new Error(msg || "权限不足"));
    }

    if (!isSilent) ElMessage.error(msg || "请求失败");
    return Promise.reject(new Error(msg || "请求失败"));
  }
);

export default http;
