import request from "@/utils/request";

/**
 * 运单只读分享链接（《79》卡 H-5 / FR-109）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的 ShareLinkController（薄转发至 oms）：
 * - POST /share-link/create            生成链接（同订单未过期的有效链接会复用）
 * - GET  /share-link/list?orderId=     该订单的链接列表
 * - POST /share-link/{id}/revoke       撤销链接（立即失效）
 *
 * 收件人打开的只读页走另一条匿名链路：网关 /api/share/public/{token}（无需登录，脱敏字段）。
 */
const BASE_URL = "/api/manager/share-link";

/** 分享链接记录（oms_share_link 的对外视图） */
export interface ShareLinkInfo {
  id: string;
  orderId: string;
  orderNo?: string;
  token: string;
  expireTime?: string;
  /** 最大查看次数，null/undefined = 不限 */
  maxViews?: number | null;
  viewCount?: number;
  /** 1 有效 / 0 已撤销 */
  status?: number;
  /** 本次是否复用了已有的有效链接 */
  reused?: boolean;
  /** H5 分享页相对路径（/pages/common/share/index?token=xxx） */
  sharePath?: string;
}

const ShareLinkAPI = {
  create(params: { orderId: string; expireHours?: number; maxViews?: number }) {
    return request<unknown, ShareLinkInfo>({
      url: `${BASE_URL}/create`,
      method: "post",
      params,
    });
  },

  list(orderId: string) {
    return request<unknown, ShareLinkInfo[]>({
      url: `${BASE_URL}/list`,
      method: "get",
      params: { orderId },
    });
  },

  revoke(id: string) {
    return request<unknown, void>({
      url: `${BASE_URL}/${id}/revoke`,
      method: "post",
    });
  },
};

export default ShareLinkAPI;
