import request from "@/utils/request";

/**
 * 用户站内信（《79》卡 C / MSG-01、MSG-03）
 *
 * 与「通知公告」的区别：
 *   公告 = 运营发给全体的 sys_notice，人找消息；
 *   站内信 = 系统按业务节点投给某个人的 sys_notify_record，消息找人，带 businessType/businessId 可回跳。
 * 后端 `/api/auth/notify/**`，只返回登录人自己的消息，不接受前端传 userId。
 */
const NOTIFY_BASE_URL = "/api/auth/notify";

/** 消息类别：1 订单节点 / 2 调度指令 / 3 系统 */
export type NotifyType = 1 | 2 | 3;

export interface NotifyRecord {
  id: string;
  userId: string;
  type: NotifyType;
  /** ORDER / TRANSPORT_TASK / DISPATCH_CMD / SYSTEM */
  businessType: string;
  businessId: string;
  /** PICKED / DELIVERED / EXCEPTION / ASSIGNED 等，空串表示无节点 */
  node: string;
  title: string;
  content?: string;
  /** 本期只有 IN_SITE */
  channel: string;
  readFlag: 0 | 1;
  readTime?: string;
  /** 1=调度指令需回执 */
  ackRequired: 0 | 1;
  ackedFlag: 0 | 1;
  ackTime?: string;
  createTime: string;
}

export interface NotifyPageResult {
  list: NotifyRecord[];
  total: number;
}

const NotifyAPI = {
  /** 未读数：顶栏铃铛红点，默认 60 秒轮询 */
  unreadCount() {
    return request<unknown, number>({
      url: `${NOTIFY_BASE_URL}/unread-count`,
      method: "get",
      silent: true,
    });
  },

  /** 我的消息分页；readFlag 0未读/1已读、type 类别均可不传 */
  page(params: { pageNum?: number; pageSize?: number; readFlag?: 0 | 1; type?: NotifyType }) {
    return request<unknown, NotifyPageResult>({
      url: `${NOTIFY_BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 单条已读 */
  read(id: string) {
    return request({ url: `${NOTIFY_BASE_URL}/${id}/read`, method: "put" });
  },

  /** 全部已读，返回影响条数 */
  readAll() {
    return request<unknown, number>({ url: `${NOTIFY_BASE_URL}/read-all`, method: "put" });
  },

  /** 调度指令"确认收到"（MSG-03 回执） */
  ack(id: string) {
    return request({ url: `${NOTIFY_BASE_URL}/${id}/ack`, method: "put" });
  },

  /**
   * 业务对象的通知状态（调度工作台任务卡显示"已送达/未读"，MSG-03）
   * 只返回回执状态、不含正文，调度不需要看消息内容。
   */
  businessStatus(params: { businessType: string; businessId: string; node?: string }) {
    return request<unknown, NotifyStatusRow[]>({
      url: `${NOTIFY_BASE_URL}/business-status`,
      method: "get",
      params,
      silent: true,
    });
  },

  /** 批量版：列表页一次查一页的回执状态，避免逐行 N+1 */
  businessStatusBatch(data: { businessType: string; businessIds: string[]; node?: string }) {
    return request<unknown, NotifyStatusRow[]>({
      url: `${NOTIFY_BASE_URL}/business-status-batch`,
      method: "post",
      data,
      silent: true,
    });
  },
};

/** 回执状态行：checked 由前端派生，见 NotifyStatusRow 注释 */
export interface NotifyStatusRow {
  id: string;
  /** 业务主键（如司机作业 ID），批量查询时用它回填到行 */
  businessId: string;
  receiverType: 1 | 2;
  receiverId: string;
  node: string;
  readFlag: 0 | 1;
  readTime?: string;
  ackRequired: 0 | 1;
  ackedFlag: 0 | 1;
  ackTime?: string;
  createTime: string;
}

export default NotifyAPI;
