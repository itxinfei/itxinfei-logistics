/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://github.com/itxinfei/itxinfei-logistics
 * 描述：快递员端演示假数据层——按接口路径返回本地数据，不发任何后端请求
 */

import { bootstrap, commit, resetDemoData } from './store.js';

/* ============================================
 * 演示模式（VITE_DEMO=true 时生效）
 * 只在构建演示页时启用；正常开发/生产构建里该分支不会产生网络请求以外的行为。
 * 契约：request 已把 code===0 解包，本层直接返回 data 部分。
 * ============================================ */

const DEMO_FLAG = (import.meta.env && import.meta.env.VITE_DEMO) === 'true';

export const isDemo = () => DEMO_FLAG;

/** 未匹配接口的占位返回（避免页面因 undefined 崩） */
export const DEMO_MISS = Symbol('demo-miss');

const pad = (n) => String(n).padStart(2, '0');
const fmt = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
const hoursAgo = (n) => {
  const d = new Date();
  d.setHours(d.getHours() - n, 0, 0, 0);
  return fmt(d);
};

export const DEMO_USER = {
  id: 2001,
  userId: 2001,
  name: '李强',
  nickname: '李强',
  account: 'admin',
  mobile: '13800138001',
  phoneNumber: '13800138001',
  roleCode: 'COURIER',
  roleName: '快递员',
  stationName: '武汉洪山直营网点',
  courierCode: 'KDD-WH-0217',
  tenantCode: 'xinfei',
};

/* ---------- 取派任务 ---------- */
const SENDER = (name, phone, company, address) => ({ name, phoneNumber: phone, company, address });

const SEED_TASKS = [
  {
    id: 'PD20261130001',
    orderNumber: 'XFTMS20261130001',
    status: 1,
    taskType: 1,
    senderName: '王建国',
    receiverName: '陈晓明',
    senderAddress: '武汉市洪山区珞喻路 152 号 · 光谷创业大厦 3 楼',
    receiverAddress: '武汉市武昌区中南路 8 号 · 中商广场 B 座 1201',
    goodsTypeName: '文件资料',
    weight: 0.8,
    quantity: 1,
    paymentMethod: '月结',
    amount: 12.0,
    createdAt: hoursAgo(2),
  },
  {
    id: 'PD20261130002',
    orderNumber: 'XFTMS20261130002',
    status: 1,
    taskType: 1,
    senderName: '赵敏',
    receiverName: '刘洋',
    senderAddress: '武汉市江夏区光谷大道 77 号 · 金融港 A1 栋 5 层',
    receiverAddress: '武汉市汉阳区龙阳大道 36 号 · 王家湾摩尔城 2 号门',
    goodsTypeName: '电子产品',
    weight: 3.2,
    quantity: 2,
    paymentMethod: '寄付现结',
    amount: 36.0,
    createdAt: hoursAgo(3),
  },
  {
    id: 'PD20261130003',
    orderNumber: 'XFTMS20261130003',
    status: 2,
    taskType: 1,
    senderName: '周婷',
    receiverName: '孙浩',
    senderAddress: '武汉市洪山区关山大道 1 号 · 泛悦城 T2 写字楼 18 层',
    receiverAddress: '武汉市青山区和平大道 1288 号 · 奥山世纪城 3 栋 1602',
    goodsTypeName: '日用百货',
    weight: 5.6,
    quantity: 3,
    paymentMethod: '到付',
    amount: 48.0,
    createdAt: hoursAgo(5),
  },
  {
    id: 'PD20261130004',
    orderNumber: 'XFTMS20261130004',
    status: 4,
    taskType: 1,
    senderName: '马超',
    receiverName: '何静',
    senderAddress: '武汉市东湖高新区高新大道 666 号 · 光谷生物城 C 区',
    receiverAddress: '武汉市江汉区解放大道 688 号 · 武汉广场 2208',
    goodsTypeName: '服装鞋帽',
    weight: 2.1,
    quantity: 1,
    paymentMethod: '月结',
    amount: 22.0,
    createdAt: hoursAgo(9),
  },
  {
    id: 'PD20261130005',
    orderNumber: 'XFTMS20261130005',
    status: 1,
    taskType: 2,
    senderName: '心飞物流武汉分拨中心',
    receiverName: '吴倩',
    senderAddress: '武汉市东西湖区走马岭大道 9 号 · 分拨中心 2 号库',
    receiverAddress: '武汉市硚口区中山大道 238 号 · 汉正街饰品城 4 楼',
    goodsTypeName: '饰品配件',
    weight: 1.4,
    quantity: 4,
    paymentMethod: '月结',
    amount: 18.0,
    createdAt: hoursAgo(1),
  },
  {
    id: 'PD20261130006',
    orderNumber: 'XFTMS20261130006',
    status: 2,
    taskType: 2,
    senderName: '心飞物流武汉分拨中心',
    receiverName: '郑凯',
    senderAddress: '武汉市东西湖区走马岭大道 9 号 · 分拨中心 2 号库',
    receiverAddress: '武汉市洪山区雄楚大道 888 号 · 光谷中心城 K 区 6 栋',
    goodsTypeName: '办公用品',
    weight: 7.8,
    quantity: 6,
    paymentMethod: '到付',
    amount: 65.0,
    createdAt: hoursAgo(4),
  },
  {
    id: 'PD20261130007',
    orderNumber: 'XFTMS20261130007',
    status: 3,
    taskType: 2,
    senderName: '心飞物流武汉分拨中心',
    receiverName: '黄磊',
    senderAddress: '武汉市东西湖区走马岭大道 9 号 · 分拨中心 2 号库',
    receiverAddress: '武汉市江岸区沿江大道 128 号 · 时代广场 1 座 902',
    goodsTypeName: '食品礼盒',
    weight: 4.5,
    quantity: 2,
    paymentMethod: '寄付现结',
    amount: 42.0,
    createdAt: hoursAgo(6),
  },
  {
    id: 'PD20261130008',
    orderNumber: 'XFTMS20261130008',
    status: 4,
    taskType: 2,
    senderName: '心飞物流武汉分拨中心',
    receiverName: '林芳',
    senderAddress: '武汉市东西湖区走马岭大道 9 号 · 分拨中心 2 号库',
    receiverAddress: '武汉市武昌区徐东大街 158 号 · 群星城 5 楼 512',
    goodsTypeName: '母婴用品',
    weight: 2.8,
    quantity: 1,
    paymentMethod: '月结',
    amount: 26.0,
    createdAt: hoursAgo(11),
  },
];

