/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：演示站假数据与接口匹配规则（只在 VITE_DEMO 模式下生效，不参与真实环境）
 */

import routes from "./data/routes.json";
import demoPages from "./data/pages.json";
import type { OrderRecord } from "@/api/order";
import { bootstrap, commit, getState } from "./store";

/** 演示站统一时间基准：以访问当天为“今天”，避免截图里的日期越放越旧 */
const TODAY = new Date();

function dayOffset(offset: number): Date {
  const d = new Date(TODAY);
  d.setDate(d.getDate() + offset);
  return d;
}

function fmt(d: Date, withTime = true): string {
  const p = (n: number) => String(n).padStart(2, "0");
  const date = `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
  return withTime ? `${date} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}` : date;
}

/** 车型样例：尺寸/准载/容积按真实箱式车与冷藏车规格给出 */
const TRUCK_TYPE_SPEC: [string, number, number, number, number, number, string[]][] = [
  ["4.2 米厢式", 4.2, 2.1, 2.1, 2.5, 18.5, ["普货", "小件"]],
  ["6.8 米厢式", 6.8, 2.4, 2.4, 8, 39, ["普货", "家电"]],
  ["9.6 米厢式", 9.6, 2.45, 2.6, 15, 61, ["普货", "家电", "服装"]],
  ["13 米高栏", 13, 2.5, 2.8, 32, 90, ["普货", "钢材"]],
  ["17.5 米平板", 17.5, 3, 1.2, 35, 63, ["大件", "设备"]],
  ["9.6 米冷藏", 9.6, 2.4, 2.5, 14, 58, ["冷链", "生鲜"]],
  ["7.6 米冷藏", 7.6, 2.3, 2.4, 10, 42, ["冷链"]],
  ["4.2 米冷藏", 4.2, 2, 2, 2, 16, ["冷链", "医药"]],
];

const TRUCK_TYPES = TRUCK_TYPE_SPEC.map(([name, long, width, high, load, volume, goods], i) => ({
  id: `TT${1001 + i}`,
  name,
  allowableLoad: load,
  allowableVolume: volume,
  measureLong: long,
  measureWidth: width,
  measureHigh: high,
  status: 1,
  goodsTypes: goods.map((g, gi) => ({ id: `G${gi + 1}`, name: g })),
}));

/** 订单样例：状态覆盖 1~12，金额按同城/城际区分 */
const SEED_ORDERS = [
  {
    id: "XFTMS20261130001",
    orderType: 1,
    pickupType: 2,
    createTime: fmt(new Date(TODAY.getTime() - 26 * 60 * 1000)),
    memberId: "1001",
    receiverProvince: { id: "420000", name: "湖北省" },
    receiverCity: { id: "420100", name: "武汉市" },
    receiverCounty: { id: "420102", name: "江岸区" },
    receiverAddress: "解放大道 1168 号 中环大厦 12 层",
    receiverName: "周敏",
    receiverPhone: "13800006621",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420111", name: "洪山区" },
    senderAddress: "关山大道 355 号 光谷软件园 C6 栋",
    senderName: "心飞供应链（武汉）",
    senderPhone: "027-87650000",
    paymentMethod: 1,
    paymentStatus: 2,
    amount: 68.5,
    status: 1,
  },
  {
    id: "XFTMS20261130002",
    orderType: 2,
    pickupType: 1,
    createTime: fmt(new Date(TODAY.getTime() - 52 * 60 * 1000)),
    memberId: "1002",
    receiverProvince: { id: "430000", name: "湖南省" },
    receiverCity: { id: "430100", name: "长沙市" },
    receiverCounty: { id: "430102", name: "芙蓉区" },
    receiverAddress: "五一大道 800 号 华远国际 21 楼",
    receiverName: "李承泽",
    receiverPhone: "13900002208",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420102", name: "江岸区" },
    senderAddress: "沿江大道 66 号 江城明珠 3 栋",
    senderName: "武汉吉泰机电",
    senderPhone: "027-82330000",
    paymentMethod: 2,
    paymentStatus: 1,
    amount: 328,
    status: 4,
  },
  {
    id: "XFTMS20261130003",
    orderType: 1,
    pickupType: 2,
    createTime: fmt(new Date(TODAY.getTime() - 96 * 60 * 1000)),
    memberId: "1003",
    receiverProvince: { id: "420000", name: "湖北省" },
    receiverCity: { id: "420100", name: "武汉市" },
    receiverCounty: { id: "420106", name: "武昌区" },
    receiverAddress: "中南路 7 号 保利广场 A 座 1806",
    receiverName: "陈嘉禾",
    receiverPhone: "18600009034",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420103", name: "江汉区" },
    senderAddress: "青年路 308 号 泛海国际 SOHO 城",
    senderName: "武汉云途电商仓",
    senderPhone: "027-85510000",
    paymentMethod: 1,
    paymentStatus: 2,
    amount: 42,
    status: 6,
  },
  {
    id: "XFTMS20261130004",
    orderType: 2,
    pickupType: 1,
    createTime: fmt(new Date(TODAY.getTime() - 140 * 60 * 1000)),
    memberId: "1004",
    receiverProvince: { id: "360000", name: "江西省" },
    receiverCity: { id: "360100", name: "南昌市" },
    receiverCounty: { id: "360102", name: "东湖区" },
    receiverAddress: "八一大道 333 号 财富广场 B 座",
    receiverName: "吴晓芸",
    receiverPhone: "13700004419",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420112", name: "东西湖区" },
    senderAddress: "吴家山台商投资区 机电产业园 5 号库",
    senderName: "武汉中科精密",
    senderPhone: "027-83990000",
    paymentMethod: 2,
    paymentStatus: 1,
    amount: 586,
    status: 8,
  },
  {
    id: "XFTMS20261130005",
    orderType: 1,
    pickupType: 2,
    createTime: fmt(new Date(TODAY.getTime() - 200 * 60 * 1000)),
    memberId: "1005",
    receiverProvince: { id: "420000", name: "湖北省" },
    receiverCity: { id: "420100", name: "武汉市" },
    receiverCounty: { id: "420105", name: "汉阳区" },
    receiverAddress: "王家湾 汉商 21 世纪购物中心 3 层",
    receiverName: "孙浩",
    receiverPhone: "13500007712",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420106", name: "武昌区" },
    senderAddress: "徐东大街 100 号 中冶南方大厦",
    senderName: "武汉文印图文",
    senderPhone: "027-87220000",
    paymentMethod: 1,
    paymentStatus: 2,
    amount: 55.5,
    status: 10,
  },
  {
    id: "XFTMS20261130006",
    orderType: 2,
    pickupType: 1,
    createTime: fmt(new Date(TODAY.getTime() - 260 * 60 * 1000)),
    memberId: "1006",
    receiverProvince: { id: "410000", name: "河南省" },
    receiverCity: { id: "410100", name: "郑州市" },
    receiverCounty: { id: "410105", name: "金水区" },
    receiverAddress: "农业路 168 号 中原银行大厦 9 层",
    receiverName: "郑立群",
    receiverPhone: "15800003367",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420104", name: "硚口区" },
    senderAddress: "解放大道 218 号 汉正街 市场 3 号仓",
    senderName: "汉正街服饰批发",
    senderPhone: "027-83750000",
    paymentMethod: 2,
    paymentStatus: 1,
    amount: 412,
    status: 9,
  },
  {
    id: "XFTMS20261130007",
    orderType: 1,
    pickupType: 2,
    createTime: fmt(new Date(TODAY.getTime() - 320 * 60 * 1000)),
    memberId: "1007",
    receiverProvince: { id: "420000", name: "湖北省" },
    receiverCity: { id: "420100", name: "武汉市" },
    receiverCounty: { id: "420111", name: "洪山区" },
    receiverAddress: "珞喻路 1230 号 华中科技大学 教工宿舍 22 栋",
    receiverName: "方正",
    receiverPhone: "13000005528",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420107", name: "青山区" },
    senderAddress: "和平大道 1288 号 武钢大厦",
    senderName: "武汉恒信工贸",
    senderPhone: "027-86550000",
    paymentMethod: 1,
    paymentStatus: 3,
    amount: 76,
    status: 12,
  },
  {
    id: "XFTMS20261130008",
    orderType: 2,
    pickupType: 1,
    createTime: fmt(new Date(TODAY.getTime() - 380 * 60 * 1000)),
    memberId: "1008",
    receiverProvince: { id: "440000", name: "广东省" },
    receiverCity: { id: "440100", name: "广州市" },
    receiverCounty: { id: "440106", name: "天河区" },
    receiverAddress: "珠江新城 富力中心 26 层",
    receiverName: "梁文博",
    receiverPhone: "13600008813",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420112", name: "东西湖区" },
    senderAddress: "金银湖路 18 号 科技园 2 号库",
    senderName: "武汉光谷电子",
    senderPhone: "027-84660000",
    paymentMethod: 2,
    paymentStatus: 1,
    amount: 1240,
    status: 5,
  },
  {
    id: "XFTMS20261130009",
    orderType: 1,
    pickupType: 2,
    createTime: fmt(new Date(TODAY.getTime() - 460 * 60 * 1000)),
    memberId: "1009",
    receiverProvince: { id: "420000", name: "湖北省" },
    receiverCity: { id: "420100", name: "武汉市" },
    receiverCounty: { id: "420102", name: "江岸区" },
    receiverAddress: "京汉大道 皖通路 融科中心 15 层",
    receiverName: "谢文静",
    receiverPhone: "18700004790",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420105", name: "汉阳区" },
    senderAddress: "龙阳大道 王家湾 家居广场 5 号馆",
    senderName: "武汉欧派家居",
    senderPhone: "027-84880000",
    paymentMethod: 1,
    paymentStatus: 2,
    amount: 96,
    status: 3,
  },
  {
    id: "XFTMS20261130010",
    orderType: 2,
    pickupType: 1,
    createTime: fmt(new Date(TODAY.getTime() - 520 * 60 * 1000)),
    memberId: "1010",
    receiverProvince: { id: "320000", name: "江苏省" },
    receiverCity: { id: "320100", name: "南京市" },
    receiverCounty: { id: "320102", name: "玄武区" },
    receiverAddress: "中山路 288 号 新丽华中心 12 层",
    receiverName: "顾晓东",
    receiverPhone: "15000006620",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420111", name: "洪山区" },
    senderAddress: "黄家湖大学城 创业街 6 号",
    senderName: "武汉智联设备",
    senderPhone: "027-87990000",
    paymentMethod: 2,
    paymentStatus: 1,
    amount: 735,
    status: 2,
  },
  {
    id: "XFTMS20261130011",
    orderType: 1,
    pickupType: 2,
    createTime: fmt(new Date(TODAY.getTime() - 600 * 60 * 1000)),
    memberId: "1011",
    receiverProvince: { id: "420000", name: "湖北省" },
    receiverCity: { id: "420100", name: "武汉市" },
    receiverCounty: { id: "420107", name: "青山区" },
    receiverAddress: "建设二路 青宜居 12 栋 2 单元",
    receiverName: "贺子豪",
    receiverPhone: "13200001184",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420103", name: "江汉区" },
    senderAddress: "江汉路 步行街 中心百货 4 层",
    senderName: "武汉潮玩数码",
    senderPhone: "027-82720000",
    paymentMethod: 1,
    paymentStatus: 2,
    amount: 38,
    status: 7,
  },
  {
    id: "XFTMS20261130012",
    orderType: 2,
    pickupType: 1,
    createTime: fmt(new Date(TODAY.getTime() - 700 * 60 * 1000)),
    memberId: "1012",
    receiverProvince: { id: "510000", name: "四川省" },
    receiverCity: { id: "510100", name: "成都市" },
    receiverCounty: { id: "510107", name: "武侯区" },
    receiverAddress: "天府大道 北段 1 号 高新国际广场",
    receiverName: "罗宇",
    receiverPhone: "18900007751",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420112", name: "东西湖区" },
    senderAddress: "临空港大道 保税物流中心 B 库",
    senderName: "武汉跨境仓",
    senderPhone: "027-83360000",
    paymentMethod: 2,
    paymentStatus: 3,
    amount: 1680,
    status: 11,
  },
];

/**
 * 首次访问把样例写进浏览器，之后所有读写都走这一份
 * 于是「新建订单 → 刷新页面 → 还在」在纯前端也能成立
 */
bootstrap(() => ({
  orders: SEED_ORDERS as unknown as OrderRecord[],
  seq: 0,
  savedAt: new Date().toISOString(),
}));

/** 订单详情：列表字段 + 详情页额外字段 */
function orderDetail(id: string) {
  const list = getState().orders;
  const base = list.find((o) => o.id === id) ?? list[0];
  if (!base) {
    return { id, status: 1, orderType: 1, distance: 18.6, cargoList: [] };
  }
  return {
    ...base,
    id,
    distance: base.distance ?? (base.orderType === 1 ? 18.6 : 358.2),
    estimatedArrivalTime: fmt(dayOffset(1), false),
    cancelReason: base.status === 12 ? (base as any).cancelReason ?? "客户临时取消发货" : undefined,
    // 收寄验视留痕（PI-05）：揽收之后的订单补一条验视记录，取件前订单保持「未验视」
    inspected: base.status >= 2 ? 1 : 0,
    inspectResult: base.status >= 2 ? 1 : undefined,
    inspectBy: base.status >= 2 ? "31" : undefined,
    inspectByName: base.status >= 2 ? "赵强" : undefined,
    inspectTime: base.status >= 2 ? fmt(dayOffset(-2)) : undefined,
    innerGoods: base.status >= 2 ? "文件袋 1 件（开箱核对）" : undefined,
    actualWeight: base.status >= 2 ? 0.5 : undefined,
    cargoList: [
      {
        name: "文件袋",
        quantity: 1,
        weight: 0.5,
        volume: 0.01,
        goodsTypeName: "文件 / 票据",
      },
    ],
  };
}

/**
 * 演示用行政区划：只保留常用省市，够级联三级。
 * 之前这里直接吃生成器产出的假数据，级联里冒出"吉泰机电5"这种公司名，录单时一眼就露馅。
 */
const AREA_DATA: Array<{ id: number; parentId: number; name: string; level: number }> = [
  { id: 420000, parentId: 0, name: "湖北省", level: 0 },
  { id: 430000, parentId: 0, name: "湖南省", level: 0 },
  { id: 410000, parentId: 0, name: "河南省", level: 0 },
  { id: 440000, parentId: 0, name: "广东省", level: 0 },
  { id: 320000, parentId: 0, name: "江苏省", level: 0 },
  { id: 510000, parentId: 0, name: "四川省", level: 0 },

  { id: 420300, parentId: 420000, name: "十堰市", level: 1 },
  { id: 420700, parentId: 420000, name: "鄂州市", level: 1 },
  { id: 420800, parentId: 420000, name: "荆门市", level: 1 },
  { id: 420900, parentId: 420000, name: "孝感市", level: 1 },
  { id: 421000, parentId: 420000, name: "荆州市", level: 1 },
  { id: 421100, parentId: 420000, name: "黄冈市", level: 1 },
  { id: 421200, parentId: 420000, name: "咸宁市", level: 1 },
  { id: 421300, parentId: 420000, name: "随州市", level: 1 },
  { id: 422800, parentId: 420000, name: "恩施州", level: 1 },
  { id: 429004, parentId: 420000, name: "仙桃市", level: 1 },
  { id: 420100, parentId: 420000, name: "武汉市", level: 1 },
  { id: 420200, parentId: 420000, name: "黄石市", level: 1 },
  { id: 420500, parentId: 420000, name: "宜昌市", level: 1 },
  { id: 420600, parentId: 420000, name: "襄阳市", level: 1 },
  { id: 430100, parentId: 430000, name: "长沙市", level: 1 },
  { id: 430200, parentId: 430000, name: "株洲市", level: 1 },
  { id: 410100, parentId: 410000, name: "郑州市", level: 1 },
  { id: 410300, parentId: 410000, name: "洛阳市", level: 1 },
  { id: 440100, parentId: 440000, name: "广州市", level: 1 },
  { id: 440300, parentId: 440000, name: "深圳市", level: 1 },
  { id: 320100, parentId: 320000, name: "南京市", level: 1 },
  { id: 320500, parentId: 320000, name: "苏州市", level: 1 },
  { id: 510100, parentId: 510000, name: "成都市", level: 1 },
  { id: 510700, parentId: 510000, name: "绵阳市", level: 1 },

  { id: 420102, parentId: 420100, name: "江岸区", level: 2 },
  { id: 420103, parentId: 420100, name: "江汉区", level: 2 },
  { id: 420104, parentId: 420100, name: "硚口区", level: 2 },
  { id: 420105, parentId: 420100, name: "汉阳区", level: 2 },
  { id: 420106, parentId: 420100, name: "武昌区", level: 2 },
  { id: 420111, parentId: 420100, name: "洪山区", level: 2 },
  { id: 420112, parentId: 420100, name: "东西湖区", level: 2 },
  { id: 420115, parentId: 420100, name: "江夏区", level: 2 },
  { id: 420202, parentId: 420200, name: "黄石港区", level: 2 },
  { id: 420203, parentId: 420200, name: "西塞山区", level: 2 },
  { id: 420502, parentId: 420500, name: "西陵区", level: 2 },
  { id: 420503, parentId: 420500, name: "伍家岗区", level: 2 },
  { id: 420602, parentId: 420600, name: "襄城区", level: 2 },
  { id: 420606, parentId: 420600, name: "樊城区", level: 2 },
  { id: 430102, parentId: 430100, name: "芙蓉区", level: 2 },
  { id: 430103, parentId: 430100, name: "天心区", level: 2 },
  { id: 430104, parentId: 430100, name: "岳麓区", level: 2 },
  { id: 430105, parentId: 430100, name: "开福区", level: 2 },
  { id: 430111, parentId: 430100, name: "雨花区", level: 2 },
  { id: 430202, parentId: 430200, name: "荷塘区", level: 2 },
  { id: 410102, parentId: 410100, name: "中原区", level: 2 },
  { id: 410103, parentId: 410100, name: "二七区", level: 2 },
  { id: 410105, parentId: 410100, name: "金水区", level: 2 },
  { id: 410302, parentId: 410300, name: "老城区", level: 2 },
  { id: 410303, parentId: 410300, name: "西工区", level: 2 },
  { id: 440103, parentId: 440100, name: "荔湾区", level: 2 },
  { id: 440104, parentId: 440100, name: "越秀区", level: 2 },
  { id: 440106, parentId: 440100, name: "天河区", level: 2 },
  { id: 440111, parentId: 440100, name: "白云区", level: 2 },
  { id: 440305, parentId: 440300, name: "南山区", level: 2 },
  { id: 440304, parentId: 440300, name: "福田区", level: 2 },
  { id: 320102, parentId: 320100, name: "玄武区", level: 2 },
  { id: 320104, parentId: 320100, name: "秦淮区", level: 2 },
  { id: 320106, parentId: 320100, name: "鼓楼区", level: 2 },
  { id: 320505, parentId: 320500, name: "虎丘区", level: 2 },
  { id: 320507, parentId: 320500, name: "相城区", level: 2 },
  { id: 510104, parentId: 510100, name: "锦江区", level: 2 },
  { id: 510105, parentId: 510100, name: "青羊区", level: 2 },
  { id: 510107, parentId: 510100, name: "武侯区", level: 2 },
  { id: 510703, parentId: 510700, name: "涪城区", level: 2 },

  { id: 420100001, parentId: 420112, name: "金银湖街道", level: 3 },
  { id: 420100002, parentId: 420112, name: "吴家山街道", level: 3 },
  { id: 420100003, parentId: 420111, name: "关山街道", level: 3 },
  { id: 420500001, parentId: 420502, name: "学院街道", level: 3 },
];

/** 省会/地级市的邮编、坐标、拼音：详情面板要显示这些，缺了就全是 "-" */
const AREA_META: Record<
  number,
  { zipCode: string; lng: number; lat: number; pinyin: string; shortName: string }
> = {
  420000: { zipCode: "430000", lng: 114.298, lat: 30.584, pinyin: "hubei", shortName: "湖北" },
  430000: { zipCode: "410000", lng: 112.983, lat: 28.194, pinyin: "hunan", shortName: "湖南" },
  410000: { zipCode: "450000", lng: 113.665, lat: 34.757, pinyin: "henan", shortName: "河南" },
  440000: { zipCode: "510000", lng: 113.266, lat: 23.132, pinyin: "guangdong", shortName: "广东" },
  320000: { zipCode: "210000", lng: 118.763, lat: 32.061, pinyin: "jiangsu", shortName: "江苏" },
  510000: { zipCode: "610000", lng: 104.076, lat: 30.651, pinyin: "sichuan", shortName: "四川" },
  420300: { zipCode: "442000", lng: 110.799, lat: 32.629, pinyin: "shiyan", shortName: "十堰" },
  420700: { zipCode: "436000", lng: 114.89, lat: 30.396, pinyin: "ezhou", shortName: "鄂州" },
  420800: { zipCode: "448000", lng: 112.199, lat: 31.035, pinyin: "jingmen", shortName: "荆门" },
  420900: { zipCode: "432000", lng: 113.916, lat: 30.924, pinyin: "xiaogan", shortName: "孝感" },
  421000: { zipCode: "434000", lng: 112.239, lat: 30.335, pinyin: "jingzhou", shortName: "荆州" },
  421100: { zipCode: "438000", lng: 114.872, lat: 30.453, pinyin: "huanggang", shortName: "黄冈" },
  421200: { zipCode: "437000", lng: 114.322, lat: 29.841, pinyin: "xianning", shortName: "咸宁" },
  421300: { zipCode: "441300", lng: 113.373, lat: 31.69, pinyin: "suizhou", shortName: "随州" },
  422800: { zipCode: "445000", lng: 109.487, lat: 30.272, pinyin: "enshi", shortName: "恩施" },
  429004: { zipCode: "433000", lng: 113.454, lat: 30.365, pinyin: "xiantao", shortName: "仙桃" },
  420100: { zipCode: "430000", lng: 114.305, lat: 30.593, pinyin: "wuhan", shortName: "武汉" },
  420200: { zipCode: "435000", lng: 115.038, lat: 30.199, pinyin: "huangshi", shortName: "黄石" },
  420500: { zipCode: "443000", lng: 111.286, lat: 30.692, pinyin: "yichang", shortName: "宜昌" },
  420600: { zipCode: "441000", lng: 112.144, lat: 32.042, pinyin: "xiangyang", shortName: "襄阳" },
  430100: { zipCode: "410000", lng: 112.938, lat: 28.228, pinyin: "changsha", shortName: "长沙" },
  430200: { zipCode: "412000", lng: 113.134, lat: 27.827, pinyin: "zhuzhou", shortName: "株洲" },
  410100: { zipCode: "450000", lng: 113.625, lat: 34.746, pinyin: "zhengzhou", shortName: "郑州" },
  410300: { zipCode: "471000", lng: 112.454, lat: 34.619, pinyin: "luoyang", shortName: "洛阳" },
  440100: { zipCode: "510000", lng: 113.264, lat: 23.129, pinyin: "guangzhou", shortName: "广州" },
  440300: { zipCode: "518000", lng: 114.058, lat: 22.543, pinyin: "shenzhen", shortName: "深圳" },
  320100: { zipCode: "210000", lng: 118.797, lat: 32.06, pinyin: "nanjing", shortName: "南京" },
  320500: { zipCode: "215000", lng: 120.585, lat: 31.299, pinyin: "suzhou", shortName: "苏州" },
  510100: { zipCode: "610000", lng: 104.066, lat: 30.572, pinyin: "chengdu", shortName: "成都" },
  510700: { zipCode: "621000", lng: 104.679, lat: 31.467, pinyin: "mianyang", shortName: "绵阳" },
};

/** 区划 id → 完整详情（名称、全称、编码、坐标、拼音），详情面板不再整屏 "-" */
function areaFull(id: number) {
  const node = AREA_DATA.find((item) => item.id === id);
  if (!node) return null;
  const parent = AREA_DATA.find((item) => item.id === node.parentId);
  const parentName = parent?.name ?? "";
  const meta = AREA_META[node.id];
  const suffix = node.level === 0 ? "省" : node.level === 1 ? "市" : node.level === 2 ? "区" : "街道";
  return {
    id: node.id,
    parentId: node.parentId,
    name: node.name,
    level: node.level,
    mergerName: `${parentName}${node.name}`,
    shortName: meta?.shortName ?? node.name.replace(/省|市|区|县|街道|镇/g, ""),
    areaCode: String(node.id),
    cityCode: node.level >= 2 ? `${String(node.id).slice(0, 4)}00` : String(node.id),
    zipCode: meta?.zipCode ?? (parent ? AREA_META[parent.id]?.zipCode : undefined) ?? "430000",
    pinyin: meta?.pinyin ?? "",
    first: (meta?.pinyin ?? "x").slice(0, 1).toUpperCase(),
    lng: meta?.lng ?? 114.298,
    lat: meta?.lat ?? 30.584,
    suffix,
  };
}

/** 组织架构：集团 → 分公司 → 网点，岗位的 orgId 直接对应这里的网点 id */

/** 岗位：名称是岗位，不是公司名；description 写岗位职责，别塞异常文案 */
const STATIONS: Record<string, unknown>[] = [
  { id: 1, name: "调度主管", orgId: 1110, status: 1, description: "负责区域内运力排班、线路调度与时效监控", createTime: "2026-03-12 09:20:00" },
  { id: 2, name: "调度员", orgId: 1110, status: 1, description: "执行每日派车计划，跟踪在途异常并上报", createTime: "2026-03-12 09:26:00" },
  { id: 3, name: "客服专员", orgId: 1120, status: 1, description: "受理客户查询、改址与理赔申请，回访签收结果", createTime: "2026-03-18 14:02:00" },
  { id: 4, name: "网点经理", orgId: 1120, status: 1, description: "统筹营业部收派、人员与月度经营指标", createTime: "2026-03-18 14:15:00" },
  { id: 5, name: "仓管员", orgId: 1130, status: 1, description: "负责入库验收、库位管理与库存盘点", createTime: "2026-04-02 10:40:00" },
  { id: 6, name: "结算会计", orgId: 1200, status: 1, description: "核对运费账单、承运商结算与发票开具", createTime: "2026-04-09 11:05:00" },
  { id: 7, name: "司机主管", orgId: 1210, status: 0, description: "管理自有车辆与司机档案，处理违章与保养", createTime: "2026-05-21 16:30:00" },
  { id: 8, name: "分拨操作员", orgId: 1310, status: 1, description: "执行到港卸车、分拣扫描与装车复核", createTime: "2026-06-08 08:45:00" },
];

/** 在线会话：token 是脱敏串，别再拿公司名顶替 */
function onlineUsers(): Record<string, unknown>[] {
  return [
    { id: 1, account: "admin", name: "系统管理员", tenantCode: "ITXINFEI", userId: 1, token: "tk_9f2c7a41", tokenMask: "tk_9f2c****7a41", loginTime: "2026-12-01 08:32:11", ip: "219.139.32.18", browser: "Chrome 131", os: "Windows 11" },
    { id: 2, account: "dispatcher01", name: "李伟", tenantCode: "ITXINFEI", userId: 12, token: "tk_3b81de62", tokenMask: "tk_3b81****1e62", loginTime: "2026-12-01 08:47:05", ip: "219.139.32.44", browser: "Chrome 131", os: "Windows 10" },
    { id: 3, account: "kefu02", name: "周敏", tenantCode: "ITXINFEI", userId: 18, token: "tk_7c04ab39", tokenMask: "tk_7c04****ab39", loginTime: "2026-12-01 09:02:40", ip: "111.47.18.90", browser: "Edge 131", os: "Windows 11" },
    { id: 4, account: "finance03", name: "陈立", tenantCode: "ITXINFEI", userId: 23, token: "tk_5e93fc17", tokenMask: "tk_5e93****fc17", loginTime: "2026-12-01 09:15:22", ip: "58.48.112.7", browser: "Chrome 130", os: "macOS 14" },
    { id: 5, account: "warehouse01", name: "赵强", tenantCode: "ITXINFEI", userId: 27, token: "tk_a2d6b804", tokenMask: "tk_a2d6****b804", loginTime: "2026-12-01 09:41:08", ip: "219.139.32.61", browser: "Chrome 131", os: "Windows 10" },
    { id: 6, account: "node_gz", name: "广州转运中心", tenantCode: "ITXINFEI", userId: 31, token: "tk_c81f47d5", tokenMask: "tk_c81f****47d5", loginTime: "2026-12-01 10:06:53", ip: "113.108.77.25", browser: "Chrome 129", os: "Windows 11" },
  ];
}

/** Redis 缓存：概览 + 键列表 + 命名空间，缓存管理页靠这三个接口渲染 */
const CACHE_INFO = {
  redisVersion: "7.4.2",
  uptimeSeconds: 312_480,
  connectedClients: 6,
  usedMemoryBytes: 13_107_200,
  usedMemoryHuman: "12.50M",
  maxMemoryHuman: "2.00G",
  dbSize: 186,
  typeDistribution: [
    { type: "string", count: 104 },
    { type: "hash", count: 46 },
    { type: "list", count: 18 },
    { type: "set", count: 11 },
    { type: "zset", count: 7 },
  ],
};

const CACHE_KEYS: Record<string, unknown>[] = [
  { key: "Authorization:login:admin", type: "string", ttl: 2_640 },
  { key: "Authorization:login:dispatcher01", type: "string", ttl: 2_180 },
  { key: "itxinfei-logistics:dict:ORDER_STATUS", type: "hash", ttl: -1 },
  { key: "itxinfei-logistics:dict:PAY_METHOD", type: "hash", ttl: -1 },
  { key: "itxinfei-logistics:area:children:420000", type: "string", ttl: 86_100 },
  { key: "itxinfei-logistics:order:list:page:1", type: "string", ttl: 118 },
  { key: "itxinfei-logistics:dashboard:overview", type: "string", ttl: 42 },
  { key: "itxinfei-logistics:task:queue:dispatch", type: "list", ttl: -1 },
  { key: "itxinfei-logistics:fee:rule:cache", type: "hash", ttl: 3_600 },
  { key: "itxinfei-logistics:lock:order:XF202612010001", type: "string", ttl: 28 },
  { key: "itxinfei-logistics:stat:order:20261201", type: "set", ttl: 172_800 },
  { key: "itxinfei-logistics:rank:driver:month", type: "zset", ttl: 259_200 },
];

const CACHE_NAMESPACES = [
  { prefix: "Authorization:login", count: 24, pattern: "Authorization:login:*" },
  { prefix: "itxinfei-logistics:dict", count: 38, pattern: "itxinfei-logistics:dict:*" },
  { prefix: "itxinfei-logistics:order", count: 52, pattern: "itxinfei-logistics:order:*" },
  { prefix: "itxinfei-logistics:stat", count: 16, pattern: "itxinfei-logistics:stat:*" },
];

/** 区划 id → 名称：新建订单时前端只传 id，这里转回可读地名，避免详情页显示一串编码 */
function areaNameMap(): Record<string, string> {
  const map: Record<string, string> = {};
  AREA_DATA.forEach((item) => {
    map[String(item.id)] = item.name;
  });
  return map;
}

const pad = (n: number, len = 2) => String(n).padStart(len, "0");

/** axios 请求体可能是对象，也可能已被拦截器序列化成 JSON 字符串，这里统一解包 */
function bodyOf(config: any): any {
  const data = config?.data;
  if (typeof data === "string") {
    try {
      return JSON.parse(data);
    } catch {
      return {};
    }
  }
  return data ?? {};
}

/** 演示计费：按同城/城际给基础价 + 重量单价，金额只用于展示观感 */
function estimateAmount(payload: any, distance: number): number {
  const weight = Number(payload?.orderCargoDto?.totalWeight ?? 1) || 1;
  const base = distance > 100 ? 120 : 28;
  const unit = distance > 100 ? 12 : 6;
  return Math.round((base + weight * unit) * 100) / 100;
}

/* ==================== 配载方案演示数据（POD-07 零担拼车运费分摊） ==================== */

/** 演示清单行：件数/重量/体积齐全，已装＝计划（两个方案分别处于「装车中」「已卸车」） */
function demoLoadPlanOrders(
  specs: Array<{ orderId: string; transportOrderId: string; cargo: string; qty: number; weight: number; volume: number }>
): Array<Record<string, unknown>> {
  return specs.map((spec, index) => ({
    loadSeq: index + 1,
    orderId: spec.orderId,
    transportOrderId: spec.transportOrderId,
    cargoName: spec.cargo,
    plannedQuantity: spec.qty,
    plannedWeight: spec.weight,
    plannedVolume: spec.volume,
    loadedQuantity: spec.qty,
    loadedWeight: spec.weight,
    loadedVolume: spec.volume,
    loadStatus: 1,
    unloadStatus: 1,
  }));
}

const DEMO_LOAD_PLANS: Array<Record<string, any>> = [
  {
    id: "LP20270101001",
    planNo: "LP20270101001",
    taskId: "T20270101008",
    status: 3,
    source: 2,
    transportLineName: "武汉→广州",
    tripsName: "武汉→广州 早班",
    licensePlate: "鄂A·D1234",
    truckTypeName: "9.6米高栏",
    driverName: "张伟",
    startOrgName: "武汉东西湖网点",
    endOrgName: "广州白云网点",
    plannedQuantity: 25,
    plannedWeight: 1240,
    plannedVolume: 5.1,
    loadedQuantity: 25,
    loadedWeight: 1240,
    loadedVolume: 5.1,
    weightUtilization: 62,
    volumeUtilization: 51.5,
    loadingStatus: 2,
    sealNo: "",
    planDepartureTime: "2027-01-01T08:30:00",
    createTime: "2026-12-31 18:20:00",
    orders: demoLoadPlanOrders([
      { orderId: "100238", transportOrderId: "TO20261231001", cargo: "五金配件", qty: 12, weight: 620, volume: 2.4 },
      { orderId: "100241", transportOrderId: "TO20261231002", cargo: "包装纸箱", qty: 8, weight: 380, volume: 1.6 },
      { orderId: "100244", transportOrderId: "TO20261231003", cargo: "小家电", qty: 5, weight: 240, volume: 1.1 },
    ]),
  },
  {
    id: "LP20261231007",
    planNo: "LP20261231007",
    taskId: "T20261231112",
    status: 5,
    source: 1,
    transportLineName: "武汉→长沙",
    tripsName: "武汉→长沙 午班",
    licensePlate: "鄂A·F6620",
    truckTypeName: "4.2米厢车",
    driverName: "李强",
    startOrgName: "武汉江夏网点",
    endOrgName: "长沙雨花网点",
    plannedQuantity: 14,
    plannedWeight: 860,
    plannedVolume: 3.4,
    loadedQuantity: 14,
    loadedWeight: 900,
    loadedVolume: 3.4,
    weightUtilization: 45,
    volumeUtilization: 41,
    loadingStatus: 2,
    sealNo: "SEAL20261231B",
    planDepartureTime: "2026-12-31T13:00:00",
    createTime: "2026-12-31 10:05:00",
    orders: demoLoadPlanOrders([
      { orderId: "100212", transportOrderId: "TO20261231011", cargo: "服装辅料", qty: 9, weight: 400, volume: 1.9 },
      { orderId: "100215", transportOrderId: "TO20261231012", cargo: "办公耗材", qty: 5, weight: 500, volume: 1.5 },
    ]),
  },
];

/** 演示运维态：已确认的分摊结果（按方案ID存内存，刷新即重置） */
const demoFreightSaved: Record<string, Record<string, any>> = {};

/** 演示运维态：整车多点装卸的停靠序列（按方案ID存内存，刷新即重置） */
const demoStopsSaved: Record<string, Array<Record<string, any>>> = {};

/** 演示：按起止网点生成一装一卸（与 WORK 同口径：装点 seq1、卸点 seq2，全部订单挂点） */
function demoGenerateStops(plan: Record<string, any>): Array<Record<string, any>> {
  const orders = (plan.orders ?? []).filter((row: any) => row.orderId);
  const items = (action: number) =>
    orders.map((row: any) => ({
      orderId: row.orderId,
      transportOrderId: row.transportOrderId,
      cargoName: row.cargoName,
      action,
      actionText: action === 1 ? "装货" : "卸货",
      quantity: row.plannedQuantity,
      weight: row.plannedWeight,
      volume: row.plannedVolume,
    }));
  return [
    {
      id: `${plan.id}-S1`,
      seq: 1,
      stopType: 1,
      stopTypeText: "装货",
      orgId: plan.startOrgId,
      orgName: plan.startOrgName,
      planArriveTime: plan.planDepartureTime,
      status: 0,
      statusText: "待执行",
      items: items(1),
    },
    {
      id: `${plan.id}-S2`,
      seq: 2,
      stopType: 2,
      stopTypeText: "卸货",
      orgId: plan.endOrgId,
      orgName: plan.endOrgName,
      status: 0,
      statusText: "待执行",
      items: items(2),
    },
  ];
}

/** 演示：停靠序列视图组装（完成度、当前站、各站装卸量、已完成合计） */
function demoStopsView(plan: Record<string, any>, stops: Array<Record<string, any>>) {
  const rows: Array<Record<string, any>> = stops.map((stop) => {
    const items = stop.items ?? [];
    const loadRows = items.filter((item: any) => Number(item.action) === 1);
    const unloadRows = items.filter((item: any) => Number(item.action) === 2);
    const sum = (list: Array<any>, key: string) => list.reduce((acc, item) => acc + Number(item[key] ?? 0), 0);
    return {
      ...stop,
      itemCount: items.length,
      loadQuantity: sum(loadRows, "quantity"),
      loadWeight: sum(loadRows, "weight"),
      loadVolume: sum(loadRows, "volume"),
      unloadQuantity: sum(unloadRows, "quantity"),
    };
  });
  const done = rows.filter((stop) => Number(stop.status) === 2);
  const skipped = rows.filter((stop) => Number(stop.status) === 3);
  const current = rows.find((stop) => Number(stop.status) === 0 || Number(stop.status) === 1);
  return {
    planId: plan.id,
    planNo: plan.planNo,
    planStatus: plan.status,
    startOrgId: plan.startOrgId,
    endOrgId: plan.endOrgId,
    allowableLoad: plan.allowableLoad,
    allowableVolume: plan.allowableVolume,
    stops: rows,
    totalStops: rows.length,
    stopsEmpty: rows.length === 0,
    doneCount: done.length,
    skippedCount: skipped.length,
    pendingCount: rows.length - done.length - skipped.length,
    currentSeq: current?.seq ?? null,
    allFinished: rows.length > 0 && done.length + skipped.length === rows.length,
    loadedQuantity: done.reduce((acc, stop) => acc + Number(stop.loadQuantity ?? 0), 0),
    loadedWeight: done.reduce((acc, stop) => acc + Number(stop.loadWeight ?? 0), 0),
    loadedVolume: done.reduce((acc, stop) => acc + Number(stop.loadVolume ?? 0), 0),
    unloadedQuantity: done.reduce((acc, stop) => acc + Number(stop.unloadQuantity ?? 0), 0),
  };
}

/** 最大余数法拆分（与后端 CostAllocationCalculator 同口径：末单吸收尾差） */
function splitFreightCents(totalCents: number, ratios: number[]): number[] {
  const raw = ratios.map((r) => totalCents * r);
  const out = raw.map((v) => Math.floor(v));
  let left = totalCents - out.reduce((sum, v) => sum + v, 0);
  const byFraction = raw
    .map((v, i) => ({ i, frac: v - Math.floor(v) }))
    .sort((a, b) => b.frac - a.frac);
  for (const entry of byFraction) {
    if (left <= 0) break;
    out[entry.i] += 1;
    left -= 1;
  }
  let cursor = 0;
  while (left > 0 && out.length > 0) {
    out[cursor % out.length] += 1;
    cursor += 1;
    left -= 1;
  }
  return out;
}

/** 演示分摊：与 WORK 侧同口径（已装优先、计划回落，缺数据降级均摊） */
function demoAllocateFreight(plan: Record<string, any>, totalFreight: number, strategy: string) {
  const rows: Array<Record<string, any>> = (plan.orders ?? []).filter((row: any) => row.orderId);
  const metricOf = (row: any): number | null => {
    const pick = (loaded: unknown, planned: unknown) => {
      const l = Number(loaded ?? 0);
      if (l > 0) return l;
      const p = Number(planned ?? 0);
      return p > 0 ? p : 0;
    };
    if (strategy === "QUANTITY") return pick(row.loadedQuantity, row.plannedQuantity) || null;
    if (strategy === "VOLUME") return pick(row.loadedVolume, row.plannedVolume) || null;
    if (strategy === "WEIGHT") return pick(row.loadedWeight, row.plannedWeight) || null;
    return null;
  };
  const weights: Array<number | null> = rows.map(metricOf);
  const basisTotal = weights.reduce<number>((sum, w) => sum + (w ?? 0), 0);
  const degraded = strategy === "EQUAL" || weights.some((w) => w == null) || basisTotal <= 0;
  const effective = degraded ? "EQUAL" : strategy;
  const ratios = degraded
    ? rows.map(() => 1 / rows.length)
    : weights.map((w) => (w as number) / basisTotal);
  const cents = splitFreightCents(Math.round(totalFreight * 100), ratios);

  const items = rows.map((row: any, i: number) => ({
    orderId: row.orderId,
    transportOrderId: row.transportOrderId,
    basisValue: degraded ? null : weights[i],
    shareRatio: Math.round(ratios[i] * 1_000_000) / 1_000_000,
    shareAmount: cents[i] / 100,
    strategy: effective,
    degraded: degraded ? 1 : 0,
    degradeReason: degraded ? "权重数据缺失或全为 0，已降级均摊" : null,
  }));

  return {
    planId: plan.id,
    requestedStrategy: strategy,
    strategy: effective,
    degraded,
    degradeReason: degraded ? "权重数据缺失或全为 0，已降级均摊，可改按件数/重量/体积中已有数据的口径再试" : null,
    totalFreight,
    basisTotal: degraded ? null : basisTotal,
    orderCount: items.length,
    skipped: (plan.orders?.length ?? 0) - rows.length,
    allocatedSum: items.reduce((sum, item) => sum + item.shareAmount, 0),
    items,
  };
}

/** 新建订单：生成单号、补全地址名称、按地址判断同城/城际，然后落库 */
function createOrder(payload: any): any {
  const state = getState();
  state.seq = (state.seq ?? 0) + 1;
  const now = new Date();
  const names = areaNameMap();
  const area = (id: unknown) => ({
    id: String(id ?? ""),
    name: names[String(id ?? "")] ?? "演示地区",
  });
  const sameProvince =
    String(payload?.senderProvinceId ?? "").slice(0, 2) === String(payload?.receiverProvinceId ?? "").slice(0, 2);
  const distance = sameProvince ? 18.6 : 358.2;
  const paymentMethod = Number(payload?.paymentMethod) || 1;

  const order: any = {
    id: `XFTMS${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}${pad(state.seq, 3)}`,
    orderType: sameProvince ? 1 : 2,
    pickupType: Number(payload?.pickupType) || 2,
    createTime: fmt(now),
    memberId: String(1000 + state.seq),
    senderProvince: area(payload?.senderProvinceId),
    senderCity: area(payload?.senderCityId),
    senderCounty: area(payload?.senderCountyId),
    senderAddress: String(payload?.senderAddress ?? ""),
    senderName: String(payload?.senderName ?? ""),
    senderPhone: String(payload?.senderPhone ?? ""),
    receiverProvince: area(payload?.receiverProvinceId),
    receiverCity: area(payload?.receiverCityId),
    receiverCounty: area(payload?.receiverCountyId),
    receiverAddress: String(payload?.receiverAddress ?? ""),
    receiverName: String(payload?.receiverName ?? ""),
    receiverPhone: String(payload?.receiverPhone ?? ""),
    paymentMethod,
    paymentStatus: paymentMethod === 1 ? 2 : 1,
    amount: estimateAmount(payload, distance),
    distance,
    status: 1,
  };

  state.orders.unshift(order);
  commit();
  return orderDetail(order.id);
}

/** 更新订单：只覆盖真正传上来的字段，空值不参与，避免把已有数据抹掉 */
function updateOrder(id: string, patch: any): any {
  const state = getState();
  const index = state.orders.findIndex((o) => o.id === id);
  if (index >= 0) {
    const clean = Object.fromEntries(
      Object.entries(patch ?? {}).filter(([, value]) => value !== undefined && value !== null && value !== ""),
    );
    state.orders[index] = { ...state.orders[index], ...clean, id } as OrderRecord;
    commit();
    return orderDetail(id);
  }
  return orderDetail(id);
}

/** 订单列表：先按提交上来的条件过滤，再切片分页，翻页与总数才对得上 */
function queryOrders(config: any) {
  const q = bodyOf(config);
  let rows = getState().orders.slice();
  const eq = (field: keyof OrderRecord, value: unknown) => {
    if (value === undefined || value === null || value === "") return;
    rows = rows.filter((row) => Number(row[field]) === Number(value));
  };
  const like = (field: keyof OrderRecord, value: unknown) => {
    if (!value) return;
    const needle = String(value);
    rows = rows.filter((row) => String(row[field] ?? "").includes(needle));
  };
  eq("status", q.status);
  eq("orderType", q.orderType);
  eq("pickupType", q.pickupType);
  like("id", q.id);
  like("senderName", q.senderName);
  like("receiverName", q.receiverName);
  like("memberId", q.memberId);
  if (q.startTime) rows = rows.filter((row) => String(row.createTime ?? "") >= String(q.startTime));
  if (q.endTime) rows = rows.filter((row) => String(row.createTime ?? "") <= String(q.endTime));

  const page = Number(q.page ?? 1) || 1;
  const pageSize = Number(q.pageSize ?? 10) || 10;
  const start = (page - 1) * pageSize;
  return {
    items: rows.slice(start, start + pageSize),
    counts: rows.length,
    page,
    pagesize: pageSize,
    pages: Math.max(1, Math.ceil(rows.length / pageSize)),
  };
}

/** 工作台总览 */
const OVERVIEW = {
  todayOrderCount: 26,
  onTruckCount: 14,
  pendingCount: 9,
  inTransitCount: 8,
  completedCount: 118,
  todayCompletedCount: 21,
  todayTaskCount: 17,
  taskStatusCounts: [
    { name: "待执行", value: 6 },
    { name: "执行中", value: 9 },
    { name: "已完成", value: 42 },
    { name: "已取消", value: 2 },
    { name: "异常", value: 1 },
  ],
};

/** 近 7 日趋势 */
function trend(): Array<{ date: string; orderCount: number; completedCount: number }> {
  const values = [
    [18, 15],
    [22, 19],
    [16, 14],
    [27, 21],
    [31, 24],
    [24, 20],
    [26, 21],
  ];
  return values.map(([orderCount, completedCount], index) => ({
    date: fmt(dayOffset(index - 6), false),
    orderCount,
    completedCount,
  }));
}

/** 待处理运单 */
const TODO = [
  {
    id: "XFTMS20261130003",
    orderNo: "XFTMS20261130003",
    senderName: "武汉云途电商仓",
    status: 6,
    statusText: "运输中",
    createTime: fmt(new Date(TODAY.getTime() - 96 * 60 * 1000)),
  },
  {
    id: "XFTMS20261130004",
    orderNo: "XFTMS20261130004",
    senderName: "武汉中科精密",
    status: 8,
    statusText: "待派送",
    createTime: fmt(new Date(TODAY.getTime() - 140 * 60 * 1000)),
  },
  {
    id: "XFTMS20261130006",
    orderNo: "XFTMS20261130006",
    senderName: "汉正街服饰批发",
    status: 9,
    statusText: "派送中",
    createTime: fmt(new Date(TODAY.getTime() - 260 * 60 * 1000)),
  },
  {
    id: "XFTMS20261130008",
    orderNo: "XFTMS20261130008",
    senderName: "武汉光谷电子",
    status: 5,
    statusText: "待装车",
    createTime: fmt(new Date(TODAY.getTime() - 380 * 60 * 1000)),
  },
  {
    id: "XFTMS20261130010",
    orderNo: "XFTMS20261130010",
    senderName: "武汉智联设备",
    status: 2,
    statusText: "已取件",
    createTime: fmt(new Date(TODAY.getTime() - 520 * 60 * 1000)),
  },
  {
    id: "XFTMS20261130012",
    orderNo: "XFTMS20261130012",
    senderName: "青山重工机械",
    status: 6,
    statusText: "运输中",
    createTime: fmt(new Date(TODAY.getTime() - 610 * 60 * 1000)),
  },
  {
    id: "XFTMS20261130015",
    orderNo: "XFTMS20261130015",
    senderName: "汉口北食品城",
    status: 8,
    statusText: "待派送",
    createTime: fmt(new Date(TODAY.getTime() - 720 * 60 * 1000)),
  },
  {
    id: "XFTMS20261130018",
    orderNo: "XFTMS20261130018",
    senderName: "光谷软件园",
    status: 9,
    statusText: "派送中",
    createTime: fmt(new Date(TODAY.getTime() - 830 * 60 * 1000)),
  },
  {
    id: "XFTMS20261130021",
    orderNo: "XFTMS20261130021",
    senderName: "襄阳汽车零部件",
    status: 5,
    statusText: "待装车",
    createTime: fmt(new Date(TODAY.getTime() - 940 * 60 * 1000)),
  },
];

/** 大屏地图：机构网点规格 [名称, 经度, 纬度, 机构类型, 上级名称]；类型 1 集团 / 2 分拨 / 3 网点 / 4 末端 */
const ORG_SPEC: [string, number, number, number, string][] = [
  ["心飞物流集团", 114.3053, 30.5931, 1, ""],
  ["长沙分拨中心", 113.0307, 28.2282, 2, "心飞物流集团"],
  ["郑州分拨中心", 113.6654, 34.7469, 2, "心飞物流集团"],
  ["南昌分拨中心", 115.8921, 28.6761, 2, "心飞物流集团"],
  ["南京分拨中心", 118.7969, 32.0603, 2, "心飞物流集团"],
  ["成都分拨中心", 104.0665, 30.5728, 2, "心飞物流集团"],
  ["广州分拨中心", 113.2644, 23.1291, 2, "心飞物流集团"],
  ["西安分拨中心", 108.9398, 34.3416, 2, "心飞物流集团"],
  ["合肥分拨中心", 117.2828, 31.8604, 2, "心飞物流集团"],
  ["襄阳网点", 112.1441, 32.0424, 3, "心飞物流集团"],
  ["宜昌网点", 111.2865, 30.6919, 3, "心飞物流集团"],
  ["上海网点", 121.4737, 31.2304, 3, "南京分拨中心"],
  ["杭州网点", 120.1551, 30.2741, 3, "南京分拨中心"],
  ["深圳网点", 114.0579, 22.5431, 3, "广州分拨中心"],
  ["北京网点", 116.4074, 39.9042, 3, "郑州分拨中心"],
  ["天津网点", 117.201, 39.0842, 3, "北京网点"],
  ["十堰网点", 110.7879, 32.6469, 4, "襄阳网点"],
  ["荆州网点", 112.2384, 30.3269, 4, "宜昌网点"],
  ["九江网点", 115.9928, 29.712, 4, "南昌分拨中心"],
  ["岳阳网点", 113.1291, 29.3571, 4, "长沙分拨中心"],
  ["洛阳网点", 112.454, 34.6197, 4, "郑州分拨中心"],
  ["绵阳网点", 104.6796, 31.4675, 4, "成都分拨中心"],
  ["黄石网点", 115.0389, 30.1997, 4, "武汉总部"],
  ["孝感网点", 113.9268, 30.9245, 4, "武汉总部"],
  ["信阳网点", 114.0913, 32.147, 4, "郑州分拨中心"],
  ["东莞网点", 113.7518, 23.0207, 4, "广州分拨中心"],
];

/** 城市坐标表（轨迹生成的终点、签收网点用） */
const CITY_COORD: Record<string, [number, number]> = Object.fromEntries(
  ORG_SPEC.filter((item) => !item[0].startsWith("武汉")).map((item) => [
    item[0].replace(/(分拨中心|网点|总部)$/, ""),
    [item[1], item[2]],
  ]),
);
CITY_COORD["武汉"] = [114.3053, 30.5931];

/** 网点树：按上级名称挂父子，大屏用扁平化后的 parent 坐标画机构流向线 */
function buildOrgTree() {
  const nodes = ORG_SPEC.map(([name, longitude, latitude, orgType], i) => ({
    id: 1000 + i,
    name,
    orgType,
    longitude,
    latitude,
    status: 1,
    children: [] as unknown[],
  }));
  const byName = new Map(nodes.map((n) => [n.name, n]));
  ORG_SPEC.forEach(([name, , , , parentName]) => {
    if (parentName && byName.has(parentName)) {
      (byName.get(parentName)!.children as typeof nodes).push(byName.get(name)!);
    }
  });
  return [byName.get("心飞物流集团")!];
}

/** 大屏：在途车辆最新定位 [businessId, 车牌, 车队, 任务号, 经度, 纬度, 司机, 终点城市] */
const TRACE_SPEC: [string, string, string, string, number, number, string, string][] = [
  ["TRK1004", "鄂A·D5518", "成都专线", "TT20261204005", 108.624, 30.918, "陈军", "成都"],
  ["TRK1005", "鄂A·D6620", "华南专线", "TT20261204006", 112.948, 25.817, "赵明", "广州"],
  ["TRK1009", "鄂A·DA013", "华北专线", "TT20261204010", 115.517, 36.624, "孙亮", "北京"],
  ["TRK1008", "鄂A·D9902", "华东专线", "TT20261204009", 119.421, 31.517, "郑凯", "上海"],
  ["TRK1006", "鄂A·D7734", "西北专线", "TT20261204007", 110.421, 33.052, "周涛", "西安"],
  ["TRK1014", "鄂A·DF571", "西南专线", "TT20261204015", 105.802, 27.186, "邓辉", "昆明"],
  ["TRK1015", "鄂A·DG683", "西南专线", "TT20261204016", 109.502, 27.315, "唐磊", "贵阳"],
  ["TRK1016", "鄂A·DH795", "西北专线", "TT20261204017", 108.204, 34.104, "白俊", "兰州"],
  ["TRK1017", "鄂A·DJ807", "华北专线", "TT20261204018", 114.802, 38.004, "郭鹏", "石家庄"],
  ["TRK1018", "鄂A·DK919", "华北专线", "TT20261204019", 112.604, 35.619, "任涛", "太原"],
  ["TRK1019", "鄂A·DL031", "东北专线", "TT20261204020", 118.906, 40.512, "冯亮", "沈阳"],
  ["TRK1020", "鄂A·DM143", "重庆专线", "TT20261204021", 107.204, 30.204, "蒋勇", "重庆"],
  ["TRK1021", "鄂A·DN255", "华南专线", "TT20261204022", 114.302, 23.204, "韩雪", "深圳"],
  ["TRK1022", "鄂A·DP367", "华东专线", "TT20261204023", 119.904, 30.304, "杨帆", "杭州"],
  ["TRK1000", "鄂A·D1886", "心飞干线一队", "TT20261204001", 114.021, 29.512, "张伟", "长沙"],
  ["TRK1001", "鄂A·D2567", "心飞干线一队", "TT20261204002", 114.183, 32.061, "李强", "郑州"],
  ["TRK1002", "鄂A·D3390", "心飞干线二队", "TT20261204003", 115.352, 29.418, "王磊", "南昌"],
  ["TRK1003", "鄂A·D4471", "心飞干线二队", "TT20261204004", 117.052, 31.284, "刘洋", "南京"],
  ["TRK1007", "鄂A·D8849", "心飞干线三队", "TT20261204008", 116.418, 31.521, "吴刚", "合肥"],
  ["TRK1010", "鄂A·DB126", "武汉同城组", "TT20261204011", 114.318, 30.617, "黄勇", "武汉"],
  ["TRK1011", "鄂A·DC238", "鄂西北专线", "TT20261204012", 112.581, 31.622, "马超", "襄阳"],
  ["TRK1012", "鄂A·DD347", "鄂西南专线", "TT20261204013", 111.854, 30.723, "徐斌", "宜昌"],
  ["TRK1013", "鄂A·DE459", "湘北专线", "TT20261204014", 113.118, 29.362, "罗健", "岳阳"],
];

/** BD09 相对 WGS84 在国内的近似偏移（度）：真实后端用标准算法转换，演示站只需量级一致 */
const BD09_LNG_OFFSET = 0.0065;
const BD09_LAT_OFFSET = 0.006;

/** 在途车辆最新定位（每个 businessId 一条，车牌/司机/上报时间齐全） */
function latestLocations() {
  return TRACE_SPEC.map(([businessId, licensePlate, team, transportTaskId, lng, lat, driver], i) => {
    const reportedAt = new Date(TODAY.getTime() - (2 + i * 2.5) * 60 * 1000);
    return {
      id: `LOC${1001 + i}`,
      businessId,
      name: driver,
      licensePlate,
      team,
      transportTaskId,
      longitude: lng.toFixed(5),
      latitude: lat.toFixed(5),
      coordSystem: 1,
      source: i % 3 === 0 ? "JT808" : "NETTY_TCP",
      speed: 42 + ((i * 7) % 46),
      reportTime: fmt(reportedAt),
      createTime: fmt(reportedAt),
      // 真实后端按 coordSystem 转好百度坐标下发（BD09 相对 WGS84 在国内约 +0.0065/+0.006）；
      // 演示站按同一偏移近似给出，否则监控页按 bd09 过滤后会整页「暂无车辆位置数据」
      bd09Lng: (lng + BD09_LNG_OFFSET).toFixed(5),
      bd09Lat: (lat + BD09_LAT_OFFSET).toFixed(5),
    };
  });
}

/**
 * 单辆车历史轨迹：从武汉总部沿直线插值到该车当前位置，中途加轻微摆动模拟国道绕行。
 * 96 个点、3 分钟一点，回放约 5 小时车程，和真实干线节奏一致。
 */
function buildTraceReplay(businessId: string) {
  const vehicle = TRACE_SPEC.find((item) => item[0] === businessId) ?? TRACE_SPEC[0];
  const [, licensePlate, team, transportTaskId, curLng, curLat, driver, dest] = vehicle;
  const end: [number, number] = dest === "武汉" ? [114.318, 30.617] : (CITY_COORD[dest] ?? [curLng, curLat]) as [number, number];
  const start: [number, number] = [114.3053, 30.5931];
  const target: [number, number] = end[0] === start[0] && end[1] === start[1] ? [curLng, curLat] : end;
  const steps = 96;
  return Array.from({ length: steps + 1 }, (_, i) => {
    const r = i / steps;
    // 二次贝塞尔侧偏，加上逐点抖动，让轨迹像贴着国道高速走而不是一条死直线
    const bend = Math.sin(r * Math.PI) * 0.55;
    const wobble = Math.sin(r * Math.PI * 5.5) * 0.035 * Math.sin(r * Math.PI);
    const lng = start[0] + (target[0] - start[0]) * r + bend * (target[1] - start[1]) * 0.16 + wobble;
    const lat = start[1] + (target[1] - start[1]) * r - bend * (target[0] - start[0]) * 0.1 + wobble * 0.8;
    const at = new Date(TODAY.getTime() - (steps - i) * 3 * 60 * 1000);
    return {
      id: `RP${businessId}-${i}`,
      businessId,
      name: driver,
      licensePlate,
      team,
      transportTaskId,
      longitude: lng.toFixed(5),
      latitude: lat.toFixed(5),
      coordSystem: 1,
      speed: Math.max(18, Math.round(62 + Math.sin(r * 8) * 18)),
      reportTime: fmt(at),
      createTime: fmt(at),
      bd09Lng: (lng + BD09_LNG_OFFSET).toFixed(5),
      bd09Lat: (lat + BD09_LAT_OFFSET).toFixed(5),
    };
  });
}

/** 大屏：近 8 小时 GPS + 人工上报告警，按时间倒序，未处理的置顶 */
const ALARM_SPEC: [number, number, string, string, number][] = [
  [1, 0, "鄂A·D2567", "车辆超速：时速 96km/h，限速 80km/h", 8],
  [3, 0, "鄂A·D5518", "偏离规划线路 12km，已推送司机改线", 16],
  [4, 0, "鄂A·D9902", "GPS 信号中断 18 分钟，判定车辆离线", 27],
  [2, 0, "鄂A·D3390", "长时间停留 45 分钟（九江服务区）", 41],
  [1, 1, "鄂A·D1886", "车辆超速：时速 89km/h，限速 80km/h", 56],
  [15, 1, "TT20261204005", "成都专线预计延误 40 分钟，已通知收货方", 68],
  [3, 1, "鄂A·D7734", "偏离规划线路 8km，已推送司机改线", 79],
  [10, 1, "TT20261204006", "货物外包装破损，现场拍照留证", 92],
  [2, 1, "鄂A·DA013", "长时间停留 38 分钟（邯郸服务区）", 105],
  [12, 1, "TT20261204009", "收货地址门牌有误，调度已回电确认", 118],
  [1, 1, "鄂A·D4471", "车辆超速：时速 92km/h，限速 80km/h", 132],
  [4, 1, "鄂A·DC238", "GPS 信号中断 9 分钟，已恢复", 146],
  [13, 1, "鄂A·DE459", "车辆故障：右后轮胎压异常，已联系就近维修", 160],
  [2, 1, "鄂A·DB126", "长时间停留 26 分钟（汉口北装卸区）", 175],
  [11, 1, "TT20261204014", "客户拒收 2 箱，原因「外箱磕碰」，已转退货流程", 190],
  [3, 1, "鄂A·D6620", "偏离规划线路 15km，已推送司机改线", 205],
  [1, 1, "鄂A·D8849", "车辆超速：时速 87km/h，限速 80km/h", 221],
  [14, 1, "TT20261204003", "货物损失：1 件家电破损，保险已报案", 238],
  [4, 1, "鄂A·D7734", "GPS 信号中断 6 分钟，已恢复", 254],
  [2, 1, "鄂A·D1886", "长时间停留 32 分钟（岳阳服务区）", 271],
];

/** 告警列表（结构对齐 netty 告警分页，时间以今天为基准往前推） */
function buildAlarms() {
  return ALARM_SPEC.map(([alarmType, status, truckId, alarmContent, minutesAgo], i) => {
    const at = new Date(TODAY.getTime() - minutesAgo * 60 * 1000);
    const vehicle = TRACE_SPEC.find((item) => item[1] === truckId);
    return {
      id: `AL20261204${String(i + 1).padStart(3, "0")}`,
      alarmType,
      status,
      truckId,
      transportTaskId: vehicle?.[3] ?? alarmContent.match(/TT\d+/)?.[0] ?? "",
      driverId: vehicle ? `DRV${vehicle[0].slice(3)}` : "",
      alarmContent,
      alarmTime: fmt(at),
      createTime: fmt(at),
      longitude: vehicle ? String(vehicle[4]) : "114.30",
      latitude: vehicle ? String(vehicle[5]) : "30.59",
    };
  });
}

/** 运营大屏汇总 */
const BIGSCREEN = {
  todayOrderCount: 26,
  todayTransportOrderCount: 24,
  // 与任务五态合计（14+22+26+4+3=69）保持一致，KPI 和面板不能互相打脸
  todayTaskCount: 69,
  activeTruckCount: 23,
  pendingTruckCount: 6,
  idleTruckCount: 5,
  totalTruckCount: 34,
  taskStatusCounts: [
    { name: "待执行", value: 14 },
    { name: "执行中", value: 22 },
    { name: "已完成", value: 26 },
    { name: "已取消", value: 4 },
    { name: "异常", value: 3 },
  ],
  lineVolumes: [
    { name: "武汉 → 长沙", taskCount: 42 },
    { name: "武汉 → 郑州", taskCount: 36 },
    { name: "武汉 → 南昌", taskCount: 31 },
    { name: "武汉 → 南京", taskCount: 28 },
    { name: "武汉 → 成都", taskCount: 24 },
    { name: "武汉 → 广州", taskCount: 21 },
    { name: "武汉 → 西安", taskCount: 17 },
    { name: "武汉 → 合肥", taskCount: 14 },
  ],
  onTimeRate: 96.4,
};

/** 登录返回值（前端只取 token，其余字段用于日志可读） */
const LOGIN_RESULT = {
  token: "demo-session-token",
  userId: "1",
  account: "admin",
  name: "演示管理员",
  avatar: "",
  orgId: 1,
  tenantId: 1,
  permissionsList: ["*"],
};

/** 当前用户信息：roles 命中 ADMIN 即全量权限，所有按钮与页面都可见 */
const ME = {
  userId: "1",
  username: "admin",
  nickname: "演示管理员",
  avatar: "",
  roles: ["ADMIN"],
  perms: ["*"],
  canSwitchTenant: false,
};

/** 演示菜单树：由 routes.json 生成 sys_menu 结构（目录 C / 菜单 M / 按钮 B），菜单页与角色授权页共用 */
function buildMenuTree(): any[] {
  let seq = 0;
  const nextId = () => `M${++seq}`;
  const build = (nodes: any[], parentId: string): any[] =>
    nodes.map((n: any, idx: number) => {
      const children = (n?.children ?? []) as any[];
      const mod = String(n?.path ?? "").replace(/^\//, "").split("/")[0] || "system";
      const node: any = {
        id: nextId(),
        parentId,
        name: n?.meta?.title ?? n?.name ?? "菜单",
        type: children.length > 0 ? "C" : "M",
        routePath: n?.path ?? "",
        path: n?.path ?? "",
        component: n?.component ?? "",
        perm: children.length > 0 ? "" : `${mod}:list`,
        icon: n?.meta?.icon ?? "",
        sort: idx + 1,
        visible: 1,
        children: [] as any[],
      };
      node.children = children.length
        ? build(children, node.id)
        : [
            { id: nextId(), parentId: node.id, name: "查询", type: "B", perm: `${mod}:view`, sort: 1, visible: 1, children: [] },
            { id: nextId(), parentId: node.id, name: "编辑", type: "B", perm: `${mod}:edit`, sort: 2, visible: 1, children: [] },
          ];
      return node;
    });
  return build(routes as any, "0");
}

/** 字典项池：按真实枚举值给出词条（编码统一小写，与页面 overlayDict 入参一致）
 *  只给词条不给 tagType，配色仍由页面的状态语义常量决定。 */
const DICT_ITEMS: Record<string, Array<[string, string]>> = {
  order_status: [
    ["1", "待取件"], ["2", "已取件"], ["3", "网点自寄"], ["4", "网点入库"],
    ["5", "待装车"], ["6", "运输中"], ["7", "网点出库"], ["8", "待派送"],
    ["9", "派送中"], ["10", "已签收"], ["11", "拒收"], ["12", "已取消"],
  ],
  transport_order_status: [
    ["1", "新建"], ["2", "已装车"], ["3", "到达"], ["4", "到达终端网点"], ["5", "已签收"], ["6", "拒收"],
  ],
  pay_method: [["1", "预结"], ["2", "到付"], ["3", "月结"]],
  transport_type: [["1", "同城"], ["2", "城际"]],
  alarm_type: [["1", "超速"], ["2", "长时间停留"], ["3", "偏离线路"], ["4", "温度异常"]],
  fee_type: [["1", "基础运费"], ["2", "装卸费"], ["3", "冷链附加费"], ["4", "上楼费"]],
  truck_status: [["1", "空闲"], ["2", "运输中"], ["3", "维修中"], ["4", "停用"]],
  bill_type: [["1", "运费账单"], ["2", "结算单"], ["3", "发票"]],
  settle_status: [["1", "待结算"], ["2", "已结算"], ["3", "已核销"]],
};

function dictItems(code: string) {
  const entry = DICT_ITEMS[String(code ?? "").toLowerCase()];
  // 未知编码返回空列表，让页面回落到代码里的枚举文案，不再编造「常规/加急」这类时效词
  if (!entry) return [];
  return entry.map(([value, label], i) => ({
    id: `${code}-${value}`,
    label,
    value,
    sort: i + 1,
    status: 1,
  }));
}

/** 通用分页空壳：同时给出 items/records/list 三套字段，适配各页面取法 */
function emptyPage(config: any) {
  const page = Number(config?.params?.page ?? 1) || 1;
  const size = Number(config?.params?.pageSize ?? 10) || 10;
  return {
    items: [],
    counts: 0,
    page,
    pagesize: size,
    pages: 0,
    records: [],
    total: 0,
    list: [],
    totalCount: 0,
    rows: [],
  };
}

/**
 * 客服工单专用样例：状态机 1-6、来源/优先级/类型均为前端枚举映射，
 * 通用生成器会把 statusName/source 等填成非枚举值导致标签显示原始值，这里手工保证可渲染。
 */
const complaintRows: Record<string, unknown>[] = [
  {
    id: "9101",
    orderNo: "TS20261221001",
    orderId: "100238",
    memberId: "M100238",
    title: "快件在武汉转运中心滞留三天没有物流更新",
    description: "客户反馈快件 12 月 21 日到达武汉转运中心后一直未发出，内件为生鲜，担心变质，要求尽快派送并说明原因。",
    type: "DELAY",
    reasonType: "DELAY",
    source: 1,
    priority: 1,
    status: 1,
    complaintScene: "TRUNK_LINE",
    escalationLevel: 1,
    slaBreached: 1,
    createBy: "客户 13800006621",
    createTime: "2026-12-21 08:32:15",
    slaDeadline: "2026-12-21 12:32:15",
    deadline: "2026-12-22 18:00:00",
  },
  {
    id: "9102",
    orderNo: "TS20261226002",
    orderId: "100241",
    memberId: "M100241",
    title: "到付运费与下单报价不一致，被多收 36 元",
    description: "客户下单时系统预估到付 58 元，派送员实际收取 94 元，要求核对计费重量与增值服务费并退还差价。",
    type: "OVERCHARGE",
    reasonType: "OVERCHARGE",
    source: 3,
    priority: 2,
    status: 1,
    complaintScene: "DEFAULT",
    escalationLevel: 0,
    createBy: "后台客服 周敏",
    createTime: "2026-12-26 09:05:42",
    slaDeadline: "2026-12-26 11:05:42",
    deadline: "2026-12-27 18:00:00",
  },
  {
    id: "9103",
    orderNo: "TS20261222003",
    orderId: "100217",
    memberId: "M100217",
    title: "签收时发现外包装破损、内件受潮",
    description: "纸箱底部浸水变形，内装两箱坚果外包装受潮，客户当场拍照并拒收其中一箱，要求理赔。",
    type: "DAMAGE",
    reasonType: "DAMAGE",
    source: 2,
    priority: 2,
    status: 2,
    complaintScene: "VILLAGE_OUTLET",
    escalationLevel: 0,
    slaBreached: 1,
    handlerId: "周敏",
    createBy: "快递员 李建国",
    createTime: "2026-12-22 10:18:00",
    updateBy: "周敏",
    updateTime: "2026-12-22 11:02:20",
    slaDeadline: "2026-12-22 11:18:00",
    deadline: "2026-12-24 18:00:00",
  },
  {
    id: "9104",
    orderNo: "TS20261225004",
    orderId: "100220",
    memberId: "M100220",
    title: "物流显示已签收，但本人并未收到快件",
    description: "轨迹显示 12 月 25 日下午签收，客户本人在外地，家人也未取件，要求核实签收网点与签收人。",
    type: "INFO_MISMATCH",
    reasonType: "INFO_MISMATCH",
    source: 1,
    priority: 3,
    status: 2,
    complaintScene: "DEFAULT",
    escalationLevel: 0,
    handlerId: "李伟",
    createBy: "客户 15900000817",
    createTime: "2026-12-25 16:40:11",
    updateBy: "李伟",
    updateTime: "2026-12-25 17:05:53",
    slaDeadline: "2026-12-25 18:40:11",
    deadline: "2026-12-27 20:00:00",
  },
  {
    id: "9105",
    orderNo: "TS20261220005",
    orderId: "100198",
    memberId: "M100198",
    title: "价值 2800 元的快件遗失，索赔处理缓慢",
    description: "快件为电子配件，保价 3000 元，干线转运后下落不明，客户多次催促未定责，要求尽快赔付。",
    type: "LOSS",
    reasonType: "LOSS",
    source: 1,
    priority: 1,
    status: 3,
    complaintScene: "TRUNK_LINE",
    escalationLevel: 2,
    slaBreached: 1,
    handlerId: "周敏",
    faultDirection: "CARRIER",
    faultDetail: "武汉至广州干线交接封签完好但件数短少 1 件，称重记录与分拣记录不一致，定责承运商武汉干线。",
    createBy: "客户 18600003345",
    createTime: "2026-12-20 09:12:33",
    updateBy: "周敏",
    updateTime: "2026-12-24 15:20:00",
    slaDeadline: "2026-12-20 13:12:33",
    deadline: "2026-12-23 18:00:00",
  },
  {
    id: "9106",
    orderNo: "TS20261221006",
    orderId: "100176",
    memberId: "M100176",
    title: "易碎品运输破损，客户要求按保价赔偿",
    description: "六瓶红酒运输途中破损两瓶，网点已现场拍照留证，客户提供购买凭证与保价单号。",
    type: "DAMAGE",
    reasonType: "DAMAGE",
    source: 3,
    priority: 2,
    status: 4,
    complaintScene: "DEFAULT",
    escalationLevel: 0,
    slaBreached: 1,
    handlerId: "陈立",
    faultDirection: "STATION",
    faultDetail: "网点揽收时未按易碎品规范加固包装，定责揽收网点黄冈营业部。",
    handleResult: "已按保价与破损比例赔付 650 元，客户确认到账并认可处理结果，待关单归档。",
    exceptionClaimId: "SP20261225009",
    claimId: "SP20261225009",
    resolveTime: "2026-12-25 17:26:00",
    closeTime: "2026-12-25 17:26:00",
    createBy: "后台客服 陈立",
    createTime: "2026-12-21 11:30:00",
    updateBy: "陈立",
    updateTime: "2026-12-25 17:26:00",
    slaDeadline: "2026-12-21 13:30:00",
    deadline: "2026-12-24 18:00:00",
  },
  {
    id: "9107",
    orderNo: "TS20261219007",
    orderId: "",
    memberId: "M100155",
    title: "建议城区增加夜间配送时段",
    description: "客户上班族白天不便收件，建议开通 18:00-21:00 夜间配送时段，愿意为此支付少量增值服务费。",
    type: "OTHER",
    reasonType: "OTHER",
    source: 1,
    priority: 3,
    status: 5,
    complaintScene: "VALUE_ADDED",
    escalationLevel: 0,
    handlerId: "李伟",
    closeRemark: "已纳入下月城区配送时段优化评估，电话回访客户无异议，工单关闭。",
    resolveTime: "2026-12-21 10:15:00",
    closeTime: "2026-12-21 10:15:00",
    createBy: "客户 13500007790",
    createTime: "2026-12-19 19:02:00",
    updateBy: "李伟",
    updateTime: "2026-12-21 10:15:00",
    slaDeadline: "2026-12-20 03:02:00",
    deadline: "2026-12-21 18:00:00",
  },
  {
    id: "9108",
    orderNo: "TS20261218008",
    orderId: "100140",
    memberId: "M100140",
    title: "投诉快递员未送货上门",
    description: "客户认为快递员未经同意将快件放置代收点，要求送货上门并致歉。",
    type: "ATTITUDE",
    reasonType: "ATTITUDE",
    source: 2,
    priority: 2,
    status: 6,
    complaintScene: "VILLAGE_OUTLET",
    escalationLevel: 0,
    handlerId: "周敏",
    rejectReason: "经核实该地址超出派送范围，快递员已电话征得客户同意后放置合作代收点，通话记录与代收凭证齐全，投诉不成立，予以驳回。",
    createBy: "快递员 李建国",
    createTime: "2026-12-18 15:22:00",
    updateBy: "周敏",
    updateTime: "2026-12-20 16:40:00",
    slaDeadline: "2026-12-18 16:22:00",
    deadline: "2026-12-20 18:00:00",
  },
];

/** 客服工单分页：支持搜索栏的状态/来源/类型/责任方/超期/订单ID 条件，静态数据内存过滤 */
function queryComplaints(config: any) {
  const p = config?.params ?? {};
  let rows = complaintRows.slice();
  if (p.status !== undefined && p.status !== null && p.status !== "") {
    rows = rows.filter((r) => Number(r.status) === Number(p.status));
  }
  if (p.source !== undefined && p.source !== null && p.source !== "") {
    rows = rows.filter((r) => Number(r.source) === Number(p.source));
  }
  if (p.type) {
    rows = rows.filter((r) => r.type === p.type || r.reasonType === p.type);
  }
  if (p.responsibleParty) {
    rows = rows.filter((r) => r.faultDirection === p.responsibleParty);
  }
  if (p.orderId !== undefined && p.orderId !== null && String(p.orderId).trim() !== "") {
    const kw = String(p.orderId).trim();
    rows = rows.filter((r) => String(r.orderId ?? "").includes(kw) || String(r.orderNo ?? "").includes(kw));
  }
  if (p.overdue === true || p.overdue === "true") {
    const now = Date.now();
    rows = rows.filter(
      (r) =>
        [1, 2, 3, 4].includes(Number(r.status)) &&
        !!r.deadline &&
        new Date(String(r.deadline)).getTime() < now
    );
  }
  return pageShell(rows, config);
}

/** 报价单专用样例：状态 1 草稿 / 2 已转协议 / 3 已作废，计价方式对齐 PriceType 1按票 2按吨 3按方 */
const quotationRows: Record<string, unknown>[] = [
  {
    id: "9201",
    quotationNo: "BJ20261201001",
    memberId: "M100238",
    memberName: "武汉鑫茂商贸有限公司",
    priceType: 1,
    weightMin: null,
    weightMax: null,
    price: 128.0,
    discount: 1,
    effectiveFrom: "2026-12-01",
    effectiveTo: "2026-12-31",
    totalAmount: 128.0,
    status: 1,
    remark: "武汉城区至黄冈干线，按票计价，含基础装卸。",
    createTime: "2026-12-01 10:20:00",
    items: [
      { id: "q1", itemName: "基础运费", feeType: 1, amount: 118.0, sortNo: 1 },
      { id: "q2", itemName: "保价费", feeType: 2, amount: 10.0, sortNo: 2 },
    ],
  },
  {
    id: "9202",
    quotationNo: "BJ20261215002",
    memberId: "M100241",
    memberName: "黄冈惠农合作社",
    priceType: 2,
    weightMin: 1,
    weightMax: 3,
    price: 85.5,
    discount: 0.95,
    effectiveFrom: "2026-12-15",
    effectiveTo: "2027-01-20",
    totalAmount: 256.5,
    status: 1,
    remark: "农产品整车按吨计价，1-3 吨区间，长期合作可再议。",
    createTime: "2026-12-15 14:05:00",
    items: [
      { id: "q3", itemName: "基础运费（3 吨）", feeType: 1, amount: 243.0, sortNo: 1 },
      { id: "q4", itemName: "上楼搬运", feeType: 3, amount: 13.5, sortNo: 2 },
    ],
  },
  {
    id: "9203",
    quotationNo: "BJ20261220003",
    memberId: "M100198",
    memberName: "鄂州迅捷电子科技有限公司",
    priceType: 1,
    weightMin: null,
    weightMax: null,
    price: 260.0,
    discount: 1,
    effectiveFrom: "2026-12-20",
    effectiveTo: "2027-03-31",
    totalAmount: 260.0,
    status: 1,
    remark: "电子配件易碎品，含防震包装与保价。",
    createTime: "2026-12-20 09:40:00",
    items: [{ id: "q5", itemName: "基础运费", feeType: 1, amount: 260.0, sortNo: 1 }],
  },
  {
    id: "9204",
    quotationNo: "BJ20261222004",
    memberId: "M100220",
    memberName: "黄石顺达汽配经营部",
    priceType: 3,
    weightMin: null,
    weightMax: null,
    price: 48.0,
    discount: 1,
    effectiveFrom: "2026-12-22",
    effectiveTo: null,
    totalAmount: 48.0,
    status: 1,
    remark: "汽配轻泡货按方计价，长期有效，到期前 30 天复核。",
    createTime: "2026-12-22 16:12:00",
    items: [{ id: "q6", itemName: "基础运费（每方）", feeType: 1, amount: 48.0, sortNo: 1 }],
  },
  {
    id: "9205",
    quotationNo: "BJ20261120005",
    memberId: "M100176",
    memberName: "孝感佳美食品有限公司",
    priceType: 2,
    weightMin: 3,
    weightMax: 10,
    price: 92.0,
    discount: 1,
    effectiveFrom: "2026-11-20",
    effectiveTo: "2027-11-19",
    totalAmount: 920.0,
    status: 2,
    agreementId: 5001,
    remark: "已转年度价格协议，下单优先命中协议价。",
    createTime: "2026-11-20 11:00:00",
    items: [{ id: "q7", itemName: "基础运费（10 吨）", feeType: 1, amount: 920.0, sortNo: 1 }],
  },
  {
    id: "9206",
    quotationNo: "BJ20261128006",
    memberId: "M100155",
    memberName: "咸宁山泉饮品有限公司",
    priceType: 1,
    weightMin: null,
    weightMax: null,
    price: 150.0,
    discount: 0.9,
    effectiveFrom: "2026-11-28",
    effectiveTo: "2027-05-31",
    totalAmount: 150.0,
    status: 2,
    agreementId: 5002,
    remark: "饮品固定班次，已转半年协议价。",
    createTime: "2026-11-28 15:30:00",
    items: [{ id: "q8", itemName: "基础运费", feeType: 1, amount: 150.0, sortNo: 1 }],
  },
  {
    id: "9207",
    quotationNo: "BJ20261110007",
    memberId: "M100140",
    memberName: "随州鑫源农机销售有限公司",
    priceType: 1,
    weightMin: null,
    weightMax: null,
    price: 300.0,
    discount: 1,
    effectiveFrom: "2026-11-10",
    effectiveTo: "2026-12-10",
    totalAmount: 300.0,
    status: 3,
    remark: "客户未确认，报价超期作废。",
    createTime: "2026-11-10 10:00:00",
    items: [{ id: "q9", itemName: "基础运费", feeType: 1, amount: 300.0, sortNo: 1 }],
  },
  {
    id: "9208",
    quotationNo: "BJ20261205008",
    memberId: "M100205",
    memberName: "荆门绿源农产品合作社",
    priceType: 2,
    weightMin: 5,
    weightMax: 20,
    price: 78.0,
    discount: 1,
    effectiveFrom: "2026-12-05",
    effectiveTo: "2027-06-30",
    totalAmount: 1560.0,
    status: 3,
    remark: "客户改走铁路干线，本报价作废留存。",
    createTime: "2026-12-05 09:15:00",
    items: [{ id: "q10", itemName: "基础运费（20 吨）", feeType: 1, amount: 1560.0, sortNo: 1 }],
  },
];

/** 报价单分页：支持状态 / 客户ID / 关键词（单号、客户名）筛选 */
function queryQuotations(config: any) {
  const p = config?.params ?? {};
  let rows = quotationRows.slice();
  if (p.status !== undefined && p.status !== null && p.status !== "") {
    rows = rows.filter((r) => Number(r.status) === Number(p.status));
  }
  if (p.memberId !== undefined && p.memberId !== null && String(p.memberId).trim() !== "") {
    rows = rows.filter((r) => String(r.memberId ?? "").includes(String(p.memberId).trim()));
  }
  if (p.keyword !== undefined && p.keyword !== null && String(p.keyword).trim() !== "") {
    const kw = String(p.keyword).trim().toLowerCase();
    rows = rows.filter(
      (r) =>
        String(r.quotationNo ?? "").toLowerCase().includes(kw) ||
        String(r.memberName ?? "").toLowerCase().includes(kw)
    );
  }
  return pageShell(rows, config);
}

/** 应急处置专用样例：状态 0待处置 1处置中 2已闭环 3已取消；类型为字符串枚举 */
const emergencyRows: Record<string, unknown>[] = [
  {
    id: "9301",
    disposalNo: "YJ20261226001",
    transportTaskId: "TASK2026122601",
    transportOrderIds: "YD20261226008,YD20261226009",
    truckId: "TRK1001",
    truckPlate: "鄂A·D1234",
    driverId: "D1012",
    driverName: "张伟",
    longitude: 114.3,
    latitude: 30.59,
    locationDesc: "武汉绕城高速花山段应急车道",
    emergencyType: "BREAKDOWN",
    description: "行驶中水温报警，车辆靠边停放，疑似冷却系统故障，车上货物需接驳。",
    cargoSummary: "坚果礼盒×40 件×320kg；饮料×20 箱×240kg",
    status: 0,
    createTime: "2026-12-26 08:12:00",
  },
  {
    id: "9302",
    disposalNo: "YJ20261226002",
    transportTaskId: "TASK2026122602",
    transportOrderIds: "YD20261226015",
    truckId: "TRK1056",
    truckPlate: "鄂J·D5678",
    driverId: "D1031",
    driverName: "李强",
    longitude: 114.87,
    latitude: 30.45,
    locationDesc: "黄冈市黄州区路口大道与明珠大道交叉口",
    emergencyType: "ACCIDENT",
    description: "城区路口轻微追尾，前保险杠受损，无人员伤亡，已摆放警示标志并报保险。",
    cargoSummary: "日用百货×18 件×210kg",
    status: 0,
    createTime: "2026-12-26 09:40:00",
  },
  {
    id: "9303",
    disposalNo: "YJ20261225003",
    transportTaskId: "TASK2026122507",
    transportOrderIds: "YD20261225031,YD20261225032,YD20261225033",
    truckId: "TRK1088",
    truckPlate: "鄂A·D8888",
    driverId: "D1045",
    driverName: "王磊",
    longitude: 115.04,
    latitude: 30.2,
    locationDesc: "黄石市福银高速服务区",
    emergencyType: "CARGO_DAMAGE",
    description: "急刹导致托盘倾倒，部分纸箱挤压破损，正在清点货损并安排接驳车辆。",
    cargoSummary: "小家电×60 件×780kg；陶瓷餐具×12 箱×160kg",
    status: 1,
    handlerId: "U12",
    handlerName: "李伟",
    handleRemark: "已调度就近车辆前往黄石服务区接驳，货损清点中，稍后补充照片与理赔清单。",
    createTime: "2026-12-25 14:05:00",
  },
  {
    id: "9304",
    disposalNo: "YJ20261224004",
    transportTaskId: "TASK2026122411",
    transportOrderIds: "YD20261224077",
    truckId: "TRK1022",
    truckPlate: "鄂J·D2222",
    driverId: "D1058",
    driverName: "周涛",
    longitude: null,
    latitude: null,
    locationDesc: "大广高速鄂州段 K1206 应急车道",
    emergencyType: "OTHER",
    description: "右后轮胎爆胎，车辆停于应急车道，已联系道路救援更换备胎。",
    cargoSummary: "服装×35 包×420kg",
    status: 1,
    handlerId: "U12",
    handlerName: "李伟",
    handleRemark: "救援车辆已出发，预计 40 分钟到达，已提醒司机人员撤到护栏外。",
    createTime: "2026-12-24 21:18:00",
  },
  {
    id: "9305",
    disposalNo: "YJ20261223005",
    transportTaskId: "TASK2026122303",
    transportOrderIds: "YD20261223019,YD20261223020",
    truckId: "TRK1066",
    truckPlate: "鄂A·D6666",
    driverId: "D1073",
    driverName: "陈刚",
    longitude: 114.32,
    latitude: 30.62,
    locationDesc: "武汉东西湖转运中心 3 号月台",
    emergencyType: "CARGO_LOST",
    description: "干线交接清点时少 1 件电子配件，封签完好，需排查分拣与交接环节。",
    cargoSummary: "电子配件×2 件×6kg（其中 1 件短少，保价 2800 元）",
    status: 2,
    handlerId: "U18",
    handlerName: "周敏",
    handleRemark: "调取月台监控与称重记录，定位为分拣漏扫，快件已找回并改发；对责任班组登记考核，客户理赔撤销。",
    handleTime: "2026-12-23 16:40:00",
    createTime: "2026-12-23 10:22:00",
  },
  {
    id: "9306",
    disposalNo: "YJ20261222006",
    transportTaskId: "TASK2026122206",
    transportOrderIds: "YD20261222041",
    truckId: "TRK1099",
    truckPlate: "鄂J·D9999",
    driverId: "D1086",
    driverName: "吴勇",
    longitude: 114.87,
    latitude: 30.45,
    locationDesc: "黄冈营业部院内",
    emergencyType: "BREAKDOWN",
    description: "发车前检查发现发动机水泵异响、冷却液渗漏，暂停发运维修。",
    cargoSummary: "粮油×50 件×1200kg（已换装至备用车辆）",
    status: 2,
    handlerId: "U31",
    handlerName: "赵强",
    handleRemark: "更换水泵与冷却液，试车 30 公里正常，货物已由备用车辆发运，未造成晚点。",
    handleTime: "2026-12-22 18:10:00",
    createTime: "2026-12-22 07:50:00",
  },
  {
    id: "9307",
    disposalNo: "YJ20261221007",
    transportTaskId: "TASK2026122109",
    transportOrderIds: "YD20261221060,YD20261221061",
    truckId: "TRK1033",
    truckPlate: "鄂A·D3333",
    driverId: "D1092",
    driverName: "郑华",
    longitude: null,
    latitude: null,
    locationDesc: "孝感市孝南区中转站卸货月台",
    emergencyType: "CARGO_DAMAGE",
    description: "途中突降暴雨，篷布接缝渗水，2 票纸箱货出现水渍，现场拍照留证。",
    cargoSummary: "图书×14 箱×210kg；纸品×8 件×160kg",
    status: 2,
    handlerId: "U18",
    handlerName: "周敏",
    handleRemark: "更换加厚篷布并重新捆扎，湿损 2 票转理赔流程，其余货物烘干后正常中转。",
    handleTime: "2026-12-21 19:00:00",
    createTime: "2026-12-21 13:30:00",
  },
  {
    id: "9308",
    disposalNo: "YJ20261220008",
    transportTaskId: "TASK2026122002",
    transportOrderIds: "YD20261220012",
    truckId: "TRK1011",
    truckPlate: "鄂J·D1111",
    driverId: "D1105",
    driverName: "孙鹏",
    longitude: 114.87,
    latitude: 30.45,
    locationDesc: "黄冈市黄州区东门路",
    emergencyType: "ACCIDENT",
    description: "起步时与相邻小车轻微剐蹭，双方对责任无异议，现场拍照后自行协商处理。",
    cargoSummary: "快递包裹×22 件×95kg",
    status: 3,
    handlerId: "U12",
    handlerName: "李伟",
    handleRemark: "核实无人员受伤、货损轻微，双方现场和解并撤离，无需启动应急响应，单据取消。",
    handleTime: "2026-12-20 17:40:00",
    createTime: "2026-12-20 17:05:00",
  },
];

/** 应急处置分页：POST /page，筛选条件在 body（status=0 为合法值，不能用真值判断） */
function queryEmergency(config: any) {
  const body = bodyOf(config);
  let rows = emergencyRows.slice();
  if (body.status !== undefined && body.status !== null && body.status !== "") {
    rows = rows.filter((r) => Number(r.status) === Number(body.status));
  }
  if (body.truckPlate !== undefined && body.truckPlate !== null && String(body.truckPlate).trim() !== "") {
    const kw = String(body.truckPlate).trim();
    rows = rows.filter((r) => String(r.truckPlate ?? "").includes(kw) || String(r.truckId ?? "").includes(kw));
  }
  if (body.emergencyType) {
    rows = rows.filter((r) => r.emergencyType === body.emergencyType);
  }
  return pageShell(rows, config);
}

/** 调度工作台聚合：POST /dispatch/board/page 返回裸 DispatchBoard（orders/lines/summary），不能套分页壳 */
const dispatchBoard: Record<string, unknown> = {
  summary: { pendingOrderCount: 7, lineCount: 4, orgCount: 6 },
  orders: [
    {
      id: "9401",
      orderNo: "DD20261226001",
      senderName: "王建国",
      receiverName: "李慧",
      currentOrgId: "ORG-WH-01",
      currentOrgName: "武汉运营中心",
      longitude: "114.305",
      latitude: "30.593",
      createTime: "2026-12-26 07:50:00",
      quantity: 12,
      totalWeight: 180,
      totalVolume: 1.2,
    },
    {
      id: "9402",
      orderNo: "DD20261226002",
      senderName: "陈立",
      receiverName: "周敏",
      currentOrgId: "ORG-WH-01",
      currentOrgName: "武汉运营中心",
      longitude: "114.312",
      latitude: "30.598",
      createTime: "2026-12-26 08:05:00",
      quantity: 8,
      totalWeight: 96,
      totalVolume: 0.8,
    },
    {
      id: "9403",
      orderNo: "DD20261226003",
      senderName: "赵强",
      receiverName: "孙鹏",
      currentOrgId: "ORG-HG-01",
      currentOrgName: "黄冈营业部",
      longitude: "114.872",
      latitude: "30.454",
      createTime: "2026-12-26 08:20:00",
      quantity: 15,
      totalWeight: 210,
      totalVolume: 1.6,
    },
    {
      id: "9404",
      orderNo: "DD20261226004",
      senderName: "郑华",
      receiverName: "吴勇",
      currentOrgId: "ORG-EZ-01",
      currentOrgName: "鄂州网点",
      longitude: "114.895",
      latitude: "30.39",
      createTime: "2026-12-26 08:32:00",
      quantity: 6,
      totalWeight: 45,
      totalVolume: 0.5,
    },
    {
      id: "9405",
      orderNo: "DD20261226005",
      senderName: "钱雨桐",
      receiverName: "冯磊",
      currentOrgId: "ORG-HS-01",
      currentOrgName: "黄石网点",
      longitude: "115.039",
      latitude: "30.199",
      createTime: "2026-12-26 08:48:00",
      quantity: 20,
      totalWeight: 320,
      totalVolume: 2.4,
    },
    {
      id: "9406",
      orderNo: "DD20261226006",
      senderName: "蒋雯",
      receiverName: "韩雪",
      currentOrgId: "ORG-XG-01",
      currentOrgName: "孝感网点",
      longitude: "113.927",
      latitude: "30.926",
      createTime: "2026-12-26 09:02:00",
      quantity: 9,
      totalWeight: 130,
      totalVolume: 0.9,
    },
    {
      id: "9407",
      orderNo: "DD20261226007",
      senderName: "杨帆",
      receiverName: "朱婷",
      currentOrgId: "ORG-XN-01",
      currentOrgName: "咸宁网点",
      longitude: "",
      latitude: "",
      createTime: "2026-12-26 09:15:00",
      quantity: 11,
      totalWeight: 150,
      totalVolume: 1.1,
    },
  ],
  lines: [
    {
      id: "L-WH-HG",
      name: "武汉—黄冈干线",
      startOrgId: "ORG-WH-01",
      endOrgId: "ORG-HG-01",
      startOrgName: "武汉运营中心",
      endOrgName: "黄冈营业部",
      startOrgLng: "114.305",
      startOrgLat: "30.593",
      endOrgLng: "114.872",
      endOrgLat: "30.454",
      distance: 78,
      cost: 420,
      estimatedTime: 95,
    },
    {
      id: "L-WH-EZ",
      name: "武汉—鄂州干线",
      startOrgId: "ORG-WH-01",
      endOrgId: "ORG-EZ-01",
      startOrgName: "武汉运营中心",
      endOrgName: "鄂州网点",
      startOrgLng: "114.305",
      startOrgLat: "30.593",
      endOrgLng: "114.895",
      endOrgLat: "30.39",
      distance: 62,
      cost: 360,
      estimatedTime: 80,
    },
    {
      id: "L-HG-HS",
      name: "黄冈—黄石支线",
      startOrgId: "ORG-HG-01",
      endOrgId: "ORG-HS-01",
      startOrgName: "黄冈营业部",
      endOrgName: "黄石网点",
      startOrgLng: "114.872",
      startOrgLat: "30.454",
      endOrgLng: "115.039",
      endOrgLat: "30.199",
      distance: 58,
      cost: 320,
      estimatedTime: 75,
    },
    {
      id: "L-WH-XG",
      name: "武汉—孝感干线",
      startOrgId: "ORG-WH-01",
      endOrgId: "ORG-XG-01",
      startOrgName: "武汉运营中心",
      endOrgName: "孝感网点",
      startOrgLng: "114.305",
      startOrgLat: "30.593",
      endOrgLng: "113.927",
      endOrgLat: "30.926",
      distance: 72,
      cost: 380,
      estimatedTime: 85,
    },
  ],
};

/** 人工排线主单：列表直接渲染 startOrgId/endOrgId/assignTruckId 字段，故给中文名与车牌 */
const routePlanRows: Record<string, unknown>[] = [
  {
    id: "RP20261226001",
    planNo: "RP20261226001",
    lineId: "L-WH-HG",
    startOrgId: "武汉运营中心",
    endOrgId: "黄冈营业部",
    status: 1,
    orderCount: 3,
    totalDistance: 78.5,
    assignTruckId: "",
    remark: "黄冈方向早班排线，优先派送生鲜件",
    createTime: "2026-12-26 08:40:00",
  },
  {
    id: "RP20261225002",
    planNo: "RP20261225002",
    lineId: "L-WH-EZ",
    startOrgId: "武汉运营中心",
    endOrgId: "鄂州网点",
    status: 2,
    orderCount: 3,
    totalDistance: 62.3,
    assignTruckId: "鄂A·D1234",
    assignTime: "2026-12-25 16:20:00",
    workPlanId: "WP20261225008",
    workTaskId: "TASK20261225018",
    remark: "鄂州方向午后班次",
    createTime: "2026-12-25 15:50:00",
  },
  {
    id: "RP20261224003",
    planNo: "RP20261224003",
    lineId: "L-HG-HS",
    startOrgId: "黄冈营业部",
    endOrgId: "黄石网点",
    status: 2,
    orderCount: 3,
    totalDistance: 58.0,
    assignTruckId: "鄂J·D5678",
    assignTime: "2026-12-24 10:12:00",
    workPlanId: "WP20261224006",
    workTaskId: "TASK20261224014",
    remark: "黄石支线当日往返",
    createTime: "2026-12-24 09:30:00",
  },
  {
    id: "RP20261223004",
    planNo: "RP20261223004",
    lineId: "L-WH-XG",
    startOrgId: "武汉运营中心",
    endOrgId: "孝感网点",
    status: 3,
    orderCount: 2,
    totalDistance: 72.4,
    assignTruckId: "",
    remark: "原车辆故障，排线取消，订单并入次日班次",
    createTime: "2026-12-23 14:00:00",
  },
];

/** 人工排线明细（按主单 id 分组，详情接口返回 {plan, orders}） */
const routePlanOrderMap: Record<string, Record<string, unknown>[]> = {
  RP20261226001: [
    { id: "rpo1", planId: "RP20261226001", seq: 1, orderId: "9501", orderNo: "YD20261226101", receiverName: "陈丽华", receiverAddress: "黄冈市黄州区东门路 18 号" },
    { id: "rpo2", planId: "RP20261226001", seq: 2, orderId: "9502", orderNo: "YD20261226102", receiverName: "刘志强", receiverAddress: "黄冈市黄州区路口大道 66 号" },
    { id: "rpo3", planId: "RP20261226001", seq: 3, orderId: "9503", orderNo: "YD20261226103", receiverName: "张敏", receiverAddress: "黄冈市团风县团风大道 9 号" },
  ],
  RP20261225002: [
    { id: "rpo4", planId: "RP20261225002", seq: 1, orderId: "9504", orderNo: "YD20261225201", receiverName: "周敏", receiverAddress: "鄂州市鄂城区滨湖北路 88 号" },
    { id: "rpo5", planId: "RP20261225002", seq: 2, orderId: "9505", orderNo: "YD20261225202", receiverName: "吴勇", receiverAddress: "鄂州市华容区楚藩大道 21 号" },
    { id: "rpo6", planId: "RP20261225002", seq: 3, orderId: "9506", orderNo: "YD20261225203", receiverName: "郑华", receiverAddress: "鄂州市梁子湖区太和镇幸福路 6 号" },
  ],
  RP20261224003: [
    { id: "rpo7", planId: "RP20261224003", seq: 1, orderId: "9507", orderNo: "YD20261224301", receiverName: "孙鹏", receiverAddress: "黄石市黄石港区天津路 129 号" },
    { id: "rpo8", planId: "RP20261224003", seq: 2, orderId: "9508", orderNo: "YD20261224302", receiverName: "冯磊", receiverAddress: "黄石市西塞山区黄石大道 288 号" },
    { id: "rpo9", planId: "RP20261224003", seq: 3, orderId: "9509", orderNo: "YD20261224303", receiverName: "蒋雯", receiverAddress: "黄石市下陆区发展大道 33 号" },
  ],
  RP20261223004: [
    { id: "rpo10", planId: "RP20261223004", seq: 1, orderId: "9510", orderNo: "YD20261223401", receiverName: "韩雪", receiverAddress: "孝感市孝南区城站路 77 号" },
    { id: "rpo11", planId: "RP20261223004", seq: 2, orderId: "9511", orderNo: "YD20261223402", receiverName: "杨帆", receiverAddress: "孝感市孝昌县花园大道 12 号" },
  ],
};

type DemoPageEntry = { rows: Record<string, unknown>[]; total: number; method: string; kind: string };

/**
 * 电子面单演示样例（waybill/index.vue）。
 * 后端 /api/manager/waybill/list 返回的是 raw 分页：data 是数组、total/pages/current/size 与它平级，
 * 套 pageShell 会被页面当成空列表，因此单独给一份并按 raw 结构返回。
 */
const demoWaybillRows: Record<string, unknown>[] = [
  { id: "WB20261227001", orderId: 100238, orderNo: "YD20261227001", transportOrderNo: "YF20261226003", status: 1, printCount: 2, lastPrintAt: "2026-12-27 08:12:35", createdAt: "2026-12-27 07:40:10" },
  { id: "WB20261227002", orderId: 100239, orderNo: "YD20261227002", transportOrderNo: "YF20261226004", status: 0, printCount: 0, lastPrintAt: "", createdAt: "2026-12-27 08:05:42" },
  { id: "WB20261227003", orderId: 100241, orderNo: "YD20261227003", transportOrderNo: "YF20261226007", status: 1, printCount: 1, lastPrintAt: "2026-12-27 09:26:08", createdAt: "2026-12-27 08:58:20" },
  { id: "WB20261227004", orderId: 100244, orderNo: "YD20261227004", transportOrderNo: "", status: 0, printCount: 0, lastPrintAt: "", createdAt: "2026-12-27 09:31:55" },
  { id: "WB20261227005", orderId: 100247, orderNo: "YD20261227005", transportOrderNo: "YF20261226011", status: 1, printCount: 3, lastPrintAt: "2026-12-27 10:04:17", createdAt: "2026-12-27 09:52:03" },
  { id: "WB20261227006", orderId: 100250, orderNo: "YD20261227006", transportOrderNo: "YF20261226012", status: 0, printCount: 0, lastPrintAt: "", createdAt: "2026-12-27 10:18:44" },
  { id: "WB20261226007", orderId: 100212, orderNo: "YD20261226021", transportOrderNo: "YF20261225018", status: 1, printCount: 1, lastPrintAt: "2026-12-26 16:22:09", createdAt: "2026-12-26 15:48:31" },
  { id: "WB20261226008", orderId: 100215, orderNo: "YD20261226022", transportOrderNo: "YF20261225019", status: 1, printCount: 2, lastPrintAt: "2026-12-26 18:03:56", createdAt: "2026-12-26 17:20:12" },
];

/** 面单详情用的脱敏 HTML 样例（与真实链路一致：列表不回传，详情才给） */
function demoWaybillHtml(row: any): string {
  const orderNo = row?.orderNo ?? "YD20261227001";
  const transport = row?.transportOrderNo || "-";
  return `<div style="font-family:sans-serif;padding:16px;border:1px solid #ddd;max-width:360px">
