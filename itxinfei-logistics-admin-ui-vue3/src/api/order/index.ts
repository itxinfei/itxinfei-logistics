import request from "@/utils/request";
import type { PageResponse } from "@/api/common";

const ORDER_BASE_URL = "/api/manager/order-manager/order";

/** 行政区域简要信息 */
export interface AreaSimple {
  id: string;
  name: string;
  lng?: string;
  lat?: string;
}

/**
 * 订单状态（紧凑码 1~12，口径见数据字典）：
 * 1待取件 2已取件 3网点自寄 4网点入库 5待装车 6运输中 7网点出库 8待派送 9派送中 10已签收 11拒收 12已取消
 */
export enum OrderStatus {
  /** 待取件 */
  PENDING_PICKUP = 1,
  /** 已取件 */
  PICKED_UP = 2,
  /** 网点自寄 */
  SELF_SHIPPED = 3,
  /** 网点入库 */
  INBOUND = 4,
  /** 待装车 */
  PENDING_LOADING = 5,
  /** 运输中 */
  TRANSPORTING = 6,
  /** 网点出库 */
  OUTBOUND = 7,
  /** 待派送 */
  PENDING_DELIVERY = 8,
  /** 派送中 */
  DELIVERING = 9,
  /** 已签收 */
  SIGNED = 10,
  /** 拒收 */
  REJECTED = 11,
  /** 已取消 */
  CANCELLED = 12,
}

/** 取派件任务简要信息（详情页） */
export interface PickupDispatchTask {
  id: string;
  /** 任务类型：1取件 2派件 */
  taskType: number;
  status: number;
  signStatus?: number;
  assignedStatus?: number;
  courier?: { id?: string; name?: string; mobile?: string };
  agency?: { id?: string; name?: string };
  estimatedStartTime?: string;
  actualStartTime?: string;
  estimatedEndTime?: string;
  actualEndTime?: string;
  confirmTime?: string;
  cancelTime?: string;
  mark?: string;
  /** 签收凭证（B2，派件任务）：现场照片 URL（≤3，已烧录时间/GPS 水印） */
  signPictures?: string[];
  /** 手写签名图 URL（仅管理端可见，不对客户端透出） */
  signSignature?: string;
  /** 签收备注 / 拒收原因 */
  signRemark?: string;
}

/** 运单简要信息（详情页） */
export interface TransportOrderBrief {
  id: string;
  /** 运单状态：1新建 2已装车 3到达 4到达终端网点 5已签收 6拒收 */
  status: number;
  schedulingStatus?: number;
  createTime?: string;
}

/** 订单列表项字段 */
export interface OrderRecord {
  id: string;
  /** 订单类型：1同城 2城际 */
  orderType?: number;
  /** 取件类型：1网点自寄 2上门取件 */
  pickupType?: number;
  createTime?: string;
  /** 客户ID */
  memberId?: string;
  receiverProvince?: AreaSimple;
  receiverCity?: AreaSimple;
  receiverCounty?: AreaSimple;
  /** 收件乡镇（可空，未选不返回） */
  receiverTown?: AreaSimple;
  /** 收件村（可空，未选不返回） */
  receiverVillage?: AreaSimple;
  receiverAddress?: string;
  receiverName?: string;
  receiverPhone?: string;
  senderProvince?: AreaSimple;
  senderCity?: AreaSimple;
  senderCounty?: AreaSimple;
  /** 寄件乡镇（可空，未选不返回） */
  senderTown?: AreaSimple;
  /** 寄件村（可空，未选不返回） */
  senderVillage?: AreaSimple;
  senderAddress?: string;
  senderName?: string;
  senderPhone?: string;
  /** 付款方式：1预结 2到付 */
  paymentMethod?: number;
  /** 投递方式：1送上门 2自提点自取（可空，未传=1；《07》§2.5） */
  deliveryMode?: number;
  /** 自提点组织ID（deliveryMode=2 时有值） */
  pickupOrgId?: string;
  /** 付款状态：1未付 2已付 */
  paymentStatus?: number;
  amount?: number;
  estimatedArrivalTime?: string;
  distance?: number;
  status: number;
  /** 取消原因（status=12 时有值） */
  cancelReason?: string;
  /** 取消时间（status=12 时有值，yyyy-MM-dd HH:mm:ss） */
  cancelTime?: string;
  /** 超区标记（FEAT-024）：1=超出机构作业范围；0/undefined=未超区或未判定 */
  outArea?: number;
}

