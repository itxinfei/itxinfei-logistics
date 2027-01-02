/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://github.com/itxinfei/itxinfei-logistics
 * 描述：客户端（xinfly 客户小程序）演示假数据层——按接口路径返回本地数据，不发起任何后端请求
 */

import { bootstrap, commit, resetDemoData } from './store.js';

/* ============================================
 * 演示模式（VITE_DEMO=true 时生效）
 * 只在构建演示站时启用；正常开发/生产构建 tree-shake 后不进入产物逻辑。
 * 契约：request 已按 code===0 解包，本层直接返回 data 部分。
 * ============================================ */

const DEMO_FLAG = (import.meta.env && import.meta.env.VITE_DEMO) === 'true';

export const isDemo = () => DEMO_FLAG;

/** 未匹配接口的占位返回（避免页面因 undefined 崩） */
export const DEMO_MISS = Symbol('demo-miss');

/* ---------- 演示验证码：随机 4 位数字，登录时必须手动输入正确 ---------- */
let captchaState = { key: '', code: '', src: '' };

function buildCaptchaSvg(code) {
  const colors = ['#d4380d', '#0958d9', '#389e0d', '#b45309'];
  const xs = [10, 35, 60, 85];
  const rots = [-7, 6, -5, 8];
  let body = '';
  code.split('').forEach((ch, i) => {
    body +=
      '<text x="' + xs[i] + '" y="29" font-size="21" font-family="Consolas,monospace" fill="' +
      colors[i] + '" transform="rotate(' + rots[i] + ' ' + xs[i] + ' 26)">' + ch + '</text>';
  });
  return (
    '<svg xmlns="http://www.w3.org/2000/svg" width="120" height="44">' +
    '<rect width="120" height="44" rx="4" fill="#f2f3f5"/>' +
    '<path d="M4 32 L116 12" stroke="#c9d3e3" stroke-width="1"/>' +
    body +
    '</svg>'
  );
}

/** 取验证码：同一个 key 返回同一张图，key 变了（点刷新）才重新生成 */
export function demoCaptcha(key = '') {
  const k = String(key);
  if (captchaState.key && captchaState.key === k) return captchaState;
  const code = String(Math.floor(1000 + Math.random() * 9000));
  captchaState = {
    key: k,
    code,
    src: 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(buildCaptchaSvg(code))
  };
  return captchaState;
}

/** 校验用户手输的验证码是否与图上一致 */
export function checkDemoCaptcha(code) {
  return String(code || '').trim() === captchaState.code;
}

const pad = (n) => String(n).padStart(2, '0');
const fmt = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
const daysAgo = (n, h = 9, m = 20) => {
  const d = new Date();
  d.setDate(d.getDate() - n);
  d.setHours(h, m, 0, 0);
  return fmt(d);
};

const USER = {
  id: 1001,
  name: '演示用户',
  nickname: '演示用户',
  mobile: '13800138000',
  account: 'admin',
  tenantCode: 'xinfei',
};