<div style="font-size:18px;font-weight:700;margin-bottom:8px">心飞物流 电子面单</div>
<div style="font-size:13px;line-height:1.9">
<div>订单号：${orderNo}</div>
<div>运输单号：${transport}</div>
<div>收件人：陈**</div>
<div>联系电话：13800006621</div>
<div>收件地址：武汉市洪山区珞喻路 ***</div>
<div>货物：普通货物 2 件 / 18.5kg</div>
<div style="margin-top:8px;color:#888">面单内容已按 PI-01 脱敏，明文不出库</div>
</div>
</div>`;
}

/** 面单模板演示样例（waybill/template，raw 分页；纸张目前只有热敏 100×150） */
const demoWaybillTemplateRows: Record<string, unknown>[] = [
  { id: "WTPL001", name: "标准热敏面单", paperType: 1, isDefault: 1, htmlContent: "", createdAt: "2026-11-18 09:20:00", updatedAt: "2026-12-20 14:05:12" },
  { id: "WTPL002", name: "大客户专用面单", paperType: 1, isDefault: 0, htmlContent: "", createdAt: "2026-11-26 10:35:00", updatedAt: "2026-12-12 16:48:30" },
];

/** 凭证缩略图占位（演示环境不落真实图片，用灰底 SVG 示意） */
const DEMO_RECEIPT_THUMB =
  "data:image/svg+xml;utf8,<svg xmlns='http://www.w3.org/2000/svg' width='64' height='40'><rect width='64' height='40' fill='%23e5e7eb'/><text x='32' y='25' font-size='10' text-anchor='middle' fill='%2394a3b8'>凭证</text></svg>";

/** 线下收款核对演示样例（cashReceipt，状态 0待核对 1已确认 2有争议） */
const demoCashReceiptRows: Record<string, unknown>[] = [
  { id: "CR20261227001", orderId: "100238", driverId: "D1007", amount: 268.5, photoUrl: DEMO_RECEIPT_THUMB, status: 0, remark: "", createTime: "2026-12-27 08:12:00" },
  { id: "CR20261227002", orderId: "100241", driverId: "D1003", amount: 415, photoUrl: DEMO_RECEIPT_THUMB, status: 0, remark: "", createTime: "2026-12-27 09:26:00" },
  { id: "CR20261227003", orderId: "100244", driverId: "D1011", amount: 132.8, photoUrl: DEMO_RECEIPT_THUMB, status: 1, remark: "金额与系统一致，已确认", confirmTime: "2026-12-27 10:02:00", createTime: "2026-12-27 09:31:00" },
  { id: "CR20261226004", orderId: "100212", driverId: "D1005", amount: 96, photoUrl: DEMO_RECEIPT_THUMB, status: 1, remark: "现金当面点清", confirmTime: "2026-12-26 17:40:00", createTime: "2026-12-26 16:15:00" },
  { id: "CR20261226005", orderId: "100215", driverId: "D1009", amount: 210, photoUrl: DEMO_RECEIPT_THUMB, status: 2, remark: "司机上报 210 元，客户称已转账 180 元，待复核", confirmTime: "2026-12-26 19:05:00", createTime: "2026-12-26 18:03:00" },
  { id: "CR20261225006", orderId: "100198", driverId: "D1002", amount: 378.6, photoUrl: DEMO_RECEIPT_THUMB, status: 1, remark: "", confirmTime: "2026-12-25 15:12:00", createTime: "2026-12-25 14:20:00" },
];

/** 对公到账核销演示样例（offlinePayment，状态 0待核销 1已核销 2有争议） */
const demoOfflinePaymentRows: Record<string, unknown>[] = [
  { id: "OP20261227001", receiptNo: "BOB20261227001", payerName: "心飞供应链有限公司", amount: 56000, settlementOrderId: "ST20261201008", status: 0, remark: "", createTime: "2026-12-27 09:10:00" },
  { id: "OP20261227002", receiptNo: "BOB20261227002", payerName: "江城物流有限公司", amount: 12800.5, settlementOrderId: "", status: 0, remark: "客户未标注结算单号", createTime: "2026-12-27 10:22:00" },
  { id: "OP20261226003", receiptNo: "BOB20261226003", payerName: "中科精密制造", amount: 32600, settlementOrderId: "ST20261201003", status: 1, remark: "已核销至 12 月账单", confirmTime: "2026-12-26 15:30:00", createTime: "2026-12-26 14:05:00" },
  { id: "OP20261226004", receiptNo: "BOB20261226004", payerName: "云途电商仓", amount: 8800, settlementOrderId: "ST20261201011", status: 1, remark: "", confirmTime: "2026-12-26 11:18:00", createTime: "2026-12-26 10:40:00" },
  { id: "OP20261225005", receiptNo: "BOB20261225005", payerName: "吉泰机电", amount: 4520, settlementOrderId: "ST20261201002", status: 2, remark: "到账金额与账单差 520 元，待与客户对账", confirmTime: "2026-12-25 16:20:00", createTime: "2026-12-25 15:55:00" },
  { id: "OP20261225006", receiptNo: "BOB20261225006", payerName: "恒信工贸", amount: 19800, settlementOrderId: "ST20261201005", status: 1, remark: "", confirmTime: "2026-12-25 09:30:00", createTime: "2026-12-25 09:02:00" },
];

/** 未结算应收结算单下拉样例（对公核销表单用） */
const demoSettlementOptions: Record<string, unknown>[] = [
  { id: "ST20261201008", orderNo: "ST20261201008", receivableAmount: 56000, settledAmount: 0, status: 0 },
  { id: "ST20261201002", orderNo: "ST20261201002", receivableAmount: 5040, settledAmount: 0, status: 0 },
  { id: "ST20261201005", orderNo: "ST20261201005", receivableAmount: 19800, settledAmount: 0, status: 0 },
  { id: "ST20261201011", orderNo: "ST20261201011", receivableAmount: 8800, settledAmount: 0, status: 0 },
];

/** 成本票据演示样例（costExpense，审核状态 PENDING/APPROVED/REJECTED，归集 PENDING/COLLECTED/SKIPPED） */
const demoCostExpenseRows: Record<string, unknown>[] = [
  { id: "CE20261227001", billNo: "CE20261227001", plateNo: "鄂A·8F732", driverName: "李伟", costType: "GAS", amount: 860, taskTransportId: "TT20261227003", status: "PENDING", collectStatus: "PENDING", approveRemark: "", remark: "武汉—黄冈 加油小票", createTime: "2026-12-27 09:40:00" },
  { id: "CE20261227002", billNo: "CE20261227002", plateNo: "鄂A·6K219", driverName: "周敏", costType: "ETC", amount: 175.4, taskTransportId: "TT20261227004", status: "PENDING", collectStatus: "PENDING", approveRemark: "", remark: "武黄高速通行费", createTime: "2026-12-27 10:15:00" },
  { id: "CE20261226003", billNo: "CE20261226003", plateNo: "鄂B·3T805", driverName: "陈立", costType: "GAS", amount: 720, taskTransportId: "TT20261226008", status: "APPROVED", collectStatus: "COLLECTED", approveRemark: "票据齐全", approveTime: "2026-12-26 15:22:00", createTime: "2026-12-26 14:10:00" },
  { id: "CE20261226004", billNo: "CE20261226004", plateNo: "鄂A·8F732", driverName: "李伟", costType: "PICKUP", amount: 240, taskTransportId: "TT20261226009", status: "APPROVED", collectStatus: "COLLECTED", approveRemark: "", approveTime: "2026-12-26 16:05:00", createTime: "2026-12-26 15:30:00" },
  { id: "CE20261225005", billNo: "CE20261225005", plateNo: "鄂C·1P467", driverName: "赵强", costType: "ETC", amount: 96.8, taskTransportId: "", status: "REJECTED", collectStatus: "SKIPPED", approveRemark: "票面模糊不可辨认，请重拍", approveTime: "2026-12-25 11:48:00", createTime: "2026-12-25 10:20:00" },
  { id: "CE20261225006", billNo: "CE20261225006", plateNo: "鄂B·3T805", driverName: "陈立", costType: "TIME_SLOT", amount: 300, taskTransportId: "TT20261225012", status: "APPROVED", collectStatus: "PENDING", approveRemark: "", approveTime: "2026-12-25 14:30:00", createTime: "2026-12-25 13:15:00" },
  { id: "CE20261224007", billNo: "CE20261224007", plateNo: "鄂A·6K219", driverName: "周敏", costType: "OTHER", amount: 55, taskTransportId: "", status: "APPROVED", collectStatus: "SKIPPED", approveRemark: "停车费，无需归集", approveTime: "2026-12-24 17:02:00", createTime: "2026-12-24 16:20:00" },
];

/** 异常理赔演示样例（exceptionClaim，状态 1登记 2已定责 3已赔付 4已取消） */
const demoExceptionClaimRows: Record<string, unknown>[] = [
  { id: "EC20261227001", orderId: "100238", tranOrderId: "YF20261226003", exceptionType: "GOODS_DAMAGED", status: 1, overdue: true, deadline: "2026-12-26 18:00:00", remark: "外箱破损，内件挤压变形", registerBy: "李建国", registerTime: "2026-12-24 10:20:00", createTime: "2026-12-24 10:20:00" },
  { id: "EC20261227002", orderId: "100241", tranOrderId: "YF20261226007", exceptionType: "DELAY", status: 1, overdue: false, deadline: "2026-12-30 18:00:00", remark: "中转滞留两天未更新轨迹", registerBy: "周敏", registerTime: "2026-12-26 09:15:00", createTime: "2026-12-26 09:15:00" },
  { id: "EC20261226003", orderId: "100212", tranOrderId: "YF20261225018", exceptionType: "REJECTED", status: 2, overdue: false, deadline: "2026-12-29 18:00:00", remark: "客户验货后拒收，货物已退回网点", responsibleParty: "CUSTOMER", responsibilityReason: "REJECTED", confirmBy: "周敏", confirmTime: "2026-12-26 14:30:00", registerBy: "陈立", registerTime: "2026-12-25 11:05:00", createTime: "2026-12-25 11:05:00" },
  { id: "EC20261226004", orderId: "100215", tranOrderId: "YF20261225019", exceptionType: "GOODS_DAMAGED", status: 3, overdue: false, remark: "纸箱受潮，内件部分损坏", responsibleParty: "STATION", responsibilityReason: "GOODS_DAMAGED", compensateAmount: 320, compensateType: "OFFLINE_TRANSFER", confirmBy: "周敏", confirmTime: "2026-12-26 15:10:00", compensateBy: "赵强", compensateTime: "2026-12-27 09:20:00", registerBy: "李建国", registerTime: "2026-12-25 16:40:00", createTime: "2026-12-25 16:40:00" },
  { id: "EC20261225005", orderId: "100198", tranOrderId: "", exceptionType: "ADDRESS_ERROR", status: 4, overdue: false, remark: "收件地址缺门牌号，联系客户后确认已自行提货，无需理赔", cancelBy: "周敏", cancelTime: "2026-12-25 18:05:00", registerBy: "孙鹏", registerTime: "2026-12-25 15:20:00", createTime: "2026-12-25 15:20:00" },
  { id: "EC20261224006", orderId: "100187", tranOrderId: "YF20261224006", exceptionType: "CARGO_LOSS", status: 3, overdue: false, remark: "少一件货，已按保价赔付", responsibleParty: "CARRIER", responsibilityReason: "CARGO_LOSS", compensateAmount: 680, compensateType: "FREIGHT_DEDUCTION", confirmBy: "周敏", confirmTime: "2026-12-24 10:15:00", compensateBy: "赵强", compensateTime: "2026-12-24 16:30:00", registerBy: "李建国", registerTime: "2026-12-23 09:50:00", createTime: "2026-12-23 09:50:00" },
];

/** 把逐页假数据包成各页面能读懂的分页壳（items/records/list + counts/total 全给） */
function pageShell(rows: Record<string, unknown>[], config: any) {  const params = config?.data ?? config?.params ?? {};
  const page = Number(params.page ?? params.pageNo ?? 1) || 1;
  const size = Number(params.pageSize ?? params.size ?? 10) || 10;
  return {
    items: rows,
    counts: rows.length,
    page,
    pagesize: size,
    pages: 1,
    records: rows,
    total: rows.length,
    list: rows,
    totalCount: rows.length,
    rows,
  };
}

/**
 * 村级按件补贴（111）演示样例。补贴类型只走「按件」=1；
 * 站级 0 总部 / 1 一级 / 2 二级 / 3 三级；经营性质 0 全部 / 1 直营 / 2 加盟 / 3 承包 / 4 合作 / 5 第三方。
 * 结算状态 0 待审 / 1 已审；低于月门槛的单据金额计 0，与真实月结口径一致。
 */
const demoSubsidyRuleRows: Array<Record<string, unknown>> = [
  {
    id: 101,
    name: "村级驿站基础按件补贴（二级及以下）",
    subsidyType: 1,
    amount: 0.8,
    currency: "CNY",
    minCount: 200,
    stationLevel: 2,
    orgType: 0,
    effectiveFrom: "2026-12-01",
    effectiveTo: null,
    enabled: 1,
    remark: "月妥投满 200 件才计补贴，未达标当月不计",
  },
  {
    id: 102,
    name: "一级网点旺季加码（2026-12 至 2027-02）",
    subsidyType: 1,
    amount: 1.2,
    currency: "CNY",
    minCount: 500,
    stationLevel: 1,
    orgType: 1,
    effectiveFrom: "2026-12-01",
    effectiveTo: "2027-02-28",
    enabled: 1,
    remark: "仅直营一级网点，旺季三个月内有效",
  },
  {
    id: 103,
    name: "三级承包点保底补贴",
    subsidyType: 1,
    amount: 0.5,
    currency: "CNY",
    minCount: 100,
    stationLevel: 3,
    orgType: 3,
    effectiveFrom: "2026-10-01",
    effectiveTo: null,
    enabled: 0,
    remark: "政策暂停，2027 年起重评",
  },
];

const demoSubsidySettlementRows: Array<Record<string, unknown>> = [
  {
    id: 201,
    settleNo: "BT2026120001",
    orgId: 31,
    orgName: "武汉江汉区花楼街村级驿站",
    statMonth: "2026-11",
    pieceCount: 1286,
    unitAmount: 0.8,
    amount: 1028.8,
    ruleName: "村级驿站基础按件补贴（二级及以下）",
    status: 0,
    createTime: "2026-12-01 02:00:12",
    remark: "按 11 月妥投件数自动生成",
  },
  {
    id: 202,
    settleNo: "BT2026120002",
    orgId: 32,
    orgName: "武汉武昌区中华路直营一级网点",
    statMonth: "2026-11",
    pieceCount: 2140,
    unitAmount: 1.2,
    amount: 2568,
    ruleName: "一级网点旺季加码（2026-12 至 2027-02）",
    status: 1,
    createTime: "2026-12-01 02:00:14",
    auditRemark: "12-03 财务复核通过",
  },
  {
    id: 203,
    settleNo: "BT2026120003",
    orgId: 33,
    orgName: "黄冈市黄州区路口镇承包点",
    statMonth: "2026-11",
    pieceCount: 96,
    unitAmount: 0.5,
    amount: 0,
    ruleName: "三级承包点保底补贴",
    status: 0,
    createTime: "2026-12-01 02:00:19",
    remark: "未达月门槛 100 件，本次计 0",
  },
];

const demoSubsidySettlementDetails: Array<Record<string, unknown>> = [
  { id: 1, settlementId: 201, orderId: 2026121101, pickupDispatchTaskId: 2026121101001, signTime: "2026-11-03 10:12:40" },
  { id: 2, settlementId: 201, orderId: 2026121102, pickupDispatchTaskId: 2026121101002, signTime: "2026-11-03 15:41:08" },
  { id: 3, settlementId: 201, orderId: 2026121103, pickupDispatchTaskId: 2026121101003, signTime: "2026-11-04 09:02:55" },
  { id: 4, settlementId: 202, orderId: 2026121104, pickupDispatchTaskId: 2026121101004, signTime: "2026-11-05 11:26:31" },
  { id: 5, settlementId: 202, orderId: 2026121105, pickupDispatchTaskId: 2026121101005, signTime: "2026-11-06 16:08:12" },
];

/**
 * 计费规则（Drools 后台可管）：列表只给脚本摘要与长度，详情才有全文。
 * 规则文案按真实计价口径写：起步价 + 重量区间，别写成看不懂的伪代码。
 */
const chargeRuleRows: Array<Record<string, unknown>> = [
  {
    id: "CR202612001",
    ruleKey: "default-freight",
    version: "v3",
    status: 1,
    contentPreview: "rule \"标准运费\" when $o: Order(weight > 0) then 起步价 20 元 + 续重 1.2 元/公斤 end",
    contentLength: 842,
    updateTime: "2026-12-20 10:12:00",
  },
  {
    id: "CR202612002",
    ruleKey: "remote-area-surcharge",
    version: "v2",
    status: 1,
    contentPreview: "rule \"偏远地区附加\" when $o: Order(receiverCounty in 偏远县清单) then 运费 × 1.15 end",
    contentLength: 615,
    updateTime: "2026-12-18 16:40:00",
  },
  {
    id: "CR202612003",
    ruleKey: "weight-break",
    version: "v4",
    status: 1,
    contentPreview: "rule \"大票货阶梯\" when $o: Order(weight >= 300) then 单价按 0.68 元/公斤计 end",
    contentLength: 1024,
    updateTime: "2026-12-15 09:05:00",
  },
  {
    id: "CR202612004",
    ruleKey: "peak-season",
    version: "v1",
    status: 0,
    contentPreview: "rule \"旺季上浮\" when $o: Order(createTime 落在 12-20 至 01-10) then 运费 + 8% end",
    contentLength: 508,
    updateTime: "2026-12-10 14:22:00",
  },
  {
    id: "CR202612005",
    ruleKey: "dangerous-goods",
    version: "v2",
    status: 1,
    contentPreview: "rule \"危险品加收\" when $o: Order(cargoType == DANGEROUS) then 加收 120 元/票 end",
    contentLength: 470,
    updateTime: "2026-12-06 11:31:00",
  },
];

/** 计费规则脚本全文：详情弹窗要能编辑，给可读的 DRL 片段 */
function chargeRuleContent(ruleKey: string): string {
  const map: Record<string, string> = {
    "default-freight": `package freight.default\n\nrule "标准运费"\nwhen\n  $o : Order( weight > 0, freightAmount == null )\nthen\n  double base = 20.0;\n  double extra = Math.max(0, $o.getWeight() - 1) * 1.2;\n  $o.setFreightAmount(base + extra);\nend`,
    "remote-area-surcharge": `package freight.remote\n\nrule "偏远地区附加"\nwhen\n  $o : Order( remoteCounty == true )\nthen\n  $o.setFreightAmount( $o.getFreightAmount() * 1.15 );\nend`,
    "weight-break": `package freight.weight\n\nrule "大票货阶梯"\nwhen\n  $o : Order( weight >= 300 )\nthen\n  $o.setFreightAmount( $o.getWeight() * 0.68 );\nend`,
    "peak-season": `package freight.peak\n\nrule "旺季上浮"\nwhen\n  $o : Order( peakSeason == true )\nthen\n  $o.setFreightAmount( $o.getFreightAmount() * 1.08 );\nend`,
    "dangerous-goods": `package freight.danger\n\nrule "危险品加收"\nwhen\n  $o : Order( cargoType == "DANGEROUS" )\nthen\n  $o.setFreightAmount( $o.getFreightAmount() + 120 );\nend`,
  };
  return map[ruleKey] ?? `package freight.default\n\nrule "未命名规则"\nwhen\n  $o : Order()\nthen\n  // 演示规则，未做实际计算\nend`;
}