const TASK_LIST = () => state.tasks;

/* ---------- 演示状态：首次访问落种子，之后以签收/入库/异常上报为准 ---------- */
const state = bootstrap({ tasks: SEED_TASKS, reports: [], seq: 0 });

/* ---------- 路由节点 ---------- */
const ROUTE_NODES = [
  { agencyName: '武汉洪山直营网点 · 已揽收', arrivalTime: hoursAgo(3), lng: 114.402, lat: 30.517 },
  { agencyName: '武汉光谷中转场 · 已发出', arrivalTime: hoursAgo(2), lng: 114.436, lat: 30.489 },
  { agencyName: '武汉武昌分拨中心 · 在途', arrivalTime: hoursAgo(1), lng: 114.316, lat: 30.546 },
  { agencyName: '武昌中南路配送站 · 派送中', arrivalTime: hoursAgo(0), lng: 114.335, lat: 30.553 },
];

/* ---------- 今日末端路线（《109》§4.3）：seq 升序，未排线（seq=null）排最后 ---------- */
const TERMINAL_ORGS = ['武汉洪山直营网点', '武汉光谷中转场', '武昌中南路配送站', '汉阳王家湾配送站'];

function buildTerminalRoute() {
  // 只演示未签收的待办点；顺序号与网点坐标是假数据，真实顺序由 dispatch 排线写入 route_seq
  const todo = TASK_LIST().filter((t) => t.status !== 4).slice(0, 7);
  return todo.map((t, i) => ({
    taskId: t.id,
    orderId: t.orderNumber,
    taskType: t.taskType,
    status: t.status,
    // 最后一条留 seq=null，演示「未排线」兜底展示
    seq: i === todo.length - 1 ? null : i + 1,
    orgId: 1001 + i,
    orgName: TERMINAL_ORGS[i % TERMINAL_ORGS.length],
    lng: (114.3 + i * 0.01).toFixed(4),
    lat: (30.5 + i * 0.01).toFixed(4),
  }));
}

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

/** 上传接口的演示返回值（签收照片 / 电子签名） */
export const DEMO_ATTACHMENT = {
  id: '/static/logo-120.png',
  url: '/static/logo-120.png',
};

/* ---------- 计数 ---------- */
function countBy(taskType, status) {
  return TASK_LIST().filter((t) => {
    if (taskType != null && t.taskType !== taskType) return false;
    if (status != null && t.status !== status) return false;
    return true;
  }).length;
}

/* ---------- 任务详情 ---------- */
function detailOf(id) {
  const list = TASK_LIST();
  const t = list.find((x) => x.id === id || x.orderNumber === id) || list[0];
  if (!t) return {};
  return {
    id: t.id,
    orderNumber: t.orderNumber,
    status: t.status,
    taskType: t.taskType,
    goodsTypeName: t.goodsTypeName,
    weight: t.weight,
    quantity: t.quantity,
    paymentMethod: t.paymentMethod,
    amount: t.amount,
    createdAt: t.createdAt,
    sender: SENDER(t.senderName, '13800138001', '武汉光谷科技园有限公司', t.senderAddress),
    receiver: SENDER(t.receiverName, '13800138002', '中商广场管理有限公司', t.receiverAddress),
  };
}

/** 按任务号 / 订单号查任务；签收、入库接口传的是订单号 */
function findTask(key) {
  const k = String(key || '');
  return state.tasks.find((t) => t.id === k || t.orderNumber === k) || null;
}