/** 订单详情：含取件/派件任务与运单 */
export interface OrderDetail extends OrderRecord {
  taskPickup?: PickupDispatchTask;
  taskDispatch?: PickupDispatchTask;
  transportOrder?: TransportOrderBrief;
  /** 是否已开箱验视（PI-05 收寄验视留痕）：0=未验视（含历史订单），1=已验视 */
  inspected?: number;
  /** 验视人（sys_user.id） */
  inspectBy?: string;
  /** 验视时间（yyyy-MM-dd HH:mm:ss） */
  inspectTime?: string;
  /** 验视结论：1=通过，2=拒收，3=需开箱复核（字典 inspect_result） */
  inspectResult?: number;
  /** 验视内件品名（开箱所见实际内件） */
  innerGoods?: string;
  /** 验视实重（kg，实测值） */
  actualWeight?: number;
}

/** 订单分页查询条件（POST body，空字段不参与过滤） */
export interface OrderPageQuery extends Partial<OrderRecord> {
  page: number;
  pageSize: number;
  /** 下单时间范围起点（create_time >= startTime，yyyy-MM-dd HH:mm:ss） */
  startTime?: string;
  /** 下单时间范围终点（create_time <= endTime，yyyy-MM-dd HH:mm:ss） */
  endTime?: string;
  /** 发件乡镇 id（dict_area.id，level=3；可空，未选不传） */
  senderTownId?: string;
  /** 发件村 id（level=4；可空） */
  senderVillageId?: string;
  /** 收件乡镇 id（level=3；可空） */
  receiverTownId?: string;
  /** 收件村 id（level=4；可空） */
  receiverVillageId?: string;
}

/** 货物明细（创建/试算必填，totalWeight>0 才能算价） */
export interface OrderCargo {
  goodsTypeId: string;
  name?: string;
  unit?: string;
  cargoValue?: number;
  quantity?: number;
  weight?: number;
  volume?: number;
  totalWeight: number;
  totalVolume?: number;
  remark?: string;
}

/** 创建订单入参（字段实名对齐 itxinfei-logistics-oms OrderDTO，金额/距离/状态由服务端回填，勿传） */
export interface OrderCreateParams {
  pickupType: number;
  paymentMethod: number;
  /** 投递方式：1送上门 2自提点自取（不传默认送上门） */
  deliveryMode?: number;
  /** 自提点组织ID（sys_org.id，org_type=5；deliveryMode=2 时必填） */
  pickupOrgId?: string;
  senderProvinceId?: string;
  senderCityId?: string;
  senderCountyId?: string;
  /** 寄件乡镇 id（可空） */
  senderTownId?: string;
  /** 寄件村 id（可空） */
  senderVillageId?: string;
  senderAddress: string;
  senderName: string;
  senderPhone: string;
  receiverProvinceId?: string;
  receiverCityId?: string;
  receiverCountyId?: string;
  /** 收件乡镇 id（可空） */
  receiverTownId?: string;
  /** 收件村 id（可空） */
  receiverVillageId?: string;
  receiverAddress: string;
  receiverName: string;
  receiverPhone: string;
  currentAgencyId?: string;
  /** 快递承运商编码（决定电子面单走哪个渠道；留空=默认渠道，如 SF / YTO） */
  carrierCode?: string;
  orderCargoDto: OrderCargo;
}

/** 试算返回：amount 字符串价格；地址解析失败时 amount="0" + errorMsg；参数不全时整个为 null */
export interface OrderPriceMsg {
  amount?: string;
  errorMsg?: string;
  orderDto?: OrderRecord & { orderCargoDto?: OrderCargo };
}