/**
 * 费率卡：平台级标准费率，优先级低于客户协议价。
 * 目的区域用真实行政区划名，状态按草稿/已发布/已停用三态分布。
 */
const rateCardRows: Array<Record<string, unknown>> = [
  { id: "RC202612001", cardNo: "RC-2026-1201", cardName: "武汉 → 长沙 标准费率卡", receiverCityId: "430100", effectiveFrom: "2026-12-01", effectiveTo: "2027-11-30", status: 2, remark: "零担普货，含 3 次免费改址", createTime: "2026-11-28 09:12:00", updateTime: "2026-12-01 08:00:00" },
  { id: "RC202612002", cardNo: "RC-2026-1202", cardName: "武汉 → 郑州 大票货费率卡", receiverCityId: "410100", effectiveFrom: "2026-12-05", effectiveTo: "2027-06-30", status: 2, remark: "300 公斤以上按吨计价", createTime: "2026-11-30 15:20:00", updateTime: "2026-12-05 10:05:00" },
  { id: "RC202612003", cardNo: "RC-2026-1203", cardName: "武汉 → 贵阳 冷链费率卡", receiverCityId: "520100", effectiveFrom: "2026-12-10", effectiveTo: "2027-12-09", status: 2, remark: "全程 2-8 度温控，含温控附加费", createTime: "2026-12-03 11:40:00", updateTime: "2026-12-10 09:30:00" },
  { id: "RC202612004", cardNo: "RC-2026-1204", cardName: "武汉 → 南京 电商件费率卡", receiverCityId: "320100", effectiveFrom: "2027-01-01", effectiveTo: "2027-12-31", status: 1, remark: "草稿：待与客户确认首重价格", createTime: "2026-12-22 16:10:00", updateTime: "2026-12-26 14:02:00" },
  { id: "RC202612005", cardNo: "RC-2026-1205", cardName: "武汉 → 合肥 零担费率卡", receiverCityId: "340100", effectiveFrom: "2026-09-01", effectiveTo: "2026-12-31", status: 3, remark: "已停用：合同到期，改走协议价", createTime: "2026-08-20 10:00:00", updateTime: "2026-12-15 17:45:00" },
];