/* ---------- 运单（我的运单 / 收件） ---------- */
const SEED_ORDERS = [
  {
    id: 'ITXINFEI202611300001', tranOrderId: 'YD202611300001', status: 6, amount: 68.5, paymentMethod: 1,
    senderFullAddress: '湖北省武汉市洪山区珞喻路 1037 号 华中科技大学东区 3 栋 502',
    receiverFullAddress: '湖北省武汉市江汉区解放大道 1168 号 中环大厦 18 层',
    receiverName: '周敏', receiverPhone: '138****6621', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(0, 9, 12), planPickUpTime: daysAgo(0, 14, 30), actualDispathedTime: null, cancelTime: null,
    orderType: 1, pickupType: 2, weight: 5.2, volume: 0.03, goodsName: '文件资料',
    routeDTO: { msg: '货物已到达武汉分拨中心，等待装车' },
    name: '陈嘉禾', mobile: '13800138000',
  },
  {
    id: 'ITXINFEI202611290002', tranOrderId: 'YD202611290002', status: 10, amount: 328, paymentMethod: 2,
    senderFullAddress: '湖北省武汉市武昌区中南路 7 号 保利广场 A 座 21 层',
    receiverFullAddress: '湖北省武汉市东西湖区五一大道 800 号 华远国际 6 栋',
    receiverName: '李承泽', receiverPhone: '139****2208', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(1, 10, 5), planPickUpTime: daysAgo(1, 16, 0), actualDispathedTime: daysAgo(0, 11, 26), cancelTime: null,
    orderType: 2, pickupType: 2, weight: 32, volume: 0.42, goodsName: '机电配件',
    signStatus: 1, signRemark: '客户前台代收，外包装完好',
    signPictures: [],
    routeDTO: { msg: '已签收，签收人：前台 王女士' },
    name: '杨乾', mobile: '13800138001',
  },
  {
    id: 'ITXINFEI202611280003', tranOrderId: 'YD202611280003', status: 1, amount: 42, paymentMethod: 1,
    senderFullAddress: '湖北省武汉市汉阳区王家湾 汉商 21 世纪购物中心 B1',
    receiverFullAddress: '湖北省武汉市硚口区解放大道 233 号 同济医院 住院部',
    receiverName: '孙浩', receiverPhone: '135****7712', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(2, 8, 40), planPickUpTime: daysAgo(2, 13, 0), actualDispathedTime: null, cancelTime: null,
    orderType: 1, pickupType: 1, weight: 2.1, volume: 0.01, goodsName: '服装',
    routeDTO: { msg: '订单已受理，等待网点取件' },
    name: null, mobile: null,
  },
  {
    id: 'ITXINFEI202611270004', tranOrderId: 'YD202611270004', status: 9, amount: 412, paymentMethod: 2,
    senderFullAddress: '湖北省武汉市青山区农业路 168 号 中原银行 2 楼',
    receiverFullAddress: '湖北省武汉市洪山区珞喻路 1230 号 华中科技园 5 号楼',
    receiverName: '郑立群', receiverPhone: '158****3367', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(3, 9, 0), planPickUpTime: daysAgo(3, 15, 30), actualDispathedTime: null, cancelTime: null,
    orderType: 2, pickupType: 2, weight: 45, volume: 0.6, goodsName: '服饰批发',
    routeDTO: { msg: '派送中，快递员在途中，预计 2 小时内送达' },
    name: '梁文博', mobile: '13800138002',
  },
  {
    id: 'ITXINFEI202611260005', tranOrderId: 'YD202611260005', status: 12, amount: 76, paymentMethod: 1,
    senderFullAddress: '湖北省武汉市江岸区中山大道 288 号 新丽华酒店 12 层',
    receiverFullAddress: '湖北省武汉市武昌区水果湖 楚天都市花园 C 座',
    receiverName: '方正', receiverPhone: '130****5528', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(4, 11, 20), planPickUpTime: null, actualDispathedTime: null, cancelTime: daysAgo(4, 12, 5),
    orderType: 1, pickupType: 1, weight: 3.4, volume: 0.02, goodsName: '日用百货',
    routeDTO: { msg: '订单已取消' },
    name: null, mobile: null,
  },
  {
    id: 'ITXINFEI202611250006', tranOrderId: 'YD202611250006', status: 11, amount: 1240, paymentMethod: 2,
    senderFullAddress: '湖北省武汉市洪山区光谷大道 77 号 光谷总部国际 9 栋',
    receiverFullAddress: '湖北省武汉市江汉区建设大道 568 号 新世界国贸大厦 33 层',
    receiverName: '谢文静', receiverPhone: '187****4790', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(5, 8, 30), planPickUpTime: daysAgo(5, 14, 0), actualDispathedTime: null, cancelTime: null,
    orderType: 2, pickupType: 2, weight: 120, volume: 1.8, goodsName: '电子元件',
    signStatus: 2, signRemark: '收货人临时外出，拒收，货物原路返回网点',
    signPictures: [],
    routeDTO: { msg: '拒收，货物退回武汉分拨中心' },
    name: '顾晓东', mobile: '150****6620',
  },
  {
    id: 'ITXINFEI202611240007', tranOrderId: 'YD202611240007', status: 4, amount: 318, paymentMethod: 1,
    senderFullAddress: '湖北省武汉市东西湖区金银湖 万科四季花城 3 期',
    receiverFullAddress: '湖北省武汉市黄陂区盘龙大道 1 号 汉口北国际商品交易中心',
    receiverName: '贺子豪', receiverPhone: '132****1184', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(6, 10, 10), planPickUpTime: daysAgo(6, 15, 40), actualDispathedTime: null, cancelTime: null,
    orderType: 2, pickupType: 1, weight: 26, volume: 0.3, goodsName: '箱包',
    routeDTO: { msg: '货物已网点入库，等待干线运输' },
    name: '吴晓芸', mobile: '137****4419',
  },
  {
    id: 'ITXINFEI202611230008', tranOrderId: 'YD202611230008', status: 10, amount: 58, paymentMethod: 1,
    senderFullAddress: '湖北省武汉市武昌区友谊大道 508 号 万科金域华府',
    receiverFullAddress: '湖北省武汉市江夏区藏龙岛 光谷金融港 B 区 12 栋',
    receiverName: '罗宇', receiverPhone: '189****7751', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(7, 9, 50), planPickUpTime: daysAgo(7, 14, 20), actualDispathedTime: daysAgo(6, 16, 30), cancelTime: null,
    orderType: 1, pickupType: 2, weight: 4.8, volume: 0.04, goodsName: '样品',
    signStatus: 1, signRemark: '本人签收',
    signPictures: [],
    routeDTO: { msg: '已签收，签收人：罗宇' },
    name: '罗宇', mobile: '13800138003',
  },
  // 待自取档样本（《108》§3.2.1）：deliveryMode=2 自提点自取 + 已到件 + status 9，
  // 后端 detail 接口同口径派生 customerStatus='待自取' 并随单下发 pickupCode
  {
    id: 'ITXINFEI202612310009', tranOrderId: 'YD202612310009', status: 9, amount: 66, paymentMethod: 2,
    senderFullAddress: '湖北省武汉市武昌区中南路 7 号 保利广场 A 座 21 层',
    receiverFullAddress: '湖北省武汉市洪山区珞喻路 1037 号 华中科技大学东区 3 栋 502',
    receiverName: '演示用户', receiverPhone: '138****8000', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(0, 9, 20), planPickUpTime: daysAgo(0, 11, 0), actualDispathedTime: daysAgo(0, 14, 10), cancelTime: null,
    orderType: 1, pickupType: 2, deliveryMode: 2, weight: 1.6, volume: 0.01, goodsName: '证件资料',
    pickupArriveTime: daysAgo(0, 15, 30), customerStatus: '待自取', pickupCode: '482913',
    routeDTO: { msg: '已到达「武汉洪山自提点」，请凭取件码 482913 自取' },
  },
  // 已取件档样本（《108》§3.2.1）：同自提点，核销后 status=10、pickup_verify_time 有值、取件码已清
  {
    id: 'ITXINFEI202612290010', tranOrderId: 'YD202612290010', status: 10, amount: 39, paymentMethod: 1,
    senderFullAddress: '湖北省武汉市江汉区解放大道 1168 号 中环大厦 18 层',
    receiverFullAddress: '湖北省武汉市洪山区珞喻路 1037 号 华中科技大学东区 3 栋 502',
    receiverName: '演示用户', receiverPhone: '138****8000', senderName: '演示用户', senderPhone: '138****8000',
    createTime: daysAgo(2, 10, 15), planPickUpTime: daysAgo(2, 15, 0), actualDispathedTime: daysAgo(1, 9, 40), cancelTime: null,
    orderType: 1, pickupType: 2, deliveryMode: 2, weight: 2.4, volume: 0.02, goodsName: '鞋服',
    pickupArriveTime: daysAgo(1, 11, 20), pickupVerifyTime: daysAgo(1, 18, 5), pickupVerifyMethod: 'PICKUP_CODE_PHONE',
    signStatus: 1, signRemark: '本人凭取件码 + 手机尾号到自提点自取',
    routeDTO: { msg: '已签收，签收人：本人自提' },
  },
];