/** 批量导入的货物明细（一行一货；比下单接口宽松，无货物类型必填约束） */
export interface OrderImportCargo {
  name?: string;
  unit?: string;
  quantity?: number;
  weight?: number;
  volume?: number;
  totalWeight?: number;
  remark?: string;
}

/**
 * 批量导入的一行订单（FEAT-002）。
 *
 * 一行 = 一票货 = 一张订单；外部单号为幂等键，重复导入同一文件不会产生重复订单。
 * 寄/收地址簿ID 可空：填了就用地址簿（BFF 解析并校验归属），留空按文本地址。
 */
export interface OrderImportOrder {
  /** 外部单号（幂等键，同租户唯一，≤64） */
  externalNo: string;
  /** 货主会员ID */
  memberId: string;
  /** 订单类型：1同城 2城际（可空，由服务端按规则判定） */
  orderType?: number;
  /** 取件类型：1网点自寄 2上门取件（缺失时服务端报「不能为空」） */
  pickupType?: number;
  /** 付款方式：1预结 2到付（缺失时服务端报「不能为空」） */
  paymentMethod?: number;
  /** 投递方式：1送上门 2自提点自取（可空=1） */
  deliveryMode?: number;
  /** 自提点组织ID（deliveryMode=2 时必填） */
  pickupOrgId?: string;
  /** 寄件地址簿ID（可空） */
  senderAddressId?: string;
  /** 收件地址簿ID（可空） */
  receiverAddressId?: string;
  senderName?: string;
  senderPhone?: string;
  senderAddress?: string;
  receiverName?: string;
  receiverPhone?: string;
  receiverAddress?: string;
  orderCargoDto?: OrderImportCargo;
}

/** 导入请求的一行（rowNo 为 Excel 数据行号，不含表头，从 1 起） */
export interface OrderImportRow {
  rowNo: number;
  order: OrderImportOrder;
}

/** 字段级错误：field 为模板列名，reason 可直接展示 */
export interface OrderImportErrorItem {
  field: string;
  reason: string;
}

/** 单行处理结果（预检与提交同结构） */
export interface OrderImportResult {
  rowNo: number;
  /** true=可入库（预检）/已成功或幂等命中（提交） */
  success: boolean;
  /** 幂等命中：外部单号已存在，未重复建单（不计失败） */
  duplicated: boolean;
  orderId?: string;
  orderNo?: string;
  amount?: number;
  errors: OrderImportErrorItem[];
}

/** 批次汇总 */
export interface OrderImportJob {
  jobId?: string;
  jobNo?: string;
  filename?: string;
  totalRows?: number;
  successRows?: number;
  duplicateRows?: number;
  failRows?: number;
}

/** 提交结果 */
export interface OrderImportSubmitResult {
  job: OrderImportJob;
  rows: OrderImportResult[];
}

/**
 * 拼车运费分摊明细行（POD-07 零担拼车按比例拆分运费）
 *
 * <p>该订单在某个拼车方案（车辆）下的分摊口径与金额；一个客户可跨多车，故同一订单可有多行。</p>
 */
export interface OrderFreightShareItem {
  /** 配载方案ID（拼车组/车辆） */
  planId?: string;
  orderId?: string;
  transportOrderId?: string;
  /** 实际使用策略 QUANTITY/WEIGHT/VOLUME/EQUAL（降级后为 EQUAL） */
  strategy?: string;
  /** 分摊比例 0~1 */
  shareRatio?: number;
  /** 分摊运费（元） */
  shareAmount?: number;
  /** 本单权重原始值快照（件数/重量kg/体积m³） */
  basisValue?: number;
  /** 权重分母快照（方案合计） */
  basisTotal?: number;
  /** 整车运费总额快照（元） */
  totalFreight?: number;
  /** 1 表示缺数据降级为均摊 */
  degraded?: number;
  degradeReason?: string;
  /** 重算批次号 */
  batchNo?: string;
}

/** 订单的拼车运费分摊依据（账单透明：比例可复算——比例 × 整车运费 = 分摊额） */
export interface OrderFreightShareView {
  orderId?: string;
  /** 该订单命中的拼车方案数（跨多车时 >1） */
  planCount?: number;
  /** 各方案分摊额合计（元） */
  allocatedSum?: number;
  items?: OrderFreightShareItem[];
}