/** 费率卡明细：基础运费按重量段，附加费按固定金额或比例 */
const rateCardItems: Record<string, Array<Record<string, unknown>>> = {
  RC202612001: [
    { id: "RCI-1201-1", cardId: "RC202612001", itemType: 1, seq: 1, weightMin: 0, weightMax: 100, priceType: 1, price: 68, remark: "0-100 公斤按票" },
    { id: "RCI-1201-2", cardId: "RC202612001", itemType: 1, seq: 2, weightMin: 100, weightMax: 500, priceType: 2, price: 520, remark: "100-500 公斤按吨" },
    { id: "RCI-1201-3", cardId: "RC202612001", itemType: 2, seq: 3, feeCode: "PICKUP", calcType: 1, fixedAmount: 30, remark: "上门提货" },
  ],
  RC202612002: [
    { id: "RCI-1202-1", cardId: "RC202612002", itemType: 1, seq: 1, weightMin: 300, weightMax: 1000, priceType: 2, price: 460, remark: "按吨计价" },
    { id: "RCI-1202-2", cardId: "RC202612002", itemType: 2, seq: 2, feeCode: "OVERWEIGHT", calcType: 2, ratio: 0.05, remark: "超重按运费 5%" },
  ],
  RC202612003: [
    { id: "RCI-1203-1", cardId: "RC202612003", itemType: 1, seq: 1, weightMin: 0, weightMax: 200, priceType: 1, price: 158, remark: "冷链起步价" },
    { id: "RCI-1203-2", cardId: "RC202612003", itemType: 2, seq: 2, feeCode: "COLD_CHAIN", calcType: 1, fixedAmount: 60, remark: "温控附加费" },
  ],
  RC202612004: [
    { id: "RCI-1204-1", cardId: "RC202612004", itemType: 1, seq: 1, weightMin: 0, weightMax: 30, priceType: 1, price: 12, remark: "电商小件，待确认" },
  ],
  RC202612005: [
    { id: "RCI-1205-1", cardId: "RC202612005", itemType: 1, seq: 1, weightMin: 0, weightMax: 100, priceType: 1, price: 72, remark: "历史费率" },
  ],
};

