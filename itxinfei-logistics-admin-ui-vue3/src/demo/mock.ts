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
    receiverPhone: "138****6621",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420111", name: "洪山区" },
    senderAddress: "关山大道 355 号 光谷软件园 C6 栋",
    senderName: "心飞供应链（武汉）",
    senderPhone: "027-8765****",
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
    receiverPhone: "139****2208",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420102", name: "江岸区" },
    senderAddress: "沿江大道 66 号 江城明珠 3 栋",
    senderName: "武汉吉泰机电",
    senderPhone: "027-8233****",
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
    receiverPhone: "186****9034",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420103", name: "江汉区" },
    senderAddress: "青年路 308 号 泛海国际 SOHO 城",
    senderName: "武汉云途电商仓",
    senderPhone: "027-8551****",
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
    receiverPhone: "137****4419",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420112", name: "东西湖区" },
    senderAddress: "吴家山台商投资区 机电产业园 5 号库",
    senderName: "武汉中科精密",
    senderPhone: "027-8399****",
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
    receiverPhone: "135****7712",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420106", name: "武昌区" },
    senderAddress: "徐东大街 100 号 中冶南方大厦",
    senderName: "武汉文印图文",
    senderPhone: "027-8722****",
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
    receiverPhone: "158****3367",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420104", name: "硚口区" },
    senderAddress: "解放大道 218 号 汉正街 市场 3 号仓",
    senderName: "汉正街服饰批发",
    senderPhone: "027-8375****",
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
    receiverPhone: "130****5528",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420107", name: "青山区" },
    senderAddress: "和平大道 1288 号 武钢大厦",
    senderName: "武汉恒信工贸",
    senderPhone: "027-8655****",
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
    receiverPhone: "136****8813",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420112", name: "东西湖区" },
    senderAddress: "金银湖路 18 号 科技园 2 号库",
    senderName: "武汉光谷电子",
    senderPhone: "027-8466****",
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
    receiverPhone: "187****4790",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420105", name: "汉阳区" },
    senderAddress: "龙阳大道 王家湾 家居广场 5 号馆",
    senderName: "武汉欧派家居",
    senderPhone: "027-8488****",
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
    receiverPhone: "150****6620",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420111", name: "洪山区" },
    senderAddress: "黄家湖大学城 创业街 6 号",
    senderName: "武汉智联设备",
    senderPhone: "027-8799****",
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
    receiverPhone: "132****1184",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420103", name: "江汉区" },
    senderAddress: "江汉路 步行街 中心百货 4 层",
    senderName: "武汉潮玩数码",
    senderPhone: "027-8272****",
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
    receiverPhone: "189****7751",
    senderProvince: { id: "420000", name: "湖北省" },
    senderCity: { id: "420100", name: "武汉市" },
    senderCounty: { id: "420112", name: "东西湖区" },
    senderAddress: "临空港大道 保税物流中心 B 库",
    senderName: "武汉跨境仓",
    senderPhone: "027-8336****",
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

/** 字典项池：按字典编码给出符合业务语义的选项 */
const DICT_ITEMS: Record<string, string[]> = {
  ORDER_STATUS: ["待取件", "已取件", "待装车", "运输中", "待派送", "已签收", "拒收", "已取消"],
  PAY_METHOD: ["预结", "到付", "月结"],
  TRANSPORT_TYPE: ["同城", "城际"],
  ALARM_TYPE: ["超速", "长时间停留", "偏离线路", "温度异常"],
  FEE_TYPE: ["基础运费", "装卸费", "冷链附加费", "上楼费"],
  TRUCK_STATUS: ["空闲", "运输中", "维修中", "停用"],
  BILL_TYPE: ["运费账单", "结算单", "发票"],
  SETTLE_STATUS: ["待结算", "已结算", "已核销"],
};

function dictItems(code: string) {
  const labels = DICT_ITEMS[code] ?? ["常规", "加急", "次日达", "当日达"];
  const tags = ["primary", "success", "warning", "danger", "info"];
  return labels.map((label, i) => ({
    id: `${code}-${i + 1}`,
    label,
    value: String(i + 1),
    tagType: tags[i % tags.length],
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

type DemoPageEntry = { rows: Record<string, unknown>[]; total: number; method: string; kind: string };

/** 把逐页假数据包成各页面能读懂的分页壳（items/records/list + counts/total 全给） */
function pageShell(rows: Record<string, unknown>[], config: any) {
  const params = config?.data ?? config?.params ?? {};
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

/** 未知写操作统一返回成功空值 */
const WRITE_OK = null;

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
    ["心飞供应链", "138****0111", "1", "12.6", "2026-12-20", "整批同城配送，上午到仓", "李伟"],
    ["江城物流", "139****0222", "2", "8.4", "2026-12-21", "冷链，全程 2-8℃", "周敏"],
    ["中科精密", "137****0333", "3", "26.0", "2026-12-22", "大件设备，需随车吊", "陈立"],
    ["恒信商贸", "136****0444", "1", "5.2", "2026-12-23", "轻抛货，按体积计费", "赵强"],
    ["长江电子", "135****0555", "2", "15.8", "2026-12-24", "高价值电子件，需签收回单", "孙倩"],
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

export type DemoHit = { data: unknown; persisted?: boolean } | { binary: true } | null;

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
  // 承运商详情是 {carrier, trucks, drivers} 三段结构，直接回列表行会导致 detail.carrier 为 undefined
  const carrierDetailMatch = url.match(/\/api\/manager\/carrier\/([^/]+)$/);
  if (carrierDetailMatch && method === "get" && !/^(page|capacity|truck|driver)$/.test(carrierDetailMatch[1])) {
    const id = carrierDetailMatch[1];
    const rows = demoPages["/api/manager/carrier/page"]?.rows ?? [];
    const row = rows.find((item) => String(item.id) === id) ?? rows[0] ?? {};
    return {
      data: {
        carrier: { ...row, id: row.id ?? id, status: 1, contactName: "王强", contactPhone: "138****0111", licenseNo: "鄂交运管许可 4201****" },
        trucks: [
          { id: 1, carrierId: row.id, licensePlate: "鄂A·D1234", truckTypeId: "TT-1000", allowableLoad: 18000, allowableVolume: 42, status: 1 },
          { id: 2, carrierId: row.id, licensePlate: "鄂A·D5678", truckTypeId: "TT-1001", allowableLoad: 32000, allowableVolume: 68, status: 1 },
        ],
        drivers: [
          { id: 1, carrierId: row.id, name: "张伟", phone: "138****0111", licenseNo: "4201**********1234", status: 1 },
          { id: 2, carrierId: row.id, name: "刘洋", phone: "139****0222", licenseNo: "4201**********5678", status: 1 },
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
        { id: 12, name: "李伟", account: "dispatcher01", phone: "138****0111" },
        { id: 18, name: "周敏", account: "kefu02", phone: "139****0222" },
        { id: 23, name: "陈立", account: "finance03", phone: "137****0333" },
        { id: 31, name: "赵强", account: "warehouse01", phone: "136****0444" },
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