/* ---------- 地址簿 ---------- */
const SEED_ADDRESSES = [
  { id: 1, name: '演示用户', mobile: '13800138000', province: '湖北省', city: '武汉市', district: '洪山区', areaName: '湖北省武汉市洪山区', detailAddress: '珞喻路 1037 号 华中科技大学东区 3 栋 502', isDefault: 1, tag: '家' },
  { id: 2, name: '演示用户', mobile: '13800138000', province: '湖北省', city: '武汉市', district: '江汉区', areaName: '湖北省武汉市江汉区', detailAddress: '解放大道 1168 号 中环大厦 18 层', isDefault: 0, tag: '公司' },
  { id: 3, name: '周敏', mobile: '13800006621', province: '湖北省', city: '武汉市', district: '武昌区', areaName: '湖北省武汉市武昌区', detailAddress: '中南路 7 号 保利广场 A 座 21 层', isDefault: 0, tag: '客户' },
  { id: 4, name: '李承泽', mobile: '13900002208', province: '湖北省', city: '武汉市', district: '东西湖区', areaName: '湖北省武汉市东西湖区', detailAddress: '五一大道 800 号 华远国际 6 栋', isDefault: 0, tag: '客户' },
  { id: 5, name: '孙浩', mobile: '13500007712', province: '湖北省', city: '武汉市', district: '汉阳区', areaName: '湖北省武汉市汉阳区', detailAddress: '王家湾 汉商 21 世纪购物中心 B1', isDefault: 0, tag: '仓库' },
  { id: 6, name: '谢文静', mobile: '18700004790', province: '湖北省', city: '武汉市', district: '江夏区', areaName: '湖北省武汉市江夏区', detailAddress: '藏龙岛 光谷金融港 B 区 12 栋', isDefault: 0, tag: '客户' },
];

/* ---------- 演示状态：首次访问落种子，之后以下单/改单/地址簿改动为准 ---------- */
const state = bootstrap({ orders: SEED_ORDERS, addresses: SEED_ADDRESSES, seq: 0 });