/**
 * 证照到期提醒：来源车辆/司机，预警档位 0 已过期、7/15/30 天内。
 * remainingDays 服务端实时算，这里给与 dueDate 对得上的数。
 */
const licenseReminderRows: Array<Record<string, unknown>> = [
  { id: "LR20261220001", sourceType: 1, licenseType: "行驶证", licenseId: "LIC-1007", ownerId: "T1007", ownerName: "鄂A·8F732", dueDate: "2026-12-31", level: 7, status: 1, remainingDays: 3, remindTime: "2026-12-28 08:00:00", handleBy: null, handleTime: null, handleRemark: null },
  { id: "LR20261220002", sourceType: 1, licenseType: "道路运输证", licenseId: "LIC-1008", ownerId: "T1008", ownerName: "鄂A·6K219", dueDate: "2027-01-08", level: 15, status: 1, remainingDays: 11, remindTime: "2026-12-28 08:00:00", handleBy: null, handleTime: null, handleRemark: null },
  { id: "LR20261220003", sourceType: 2, licenseType: "驾驶证", licenseId: "LIC-2003", ownerId: "D1003", ownerName: "李伟", dueDate: "2026-12-20", level: 0, status: 1, remainingDays: -8, remindTime: "2026-12-27 09:10:00", handleBy: null, handleTime: null, handleRemark: null },
  { id: "LR20261220004", sourceType: 2, licenseType: "从业资格证", licenseId: "LIC-2007", ownerId: "D1007", ownerName: "王俊杰", dueDate: "2027-01-20", level: 30, status: 1, remainingDays: 23, remindTime: "2026-12-28 08:00:00", handleBy: null, handleTime: null, handleRemark: null },
  { id: "LR20261220005", sourceType: 1, licenseType: "检验有效期", licenseId: "LIC-1011", ownerId: "T1011", ownerName: "鄂A·DE459", dueDate: "2026-12-15", level: 0, status: 2, remainingDays: -13, remindTime: "2026-12-20 08:00:00", handleBy: "赵强", handleTime: "2026-12-22 10:35:00", handleRemark: "已上线年检，新证照 2027-12 到期" },
  { id: "LR20261220006", sourceType: 1, licenseType: "强制报废", licenseId: "LIC-1020", ownerId: "T1020", ownerName: "鄂A·DD347", dueDate: "2027-02-28", level: 30, status: 0, remainingDays: 62, remindTime: null, handleBy: null, handleTime: null, handleRemark: null },
  { id: "LR20261220007", sourceType: 3, licenseType: "维保到期", licenseId: "TM20261220007", ownerId: "T1007", ownerName: "鄂A·8F732", dueDate: "2027-01-12", level: 15, status: 1, remainingDays: 11, remindTime: "2027-01-01 08:00:00", handleBy: null, handleTime: null, handleRemark: null },
  { id: "LR20261220008", sourceType: 4, licenseType: "保险到期", licenseId: "TM20261220008", ownerId: "T1008", ownerName: "鄂A·6K219", dueDate: "2027-01-05", level: 7, status: 1, remainingDays: 4, remindTime: "2027-01-01 08:00:00", handleBy: null, handleTime: null, handleRemark: null },
];

/** 车辆维保/保险/违章登记：type 1 维保、2 保险、3 违章 */
const truckMaintenanceRows: Array<Record<string, unknown>> = [
  { id: "TM20261220001", truckId: "T1007", truckPlate: "鄂A·8F732", type: 1, item: "二级保养：更换机油、机滤、空滤", recordDate: "2026-12-18", nextDate: "2027-03-18", amount: 1280, remark: "里程 128400 公里" },
  { id: "TM20261220002", truckId: "T1007", truckPlate: "鄂A·8F732", type: 2, item: "交强险 + 商业险续保", recordDate: "2026-12-01", nextDate: "2027-12-01", amount: 6800, remark: "平安财险，含不计免赔" },
  { id: "TM20261220003", truckId: "T1008", truckPlate: "鄂A·6K219", type: 3, item: "超速 10% 未达 20%，记 3 分", recordDate: "2026-12-11", nextDate: null, amount: 200, remark: "已缴罚款，司机参加安全学习" },
  { id: "TM20261220004", truckId: "T1008", truckPlate: "鄂A·6K219", type: 1, item: "更换前轮刹车片", recordDate: "2026-11-26", nextDate: "2027-02-26", amount: 960, remark: "附带轮胎换位" },
  { id: "TM20261220005", truckId: "T1011", truckPlate: "鄂A·DE459", type: 1, item: "冷机检修与制冷剂补充", recordDate: "2026-11-20", nextDate: "2027-05-20", amount: 2450, remark: "冷链车专用，检修记录归档" },
  { id: "TM20261220006", truckId: "T1011", truckPlate: "鄂A·DE459", type: 2, item: "货物运输险续保", recordDate: "2026-10-15", nextDate: "2027-10-15", amount: 3200, remark: "保额 200 万" },
  { id: "TM20261220007", truckId: "T1007", truckPlate: "鄂A·8F732", type: 1, item: "四轮换位与动平衡", recordDate: "2026-10-12", nextDate: "2027-01-12", amount: 380, remark: "对应提醒 LR20261220007（维保到期）" },
  { id: "TM20261220008", truckId: "T1008", truckPlate: "鄂A·6K219", type: 2, item: "交强险续保", recordDate: "2026-01-05", nextDate: "2027-01-05", amount: 3200, remark: "对应提醒 LR20261220008（保险到期）" },
];

/** 消息模板：短信/站内通知/面单三类，正文用 ${变量} 占位 */
const messageTemplateRows: Array<Record<string, unknown>> = [
  { id: "MT202612001", tplCode: "SMS_PICKUP_NOTICE", tplName: "派件通知", tplScene: "sms", title: "您的快件已到达", preview: "尊敬的${customerName}，您的快件${orderNo}已到达${stationName}，请凭取件码${pickupCode}领取。", contentLength: 132, variables: "customerName,orderNo,stationName,pickupCode", status: 1, remark: "签收前 30 分钟发送", updateTime: "2026-12-18 10:20:00" },
  { id: "MT202612002", tplCode: "SMS_DELAY_APOLOGY", tplName: "延误致歉", tplScene: "sms", title: "运输延误说明", preview: "您的快件${orderNo}因${reason}预计延误${delayHours}小时，我们已安排加急处理。", contentLength: 118, variables: "orderNo,reason,delayHours", status: 1, remark: "承诺时效超时自动触发", updateTime: "2026-12-16 15:02:00" },
  { id: "MT202612003", tplCode: "NOTICE_ARRIVE", tplName: "到货站内通知", tplScene: "notice", title: "到货提醒", preview: "单号${orderNo}已到达${stationName}，共${pieceCount}件，请及时分拣。", contentLength: 96, variables: "orderNo,stationName,pieceCount", status: 1, remark: "到港扫描后推送网点", updateTime: "2026-12-12 09:45:00" },
  { id: "MT202612004", tplCode: "NOTICE_SIGN", tplName: "签收通知", tplScene: "notice", title: "签收完成", preview: "单号${orderNo}已于${signTime}由${signer}签收。", contentLength: 78, variables: "orderNo,signTime,signer", status: 1, remark: "签收后同步客户与网点", updateTime: "2026-12-10 14:30:00" },
  { id: "MT202612005", tplCode: "PRINT_WAYBILL", tplName: "标准热敏面单", tplScene: "print", title: "电子面单打印模板", preview: "${senderName} | ${receiverName} | ${orderNo} | 件数 ${pieceCount}", contentLength: 1580, variables: "senderName,receiverName,orderNo,pieceCount", status: 1, remark: "100×150 热敏纸", updateTime: "2026-12-20 14:05:00" },
  { id: "MT202612006", tplCode: "SMS_CLAIM_RESULT", tplName: "理赔结果通知", tplScene: "sms", title: "理赔处理结果", preview: "您反馈的单号${orderNo}理赔已${result}，赔付金额${amount}元，${days}个工作日内到账。", contentLength: 126, variables: "orderNo,result,amount,days", status: 0, remark: "已停用，改用公众号推送", updateTime: "2026-11-28 11:15:00" },
];

/** 未知写操作统一返回成功空值 */
const WRITE_OK = null;

/**
 * 线路类型演示数据（transportLineType）。
 * pages.json 由 gen-demo-pages.py 按列生成，会把 startAgencyTypeName 等后端回填字段误生成数字、
 * 还会出现 status=2；这里按真实契约给规范行：*TypeName 给中文、起止机构类型不同、status 仅 0/1。
 */
const lineTypeRows: Array<Record<string, unknown>> = [
  { id: "XF20261100", name: "心飞供应链", typeNumber: "LT1001", startAgencyType: 1, startAgencyTypeName: "分公司", endAgencyType: 2, endAgencyTypeName: "一级转运中心", lastUpdateTime: "2026-11-28 08:00:00", status: 1, updater: { name: "心飞供应链1" } },
  { id: "XF20261101", name: "江城物流", typeNumber: "LT1002", startAgencyType: 2, startAgencyTypeName: "一级转运中心", endAgencyType: 4, endAgencyTypeName: "网点", lastUpdateTime: "2026-11-29 09:07:00", status: 0, updater: { name: "江城物流2" } },
  { id: "XF20261102", name: "中科精密", typeNumber: "LT1003", startAgencyType: 1, startAgencyTypeName: "分公司", endAgencyType: 3, endAgencyTypeName: "二级转运中心", lastUpdateTime: "2026-11-30 10:14:00", status: 1, updater: { name: "中科精密3" } },
  { id: "XF20261103", name: "云途电商仓", typeNumber: "LT1004", startAgencyType: 3, startAgencyTypeName: "二级转运中心", endAgencyType: 4, endAgencyTypeName: "网点", lastUpdateTime: "2026-11-28 11:21:00", status: 0, updater: { name: "云途电商仓4" } },
  { id: "XF20261104", name: "吉泰机电", typeNumber: "LT1005", startAgencyType: 2, startAgencyTypeName: "一级转运中心", endAgencyType: 5, endAgencyTypeName: "自提点", lastUpdateTime: "2026-11-29 12:28:00", status: 1, updater: { name: "吉泰机电5" } },
  { id: "XF20261105", name: "恒信工贸", typeNumber: "LT1006", startAgencyType: 1, startAgencyTypeName: "分公司", endAgencyType: 4, endAgencyTypeName: "网点", lastUpdateTime: "2026-11-30 13:35:00", status: 0, updater: { name: "恒信工贸6" } },
  { id: "XF20261106", name: "光谷电子", typeNumber: "LT1007", startAgencyType: 3, startAgencyTypeName: "二级转运中心", endAgencyType: 5, endAgencyTypeName: "自提点", lastUpdateTime: "2026-11-28 14:42:00", status: 1, updater: { name: "光谷电子7" } },
  { id: "XF20261107", name: "欧派家居", typeNumber: "LT1008", startAgencyType: 2, startAgencyTypeName: "一级转运中心", endAgencyType: 3, endAgencyTypeName: "二级转运中心", lastUpdateTime: "2026-11-29 15:49:00", status: 0, updater: { name: "欧派家居8" } },
];