/** 按路径匹配返回 data（未匹配返回 DEMO_MISS） */
export function resolveDemo(url = '', method = 'GET', data = {}) {
  const path = String(url).split('?')[0];
  const m = String(method).toUpperCase();

  // 鉴权
  if (path.includes('/auth/anno/login')) {
    return { token: { token: 'demo-token-courier-2026', expire: 7200 }, user: DEMO_USER };
  }
  if (path.includes('/auth/anno/logout')) {
    return {};
  }

  // 计数（首页 status 为空取全部；绩效页带 status=4 + date）
  if (path.includes('/courier/count')) {
    const taskType = data && data.taskType != null ? Number(data.taskType) : null;
    const status = data && data.status != null ? Number(data.status) : null;
    return { count: countBy(taskType, status) };
  }

  // 个人资料
  if (path.includes('/user/profile')) {
    return { ...DEMO_USER };
  }

  // 任务分页
  if (path.includes('/courier/pickupDispatch')) {
    const taskType = data && data.taskType != null ? Number(data.taskType) : null;
    const status = data && data.status != null ? Number(data.status) : null;
    const page = Number(data && data.page) || 1;
    const pagesize = Number(data && data.pagesize) || 10;
    const filtered = TASK_LIST().filter((t) => {
      if (taskType != null && t.taskType !== taskType) return false;
      if (status != null && t.status !== status) return false;
      return true;
    });
    const items = filtered.slice((page - 1) * pagesize, page * pagesize).map((t) => ({
      id: t.id,
      orderNumber: t.orderNumber,
      status: t.status,
      taskType: t.taskType,
      sender: t.senderName,
      receiver: t.receiverName,
      senderAddress: t.senderAddress,
      receiverAddress: t.receiverAddress,
    }));
    return { items, counts: filtered.length };
  }

  // 抢单池（DIS-01）：演示数据没有「待人工分配」任务，返回空池使入口不出现
  if (path.includes('/courier/grabPool')) {
    return { items: [], counts: 0, page: 1, pagesize: 10, pages: 0 };
  }

  // 任务详情 / 路由
  if (path.includes('/courier/detail')) {
    return detailOf(data && data.id);
  }
  // 今日末端路线（《109》§4.3）：必须排在 /courier/route 之前，避免被前缀匹配抢走
  if (path.includes('/courier/terminal-route/today')) {
    return buildTerminalRoute();
  }
  if (path.includes('/courier/route')) {
    return { items: ROUTE_NODES };
  }

  // 运费试算
  if (path.includes('/courier/totalPrice')) {
    return { totalPrice: 36.0, freight: 31.0, insured: 5.0 };
  }

  // 状态流转（签收 / 入库 / 交接）：真改任务状态并落盘，刷新后列表与计数跟着变
  if (path.includes('/courier/delivered/')) {
    // 路径：/courier/delivered/{tranOrderId}/{1 签收 | 0 拒收}
    const parts = path.split('/').filter(Boolean);
    const tranOrderId = parts[parts.length - 2];
    const signFlag = String(parts[parts.length - 1]);
    const task = findTask(tranOrderId);
    if (task) {
      task.status = 4;
      task.signStatus = signFlag === '1' ? 1 : 2;
      task.signRemark = (data && data.signRemark) || (signFlag === '1' ? '本人签收' : '客户拒收');
      task.signPictures = (data && data.signPictures) || [];
      commit();
    }
    return { success: true };
  }
  if (path.includes('/courier/warehousing/')) {
    const parts = path.split('/').filter(Boolean);
    const task = findTask(parts[parts.length - 1]);
    if (task && (task.status || 0) < 3) {
      task.status = 3;
      commit();
    }
    return { success: true };
  }
  if (path.includes('/courier/handover/')) {
    return { success: true };
  }

  // 身份证核验
  if (path.includes('/courier/verifyIdCard')) {
    return { pass: true, verified: true, message: '核验通过，身份信息一致' };
  }

  // 异常上报
  if (path.includes('/courier/exception/report')) {
    const reportNo = 'EX' + Date.now();
    state.reports.push({ id: reportNo, ...(data || {}), createdAt: hoursAgo(0) });
    commit();
    return { success: true, reportNo };
  }

  // 轨迹（最新 / 回放）
  if (path.includes('/trace/latest')) {
    return { lng: 114.335, lat: 30.553, time: hoursAgo(0) };
  }
  if (path.includes('/trace/replay')) {
    return ROUTE_NODES.map((n, i) => ({ lng: n.lng, lat: n.lat, time: n.arrivalTime, seq: i + 1 }));
  }

  // 基础数据
  if (path.includes('/common/area/simple')) {
    return [
      { id: 420100, name: '武汉市', parentId: 420000 },
      { id: 420111, name: '洪山区', parentId: 420100 },
      { id: 420106, name: '武昌区', parentId: 420100 },
      { id: 420105, name: '汉阳区', parentId: 420100 },
      { id: 420102, name: '江岸区', parentId: 420100 },
    ];
  }
  if (path.includes('/goodsType/all')) {
    return [
      { id: 1, name: '文件资料' },
      { id: 2, name: '电子产品' },
      { id: 3, name: '日用百货' },
      { id: 4, name: '服装鞋帽' },
      { id: 5, name: '食品礼盒' },
      { id: 6, name: '母婴用品' },
    ];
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