/* ---------- 网点 ---------- */
const AGENCIES = [
  { id: 101, name: '心飞物流 洪山区珞喻路网点', address: '湖北省武汉市洪山区珞喻路 1037 号', phone: '027-87651188', businessHours: '08:00-20:00', cityId: 1001, distance: '0.8km' },
  { id: 102, name: '心飞物流 江汉区解放大道网点', address: '湖北省武汉市江汉区解放大道 1168 号', phone: '027-85761234', businessHours: '08:00-20:00', cityId: 1001, distance: '6.2km' },
  { id: 103, name: '心飞物流 武昌区中南路网点', address: '湖北省武汉市武昌区中南路 7 号', phone: '027-87712666', businessHours: '08:00-21:00', cityId: 1001, distance: '8.5km' },
  { id: 104, name: '心飞物流 东西湖区金银湖网点', address: '湖北省武汉市东西湖区金银湖路 66 号', phone: '027-83251088', businessHours: '08:00-19:00', cityId: 1001, distance: '14.3km' },
  { id: 105, name: '心飞物流 黄陂区汉口北网点', address: '湖北省武汉市黄陂区汉口北大道 1 号', phone: '027-85913366', businessHours: '07:30-19:30', cityId: 1001, distance: '21.0km' },
];

/* ---------- 物品类型 ---------- */
const GOODS_TYPES = [
  { id: 1, name: '文件资料', minWeight: 0.5, description: '合同、票据、证件等纸质文件' },
  { id: 2, name: '服装鞋帽', minWeight: 1, description: '衣物、鞋、包袋' },
  { id: 3, name: '数码产品', minWeight: 1, description: '手机、电脑、配件' },
  { id: 4, name: '日用百货', minWeight: 1, description: '生活用品、清洁用品' },
  { id: 5, name: '食品饮料', minWeight: 2, description: '常温食品，冷链另议' },
  { id: 6, name: '机电配件', minWeight: 5, description: '机械、电气零件' },
  { id: 7, name: '箱包行李', minWeight: 5, description: '行李箱、背包' },
  { id: 8, name: '电子产品', minWeight: 3, description: '整机、模块、仪器' },
];

/* ---------- 区域 ---------- */
const AREAS = {
  0: [
    { id: 1000, name: '湖北省', parentId: 0 },
    { id: 2000, name: '湖南省', parentId: 0 },
    { id: 3000, name: '河南省', parentId: 0 },
  ],
  1000: [
    { id: 1001, name: '武汉市', parentId: 1000 },
    { id: 1002, name: '宜昌市', parentId: 1000 },
    { id: 1003, name: '襄阳市', parentId: 1000 },
  ],
  2000: [
    { id: 2001, name: '长沙市', parentId: 2000 },
    { id: 2002, name: '株洲市', parentId: 2000 },
  ],
  3000: [
    { id: 3001, name: '郑州市', parentId: 3000 },
    { id: 3002, name: '洛阳市', parentId: 3000 },
  ],
  1001: [
    { id: 100101, name: '洪山区', parentId: 1001 },
    { id: 100102, name: '江汉区', parentId: 1001 },
    { id: 100103, name: '武昌区', parentId: 1001 },
    { id: 100104, name: '汉阳区', parentId: 1001 },
    { id: 100105, name: '东西湖区', parentId: 1001 },
    { id: 100106, name: '黄陂区', parentId: 1001 },
    { id: 100107, name: '江夏区', parentId: 1001 },
  ],
};

/* ---------- 轨迹点（武汉 → 长沙，模拟在途） ---------- */
const TRACKS = [
  { lng: 114.3055, lat: 30.5928, time: daysAgo(0, 9, 12), location: '武汉 洪山区珞喻路网点', status: 1, msg: '已揽收' },
  { lng: 114.2914, lat: 30.5833, time: daysAgo(0, 10, 40), location: '武汉 洪山分拨中心', status: 4, msg: '网点入库' },
  { lng: 114.2518, lat: 30.6295, time: daysAgo(0, 12, 15), location: '武汉 东西湖分拨中心', status: 5, msg: '待装车' },
  { lng: 114.1320, lat: 30.4780, time: daysAgo(0, 15, 30), location: '武汉 青山服务区', status: 6, msg: '运输中' },
  { lng: 113.8700, lat: 30.0800, time: daysAgo(0, 18, 20), location: '咸宁 赤壁 高速', status: 6, msg: '运输中' },
  { lng: 113.1280, lat: 29.3700, time: daysAgo(0, 21, 45), location: '岳阳 临湘服务区', status: 6, msg: '运输中' },
];

/* ---------- 工具函数 ---------- */
const pageOf = (list, data = {}) => {
  const page = Number(data.page || data.pageNum || 1);
  const size = Number(data.pagesize || data.pageSize || 10);
  const start = (page - 1) * size;
  return {
    items: list.slice(start, start + size),
    counts: list.length,
    pages: Math.ceil(list.length / size),
    page,
    pagesize: size,
    total: list.length,
  };
};

const pickOrder = (data = {}) => {
  const id = data.id;
  const list = state.orders;
  if (!id) return list[0];
  return list.find((o) => String(o.id) === String(id)) || list[0];
};