/**
 * 表单中心演示规则：字段名与物流业务对得上，下拉项带 label，
 * 列表才能把提交的 value 翻译成中文（表单数据页的列头由这份规则提取）。
 */
const DEMO_FORM_FIELDS: Array<{
  field: string;
  title: string;
  options?: Array<{ value: string; label: string }>;
}> = [
  { field: "customerName", title: "客户名称" },
  { field: "contactPhone", title: "联系电话" },
  {
    field: "cargoType",
    title: "货物类型",
    options: [
      { value: "1", label: "普通货物" },
      { value: "2", label: "冷链货物" },
      { value: "3", label: "大件设备" },
    ],
  },
  { field: "weight", title: "重量(吨)" },
  { field: "pickupDate", title: "提货日期" },
  { field: "remark", title: "备注" },
];

/** form-create 规则数组（只给字段与选项，够列表提列与详情只读回显） */
function demoFormRule(): Array<Record<string, unknown>> {
  return DEMO_FORM_FIELDS.map((item) => ({
    type: item.options ? "select" : "input",
    field: item.field,
    title: item.title,
    ...(item.options ? { options: item.options.map((option) => ({ ...option })) } : {}),
  }));
}

/** 表单定义快照（pages.json 里已有 formName/formKey），按 key 找名字 */
function demoFormDefinition(formKey: string): Record<string, any> {
  const rows = ((demoPages as Record<string, any>)["/api/v1/forms"]?.rows ?? []) as Array<Record<string, any>>;
  return rows.find((row) => String(row.formKey) === formKey) ?? rows[0] ?? {};
}

/** 表单渲染配置：缺它「表单数据」页提不出动态列，表格只剩固定几列 */
function demoFormRender(formKey: string) {
  const definition = demoFormDefinition(formKey);
  return {
    formKey,
    formName: String(definition.formName ?? formKey),
    version: 1,
    formJson: JSON.stringify(demoFormRule()),
    optionsJson: "{}",
  };
}

/** 表单提交数据：客户/货物都是样例值，字段与 DEMO_FORM_FIELDS 对齐 */
function demoFormRows(formKey: string): Array<Record<string, unknown>> {
  const samples: Array<[string, string, string, string, string, string, string]> = [
    ["心飞供应链", "13800000111", "1", "12.6", "2026-12-20", "整批同城配送，上午到仓", "李伟"],
    ["江城物流", "13900000222", "2", "8.4", "2026-12-21", "冷链，全程 2-8℃", "周敏"],
    ["中科精密", "13700000333", "3", "26.0", "2026-12-22", "大件设备，需随车吊", "陈立"],
    ["恒信商贸", "13600000444", "1", "5.2", "2026-12-23", "轻抛货，按体积计费", "赵强"],
    ["长江电子", "13500000555", "2", "15.8", "2026-12-24", "高价值电子件，需签收回单", "孙倩"],
  ];
  // 首行客户名跟随当前表单：切换表单时数据有可见差异，避免"看起来没切换"
  const currentName = demoFormDefinition(formKey)?.formName;
  return samples.map(([customerName, contactPhone, cargoType, weight, pickupDate, remark, createByName], i) => ({
    id: `FD${1001 + i}`,
    formKey,
    formVersion: 1,
    dataJson: JSON.stringify({
      customerName: i === 0 && currentName ? currentName : customerName,
      contactPhone,
      cargoType,
      weight,
      pickupDate,
      remark,
    }),
    createByName,
    createTime: fmt(new Date(TODAY.getTime() - (i + 1) * 6 * 3600 * 1000)),
  }));
}
/** 判断是否写操作（订单分页虽然走 POST，但语义是读） */
function isWrite(method: string, url: string): boolean {
  if (method === "get") return false;
  if (/\/page$|\/list$|\/options$|\/orderMsg$|\/tree$|\/export/.test(url)) return false;
  return true;
}

/** 演示环境里已被人工解除锁定的订单（解封后再次查询要回未锁定，否则按钮点完没变化） */
const demoUnlockedPickups = new Set<string>();

/**
 * 自提到货明细样本（A-6 /《108》§3.4）：orderId 与订单页一致，待取件行可演示「解除锁定」。
 */
function demoOutletArrivals(orgId: string): Record<string, unknown>[] {
  if (orgId !== "42010202") return [];
  return [
    {
      orderId: "2026123100000001",
      orderNo: "XFTMS20261231001",
      status: 9,
      receiverName: "周慧敏",
      receiverPhone: "13807112345",
      pickupCode: "8823",
      pickupOrgId: "42010202",
      pickupArriveTime: fmt(dayOffset(-1), true),
      pickupNoticeStatus: 0,
      outletException: 0,
      pickupVerifyTime: null,
      pickupVerifyMethod: null,
    },
    {
      orderId: "2026123100000002",
      orderNo: "XFTMS20261231002",
      status: 9,
      receiverName: "李国强",
      receiverPhone: "13971005678",
      pickupCode: "6671",
      pickupOrgId: "42010202",
      pickupArriveTime: fmt(dayOffset(-2), true),
      pickupNoticeStatus: 1,
      outletException: 0,
      pickupVerifyTime: null,
      pickupVerifyMethod: null,
    },
    {
      orderId: "2026123100000003",
      orderNo: "XFTMS20261231003",
      status: 10,
      receiverName: "陈思远",
      receiverPhone: "13627289012",
      pickupCode: "3390",
      pickupOrgId: "42010202",
      pickupArriveTime: fmt(dayOffset(-3), true),
      pickupNoticeStatus: 4,
      outletException: 0,
      pickupVerifyTime: fmt(dayOffset(-2), true),
      pickupVerifyMethod: "PICKUP_CODE_PHONE",
    },
  ];
}

/**
 * 取件锁定状态：演示口径 5 次阈值、锁定 30 分钟，第 1 行演示「锁定中」，
 * 第 2 行演示「未锁定」提示，解除后统一回未锁定（锁定计数清零）。
 */
function demoPickupLock(orderId: string): Record<string, unknown> {
  const locked = orderId === "2026123100000001" && !demoUnlockedPickups.has(orderId);
  return {
    orderId,
    orderNo: `XFTMS2026123${orderId.slice(-4)}`,
    locked,
    failCount: locked ? 5 : 2,
    remainingAttempts: locked ? 0 : 3,
    remainMinutes: locked ? 22 : 0,
    lockedBefore: locked,
    protectionEnabled: true,
    degraded: false,
  };
}

/**
 * 管理端订单全链路轨迹演示数据（《112》§3.2 管理端 full / batch）
 * 口径与后端 TrackAssembler 一致：业务节点 + 停留点（≥30min）+ GPS 点，时间升序，
 * 缺时间的点不落时间线；坐标为 WGS84 原样透传（管理端地图自行转 BD09）。
 */
function demoOrderTrack(orderId: string): Record<string, unknown> | null {
  const order = SEED_ORDERS.find((item) => String(item.id) === orderId);
  if (!order) return null;
  const status = Number(order.status ?? 1);
  const statusLabel = (DICT_ITEMS.order_status.find((item) => item[0] === String(status)) ?? ["", ""])[1];
  // 光谷软件园（发件）→ 江岸一元路（收件）：武汉城区真实走向，供地图连线用
  const route: Array<[number, number]> = [
    [114.4075, 30.4567],
    [114.3861, 30.5012],
    [114.3416, 30.5324],
    [114.3109, 30.5612],
    [114.2916, 30.5932],
  ];
  const start = new Date(TODAY.getFullYear(), TODAY.getMonth(), TODAY.getDate() - 1, 9, 12, 0);
  const at = (min: number) => fmt(new Date(start.getTime() + min * 60000));
  const gpsAt = (idx: number, min: number) => ({
    type: "GPS_POINT",
    time: at(min),
    lng: route[idx][0],
    lat: route[idx][1],
    label: null,
    subLabel: null,
  });

  const nodes: Array<Record<string, unknown>> = [
    { type: "ORDER_CREATED", time: at(0), label: "下单成功", subLabel: orderId, lng: null, lat: null },
  ];
  if (status >= 2) {
    nodes.push(gpsAt(0, 18), gpsAt(1, 42));
    nodes.push({ type: "STAY", time: at(58), label: "停留·装货 1小时5分", subLabel: null, lng: route[1][0], lat: route[1][1] });
  }
  if (status >= 4) {
    nodes.push({ type: "OUTLET_ARRIVED", time: at(126), label: "到达江汉转运中心", subLabel: null, lng: null, lat: null });
    nodes.push(gpsAt(2, 158), gpsAt(3, 196), gpsAt(4, 232));
  }
  if (status >= 9) {
    nodes.push({ type: "OUTLET_ARRIVED", time: at(258), label: "到达江岸一元路网点", subLabel: null, lng: null, lat: null });
  }
  if (status === 10) {
    nodes.push({ type: "DELIVERED", time: at(294), label: "已签收", subLabel: "签收时间以运单回单为准", lng: null, lat: null });
  }
  if (status === 12) {
    nodes.push({ type: "CANCELLED", time: at(294), label: "订单已取消", subLabel: "客户取消", lng: null, lat: null });
  }

  return {
    orderId,
    orderNo: orderId,
    orderStatus: status,
    orderStatusLabel: statusLabel,
    nodes,
    currentNodeIndex: nodes.length - 1,
  };
}

/** EMS-01/02/03 快递作业演示数据：收件清单 / 路由规则 / 装车清单 / 发运交接 */
function demoEmsIntakeRows(): Array<Record<string, unknown>> {
  return [
    { id: "9300000000000001", waybillNo: "SF771200270101", orderId: "100301", stationId: 420102, courierId: 9001, grossWeight: 5.2, pieceCount: 1, receiverName: "李红梅", receiverPhone: "13871368205", destinationText: "湖北武汉江岸区一元路 12 号", sortStatus: 1, handoverStatus: 1, createTime: fmt(dayOffset(-3)) },
    { id: "9300000000000002", waybillNo: "ZTO880120270102", orderId: "100302", stationId: 420102, courierId: 9002, grossWeight: 12.6, pieceCount: 3, receiverName: "王振", receiverPhone: "13907158832", destinationText: "湖北武汉武昌区中南路 88 号", sortStatus: 1, handoverStatus: 1, createTime: fmt(dayOffset(-2)) },
    { id: "9300000000000003", waybillNo: "YTO556620270103", orderId: "100303", stationId: 420106, courierId: 9003, grossWeight: 0.8, pieceCount: 1, receiverName: "陈晓雨", receiverPhone: "18627891045", destinationText: "湖南长沙岳麓区枫林三路", sortStatus: 0, handoverStatus: 0, createTime: fmt(dayOffset(-1)) },
    { id: "9300000000000004", waybillNo: "JD990120270104", orderId: "100304", stationId: 420103, courierId: 9004, grossWeight: 22.4, pieceCount: 4, receiverName: "刘伟强", receiverPhone: "13554327819", destinationText: "上海浦东新区张江路 66 号", sortStatus: 0, handoverStatus: 0, createTime: fmt(dayOffset(0)) },
  ];
}

function demoEmsRuleRows(): Array<Record<string, unknown>> {
  return [
    { id: "9400000000000001", ruleName: "武汉同城次日达", destinationPrefix: "4201", lineId: 1, timeLevel: 1, priority: 10, status: 1, remark: "武汉三镇同城件固定走 1 号线" },
    { id: "9400000000000002", ruleName: "长沙加急专线", destinationPrefix: "4301", lineId: 2, timeLevel: 2, priority: 20, status: 1, remark: "长株潭加急件走 2 号线，承诺次日 12 点前" },
    { id: "9400000000000003", ruleName: "华东干线（上海）", destinationPrefix: "3101", lineId: 3, timeLevel: 1, priority: 30, status: 0, remark: "华东干线旺季停用，改走外包渠道" },
  ];
}

function demoEmsLoadRows(): Array<Record<string, unknown>> {
  return [
    { id: "9500000000000001", lineId: 1, loadNo: 1, waybillNo: "SF771200270101", sortTime: fmt(dayOffset(-3)) },
    { id: "9500000000000002", lineId: 1, loadNo: 2, waybillNo: "ZTO880120270102", sortTime: fmt(dayOffset(-3)) },
    { id: "9500000000000003", lineId: 2, loadNo: 1, waybillNo: "YTO556620270103", sortTime: fmt(dayOffset(-2)) },
  ];
}

function demoEmsHandoverRows(): Array<Record<string, unknown>> {
  return [
    { id: "9600000000000001", handoverNo: "HO202701001", lineId: 1, waybillCount: 2, totalWeight: 17.8, fromStationId: 420102, toStationId: 420106, handoverTime: fmt(dayOffset(-3)), remark: "江岸转武昌，车牌鄂A·8F231" },
    { id: "9600000000000002", handoverNo: "HO202701002", lineId: 2, waybillCount: 1, totalWeight: 0.8, fromStationId: 420106, toStationId: 420103, handoverTime: fmt(dayOffset(-2)), remark: "加急件单独交接" },
  ];
}

/** EMS-04 快递对账演示账单（对账口径：一致 / 仅账单 / 仅系统 / 重量差异） */
function demoReconcileBills(): Array<Record<string, unknown>> {
  return [
    {
      id: "9100000000000001",
      billNo: "RC202701001",
      providerCode: "SF",
      providerName: "顺丰速运",
      billMonth: "2027-01",
      totalCount: 12,
      totalAmount: 386.4,
      systemCount: 11,
      matchCount: 9,
      diffCount: 3,
      status: 1,
      reconcileTime: fmt(dayOffset(-2)),
      remark: "渠道 1 月账单，差异 3 票待处理",
    },
    {
      id: "9100000000000002",
      billNo: "RC202612002",
      providerCode: "ZTO",
      providerName: "中通快递",
      billMonth: "2026-12",
      totalCount: 8,
      totalAmount: 156.8,
      systemCount: 8,
      matchCount: 8,
      diffCount: 0,
      status: 3,
      reconcileTime: fmt(dayOffset(-16)),
      confirmTime: fmt(dayOffset(-15)),
      settleTime: fmt(dayOffset(-12)),
      remark: "上月账单无差异，已结算",
    },
  ];
}

/** EMS-04 对账明细演示数据 */
function demoReconcileItems(billId: string): Array<Record<string, unknown>> {
  if (billId !== "9100000000000001") {
    return [
      { id: `${billId}-1`, billId, waybillNo: "ZTO8801202601", billWeight: 6.5, billAmount: 19.6, systemWeight: 6.5, systemPieceCount: 1, systemFound: 1, diffType: 0, handleStatus: 0 },
      { id: `${billId}-2`, billId, waybillNo: "ZTO8801202602", billWeight: 3.2, billAmount: 12.4, systemWeight: 3.2, systemPieceCount: 1, systemFound: 1, diffType: 0, handleStatus: 0 },
      { id: `${billId}-3`, billId, waybillNo: "ZTO8801202603", billWeight: 18.9, billAmount: 42.0, systemWeight: 18.9, systemPieceCount: 3, systemFound: 1, diffType: 0, handleStatus: 0 },
    ];
  }
  return [
    { id: "9200000000000011", billId, waybillNo: "SF771200260101", billWeight: 10.2, billAmount: 26.0, systemWeight: 10.0, systemPieceCount: 1, systemFound: 1, diffType: 0, handleStatus: 0 },
    { id: "9200000000000012", billId, waybillNo: "SF771200260102", billWeight: 2.4, billAmount: 9.5, systemWeight: 2.4, systemPieceCount: 1, systemFound: 1, diffType: 0, handleStatus: 0 },
    { id: "9200000000000013", billId, waybillNo: "SF771200260103", billWeight: 30.0, billAmount: 68.0, systemWeight: 20.0, systemPieceCount: 2, systemFound: 1, diffType: 3, handleStatus: 0 },
    { id: "9200000000000014", billId, waybillNo: "SF771200260104", billWeight: 5.0, billAmount: 12.0, systemWeight: null, systemPieceCount: null, systemFound: 0, diffType: 1, handleStatus: 0 },
    { id: "9200000000000015", billId, waybillNo: "SF771200260105", billWeight: null, billAmount: null, systemWeight: 8.0, systemPieceCount: 1, systemFound: 1, diffType: 2, handleStatus: 2, handleRemark: "渠道确认下期补计费", handleTime: fmt(dayOffset(-2)) },
  ];
}

/** EMS-04 对账单详情壳 */
function demoReconcileDetail(billId: string): Record<string, unknown> | null {
  const bill = demoReconcileBills().find((row) => String(row.id) === billId);
  if (!bill) return null;
  const items = demoReconcileItems(billId);
  return {
    bill,
    items,
    pendingDiff: items.filter((item) => Number(item.diffType) !== 0 && Number(item.handleStatus) === 0).length,
    voided: Number(bill.status) === 4,
  };
}

export type DemoHit =
  | { data: unknown; persisted?: boolean }
  /** raw：接口本身不带 {code,data,msg} 壳（如面单分页 data 数组与 total 平级），原样返回 */
  | { raw: unknown }
  | { binary: true }
  | null;

/**
 * 演示接口路由表：命中返回假数据，未命中由调用方走通用兜底
 */