const OrderAPI = {
  /** 订单分页（POST body 提交查询条件） */
  page(data: OrderPageQuery) {
    return request<unknown, PageResponse<OrderRecord>>({
      url: `${ORDER_BASE_URL}/page`,
      method: "post",
      data,
    });
  },
  /** 订单详情 */
  getDetail(id: string) {
    return request<unknown, OrderDetail>({
      url: `${ORDER_BASE_URL}/${id}`,
      method: "get",
    });
  },
  /**
   * 订单的拼车运费分摊依据（POD-07）
   * 一个客户可跨多车，返回该订单在全部拼车方案下的分摊明细；无分摊时 items 为空数组
   */
  freightShare(id: string) {
    return request<unknown, OrderFreightShareView>({
      url: `${ORDER_BASE_URL}/${id}/freight-share`,
      method: "get",
    });
  },
  /** 更新订单（金额/支付状态后端忽略，走专用端点） */
  update(id: string, data: Partial<OrderDetail>) {
    return request<unknown, OrderDetail>({
      url: `${ORDER_BASE_URL}/${id}`,
      method: "post",
      data,
    });
  },
  /**
   * 取消订单（状态 1~9 可取消）
   * @returns warnings 非空时表示订单已取消，但存在运单/下游任务需人工处理
   */
  cancel(id: string, reason: string) {
    return request<unknown, { warnings: string[] }>({
      url: `${ORDER_BASE_URL}/${id}/cancel`,
      method: "put",
      data: { reason },
    });
  },
  /** 支付确认（订单状态流转+支付时间落库） */
  pay(id: string) {
    return request<unknown, void>({
      url: `${ORDER_BASE_URL}/${id}/pay`,
      method: "put",
    });
  },
  /**
   * 退款入口已迁至 `@/api/orderRefund`（PAY-03 两级审批登记态，《137》）：
   * 真实支付通道挂起期间不再有「一键退款」，订单页按钮改为「发起退款申请」。
   * 本文件刻意保留旧 `refund`（渠道原路退回）会形成两套退款口径，故移除；
   * 真实通道解冻后由 pay-manager 的既有端点承担。
   */
  /**
   * 改价（服务端按订单地址+货物 Drools 重算运费，FR-75 决策留痕）
   * @param reasonEnum 枚举白名单：COST_CORRECTION/QUOTATION_ERROR/CUSTOMER_DISCOUNT
   */
  reprice(id: string, reasonEnum: string) {
    return request<unknown, { amount?: number }>({
      url: `${ORDER_BASE_URL}/${id}/reprice`,
      method: "put",
      params: { reasonEnum },
    });
  },
  /** 运费试算（Drools 计费；失败/参数不全时静默返回空，前端须显式判空） */
  estimate(data: OrderCreateParams) {
    return request<unknown, OrderPriceMsg | null>({
      url: `${ORDER_BASE_URL}/orderMsg`,
      method: "post",
      data,
    });
  },
  /** 新建订单（B 端录单；货物明细由 itxinfei-logistics-oms save 内部保存） */
  create(data: OrderCreateParams) {
    return request<unknown, OrderDetail | null>({
      url: `${ORDER_BASE_URL}/create`,
      method: "post",
      data,
    });
  },

  /**
   * 批量导入预检（FEAT-002）：解析+校验+试算，不落库。
   * operatorId 由 BFF 从登录态注入，前端不传。
   */
  importPreview(data: { filename: string; rows: OrderImportRow[] }) {
    return request<unknown, OrderImportResult[]>({
      url: `${ORDER_BASE_URL}/import/preview`,
      method: "post",
      data,
    });
  },

  /** 批量导入提交（FEAT-002）：落批次 + 逐行建单，允许部分成功 */
  importSubmit(data: { filename: string; rows: OrderImportRow[] }) {
    return request<unknown, OrderImportSubmitResult>({
      url: `${ORDER_BASE_URL}/import/submit`,
      method: "post",
      data,
    });
  },
};

export default OrderAPI;