/** 下单时前端只传地址文本，这里回地址簿反查姓名与电话，反查不到就用演示用户兜底 */
const addrOf = (text) => {
  const t = String(text || '').replace(/\s+/g, '');
  if (!t) return null;
  return (
    state.addresses.find((a) => {
      const full = `${a.areaName || ''}${a.detailAddress || ''}`.replace(/\s+/g, '');
      const detail = String(a.detailAddress || '').replace(/\s+/g, '');
      return (full && t.includes(full)) || (detail && t.includes(detail));
    }) || null
  );
};

/** 按路径匹配返回 data（未匹配返回 DEMO_MISS） */
export function resolveDemo(url = '', method = 'GET', data = {}) {
  const path = String(url).split('?')[0];
  const m = String(method).toUpperCase();

  // 认证
  if (path.includes('/auth/anno/login')) {
    return { token: 'demo-token-itxinfei-logistics-2026', user: USER };
  }
  if (path.includes('/auth/anno/captcha')) {
    return { key: data.key || 'demo' };
  }

  // 用户
  if (path.includes('/user/profile')) {
    return { ...USER, phone: USER.mobile, idCardMasked: '4201**********1234', level: '普通会员', balance: 128.5, couponCount: 3, points: 860 };
  }

  // 自提到件（《108》§4.2 A-6「我的到件」）
  // 服务端按登录会员 + 自提点自取 + 已入库过滤；演示集只有单会员，等价于按 deliveryMode=2 过滤。
  // statusList 口径与后端一致：8/9=待取件（入库不推进订单状态）、10=已取件（核销后推进）。
  if (path.includes('/outlet/arrivals')) {
    const sl = String((data && data.statusList) || '')
      .split(',')
      .map((n) => Number(n))
      .filter((n) => !Number.isNaN(n) && n > 0);
    let rows = state.orders.filter((o) => o.deliveryMode === 2 && o.pickupArriveTime);
    if (sl.length) rows = rows.filter((o) => sl.indexOf(o.status) >= 0);
    // 后端 DTO 字段是 orderId / orderNo；演示集内部用 id / tranOrderId 存，出参补一层映射
    return pageOf(
      rows.map((o) => ({ ...o, orderId: o.id, orderNo: o.orderNo || o.tranOrderId })),
      data
    );
  }

  // 运单
  if (path.includes('/mailing/count')) {
    const list = state.orders;
    const byStatus = (sl) => list.filter((o) => sl.indexOf(o.status) >= 0).length;
    return {
      count: list.length,
      pending: byStatus([1, 2]),
      delivering: byStatus([8, 9]),
      done: byStatus([10]),
    };
  }
  if (path.includes('/mailing/status-filters')) {
    return [
      { key: 'all', label: '全部', statusList: null },
      { key: 'pending', label: '待取件', statusList: [1] },
      { key: 'transit', label: '运输中', statusList: [5, 6, 7] },
      { key: 'delivering', label: '派送中', statusList: [8, 9] },
      { key: 'done', label: '已完成', statusList: [10] },
      { key: 'closed', label: '已关闭', statusList: [11, 12] },
    ];
  }
  if (path.includes('/mailing/totalPrice')) {
    const weight = Number(data.weight || 5);
    const base = data.orderType === 2 ? 30 : 12;
    const total = Math.round((base + weight * 4.6 + Number(data.volume || 0) * 120) * 100) / 100;
    return { totalPrice: total, price: total, amount: total, freight: total, basePrice: base, weightPrice: Math.round(weight * 4.6 * 100) / 100, volumePrice: Math.round(Number(data.volume || 0) * 120 * 100) / 100, insuredFee: 0, discount: 0 };
  }
  if (path.includes('/mailing/route')) {
    // 契约：直接返回轨迹数组（详情页 loadRoute 按数组处理）
    const order = pickOrder({ id: data.id });
    if (order && order.status === 12) {
      return [
        { msg: '订单已取消', time: order.cancelTime || order.createTime, location: '线上取消', status: 12 },
        { msg: '订单已提交，等待网点接单', time: order.createTime, location: '客户端下单', status: 1 },
      ];
    }
    return TRACKS.map((t) => ({ msg: t.msg, time: t.time, location: t.location, status: t.status })).reverse();
  }
  if (path.includes('/mailing/detail')) {
    const order = pickOrder(data);
    return { ...order, routeDTO: order.routeDTO, signStatus: order.signStatus || 0 };
  }
  if (path.includes('/mailing/page')) {
    return pageOf(state.orders, data);
  }
  if (path.endsWith('/mailing') && m === 'POST') {
    const seq = (state.seq || 0) + 1;
    state.seq = seq;
    const now = new Date();
    const day = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}`;
    const serial = String(seq).padStart(4, '0');
    const weight = Number(data.goodsWeight || 1);
    const volume = Number(data.goodsVolume || 0);
    const amount = Math.round((12 + weight * 4.6 + volume * 120) * 100) / 100;
    const send = addrOf(data.sendAddress);
    const recv = addrOf(data.receiptAddress);
    const order = {
      id: `ITXINFEI${day}${serial}`,
      tranOrderId: `YD${day}${serial}`,
      status: 1,
      amount,
      paymentMethod: Number(data.payMethod || 1),
      senderFullAddress: String(data.sendAddress || ''),
      receiverFullAddress: String(data.receiptAddress || ''),
      receiverName: recv ? recv.name : '演示用户',
      receiverPhone: recv ? recv.mobile : '138****8000',
      senderName: send ? send.name : '演示用户',
      senderPhone: send ? send.mobile : '138****8000',
      createTime: fmt(now),
      planPickUpTime: data.pickUpTime || null,
      actualDispathedTime: null,
      cancelTime: null,
      orderType: 1,
      pickupType: Number(data.pickupType || 2),
      weight,
      volume,
      goodsName: String(data.goodsName || data.goodsType || '物品'),
      routeDTO: { msg: '订单已提交，等待网点接单' },
      name: recv ? recv.name : null,
      mobile: recv ? recv.mobile : null,
    };
    state.orders.unshift(order);
    commit();
    return { id: order.id, status: order.status, amount: order.amount };
  }
  // 自提核销（《108》§3.2.1 双因子：取件码 + 收件人手机号后 4 位，缺尾号后端直接 400）
  // 放在通用 /mailing/{id} PUT 之前，否则 id 会被解析成 'verify'
  if (path.includes('/mailing/') && path.endsWith('/pickup/verify') && m === 'PUT') {
    const parts = path.split('/').filter(Boolean);
    const id = parts[parts.length - 3];
    const order = state.orders.find((o) => String(o.id) === id);
    if (!order) return { success: false, msg: '订单不存在' };
    const code = String((data && data.pickupCode) || '').trim();
    const suffix = String((data && data.phoneSuffix) || '').trim();
    if (!code) return { success: false, msg: '请输入取件码' };
    if (suffix.length !== 4) return { success: false, msg: '请填写收件人手机号后 4 位' };
    // 《108》Q-V25：与后端同一口径——订单维度失败计数，5 次即锁 30 分钟，计数窗口 30 分钟；
    // 演示层保留同一组默认值，便于在演示站真实体验「还可尝试 N 次 / 已锁定」
    const PICKUP_LOCK_LIMIT = 5;
    const PICKUP_WINDOW_MS = 30 * 60 * 1000;
    const PICKUP_LOCK_MS = 30 * 60 * 1000;
    const now = Date.now();
    state.pickupFail = state.pickupFail || {};
    const fail = state.pickupFail[id] || { count: 0, windowAt: now, lockedUntil: 0 };
    if (fail.lockedUntil > now) {
      const mins = Math.ceil((fail.lockedUntil - now) / 60000);
      return {
        success: false,
        msg: `取件码校验失败次数过多，已锁定，请 ${mins} 分钟后重试；或联系自提点工作人员核验身份后到店取件`,
      };
    }
    // 锁定到期或窗口过期：重新开始计数
    if (fail.lockedUntil) {
      fail.count = 0;
      fail.lockedUntil = 0;
      fail.windowAt = now;
    } else if (now - fail.windowAt > PICKUP_WINDOW_MS) {
      fail.count = 0;
      fail.windowAt = now;
    }
    const failWith = (baseMsg) => {
      fail.count += 1;
      if (fail.count >= PICKUP_LOCK_LIMIT) {
        fail.lockedUntil = now + PICKUP_LOCK_MS;
        state.pickupFail[id] = fail;
        commit();
        return { success: false, msg: `${baseMsg}；失败次数已达上限，已锁定 30 分钟，请联系自提点工作人员核验身份后到店取件` };
      }
      state.pickupFail[id] = fail;
      commit();
      return { success: false, msg: `${baseMsg}；还可尝试 ${PICKUP_LOCK_LIMIT - fail.count} 次` };
    };
    if (!order.pickupCode || order.pickupCode !== code) return failWith('取件码不正确');
    const expectSuffix = String(order.receiverPhone || '').replace(/\D/g, '').slice(-4);
    if (expectSuffix !== suffix) return failWith('手机尾号与收件人不符');
    // 核销成功：清空该单失败计数
    delete state.pickupFail[id];
    order.status = 10;
    order.signStatus = 1;
    // 核销后退出「待自取」派生档：清掉 customerStatus 与取件码，页面状态条才会切到已签收
    order.customerStatus = null;
    order.pickupCode = null;
    order.routeDTO = { msg: '已到自提点自行取件' };
    commit();
    return { success: true };
  }
  if (path.includes('/mailing/') && m === 'PUT') {
    const id = String(path.split('/').pop() || '');
    const order = state.orders.find((o) => String(o.id) === id);
    if (order) {
      if (path.includes('/cancel/')) {
        order.status = 12;
        order.cancelTime = fmt(new Date());
        order.routeDTO = { msg: '订单已取消' };
      } else if (path.includes('/pay/')) {
        if (order.status === 1) order.status = 2;
      } else {
        if (data.sendAddress) order.senderFullAddress = String(data.sendAddress);
        if (data.receiptAddress) order.receiverFullAddress = String(data.receiptAddress);
        if (data.pickupType != null) order.pickupType = Number(data.pickupType);
        if (data.pickUpTime) order.planPickUpTime = data.pickUpTime;
        if (data.goodsName) order.goodsName = data.goodsName;
        if (data.goodsWeight != null) order.weight = Number(data.goodsWeight);
      }
      commit();
    }
    return { success: true, id: order ? order.id : id };
  }

  // 地址簿
  if (path.includes('/address/page')) {
    const res = pageOf(state.addresses, data);
    // 页面契约：phoneNumber / fullAddress（mock 数据以 mobile/detailAddress 存，此处对齐）
    res.items = res.items.map((a) => ({
      ...a,
      phoneNumber: a.mobile,
      fullAddress: `${a.areaName}${a.detailAddress}`,
    }));
    return res;
  }
  if (path.includes('/address/detail')) {
    const id = String(path.split('/').pop());
    return state.addresses.find((a) => String(a.id) === id) || state.addresses[0];
  }
  if (path.includes('/address') && m === 'POST') {
    const id = state.addresses.reduce((max, a) => Math.max(max, Number(a.id) || 0), 0) + 1;
    state.addresses.push({
      ...data,
      id,
      areaName: `${data.province || ''}${data.city || ''}${data.district || ''}`,
    });
    commit();
    return { success: true, id };
  }
  if (path.includes('/address') && m === 'PUT') {
    const id = String(path.split('/').pop() || '');
    const item = state.addresses.find((a) => String(a.id) === id);
    if (item) {
      Object.assign(item, data, {
        areaName: `${data.province || item.province || ''}${data.city || item.city || ''}${data.district || item.district || ''}`,
      });
      commit();
    }
    return { success: true, id };
  }
  if (path.includes('/address') && m === 'DELETE') {
    const id = String(path.split('/').pop() || '');
    state.addresses = state.addresses.filter((a) => String(a.id) !== id);
    commit();
    return { success: true, id };
  }
  if (path.includes('/address')) {
    return { success: true };
  }

  // 网点 / 物品 / 区域
  if (path.includes('/agency/page')) {
    return pageOf(AGENCIES, data);
  }
  // 附近自提点（VLG-02）：演示集按查询半径过滤 AGENCIES 的距离字段，
  // 出参字段对齐 auth OutletNearbyVO（distanceKm/serviceRadiusKm/businessHours/contactName）
  if (path.includes('/outlet/nearby')) {
    const radius = Number(data && data.radiusKm) || 5;
    const rows = AGENCIES.map((a) => ({
      id: a.id,
      name: a.name,
      address: a.address,
      level: 3,
      bizMode: 1,
      distanceKm: Number(String(a.distance || '').replace('km', '')) || null,
      serviceRadiusKm: 5,
      businessHours: a.businessHours,
      contactName: '网点值班',
      contractNumber: a.phone,
    })).filter((r) => r.distanceKm != null && r.distanceKm <= radius);
    return rows;
  }
  if (path.includes('/goodsType/all')) {
    return GOODS_TYPES;
  }
  if (path.includes('/common/area/simple')) {
    const pid = data.parentId !== undefined ? String(data.parentId) : '0';
    return AREAS[pid] || [];
  }

  // 全链路轨迹（GPS 点 + 停留点 + 订单业务节点；后端 nodes 升序、坐标 WGS84、业务节点无坐标）
  if (path.includes('/orderTrace/full/')) {
    const matched = /\/orderTrace\/full\/([^/]+)/.exec(path);
    const order = pickOrder({ id: matched ? matched[1] : undefined });
    const nodes = [
      {
        type: 'ORDER_CREATED',
        time: order.createTime || daysAgo(0, 8, 5),
        label: '已下单',
        subLabel: order.orderNo || order.tranOrderId || '',
      },
      ...TRACKS.map((t) => ({
        type: 'GPS_POINT',
        time: t.time,
        lng: t.lng,
        lat: t.lat,
        label: t.msg,
        subLabel: t.location,
      })),
      {
        type: 'STAY',
        time: daysAgo(0, 16, 10),
        lng: TRACKS[3].lng,
        lat: TRACKS[3].lat,
        label: '停留·装货 40分钟',
        subLabel: '武汉 青山服务区',
      },
    ].sort((a, b) => String(a.time || '').localeCompare(String(b.time || '')));
    return {
      orderId: order.id,
      orderNo: order.orderNo || order.tranOrderId,
      orderStatus: order.status,
      orderStatusLabel: '运输中',
      nodes,
      currentNodeIndex: nodes.length - 1,
    };
  }

  return DEMO_MISS;
}

/* ============================================
 * 演示水印：明示页面数据为虚构样例
 * 只在 H5 环境注入，小程序 / App 端无 document 时自动跳过
 * ============================================ */
// 用 import.meta.env 内联判断：真实构建时该值为字面量 false，整块被摇树删除，产物不留演示文案
if (import.meta.env.VITE_DEMO === 'true' && typeof document !== 'undefined') {
  const WATERMARK_TEXT = '演示环境 · 心飞软件';

  const buildWatermark = () => {
    if (document.getElementById('xf-demo-watermark')) return;
    const layer = document.createElement('div');
    layer.id = 'xf-demo-watermark';
    layer.setAttribute('aria-hidden', 'true');
    layer.style.cssText =
      'position:fixed;inset:0;z-index:9999;pointer-events:none;overflow:hidden;';

    const inner = document.createElement('div');
    inner.style.cssText =
      'position:absolute;left:-25%;top:-15%;width:150%;height:130%;display:flex;flex-wrap:wrap;transform:rotate(-24deg);';

    for (let i = 0; i < 80; i++) {
      const cell = document.createElement('div');
      cell.style.cssText =
        'width:200px;height:96px;display:flex;align-items:center;justify-content:center;font-size:12px;font-weight:600;letter-spacing:1px;color:rgba(15,23,42,0.10);white-space:nowrap;user-select:none;';
      cell.textContent = WATERMARK_TEXT;
      inner.appendChild(cell);
    }

    layer.appendChild(inner);
    document.body.appendChild(layer);
  };

  // 左下角重置入口：演示数据存在本机浏览器，访客需要有办法回到干净样例
  const buildReset = () => {
    if (document.getElementById('xf-demo-reset')) return;
    const btn = document.createElement('button');
    btn.id = 'xf-demo-reset';
    btn.type = 'button';
    btn.textContent = '重置演示数据';
    btn.style.cssText =
      'position:fixed;right:12px;bottom:20px;z-index:var(--z-fixed, 10);padding:6px 12px;border-radius:999px;border:1px solid rgba(15,23,42,.16);background:rgba(255,255,255,.94);color:#475569;font-size:12px;line-height:1.4;box-shadow:0 2px 8px rgba(15,23,42,.08);cursor:pointer;';
    // 登录页底部是协议链接与页脚，浮钮改停右上角，避免压住《隐私政策》文字
    const isLoginPage = () => /pages\/[a-z]+\/login\/index/.test(location.hash);
    // 扫码 / 视频推流等沉浸式全屏页：底部是自定义拍摄区与主按钮（没有 .action-bar），
    // 贴底避让会压住主 CTA，这类页面统一把浮钮移到导航栏下方的顶部区域
    const isImmersivePage = () => /\/(scan|video)(\/|$|\?)/.test(location.hash);
    const TOP_OFFSET = 'calc(env(safe-area-inset-top, 0px) + 52px)';
    // 常规页要让开原生 tabBar 与页面底部操作条：优先实测贴底固定栏高度，测不到时用保守高度兜底（含刘海安全区）
    const FALLBACK_BOTTOM = 'calc(84px + env(safe-area-inset-bottom))';
    const applyPos = () => {
      if (isLoginPage()) {
        btn.style.top = '12px';
        btn.style.bottom = 'auto';
        return;
      }
      if (isImmersivePage()) {
        btn.style.top = TOP_OFFSET;
        btn.style.bottom = 'auto';
        return;
      }
      btn.style.top = 'auto';
      let avoid = 0;
      const vh = window.innerHeight || document.documentElement.clientHeight;
      document
        .querySelectorAll('uni-tabbar, .action-bar, [class*="action-bar"], [class*="footer-bar"], [class*="bottom-bar"], [class*="tabbar"]')
        .forEach((el) => {
          const r = el.getBoundingClientRect();
          const st = getComputedStyle(el);
          if (st.display === 'none' || st.visibility === 'hidden' || r.height < 24 || r.height > 220) return;
          if (r.bottom >= vh - 24 && r.top < vh) avoid = Math.max(avoid, r.height + 12);
        });
      btn.style.bottom = avoid > 0 ? avoid + 'px' : FALLBACK_BOTTOM;
    };
    applyPos();
    // uni-app H5 首屏路由用 history.replaceState 初始化 hash，不触发 hashchange；
    // 延迟补跑两次，等登录页 hash 就绪后把浮钮归位右上角（applyPos 幂等，无副作用）
    setTimeout(applyPos, 300);
    setTimeout(applyPos, 1000);
    window.addEventListener('hashchange', applyPos);
    btn.addEventListener('click', () => {
      if (!window.confirm('清空本机演示数据并回到初始样例？只影响当前浏览器。')) return;
      resetDemoData();
      window.location.reload();
    });
    document.body.appendChild(btn);
  };

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', () => {
      buildWatermark();
      buildReset();
    }, { once: true });
  } else {
    buildWatermark();
    buildReset();
  }
}