export function resolveDemo(config: any): DemoHit {
  const url = String(config?.url ?? "").split("?")[0];
  const method = String(config?.method ?? "get").toLowerCase();

  // 认证
  if (url.endsWith("/api/auth/anno/login")) return { data: LOGIN_RESULT };
  if (url.endsWith("/api/auth/anno/logout")) return { data: null };
  if (url.includes("/api/auth/anno/captcha")) return { binary: true };

  // 用户与菜单
  if (url.endsWith("/api/v1/users/me")) return { data: ME };
  if (url.includes("/api/v1/menus/routes")) return { data: routes };

  // 功能菜单：菜单管理页与角色授权页共用同一棵 sys_menu 树
  if (url.endsWith("/api/v1/menus")) return { data: buildMenuTree() };

  // 字典项：/api/v1/dicts/{dictCode}/items 分页与下拉选项
  const dictItemMatch = url.match(/\/api\/v1\/dicts\/([^/?]+)\/items$/);
  if (dictItemMatch) return { data: pageShell(dictItems(dictItemMatch[1]), config) };
  const dictOptionMatch = url.match(/\/api\/v1\/dicts\/([^/?]+)\/items\/options$/);
  if (dictOptionMatch) {
    return { data: dictItems(dictOptionMatch[1]).map((item) => ({ label: item.label, value: item.value })) };
  }

  // 行政区划详情 / 搜索：只回 id+name 会让详情面板整屏 "-"
  if (url.endsWith("/api/auth/area/detail")) {
    const id = Number(config?.params?.id ?? 0);
    return { data: areaFull(id) ?? areaFull(420000) };
  }
  if (url.endsWith("/api/auth/area/search")) {
    const name = String(config?.params?.name ?? "").trim();
    const hits = (name ? AREA_DATA.filter((item) => item.name.includes(name)) : AREA_DATA).slice(0, 20);
    return { data: hits.map((item) => areaFull(item.id)) };
  }

  // 缓存管理：概览 / 命名空间 / 键值 / 键分页，缺了 typeDistribution 页面直接崩
  if (url.endsWith("/api/v1/cache/info")) return { data: CACHE_INFO };
  if (url.endsWith("/api/v1/cache/namespaces")) return { data: CACHE_NAMESPACES };
  if (url.endsWith("/api/v1/cache/value")) {
    const key = String(config?.params?.key ?? "");
    const hit = CACHE_KEYS.find((item) => item.key === key);
    const type = String(hit?.type ?? "string");
    return {
      data: {
        key,
        type,
        ttl: Number(hit?.ttl ?? -1),
        supported: true,
        truncated: false,
        totalSize: type === "string" ? 96 : 6,
        stringValue: type === "string" ? `{"demo":true,"key":"${key}"}` : undefined,
        entries:
          type === "string"
            ? []
            : [
                { field: "dictCode", value: "ORDER_STATUS" },
                { field: "label", value: "待取件" },
                { value: "itxinfei-logistics-demo-1" },
                { member: "demo-member", score: 1 },
              ],
      },
    };
  }
  if (url.endsWith("/api/v1/cache")) {
    if (method === "delete") {
      return { data: { deleted: 12, capped: false, limit: 500 }, persisted: true };
    }
    const pattern = String(config?.params?.pattern ?? "");
    const keys = pattern ? CACHE_KEYS.filter((item) => String(item.key).startsWith(pattern.replace(/\*$/, ""))) : CACHE_KEYS;
    return { data: pageShell(keys, config) };
  }

  // 组织架构 / 岗位：岗位的 orgId 必须能对上组织树的节点 id，否则"所属组织"列只显示编码
  if (url.endsWith("/api/auth/org/tree")) return { data: buildOrgTree() };
  if (url.endsWith("/api/auth/station/page")) return { data: pageShell(STATIONS, config) };

  // 计费规则：列表只给摘要，详情按 ruleKey 回脚本全文；保存/删除/重载回成功态
  if (url.endsWith("/api/manager/charge-rule/page")) return { data: pageShell(chargeRuleRows, config) };
  if (url.endsWith("/api/manager/charge-rule/reload")) return { data: { reloaded: true } };
  if (/\/api\/manager\/charge-rule\/[^/]+\/delete$/.test(url)) return { data: null };
  const chargeRuleId = url.match(/\/api\/manager\/charge-rule\/([^/]+)$/);
  if (chargeRuleId && method === "get") {
    const row = chargeRuleRows.find((item) => item.id === chargeRuleId[1]) ?? chargeRuleRows[0];
    return {
      data: {
        id: row.id,
        ruleKey: row.ruleKey,
        version: row.version,
        status: row.status,
        content: chargeRuleContent(String(row.ruleKey)),
      },
    };
  }
  if (url.endsWith("/api/manager/charge-rule") && method === "post") {
    return { data: { id: "CR202612099", saved: true, reloaded: true, message: "演示环境：规则已保存并重载（未落库）" } };
  }

  // 费率卡：列表回卡头，详情回卡头+明细，发布/停用/启用回成功态
  if (url.endsWith("/api/manager/rate-card/page")) return { data: pageShell(rateCardRows, config) };
  if (/\/api\/manager\/rate-card\/[^/]+\/(publish|disable|enable)$/.test(url)) return { data: null };
  if (url.endsWith("/api/manager/rate-card") && method === "post") return { data: null };
  const rateCardId = url.match(/\/api\/manager\/rate-card\/([^/]+)$/);
  if (rateCardId && method === "get") {
    const card = rateCardRows.find((item) => item.id === rateCardId[1]) ?? rateCardRows[0];
    return { data: { card, items: rateCardItems[String(card.id)] ?? [] } };
  }

  // 证照到期提醒 / 车辆维保登记：页面认 items+counts，pageShell 已同时给 items 与 records
  if (url.endsWith("/api/manager/license-reminder/page")) return { data: pageShell(licenseReminderRows, config) };
  if (/\/api\/manager\/license-reminder\/[^/]+\/deal$/.test(url)) return { data: null };
  if (url.endsWith("/api/manager/truck-maintenance/page")) return { data: pageShell(truckMaintenanceRows, config) };
  if (url.endsWith("/api/manager/truck-maintenance") || /\/api\/manager\/truck-maintenance\/[^/]+$/.test(url)) {
    return { data: null };
  }

  // 消息模板：列表只给正文预览，详情给全文，预览接口回渲染后的样例短信
  if (url.endsWith("/api/manager/message-template/page")) return { data: pageShell(messageTemplateRows, config) };

  // 管理端订单全链路轨迹：batch（调度大屏，逗号分隔 orderIds）先判，再判 full/{orderId}
  if (url.includes("/api/manager/orderTrace/batch")) {
    const rawIds = String((config?.params ?? {}).orderIds ?? "");
    const ids = rawIds.split(",").map((item) => item.trim()).filter(Boolean).slice(0, 100);
    return {
      data: ids.map((id) => demoOrderTrack(id) ?? { orderId: id, orderNo: id, nodes: [], currentNodeIndex: -1 }),
    };
  }
  const orderTraceMatch = url.match(/\/api\/manager\/orderTrace\/full\/([^/?]+)$/);
  if (orderTraceMatch) {
    const traceOrderId = decodeURIComponent(orderTraceMatch[1]);
    return { data: demoOrderTrack(traceOrderId) ?? { orderId: traceOrderId, orderNo: traceOrderId, nodes: [], currentNodeIndex: -1 } };
  }

  // EMS-01/02/03 快递作业：收件清单 / 路由规则 / 装车清单 / 发运交接（page 分支必须排在无 page 的分支前）
  if (url.endsWith("/api/manager/ems/intake/page")) return { data: pageShell(demoEmsIntakeRows(), config) };
  if (url.endsWith("/api/manager/ems/intake/batch") && method === "post") {
    const body: any = bodyOf(config) ?? {};
    const items = Array.isArray(body.items) ? body.items : [];
    return { data: { count: items.length, message: `演示环境：本批 ${items.length} 票已登记并完成路由（未落库）` } };
  }
  if (url.endsWith("/api/manager/ems/rules/page")) return { data: pageShell(demoEmsRuleRows(), config) };
  if (/\/api\/manager\/ems\/rules\/[^/]+\/status$/.test(url)) return { data: true };
  if (url.endsWith("/api/manager/ems/rules") && method === "post") return { data: true };
  if (url.endsWith("/api/manager/ems/sort") && method === "post") return { data: 3 };
  if (url.endsWith("/api/manager/ems/sort-results/page")) return { data: pageShell(demoEmsLoadRows(), config) };
  if (url.endsWith("/api/manager/ems/handover/page")) return { data: pageShell(demoEmsHandoverRows(), config) };
  if (url.endsWith("/api/manager/ems/handover") && method === "post") {
    return { data: { handoverNo: "HO202701003", waybillCount: 3, dispatchTaskCreated: 3 } };
  }

  // EMS-04 快递对账：分页 → 详情 → 动作（顺序不可颠倒，/bill/page 会被详情正则误命中）
  if (url.endsWith("/api/manager/ems/reconcile/bill/page")) {
    const params: any = config?.params ?? {};
    const providerCode = String(params.providerCode ?? "").trim();
    const billMonth = String(params.billMonth ?? "").trim();
    const status = params.status === undefined || params.status === null || params.status === "" ? null : Number(params.status);
    const rows = demoReconcileBills().filter(
      (row) =>
        (!providerCode || String(row.providerCode).toUpperCase().includes(providerCode.toUpperCase())) &&
        (!billMonth || String(row.billMonth) === billMonth) &&
        (status === null || Number(row.status) === status)
    );
    return { data: pageShell(rows, config) };
  }
  if (url.endsWith("/api/manager/ems/reconcile/import")) {
    const body: any = bodyOf(config) ?? {};
    const items = Array.isArray(body.items) ? body.items : [];
    return {
      data: {
        id: "9100000000000099",
        billNo: "RC202701009",
        providerCode: body.providerCode ?? "",
        providerName: body.providerName ?? "",
        billMonth: body.billMonth ?? "",
        totalCount: items.length,
        totalAmount: items.reduce((sum: number, item: any) => sum + Number(item.amount ?? 0), 0),
        systemCount: items.length,
        matchCount: items.length,
        diffCount: 0,
        status: 1,
      },
    };
  }
  const emsReconcileDetailMatch = url.match(/\/api\/manager\/ems\/reconcile\/bill\/([^/?]+)$/);
  if (emsReconcileDetailMatch && method === "get") {
    return { data: demoReconcileDetail(decodeURIComponent(emsReconcileDetailMatch[1])) };
  }
  if (url.includes("/api/manager/ems/reconcile/")) return { data: true };

  if (url.endsWith("/api/manager/message-template/preview")) {
    return {
      data: "演示预览：尊敬的张三，您的快件 XF20261229001 已到达江岸一元路网点，请凭取件码 6688 领取。",
    };
  }
  if (/\/api\/manager\/message-template\/[^/]+\/delete$/.test(url)) return { data: null };
  if (url.endsWith("/api/manager/message-template") && method === "post") return { data: null };
  const tplId = url.match(/\/api\/manager\/message-template\/([^/]+)$/);
  if (tplId && method === "get") {
    const row = messageTemplateRows.find((item) => item.id === tplId[1]) ?? messageTemplateRows[0];
    return { data: { ...row, content: String(row.preview) } };
  }


  // 网点库存看板：页面要三级树数组（KPI 由节点自身 capacity/currentStock 扁平化统计），回分页壳会崩
  if (url.endsWith("/api/manager/outlet/summary")) {
    return {
      data: [
        {
          id: 420100, name: "武汉市", level: 1, orgType: 1, capacity: 0, currentStock: 0, usagePercent: 0, alerted: false,
          children: [
            {
              id: 420102, name: "江岸转运中心", level: 2, orgType: 2, capacity: 8000, currentStock: 6120, usagePercent: 77, alerted: false,
              children: [
                { id: 42010201, name: "江岸一元路网点", level: 3, orgType: 4, capacity: 1200, currentStock: 1086, usagePercent: 91, alerted: true },
                { id: 42010202, name: "江岸大智路自提点", level: 3, orgType: 5, capacity: 600, currentStock: 312, usagePercent: 52, alerted: false },
              ],
            },
            {
              id: 420106, name: "武昌转运中心", level: 2, orgType: 3, capacity: 9000, currentStock: 8420, usagePercent: 94, alerted: true,
              children: [
                { id: 42010601, name: "武昌中南路网点", level: 3, orgType: 4, capacity: 1500, currentStock: 1480, usagePercent: 99, alerted: true },
                { id: 42010602, name: "武昌水果湖自提点", level: 3, orgType: 5, capacity: 500, currentStock: 210, usagePercent: 42, alerted: false },
              ],
            },
            {
              id: 420103, name: "江汉转运中心", level: 2, orgType: 2, capacity: 7000, currentStock: 4300, usagePercent: 61, alerted: false,
              children: [
                { id: 42010301, name: "江汉江汉路网点", level: 3, orgType: 4, capacity: 1000, currentStock: 760, usagePercent: 76, alerted: false },
              ],
            },
          ],
        },
      ],
    };
  }

  // 自提到货明细 + 核销统计 + 取件锁定解封（A-6 /《108》Q-V25）
  const outletStatsMatch = url.match(/\/api\/manager\/outlet\/([^/]+)\/stats$/);
  if (outletStatsMatch) {
    return {
      data: {
        orgId: outletStatsMatch[1],
        arrivedCount: 36,
        verifiedCount: 28,
        verifyRate: 0.78,
        proxyVerifiedCount: 5,
        proxyRatio: 0.14,
        avgPickupMinutes: 62,
        overdue7dCount: 2,
        overdue7dRatio: 0.06,
      },
    };
  }
  const outletArrivalsMatch = url.match(/\/api\/manager\/outlet\/([^/]+)\/arrivals$/);
  if (outletArrivalsMatch) return { data: pageShell(demoOutletArrivals(outletArrivalsMatch[1]), config) };
  const outletLockMatch = url.match(/\/api\/manager\/outlet\/([^/]+)\/arrivals\/([^/]+)\/pickup-lock$/);
  if (outletLockMatch) return { data: demoPickupLock(outletLockMatch[2]) };
  const outletUnlockMatch = url.match(/\/api\/manager\/outlet\/([^/]+)\/arrivals\/([^/]+)\/pickup-unlock$/);
  if (outletUnlockMatch && method === "post") {
    const state = demoPickupLock(outletUnlockMatch[2]);
    demoUnlockedPickups.add(outletUnlockMatch[2]);
    // 解锁接口回报「操作前状态 + 解锁后状态」，页面据此提示「本来就没锁」
    return { data: { ...state, locked: false, lockedBefore: state.locked, remainMinutes: 0, remainingAttempts: 5 } };
  }

  // 在线会话：token 用脱敏串，别把公司名顶进去
  if (url.endsWith("/api/v1/online")) return { data: pageShell(onlineUsers(), config) };
  if (/\/api\/v1\/online\/[^/]+$/.test(url) && method === "delete") return { data: null, persisted: true };

  // 行政区划级联：按 parentId 返回直属下级，parentId 为空时给省级
  if (url.includes("/api/auth/area/children")) {
    const parentId = Number(config?.params?.parentId ?? 0) || 0;
    return {
      data: AREA_DATA.filter((item) => item.parentId === parentId).map((item) => ({
        ...(areaFull(item.id) ?? {}),
        id: item.id,
        parentId: item.parentId,
        name: item.name,
        level: item.level,
        // 有下级才允许展开，避免树节点点开是空的
        leaf: !AREA_DATA.some((child) => child.parentId === item.id),
      })),
    };
  }

  // 下拉选项：录单表单要选货物类型、车型，缺了这两个接口表单直接卡住选不了
  if (url.endsWith("/api/manager/common/goodsType/simple")) {
    return {
      data: [
        { id: "GT01", name: "文件 / 票据", unit: "件" },
        { id: "GT02", name: "服装百货", unit: "箱" },
        { id: "GT03", name: "家电数码", unit: "件" },
        { id: "GT04", name: "五金配件", unit: "托" },
        { id: "GT05", name: "冷链生鲜", unit: "箱" },
      ],
    };
  }
  if (url.endsWith("/api/manager/common/truckType/simple")) {
    return {
      data: TRUCK_TYPES.map((item) => ({
        id: item.id,
        name: item.name,
        allowableLoad: item.allowableLoad,
        allowableVolume: item.allowableVolume,
      })),
    };
  }

  // 授权状态：演示站按已激活返回，避免"体验版 / 购买商业授权"提示打断观感
  if (url.endsWith("/api/v1/license/status")) {
    return {
      data: {
        status: "VALID",
        activated: true,
        licensee: "心飞物流（演示实例）",
        type: "ENTERPRISE",
        instances: 25,
        issuedAt: dayOffset(-30).getTime(),
        expiresAt: dayOffset(335).getTime(),
        source: "FILE",
        fingerprintMasked: "3F2A **** **** 8C71",
        message: "授权有效",
      },
    };
  }

  // 工作台
  if (url.endsWith("/api/manager/dashboard/overview")) return { data: OVERVIEW };
  if (url.endsWith("/api/manager/dashboard/trend")) return { data: trend() };
  if (url.endsWith("/api/manager/dashboard/todo")) return { data: TODO };
  if (url.includes("/api/manager/dashboard/bigscreen/summary")) return { data: BIGSCREEN };

  // 运营大屏：轨迹与告警这三个 netty 端点在真实库里的量太少，演示站给满一整张运力网，
  // 否则地图只剩底图、轨迹面板没有车可选、告警面板只有四行。
  if (url.includes("/api/netty-service/trace/latestAll")) return { data: latestLocations() };
  if (url.includes("/api/netty-service/trace/replay")) {
    return { data: buildTraceReplay(String(config?.params?.businessId ?? "")) };
  }
  if (url.includes("/api/netty-service/trace/page")) {
    const items = latestLocations();
    return { data: { items, total: items.length, pages: 1, page: 1, pageSize: items.length } };
  }
  if (url.endsWith("/api/netty-service/alarm")) {
    const all = buildAlarms();
    const pendingOnly = String(config?.params?.status ?? "") === "0";
    const rows = pendingOnly ? all.filter((item) => item.status === 0) : all;
    const pageSize = Number(config?.params?.pageSize ?? 20) || 20;
    return { data: { items: rows.slice(0, pageSize), total: rows.length, pages: 1, page: 1, pageSize } };
  }

  // 订单
  // 车型：手写规格表，避免通用生成器把尺寸/准载/货物类型填成公司名
  if (url.endsWith("/api/manager/transfor-center/bussiness/truckType/page")) {
    return { data: pageShell(TRUCK_TYPES, config) };
  }
  // 车辆档案：id/车牌/车队与 netty 实时轨迹 TRACE_SPEC 严格对齐，
  // 调度工作台用 businessId join 档案补载重/容积/车型，否则右栏全部“载重未知”
  if (url.endsWith("/api/manager/transfor-center/bussiness/truck/page")) {
    const profiles: [string, number, number][] = [
      ["4.2 米厢式", 5000, 18],
      ["6.8 米厢式", 10000, 38],
      ["9.6 米厢式", 18000, 55],
      ["13 米高栏", 31000, 75],
      ["17.5 米平板", 32000, 90],
      ["9.6 米冷藏", 16000, 48],
    ];
    const brands = ["东风", "解放", "重汽", "陕汽"];
    const rows = TRACE_SPEC.map(([id, plate, team], i) => {
      const [typeName, load, volume] = profiles[i % profiles.length];
      return {
        id,
        licensePlate: plate,
        brand: brands[i % brands.length],
        allowableLoad: load,
        allowableVolume: volume,
        deviceGpsId: `GPS-${2000 + i}`,
        onlineStatus: i < 12 ? 1 : 2,
        lastHeartbeatTime: fmt(new Date()),
        name: `心飞运力${String(i + 1).padStart(2, "0")}`,
        truckType: { id: `TT-${1000 + i}`, name: typeName },
        fleet: { id: `F-${1000 + i}`, name: team },
      };
    });
    return { data: pageShell(rows, config) };
  }
  // 承运商详情是 {carrier, trucks, drivers} 三段结构，直接回列表行会导致 detail.carrier 为 undefined
  const carrierDetailMatch = url.match(/\/api\/manager\/carrier\/([^/]+)$/);
  if (carrierDetailMatch && method === "get" && !/^(page|capacity|truck|driver)$/.test(carrierDetailMatch[1])) {
    const id = carrierDetailMatch[1];
    const rows = demoPages["/api/manager/carrier/page"]?.rows ?? [];
    const row = rows.find((item) => String(item.id) === id) ?? rows[0] ?? {};
    return {
      data: {
        carrier: { ...row, id: row.id ?? id, status: 1, contactName: "王强", contactPhone: "13800000111", licenseNo: "鄂交运管许可 4201****" },
        trucks: [
          { id: 1, carrierId: row.id, licensePlate: "鄂A·D1234", truckTypeId: "TT-1000", allowableLoad: 18000, allowableVolume: 42, status: 1 },
          { id: 2, carrierId: row.id, licensePlate: "鄂A·D5678", truckTypeId: "TT-1001", allowableLoad: 32000, allowableVolume: 68, status: 1 },
        ],
        drivers: [
          { id: 1, carrierId: row.id, name: "张伟", phone: "13800000111", licenseNo: "4201**********1234", status: 1 },
          { id: 2, carrierId: row.id, name: "刘洋", phone: "13900000222", licenseNo: "4201**********5678", status: 1 },
        ],
      },
    };
  }

  // 司机结算详情是 {settlement, details} 两段结构
  const settleDetailMatch = url.match(/\/api\/manager\/driver-settlement\/([^/]+)$/);
  if (settleDetailMatch && method === "get" && !/^(page|export)$/.test(settleDetailMatch[1])) {
    const id = settleDetailMatch[1];
    const rows = demoPages["/api/manager/driver-settlement/page"]?.rows ?? [];
    const row = rows.find((item) => String(item.id) === id) ?? rows[0] ?? {};
    return {
      data: {
        settlement: {
          ...row,
          id: row.id ?? id,
          settleNo: row.settleNo ?? `JS${id}`,
          driverName: row.driverName ?? "张伟",
          plateNo: "鄂A·D1234",
          periodStart: row.periodStart ?? "2026-11-01",
          periodEnd: row.periodEnd ?? "2026-11-30",
          tripCount: 12,
          baseWage: 3600,
          tripFee: 1860,
          allowance: 260,
          deduction: 120,
          totalAmount: 5600,
          status: 1,
        },
        details: [
          { id: 1, tripNo: "TR20261128001", route: "武汉 → 长沙", distance: 358.2, amount: 460, settleDate: "2026-11-28" },
          { id: 2, tripNo: "TR20261129002", route: "武汉 → 南昌", distance: 392.6, amount: 520, settleDate: "2026-11-29" },
          { id: 3, tripNo: "TR20261130003", route: "武汉 → 郑州", distance: 516.4, amount: 680, settleDate: "2026-11-30" },
        ],
      },
    };
  }

  // 承运商应付月结对账单：按演示行实时聚合，字段与 OMS monthlySummary 的 Map 一致
  // 不加这段会落到下面「详情兜底」，把一行应付当成对账单返回，四张汇总卡全是 0
  if (url.endsWith("/api/manager/payable/monthly-summary")) {
    const allRows = (demoPages["/api/manager/payable/page"]?.rows ?? []) as Array<Record<string, any>>;
    const carrierId = String(config?.params?.carrierId ?? "");
    const month = String(config?.params?.month ?? "");
    const items = allRows.filter(
      (row) => String(row.carrierId ?? "") === carrierId && String(row.createTime ?? "").startsWith(month)
    );
    const total = (rows: Array<Record<string, any>>) =>
      Math.round(rows.reduce((acc, row) => acc + Number(row.amount ?? 0), 0) * 100) / 100;
    const byStatus = (status: number) => items.filter((row) => Number(row.status) === status);
    return {
      data: {
        carrierId,
        month,
        payableCount: items.length,
        totalAmount: total(items),
        pendingCount: byStatus(0).length,
        pendingAmount: total(byStatus(0)),
        confirmedCount: byStatus(1).length,
        confirmedAmount: total(byStatus(1)),
        writtenOffCount: byStatus(2).length,
        writtenOffAmount: total(byStatus(2)),
        unconfirmedAmount: total(byStatus(0)),
        items,
      },
    };
  }

  // 承运商应付导出：前端按首行键序拼 CSV，演示给固定中文表头（列序对齐后端白名单）
  if (url.endsWith("/api/manager/payable/monthly-export")) {
    const allRows = (demoPages["/api/manager/payable/page"]?.rows ?? []) as Array<Record<string, any>>;
    const carrierId = String(config?.params?.carrierId ?? "");
    const month = String(config?.params?.month ?? "");
    return {
      data: allRows
        .filter((row) => String(row.carrierId ?? "") === carrierId && String(row.createTime ?? "").startsWith(month))
        .map((row) => ({
          "应付单号": row.payableNo,
          "运输任务": row.tranOrderId,
          "承运商ID": row.carrierId,
          "金额": Number(row.amount ?? 0).toFixed(2),
          "口径": row.priceSource === "RATE_CARD" ? "费率卡" : "固定价",
          "状态": row.status === 0 ? "待确认" : row.status === 1 ? "已确认" : "已核销",
          "确认时间": row.confirmTime ?? "",
          "生成时间": row.createTime ?? "",
        })),
    };
  }

  // 决策日志导出：前端按 JSON 行数组拼 CSV
  if (url.endsWith("/api/manager/decision-log/export")) {
    return { data: demoPages["/api/manager/decision-log/page"]?.rows ?? [] };
  }

  // 订单详情里的货物 / 费用子表：页面按数组渲染，回分页壳会直接崩
  if (url.endsWith("/api/manager/order-manager/cargo")) {
    return {
      data: [
        { id: 1, name: "服装百货", goodsTypeId: "GT02", quantity: 12, unit: "箱", weight: 240, volume: 3.6, cargoValue: 18600, cargoBarcode: "CB20261201001", remark: "防潮" },
        { id: 2, name: "家电数码", goodsTypeId: "GT03", quantity: 6, unit: "件", weight: 180, volume: 2.4, cargoValue: 32400, cargoBarcode: "CB20261201002", remark: "轻放" },
        { id: 3, name: "五金配件", goodsTypeId: "GT04", quantity: 4, unit: "托", weight: 320, volume: 1.8, cargoValue: 9600, cargoBarcode: "CB20261201003", remark: "" },
      ],
    };
  }
  if (url.endsWith("/api/manager/order-fee/list")) {
    return {
      data: [
        { id: 1, feeName: "基础运费", amount: 1860, source: 1, calcBasis: "计费重量 740kg × 2.5 元/kg", operatorName: "系统", createTime: "2026-11-30 09:12:00" },
        { id: 2, feeName: "燃油附加费", amount: 55.8, source: 1, calcBasis: "基础运费 × 3%", operatorName: "系统", createTime: "2026-11-30 09:12:00" },
        { id: 3, feeName: "上楼费", amount: 80, source: 2, calcBasis: "人工录入：6 楼无电梯", operatorName: "李伟", createTime: "2026-11-30 14:26:00" },
      ],
    };
  }

  // 运输看板聚合：六阶段 + 任务/运单状态分布，缺字段时页面 computed 直接崩（详情兜底会错回一行任务）
  if (url.endsWith("/api/manager/transport-task-manager/board")) {
    return {
      data: {
        stages: [
          { key: "DISPATCH", name: "调度分配", count: 12, drillType: "task", drillField: "status", drillStatuses: [1] },
          { key: "ASSIGN", name: "已分配", count: 8, drillType: "task", drillField: "status", drillStatuses: [2] },
          { key: "DEPART", name: "已发车", count: 15, drillType: "task", drillField: "status", drillStatuses: [3] },
          { key: "TRANSIT", name: "运输在途", count: 23, drillType: "transportOrder", drillField: "schedulingStatus", drillStatuses: [3] },
          { key: "ARRIVE", name: "到达网点", count: 6, drillType: "transportOrder", drillField: "schedulingStatus", drillStatuses: [4, 5] },
          { key: "DELIVER", name: "签收交付", count: 31, drillType: "transportOrder", drillField: "schedulingStatus", drillStatuses: [6] },
        ],
        taskStatusCounts: [
          { code: 1, name: "待分配", count: 12 },
          { code: 2, name: "已分配", count: 8 },
          { code: 3, name: "已发车", count: 15 },
          { code: 4, name: "运输中", count: 23 },
          { code: 5, name: "已完成", count: 40 },
        ],
        transportOrderStatusCounts: [
          { code: 1, name: "待调度", count: 10 },
          { code: 2, name: "已调度", count: 14 },
          { code: 3, name: "在途", count: 23 },
          { code: 4, name: "到达", count: 6 },
          { code: 5, name: "派送中", count: 9 },
          { code: 6, name: "已签收", count: 31 },
        ],
      },
    };
  }

  // 运输任务详情：点位与装载计划同样是数组
  if (/\/api\/manager\/transport-task-manager\/point\//.test(url)) {
    return {
      data: [
        { id: 1, name: "武汉运营中心", type: 1, arriveTime: "2026-11-30 08:20:00", leaveTime: "2026-11-30 09:05:00", status: 2 },
        { id: 2, name: "黄冈营业部", type: 2, arriveTime: "2026-11-30 12:40:00", leaveTime: "2026-11-30 13:15:00", status: 2 },
        { id: 3, name: "广州转运中心", type: 3, arriveTime: "2026-12-01 06:10:00", leaveTime: "", status: 1 },
      ],
    };
  }
  // ===== 承运商固定路线包月（FTL-02）：协议 / 月度试算 / 出账 / 核销单状态流转 =====
  if (url.includes("/api/manager/dispatch/carrier-route-monthly")) {
    return demoRouteMonthly(url, method, config);
  }
  // ===== 配载方案（POD-07）：分页 / 详情 / 运费分摊读写 =====
  if (url.endsWith("/api/manager/dispatch/load-plan/page")) {
    return {
      data: { items: DEMO_LOAD_PLANS, counts: DEMO_LOAD_PLANS.length, pages: 1, page: 1, pagesize: 10 },
    };
  }
  // ===== 配载方案（FTL-01）：整车多点装卸的停靠序列读写与现场打卡 =====
  const lpStopActionMatch = url.match(
    /\/api\/manager\/dispatch\/load-plan\/([^/]+)\/stops\/([^/]+)\/(arrive|complete|skip)(?:\?\S*)?$/
  );
  if (lpStopActionMatch) {
    const planId = lpStopActionMatch[1];
    const stopId = lpStopActionMatch[2];
    const action = lpStopActionMatch[3];
    const plan = DEMO_LOAD_PLANS.find((item) => item.id === planId);
    const stops = demoStopsSaved[planId];
    if (!plan || !stops) {
      return { data: { planId, stops: [], totalStops: 0, stopsEmpty: true } };
    }
    const target = stops.find((stop) => String(stop.id) === stopId);
    if (target) {
      const now = new Date().toISOString().slice(0, 19);
      if (action === "arrive") {
        target.status = 1;
        target.statusText = "已到达";
        target.actualArriveTime = now;
      } else if (action === "complete") {
        target.status = 2;
        target.statusText = "已完成";
        target.actualArriveTime = target.actualArriveTime ?? now;
        target.actualLeaveTime = now;
      } else {
        target.status = 3;
        target.statusText = "已跳过";
        target.skipReason = String(config.params?.reason ?? "演示跳过");
        target.actualLeaveTime = now;
      }
    }
    return { data: demoStopsView(plan, stops), persisted: true };
  }

  const lpStopsMatch = url.match(/\/api\/manager\/dispatch\/load-plan\/([^/]+)\/stops(\/generate)?(?:\?\S*)?$/);
  if (lpStopsMatch) {
    const planId = lpStopsMatch[1];
    const plan = DEMO_LOAD_PLANS.find((item) => item.id === planId);
    if (!plan) {
      return { data: { planId, stops: [], totalStops: 0, stopsEmpty: true } };
    }
    if (method === "get") {
      return { data: demoStopsView(plan, demoStopsSaved[planId] ?? []) };
    }
    if (lpStopsMatch[2]) {
      demoStopsSaved[planId] = demoGenerateStops(plan);
      return { data: demoStopsView(plan, demoStopsSaved[planId]), persisted: true };
    }
    const payload = bodyOf(config);
    const stops = (payload?.stops ?? []).map((stop: any, index: number) => ({
      id: `${planId}-S${index + 1}`,
      seq: index + 1,
      stopType: Number(stop.stopType ?? 1),
      stopTypeText: Number(stop.stopType) === 2 ? "卸货" : Number(stop.stopType) === 3 ? "装卸" : "装货",
      orgId: stop.orgId,
      orgName: stop.orgName,
      address: stop.address,
      contactName: stop.contactName,
      contactPhone: stop.contactPhone,
      planArriveTime: stop.planArriveTime,
      status: 0,
      statusText: "待执行",
      remark: stop.remark,
      items: (stop.items ?? []).map((item: any) => ({
        ...item,
        actionText: Number(item.action) === 1 ? "装货" : "卸货",
      })),
    }));
    demoStopsSaved[planId] = stops;
    return { data: demoStopsView(plan, stops), persisted: true };
  }

  const lpFreightMatch = url.match(/\/api\/manager\/dispatch\/load-plan\/([^/]+)\/freight(?:\/preview)?$/);
  if (lpFreightMatch) {
    const planId = lpFreightMatch[1];
    const plan = DEMO_LOAD_PLANS.find((item) => item.id === planId);
    if (!plan) {
      return { data: { planId, items: [] } };
    }
    if (method === "get") {
      return { data: demoFreightSaved[planId] ?? { planId, items: [] } };
    }
    const payload = bodyOf(config);
    // 演示不做错误路径：负数由前端拦下，这里统一收敛到非负
    const totalFreight = Math.max(0, Number(payload?.totalFreight ?? 0) || 0);
    const strategy = String(payload?.strategy ?? "WEIGHT").toUpperCase();
    const result = demoAllocateFreight(plan, totalFreight, strategy);
    if (url.endsWith("/preview")) {
      return { data: { ...result, preview: true } };
    }
    const batchNo = `POD07-${Date.now()}`;
    const saved = {
      ...result,
      preview: false,
      batchNo,
      items: result.items.map((item) => ({ ...item, batchNo })),
    };
    demoFreightSaved[planId] = saved;
    return { data: saved, persisted: true };
  }
  const lpDetailMatch = url.match(/\/api\/manager\/dispatch\/load-plan\/([^/]+)$/);
  if (lpDetailMatch && method === "get") {
    const plan = DEMO_LOAD_PLANS.find((item) => item.id === lpDetailMatch[1]);
    if (plan) {
      return { data: plan };
    }
  }
  if (/\/api\/manager\/dispatch\/load-plan\/task\//.test(url)) {
    return {
      data: [
        { id: 1, orderNo: "XFTMS20261130001", plateNo: "鄂A·D1234", driverName: "张伟", planQuantity: 12, loadedQuantity: 12, status: 2 },
        { id: 2, orderNo: "XFTMS20261130002", plateNo: "鄂A·D1234", driverName: "张伟", planQuantity: 6, loadedQuantity: 6, status: 2 },
      ],
    };
  }

  // 司机/用户简表：车队编辑弹窗要拿数组做已选校验
  if (url.endsWith("/api/manager/common/user/simple")) {
    return {
      data: [
        { id: 12, name: "李伟", account: "dispatcher01", phone: "13800000111" },
        { id: 18, name: "周敏", account: "kefu02", phone: "13900000222" },
        { id: 23, name: "陈立", account: "finance03", phone: "13700000333" },
        { id: 31, name: "赵强", account: "warehouse01", phone: "13600000444" },
      ],
    };
  }

  if (url.endsWith("/api/manager/order-manager/order/page")) {
    return { data: queryOrders(config) };
  }
  if (url.endsWith("/api/manager/order-manager/order/orderMsg")) {
    const payload = bodyOf(config);
    const sameProvince =
      String(payload?.senderProvinceId ?? "").slice(0, 2) === String(payload?.receiverProvinceId ?? "").slice(0, 2);
    const distance = sameProvince ? 18.6 : 358.2;
    const amount = estimateAmount(payload, distance);
    return { data: { amount: amount.toFixed(2), distance } };
  }
  // 新建订单：必须放在详情匹配之前，否则 /order/create 会被当成 id=create 的详情
  if (url.endsWith("/api/manager/order-manager/order/create")) {
    return { data: createOrder(bodyOf(config)), persisted: true };
  }
  // 订单的拼车运费分摊依据（POD-07）：跨全部已分摊方案按订单聚合，一个客户可跨多车
  const orderFreightShareMatch = url.match(
    /\/api\/manager\/order-manager\/order\/([^/]+)\/freight-share(?:\?\S*)?$/
  );
  if (orderFreightShareMatch && method === "get") {
    const orderId = orderFreightShareMatch[1];
    const items: Array<Record<string, any>> = [];
    for (const saved of Object.values(demoFreightSaved)) {
      for (const item of saved.items ?? []) {
        if (String(item.orderId) !== String(orderId)) continue;
        items.push({
          ...item,
          planId: saved.planId,
          totalFreight: saved.totalFreight,
          basisTotal: saved.basisTotal,
        });
      }
    }
    return {
      data: {
        orderId,
        planCount: new Set(items.map((item) => item.planId)).size,
        allocatedSum: items.reduce((sum, item) => sum + Number(item.shareAmount ?? 0), 0),
        items,
      },
    };
  }
  const orderActionMatch = url.match(/\/api\/manager\/order-manager\/order\/([^/]+)\/(cancel|pay|reprice)$/);
  if (orderActionMatch) {
    const [, id, action] = orderActionMatch;
    const state = getState();
    const index = state.orders.findIndex((o) => o.id === id);
    if (index >= 0) {
      if (action === "cancel") {
        state.orders[index] = {
          ...state.orders[index],
          status: 12,
          cancelReason: String(bodyOf(config)?.reason ?? "演示环境取消"),
          cancelTime: fmt(new Date()),
        } as OrderRecord;
      }
      if (action === "pay") {
        state.orders[index] = { ...state.orders[index], paymentStatus: 2 } as OrderRecord;
      }
      if (action === "reprice") {
        const current = Number(state.orders[index].amount ?? 0);
        state.orders[index] = {
          ...state.orders[index],
          amount: Math.round(current * 1.06 * 100) / 100,
        } as OrderRecord;
      }
      commit();
    }
    if (action === "cancel") return { data: { warnings: [] }, persisted: true };
    if (action === "reprice") return { data: { amount: state.orders[index]?.amount ?? 0 }, persisted: true };
    return { data: null, persisted: true };
  }
  const orderDetailMatch = url.match(/\/api\/manager\/order-manager\/order\/([^/]+)$/);
  if (orderDetailMatch && method === "get") {
    return { data: orderDetail(orderDetailMatch[1]) };
  }
  if (orderDetailMatch && method === "post") {
    return { data: updateOrder(orderDetailMatch[1], bodyOf(config)), persisted: true };
  }

  // 表单中心：「表单数据」页需要 render（提动态列）+ 提交数据，缺这段从菜单进来就是一张空表
  const formRenderMatch = url.match(/\/api\/v1\/forms\/([^/]+)\/render$/);
  if (formRenderMatch) {
    return { data: demoFormRender(decodeURIComponent(formRenderMatch[1])) };
  }
  const formDataDetailMatch = url.match(/\/api\/v1\/forms\/([^/]+)\/data\/([^/]+)$/);
  if (formDataDetailMatch && method === "get") {
    const rows = demoFormRows(decodeURIComponent(formDataDetailMatch[1]));
    const row = rows.find((item) => String(item.id) === formDataDetailMatch[2]) ?? rows[0];
    return { data: { ...row, formJson: JSON.stringify(demoFormRule()) } };
  }
  const formDataMatch = url.match(/\/api\/v1\/forms\/([^/]+)\/data$/);
  if (formDataMatch && method === "get") {
    return { data: pageShell(demoFormRows(decodeURIComponent(formDataMatch[1])), config) };
  }

  // 电子面单：后端 raw 分页（data 数组与 total 平级、无 code 壳）+ 详情 / 打印 / 补生成
  if (url.endsWith("/api/manager/waybill/list")) {
    const params = config?.params ?? {};
    const page = Number(params.page ?? 1) || 1;
    const size = Number(params.pageSize ?? 10) || 10;
    const rows = demoWaybillRows;
    return { raw: { data: rows, total: rows.length, pages: 1, current: page, size } };
  }
  const waybillPrintMatch = url.match(/\/api\/manager\/waybill\/([^/]+)\/print$/);
  if (waybillPrintMatch && method === "post") {
    const row = demoWaybillRows.find((r) => String(r.id) === waybillPrintMatch[1]) ?? demoWaybillRows[0];
    return {
      data: { ...row, status: 1, printCount: Number(row.printCount ?? 0) + 1, lastPrintAt: fmt(new Date()) },
    };
  }
  const waybillRegenMatch = url.match(/\/api\/manager\/waybill\/([^/]+)\/regenerate$/);
  if (waybillRegenMatch && method === "post") {
    return { data: { ...demoWaybillRows[0], id: `WB${waybillRegenMatch[1]}`, orderId: Number(waybillRegenMatch[1]) } };
  }
  const waybillDetailMatch = url.match(/\/api\/manager\/waybill\/([^/]+)$/);
  if (waybillDetailMatch && method === "get") {
    const row = demoWaybillRows.find((r) => String(r.id) === waybillDetailMatch[1]) ?? demoWaybillRows[0];
    return { data: { ...row, htmlContent: demoWaybillHtml(row) } };
  }

  // 面单模板：raw 分页 + 详情（含模板源码）+ 预览（用面单样例渲染）
  if (url.endsWith("/api/manager/waybill/template/page")) {
    const params = config?.params ?? {};
    const page = Number(params.page ?? 1) || 1;
    const size = Number(params.pageSize ?? 10) || 10;
    const rows = demoWaybillTemplateRows;
    return { raw: { data: rows, total: rows.length, pages: 1, current: page, size } };
  }
  if (url.endsWith("/api/manager/waybill/template/preview") && method === "post") {
    return { data: { html: demoWaybillHtml({ orderNo: "YD20261227001", transportOrderNo: "YF20261226003" }), sample: true } };
  }
  const waybillTemplateMatch = url.match(/\/api\/manager\/waybill\/template\/([^/]+)$/);
  if (waybillTemplateMatch && method === "get") {
    const row =
      demoWaybillTemplateRows.find((r) => String(r.id) === waybillTemplateMatch[1]) ?? demoWaybillTemplateRows[0];
    return { data: { ...row, htmlContent: row.htmlContent || demoWaybillHtml({}) } };
  }

  // 线下收款核对（状态 0/1/2，页面按 status === 0 才给确认/争议动作）
  if (url.endsWith("/api/manager/finance/cash-receipt/page")) {
    return { data: pageShell(demoCashReceiptRows, config) };
  }
  // 对公到账核销 + 未结算应收单下拉
  if (url.endsWith("/api/manager/finance/offline-payment/page")) {
    return { data: pageShell(demoOfflinePaymentRows, config) };
  }
  if (url.endsWith("/api/manager/finance/offline-payment/settlement-options")) {
    return { data: demoSettlementOptions };
  }
  // 成本票据（审核 PENDING/APPROVED/REJECTED、归集 PENDING/COLLECTED/SKIPPED）
  if (url.endsWith("/api/manager/finance/cost-expense/page")) {
    return { data: pageShell(demoCostExpenseRows, config) };
  }

  // 村级按件补贴（111）：规则分页/详情/增删改 + 月结分页/生成重算/详情/审核
  // 写操作只改内存样例，刷新即回初始数据（与其他演示页一致）
  if (url.endsWith("/api/manager/subsidy/rules/page")) {
    return { data: pageShell(demoSubsidyRuleRows, config) };
  }
  if (url.endsWith("/api/manager/subsidy/rules") && method === "post") {
    demoSubsidyRuleRows.unshift({
      id: 300 + demoSubsidyRuleRows.length,
      currency: "CNY",
      enabled: 1,
      effectiveTo: null,
      subsidyType: 1,
      stationLevel: 2,
      orgType: 0,
      minCount: 0,
      ...(config?.data ?? {}),
    });
    return { data: true };
  }
  const subsidyRuleMatch = url.match(/\/api\/manager\/subsidy\/rules\/([^/]+)$/);
  if (subsidyRuleMatch && method === "get") {
    return { data: demoSubsidyRuleRows.find((r) => String(r.id) === subsidyRuleMatch[1]) ?? demoSubsidyRuleRows[0] };
  }
  if (subsidyRuleMatch && method === "put") {
    const row = demoSubsidyRuleRows.find((r) => String(r.id) === subsidyRuleMatch[1]);
    if (row) Object.assign(row, config?.data ?? {});
    return { data: true };
  }
  if (subsidyRuleMatch && method === "delete") {
    const idx = demoSubsidyRuleRows.findIndex((r) => String(r.id) === subsidyRuleMatch[1]);
    if (idx >= 0) demoSubsidyRuleRows.splice(idx, 1);
    return { data: true };
  }

  if (url.endsWith("/api/manager/settlement/subsidy/page")) {
    return { data: pageShell(demoSubsidySettlementRows, config) };
  }
  if (url.endsWith("/api/manager/settlement/subsidy/calculate") && method === "post") {
    const params = config?.params ?? config?.data ?? {};
    const month = String(params.month ?? "2026-11");
    demoSubsidySettlementRows.unshift({
      id: 300 + demoSubsidySettlementRows.length,
      settleNo: `BT${month.replace("-", "")}0004`,
      orgId: 34,
      orgName: "武汉洪山区光谷村级驿站",
      statMonth: month,
      pieceCount: 1640,
      unitAmount: 0.8,
      amount: 1312,
      ruleName: "村级驿站基础按件补贴（二级及以下）",
      status: 0,
      createTime: "2026-12-30 09:12:00",
      remark: "本次重算新生成",
    });
    return {
      data: {
        month,
        orgTotal: 18,
        settledCount: 4,
        belowThresholdCount: 2,
        noRuleCount: 3,
        skippedAuditedCount: 1,
        totalAmount: 5920.8,
      },
    };
  }
  const subsidyApproveMatch = url.match(/\/api\/manager\/settlement\/subsidy\/([^/]+)\/approve$/);
  if (subsidyApproveMatch && method === "post") {
    const row = demoSubsidySettlementRows.find((r) => String(r.id) === subsidyApproveMatch[1]);
    if (row) {
      row.status = 1;
      row.auditRemark = String(config?.params?.auditRemark ?? "财务复核通过");
    }
    return { data: true };
  }
  const subsidySettlementMatch = url.match(/\/api\/manager\/settlement\/subsidy\/([^/]+)$/);
  if (subsidySettlementMatch && method === "get") {
    const row =
      demoSubsidySettlementRows.find((r) => String(r.id) === subsidySettlementMatch[1]) ?? demoSubsidySettlementRows[0];
    const details = demoSubsidySettlementDetails.filter((d) => String(d.settlementId) === String(row.id));
    return { data: { settlement: row, details: details.length ? details : demoSubsidySettlementDetails.slice(0, 2) } };
  }

  // 异常理赔：分页；导出接口页面会直接遍历行数组组 CSV，必须回真数组
  if (url.endsWith("/api/manager/exception-claim/page")) {
    return { data: pageShell(demoExceptionClaimRows, config) };
  }
  if (url.endsWith("/api/manager/exception-claim/export")) {
    return { data: [] };
  }

  // 客服工单：强状态机 + 枚举字段，走专用样例与内存筛选（见 complaintRows）
  if (url.endsWith("/api/manager/complaint/page")) {
    return { data: queryComplaints(config) };
  }

  // 报价单：GET 分页 + GET /{id} 详情（编辑/详情需要 items 明细）
  if (url.endsWith("/api/manager/quotation/page")) {
    return { data: queryQuotations(config) };
  }
  const quotationDetail = url.match(/\/api\/manager\/quotation\/([^/]+)$/);
  if (quotationDetail && method === "get") {
    return { data: quotationRows.find((r) => String(r.id) === quotationDetail[1]) ?? quotationRows[0] };
  }

  // 应急处置：POST /page（筛选在 body）+ GET /{id} 详情（页面会用详情结果覆盖行，必须返回对象）
  if (url.endsWith("/api/manager/emergency-disposal/page") && method === "post") {
    return { data: queryEmergency(config) };
  }
  const emergencyDetail = url.match(/\/api\/manager\/emergency-disposal\/([^/]+)$/);
  if (emergencyDetail && method === "get") {
    return { data: emergencyRows.find((r) => String(r.id) === emergencyDetail[1]) ?? emergencyRows[0] };
  }

  // 调度工作台聚合：POST /dispatch/board/page 返回裸 DispatchBoard（页面直接取 orders/lines/summary，不能套分页壳）
  if (url.endsWith("/api/manager/dispatch/board/page")) {
    return { data: dispatchBoard };
  }
  // 人工排线分页
  if (url.endsWith("/api/manager/route-plan/page")) {
    return { data: pageShell(routePlanRows, config) };
  }
  // 人工排线详情：结构为 { plan, orders }
  const routePlanDetail = url.match(/\/api\/manager\/route-plan\/([^/]+)$/);
  if (routePlanDetail && method === "get") {
    const plan = routePlanRows.find((r) => String(r.id) === routePlanDetail[1]) ?? routePlanRows[0];
    return { data: { plan, orders: routePlanOrderMap[String(plan.id)] ?? [] } };
  }
  // 线路方案：工作台点选起终点时返回候选线路数组
  const dispatchLineMatch = url.match(/\/api\/manager\/dispatch\/line\/[^/]+\/[^/]+$/);
  if (dispatchLineMatch && method === "get") {
    return { data: dispatchBoard.lines };
  }

  // 线路类型：用规范演示数据覆盖 pages.json 生成快照（*TypeName 数字、status=2 等问题），列表 + 详情
  if (url.endsWith("/api/manager/transfor-center/bussiness/transportLineType/page")) {
    return { data: pageShell(lineTypeRows, config) };
  }
  const lineTypeDetail = url.match(/\/api\/manager\/transfor-center\/bussiness\/transportLineType\/([^/]+)$/);
  if (lineTypeDetail && method === "get") {
    return { data: lineTypeRows.find((r) => String(r.id) === lineTypeDetail[1]) ?? lineTypeRows[0] };
  }

  // 逐页演示数据：scripts/gen-demo-pages.py 按各页表格列定义生成，保证单元格不空
  const pageEntry = (demoPages as Record<string, DemoPageEntry>)[url];
  if (pageEntry) {
    if (url === "/api/v1/menus") return { data: buildMenuTree() };
    return { data: pageEntry.kind === "page" ? pageShell(pageEntry.rows, config) : pageEntry.rows };
  }

  // 详情兜底：GET /{id} 没有专用数据时，从同名列表里捞同一行，避免详情页读到 undefined 崩掉
  if (method === "get") {
    const segments = url.split("/").filter(Boolean);
    const last = segments[segments.length - 1] ?? "";
    if (!/^(page|list|tree|options|my|simple|simple-list|check)$/.test(last)) {
      const base = "/" + segments.slice(0, -1).join("/");
      const pages = demoPages as Record<string, DemoPageEntry>;
      const candidates = [pages[base + "/page"], pages[base]];
      const rows = candidates.find((entry) => entry && entry.rows?.length)?.rows;
      if (rows) {
        const wanted = String(config?.params?.id ?? last);
        return { data: rows.find((row) => String(row.id) === wanted) ?? rows[0] };
      }
    }
  }

  if (isWrite(method, url)) return { data: WRITE_OK, persisted: false };

  // 下拉选项类接口一律返回空数组，避免页面渲染异常
  if (/\/options$|\/tree$|\/simple-list$/.test(url)) return { data: [] };

  // 剩余读接口统一空分页，表格显示标准空态
  return { data: emptyPage(config) };
}

