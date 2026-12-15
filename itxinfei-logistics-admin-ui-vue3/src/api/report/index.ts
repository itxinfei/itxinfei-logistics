import request from "@/utils/request";

/**
 * 报表中心（SpringReport）
 *
 * 报表引擎独立部署（Boot 2.7 / JDK17，JDK25 主仓无法内嵌），主站只负责：
 * 签发一次性免登录票据 → 前端 iframe 带 token 打开引擎前端 → 引擎回调
 * `/api/auth/anno/report/sso/verify` 校验票据。
 */
const REPORT_BASE_URL = "/api/auth/report";

/** 免登录票据（有效期内可复用，默认 300 秒） */
export interface ReportSsoTicket {
  ticket: string;
  /** 已拼好 token + thirdPartyType 的 iframe 地址 */
  url: string;
  thirdPartyType: string;
  expireSeconds: number;
}

const ReportAPI = {
  /** 签发报表票据；仅平台管理员可调用，租户账号会收到业务错误 */
  getSsoTicket() {
    return request<unknown, ReportSsoTicket>({
      url: `${REPORT_BASE_URL}/sso-ticket`,
      method: "post",
      silent: true,
    });
  },
};

export default ReportAPI;