// ==================== FTL-02 承运商固定路线包月：演示数据与处理 ====================

function demoMonthDay(offsetMonths: number, day: number): string {
  return fmt(new Date(TODAY.getFullYear(), TODAY.getMonth() + offsetMonths, day), false);
}

/** 当月 yyyy-MM */
function demoBillingMonth(offsetMonths = 0): string {
  return demoMonthDay(offsetMonths, 1).slice(0, 7);
}

/**
 * 包月协议样例：覆盖「含趟次 + 超趟单价」与「不限趟」两种计费形态，状态覆盖生效与已终止。
 * 承运商/线路名称取演示口径真实名称，避免出现「承运商 undefined」这类空值格。
 */
const DEMO_ROUTE_MONTHLY: Array<Record<string, any>> = [
  {
    id: "RM2027001",
    carrierId: "C3001",
    carrierName: "武汉捷运物流有限公司",
    transportLineId: "L307",
    transportLineName: "武汉江岸-武昌",
    tripsId: "T407",
    tripsName: "江岸-武昌 08:00 班次",
    periodStart: demoMonthDay(-6, 1),
    periodEnd: demoMonthDay(6, 28),
    monthlyAmount: 12000,
    includedTrips: 2,
    excessUnitPrice: 480,
    settleDay: 5,
    status: 1,
    remark: "月结，含每月 2 趟，超出按 480 元/趟加收",
    createTime: `${demoMonthDay(-6, 2)} 09:20:00`,
  },
  {
    id: "RM2027002",
    carrierId: "C3002",
    carrierName: "湖北顺驰运输有限公司",
    transportLineId: "L301",
    transportLineName: "京沪干线",
    tripsId: null,
    tripsName: null,
    periodStart: demoMonthDay(-3, 1),
    periodEnd: demoMonthDay(9, 28),
    monthlyAmount: 36000,
    includedTrips: null,
    excessUnitPrice: null,
    settleDay: 8,
    status: 1,
    remark: "整条线路所有车次不限趟，月包干",
    createTime: `${demoMonthDay(-3, 2)} 10:05:00`,
  },
  {
    id: "RM2026009",
    carrierId: "C3003",
    carrierName: "鄂州安达货运部",
    transportLineId: "L314",
    transportLineName: "武汉枢纽-鄂州接驳",
    tripsId: "T411",
    tripsName: "鄂州接驳 14:00 班次",
    periodStart: demoMonthDay(-9, 1),
    periodEnd: demoMonthDay(-1, 28),
    monthlyAmount: 6800,
    includedTrips: 20,
    excessUnitPrice: 320,
    settleDay: 10,
    status: 0,
    terminateReason: "承运商线路调整，改走区域支线",
    terminateTime: `${demoMonthDay(-1, 20)} 16:40:00`,
    remark: "已终止，历史核销单保留",
    createTime: `${demoMonthDay(-9, 3)} 08:30:00`,
  },
];

/** 核销单样例：上月一张已确认，用于演示详情与结算入口 */
const DEMO_ROUTE_BILLS: Array<Record<string, any>> = (() => {
  const lastMonth = demoBillingMonth(-1);
  const monthly = DEMO_ROUTE_MONTHLY[0];
  return [
    {
      id: "RB2026010001",
      billNo: `RTM${lastMonth.replace("-", "")}001`,
      monthlyId: monthly.id,
      carrierId: monthly.carrierId,
      carrierName: monthly.carrierName,
      transportLineId: monthly.transportLineId,
      transportLineName: monthly.transportLineName,
      billingMonth: lastMonth,
      billingStart: `${lastMonth}-01`,
      billingEnd: `${lastMonth}-28`,
      monthlyAmount: 12000,
      includedTrips: 2,
      excessUnitPrice: 480,
      tripCount: 3,
      excessTrips: 1,
      excessAmount: 480,
      totalAmount: 12480,
      status: 1,
      confirmTime: `${demoMonthDay(-1, 28)} 11:15:00`,
      remark: monthly.remark,
      createTime: `${demoMonthDay(-1, 27)} 18:05:00`,
    },
  ];
})();

/** 核销单逐趟明细（键＝核销单 id） */
const demoRouteBillDetails: Record<string, Array<Record<string, any>>> = {};

/** 本期趟次样例：按协议趟次数量造已发车趟次（演示口径，不与配载方案联动） */
function demoRouteTripRows(monthly: Record<string, any>, billingMonth: string): Array<Record<string, any>> {
  const count = monthly.id === "RM2027002" ? 4 : 3;
  const rows: Array<Record<string, any>> = [];
  for (let i = 0; i < count; i += 1) {
    const day = String(3 + i * 2).padStart(2, "0");
    rows.push({
      loadPlanId: `${monthly.id}-LP${i + 1}`,
      planNo: `LP${billingMonth.replace("-", "")}${101 + i}`,
      truckId: `T${501 + i}`,
      departTime: `${billingMonth}-${day} 08:00:00`,
      tripSeq: i + 1,
    });
  }
  return rows;
}

/** 月度试算：超趟数＝max(0, 趟次−含趟次)，不限趟不产超趟费 */
function demoRoutePreview(monthly: Record<string, any>, billingMonth: string): Record<string, any> {
  const included = monthly.includedTrips ?? null;
  const unitPrice = Number(monthly.excessUnitPrice ?? 0);
  const monthlyAmount = Number(monthly.monthlyAmount ?? 0);
  const baseTrips = demoRouteTripRows(monthly, billingMonth);
  const excessTrips = included == null ? 0 : Math.max(0, baseTrips.length - included);
  const excessAmount = Number((excessTrips * unitPrice).toFixed(2));
  const trips = baseTrips.map((row, index) => {
    const isExcess = included != null && index + 1 > included;
    return { ...row, excessFlag: isExcess ? 1 : 0, amount: isExcess ? unitPrice.toFixed(2) : "0.00" };
  });
  const lastDay = new Date(Number(billingMonth.slice(0, 4)), Number(billingMonth.slice(5, 7)), 0).getDate();
  return {
    monthlyId: monthly.id,
    carrierId: monthly.carrierId,
    carrierName: monthly.carrierName,
    transportLineId: monthly.transportLineId,
    transportLineName: monthly.transportLineName,
    tripsId: monthly.tripsId ?? null,
    tripsName: monthly.tripsName ?? null,
    billingMonth,
    billingStart: `${billingMonth}-01`,
    billingEnd: `${billingMonth}-${String(lastDay).padStart(2, "0")}`,
    monthlyAmount,
    includedTrips: included,
    excessUnitPrice: monthly.excessUnitPrice ?? null,
    tripCount: trips.length,
    excessTrips,
    excessAmount,
    totalAmount: Number((monthlyAmount + excessAmount).toFixed(2)),
    settledExcludedCount: 0,
    trips,
  };
}

/** MyBatis-Plus Page 形态（records/total/current/size/pages），与后端分页壳保持一致 */
function mpPageShell(rows: Array<Record<string, any>>, config: any): Record<string, any> {
  const params = config?.params ?? {};
  const page = Number(params.page ?? 1) || 1;
  const size = Number(params.pageSize ?? 10) || 10;
  const start = (page - 1) * size;
  return {
    records: rows.slice(start, start + size),
    total: rows.length,
    size,
    current: page,
    pages: Math.max(1, Math.ceil(rows.length / size)),
  };
}

function demoRouteMonthly(url: string, method: string, config: any): { data: any; persisted?: boolean } {
  const BASE = "/api/manager/dispatch/carrier-route-monthly";
  const path = url.split("?")[0];
  const params = config?.params ?? {};

  // 核销单分页（必须先于 /bill/{id} 详情匹配）
  if (path.endsWith(`${BASE}/bill/page`)) {
    let rows = DEMO_ROUTE_BILLS.slice();
    if (params.carrierId) rows = rows.filter((row) => String(row.carrierId) === String(params.carrierId));
    if (params.billingMonth) rows = rows.filter((row) => row.billingMonth === String(params.billingMonth));
    if (params.monthlyId) rows = rows.filter((row) => String(row.monthlyId) === String(params.monthlyId));
    if (params.status !== undefined && params.status !== null && params.status !== "") {
      rows = rows.filter((row) => String(row.status) === String(params.status));
    }
    return { data: mpPageShell(rows, config) };
  }

  // 协议分页
  if (path.endsWith(`${BASE}/page`)) {
    let rows = DEMO_ROUTE_MONTHLY.slice();
    if (params.carrierId) rows = rows.filter((row) => String(row.carrierId) === String(params.carrierId));
    if (params.transportLineId) {
      rows = rows.filter((row) => String(row.transportLineId) === String(params.transportLineId));
    }
    if (params.status !== undefined && params.status !== null && params.status !== "") {
      rows = rows.filter((row) => String(row.status) === String(params.status));
    }
    if (params.keyword) {
      const keyword = String(params.keyword);
      rows = rows.filter((row) =>
        [row.carrierName, row.transportLineName, row.tripsName, row.remark].some((value) =>
          String(value ?? "").includes(keyword)
        )
      );
    }
    return { data: mpPageShell(rows, config) };
  }

  // 新增 / 编辑协议
  if (path.endsWith(`${BASE}/save`) && method === "post") {
    const payload = bodyOf(config) ?? {};
    const id = String(payload.id ?? `RM${Date.now()}`);
    const exists = DEMO_ROUTE_MONTHLY.find((row) => String(row.id) === id);
    const record: Record<string, any> = {
      id,
      carrierId: payload.carrierId,
      carrierName: payload.carrierName ?? exists?.carrierName ?? `承运商 ${payload.carrierId}`,
      transportLineId: payload.transportLineId,
      transportLineName: payload.transportLineName ?? exists?.transportLineName ?? `线路 ${payload.transportLineId}`,
      tripsId: payload.tripsId ?? null,
      tripsName: payload.tripsName ?? null,
      periodStart: payload.periodStart,
      periodEnd: payload.periodEnd,
      monthlyAmount: Number(payload.monthlyAmount ?? 0),
      includedTrips: payload.includedTrips ?? null,
      excessUnitPrice: payload.includedTrips ? payload.excessUnitPrice ?? null : null,
      settleDay: payload.settleDay ?? null,
      status: exists?.status ?? 1,
      terminateReason: exists?.terminateReason ?? null,
      terminateTime: exists?.terminateTime ?? null,
      remark: payload.remark ?? "",
      createTime: exists?.createTime ?? fmt(new Date()),
    };
    if (exists) {
      DEMO_ROUTE_MONTHLY.splice(DEMO_ROUTE_MONTHLY.indexOf(exists), 1, record);
    } else {
      DEMO_ROUTE_MONTHLY.unshift(record);
    }
    return { data: record, persisted: true };
  }

  // 终止协议
  const terminateMatch = path.match(/carrier-route-monthly\/([^/]+)\/terminate$/);
  if (terminateMatch && method === "post") {
    const monthly = DEMO_ROUTE_MONTHLY.find((row) => String(row.id) === terminateMatch[1]);
    if (monthly) {
      monthly.status = 0;
      monthly.terminateReason = String(params.reason ?? "演示环境终止");
      monthly.terminateTime = fmt(new Date());
    }
    return { data: Boolean(monthly), persisted: true };
  }

  // 月度试算
  const previewMatch = path.match(/carrier-route-monthly\/([^/]+)\/bill-preview$/);
  if (previewMatch && method === "get") {
    const monthly = DEMO_ROUTE_MONTHLY.find((row) => String(row.id) === previewMatch[1]);
    if (!monthly) {
      return { data: null };
    }
    return { data: demoRoutePreview(monthly, String(params.billingMonth ?? demoBillingMonth())) };
  }

  // 出核销单
  const generateMatch = path.match(/carrier-route-monthly\/([^/]+)\/bill$/);
  if (generateMatch && method === "post") {
    const monthly = DEMO_ROUTE_MONTHLY.find((row) => String(row.id) === generateMatch[1]);
    if (!monthly) {
      return { data: null };
    }
    const billingMonth = String(params.billingMonth ?? demoBillingMonth());
    const preview = demoRoutePreview(monthly, billingMonth);
    const seq = String(DEMO_ROUTE_BILLS.length + 1).padStart(3, "0");
    const bill: Record<string, any> = {
      id: `RB${Date.now()}`,
      billNo: `RTM${billingMonth.replace("-", "")}${seq}`,
      monthlyId: monthly.id,
      carrierId: monthly.carrierId,
      carrierName: monthly.carrierName,
      transportLineId: monthly.transportLineId,
      transportLineName: monthly.transportLineName,
      billingMonth,
      billingStart: preview.billingStart,
      billingEnd: preview.billingEnd,
      monthlyAmount: preview.monthlyAmount,
      includedTrips: preview.includedTrips,
      excessUnitPrice: preview.excessUnitPrice,
      tripCount: preview.tripCount,
      excessTrips: preview.excessTrips,
      excessAmount: preview.excessAmount,
      totalAmount: preview.totalAmount,
      status: 0,
      remark: monthly.remark,
      createTime: fmt(new Date()),
    };
    DEMO_ROUTE_BILLS.unshift(bill);
    demoRouteBillDetails[bill.id] = preview.trips;
    return { data: bill, persisted: true };
  }

  // 核销单状态流转：确认 / 登记结算 / 作废
  const billActionMatch = path.match(/carrier-route-monthly\/bill\/([^/]+)\/(confirm|settle|void)$/);
  if (billActionMatch && method === "post") {
    const bill = DEMO_ROUTE_BILLS.find((row) => String(row.id) === billActionMatch[1]);
    if (!bill) {
      return { data: false };
    }
    if (billActionMatch[2] === "confirm") {
      bill.status = 1;
      bill.confirmTime = fmt(new Date());
    } else if (billActionMatch[2] === "settle") {
      bill.status = 2;
      bill.settleTime = fmt(new Date());
    } else {
      bill.status = 3;
      bill.voidReason = String(params.reason ?? "演示环境作废");
      bill.voidTime = fmt(new Date());
      delete demoRouteBillDetails[bill.id];
    }
    return { data: true, persisted: true };
  }

  // 核销单详情（含逐趟明细）
  const billDetailMatch = path.match(/carrier-route-monthly\/bill\/([^/]+)$/);
  if (billDetailMatch && method === "get") {
    const bill = DEMO_ROUTE_BILLS.find((row) => String(row.id) === billDetailMatch[1]) ?? DEMO_ROUTE_BILLS[0];
    if (!bill) {
      return { data: { bill: null, details: [] } };
    }
    const details =
      demoRouteBillDetails[bill.id] ??
      demoRoutePreview(
        DEMO_ROUTE_MONTHLY.find((row) => String(row.id) === String(bill.monthlyId)) ?? DEMO_ROUTE_MONTHLY[0],
        String(bill.billingMonth),
      ).trips;
    return { data: { bill, details } };
  }

  return { data: null };
}
