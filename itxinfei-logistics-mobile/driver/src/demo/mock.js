/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://github.com/itxinfei/itxinfei-logistics
 * 描述：司机端演示假数据层——按接口路径返回本地数据，不发任何后端请求
 */

import { bootstrap, commit, resetDemoData } from './store.js';

/* ============================================
 * 演示模式（VITE_DEMO=true 时生效）
 * 只在构建演示页时启用；正常开发/生产构建照旧走网关。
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
  id: 3001,
  userId: 3001,
  name: '张伟',
  nickname: '张伟',
  account: 'admin',
  phone: '13800138002',
  mobile: '13800138002',
  licensePlate: '鄂A·D8821',
  licenseNo: '420102198805201234',
  team: '武汉一车队',
  roleCode: 'DRIVER',
  roleName: '司机',
  tenantCode: 'xinfei',
};

const AGENCY = (name, address, lng, lat) => ({ name, address, lng, lat });

/* ---------- 任务 ---------- */
const SEED_TASKS = [
  {
    id: 'DJ20261130001',
    taskNo: 'XFTMS20261130001',
    status: 1,
    tranOrderNum: 'YWD2026113000118',
    startAgency: AGENCY('武汉东西湖分拨中心', '武汉市东西湖区走马岭大道 9 号', 114.128, 30.622),
    endAgency: AGENCY('长沙雨花分拨中心', '长沙市雨花区万家丽中路 168 号', 113.016, 28.135),
    cargoName: '电商小件',
    planQuantity: 12,
  },
  {
    id: 'DJ20261130002',
    taskNo: 'XFTMS20261130002',
    status: 1,
    tranOrderNum: 'YWD2026113000126',
    startAgency: AGENCY('武汉东西湖分拨中心', '武汉市东西湖区走马岭大道 9 号', 114.128, 30.622),
    endAgency: AGENCY('郑州中原分拨中心', '郑州市中原区中原西路 96 号', 113.625, 34.746),
    cargoName: '家电机柜',
    planQuantity: 6,
  },
  {
    id: 'DJ20261130003',
    taskNo: 'XFTMS20261130003',
    status: 1,
    tranOrderNum: 'YWD2026113000133',
    startAgency: AGENCY('武汉东西湖分拨中心', '武汉市东西湖区走马岭大道 9 号', 114.128, 30.622),
    endAgency: AGENCY('南昌青山湖分拨中心', '南昌市青山湖区京东大道 1188 号', 115.949, 28.702),
    cargoName: '食品生鲜',
    planQuantity: 18,
  },
];

const SEED_ON_THE_WAY = {
  id: 'DJ20261129008',
  taskNo: 'XFTMS20261129008',
  status: 2,
  tranOrderNum: 'YWD2026112900861',
  startAgency: AGENCY('武汉东西湖分拨中心', '武汉市东西湖区走马岭大道 9 号', 114.128, 30.622),
  endAgency: AGENCY('长沙雨花分拨中心', '长沙市雨花区万家丽中路 168 号', 113.016, 28.135),
  cargoName: '电商小件',
  planQuantity: 14,
  actualDepartureTime: hoursAgo(5),
};

const SEED_HISTORY = [
  {
    id: 'DJ20261128005',
    taskNo: 'XFTMS20261128005',
    status: 4,
    tranOrderNum: 'YWD2026112800512',
    startAgency: AGENCY('武汉东西湖分拨中心', '武汉市东西湖区走马岭大道 9 号', 114.128, 30.622),
    endAgency: AGENCY('合肥蜀山分拨中心', '合肥市蜀山区合作化南路 66 号', 117.227, 31.821),
    actualArrivalTime: '2026-11-28 19:42',
  },
  {
    id: 'DJ20261127011',
    taskNo: 'XFTMS20261127011',
    status: 4,
    tranOrderNum: 'YWD2026112701139',
    startAgency: AGENCY('武汉东西湖分拨中心', '武汉市东西湖区走马岭大道 9 号', 114.128, 30.622),
    endAgency: AGENCY('宜昌伍家岗分拨中心', '宜昌市伍家岗区东山大道 188 号', 111.361, 30.644),
    actualArrivalTime: '2026-11-27 15:07',
  },
  {
    id: 'DJ20261126004',
    taskNo: 'XFTMS20261126004',
    status: 4,
    tranOrderNum: 'YWD2026112600427',
    startAgency: AGENCY('武汉东西湖分拨中心', '武汉市东西湖区走马岭大道 9 号', 114.128, 30.622),
    endAgency: AGENCY('长沙雨花分拨中心', '长沙市雨花区万家丽中路 168 号', 113.016, 28.135),
    actualArrivalTime: '2026-11-26 21:16',
  },
  {
    id: 'DJ20261125009',
    taskNo: 'XFTMS20261125009',
    status: 4,
    tranOrderNum: 'YWD2026112500966',
    startAgency: AGENCY('武汉东西湖分拨中心', '武汉市东西湖区走马岭大道 9 号', 114.128, 30.622),
    endAgency: AGENCY('郑州中原分拨中心', '郑州市中原区中原西路 96 号', 113.625, 34.746),
    actualArrivalTime: '2026-11-25 18:53',
  },
];

/* ---------- 关联订单 ---------- */
const ORDERS = [
  { id: 'O20261130001', orderNumber: 'XFTMS202611300001', status: 7 },
  { id: 'O20261130002', orderNumber: 'XFTMS202611300002', status: 7 },
  { id: 'O20261130003', orderNumber: 'XFTMS202611300003', status: 1 },
];

/* ---------- 配载方案 ---------- */
const PLAN_ORDERS = [
  { id: 'LP1', transportOrderId: 'YWD2026113000118', orderId: 'O20261130001', cargoName: '电商小件 A 组', plannedQuantity: 6, loadedQuantity: 6, loadStatus: 1 },
  { id: 'LP2', transportOrderId: 'YWD2026113000119', orderId: 'O20261130002', cargoName: '电商小件 B 组', plannedQuantity: 4, loadedQuantity: 2, loadStatus: 0 },
  { id: 'LP3', transportOrderId: 'YWD2026113000120', orderId: 'O20261130003', cargoName: '易碎品（外包装破损）', plannedQuantity: 2, loadedQuantity: 0, loadStatus: 2 },
];

const SEED_PLAN = {
  id: 'LP202611300001',
  planNo: 'PLAN-20261130-WH-01',
  taskId: 'DJ20261130001',
  status: 3, // 装车中
  source: 1,
  driverId: 3001,
  plannedQuantity: 12,
  plannedWeight: 6800,
  plannedVolume: 22.5,
  loadedQuantity: 8,
  loadedWeight: 4600,
  loadedVolume: 15.1,
  weightUtilization: 0.68,
  volumeUtilization: 0.67,
  loadingStatus: 1,
  sealNo: '',
  remark: '演示数据：第 3 组为异常件，可演示人工豁免',
  planDepartureTime: hoursAgo(-2),
  orders: PLAN_ORDERS,
};

/* ---------- 演示状态：首次访问落种子，之后以提货/送达/扫码装车为准 ---------- */
const state = bootstrap({
  tasks: SEED_TASKS,
  history: SEED_HISTORY,
  onTheWay: SEED_ON_THE_WAY,
  plan: SEED_PLAN,
});

/* ---------- 车辆 ---------- */
const CAR = {
  id: 'CAR8821',
  licensePlate: '鄂A·D8821',
  brand: '东风',
  carModel: '天龙 KL 6×4 载货车',
  load: '18',
  monitorStatus: 'online',
  driverName: '张伟',
  phone: '13800138002',
};

/* ---------- 轨迹 ---------- */
const TRACE_NODES = [
  { lng: 114.128, lat: 30.622, time: hoursAgo(5) },
  { lng: 114.05, lat: 30.42, time: hoursAgo(4) },
  { lng: 113.89, lat: 30.09, time: hoursAgo(3) },
  { lng: 113.72, lat: 29.681, time: hoursAgo(2) },
  { lng: 113.4, lat: 29.1, time: hoursAgo(1) },
  { lng: 113.24, lat: 28.68, time: hoursAgo(0) },
];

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

/** 上传接口的演示返回值（提货 / 送达 / 异常照片） */
export const DEMO_ATTACHMENT = {
  id: '/static/logo-120.png',
  url: '/static/logo-120.png',
};

/* ---------- 工具 ---------- */
function pageOf(list, data) {
  const page = Number(data && data.page) || 1;
  const pagesize = Number(data && data.pagesize) || 10;
  return {
    items: list.slice((page - 1) * pagesize, page * pagesize),
    counts: list.length,
  };
}

function detailOf(id) {
  const all = [state.onTheWay, ...state.history, ...state.tasks].filter(Boolean);
  const t = all.find((x) => x.id === id || x.taskNo === id) || all[0];
  if (!t) return {};
  return {
    id: t.id,
    taskNo: t.taskNo,
    status: t.status,
    tranOrderNum: t.tranOrderNum,
    startAgency: t.startAgency,
    endAgency: t.endAgency,
    cargoName: t.cargoName,
    planQuantity: t.planQuantity,
    actualDepartureTime: t.actualDepartureTime || '',
    actualArrivalTime: t.actualArrivalTime || '',
  };
}

function planOfTask(taskId) {
  // 只有第一条任务有配载方案，其余按"尚未配载"返回 null（页面对 null 有专门空态）
  const t = String(taskId || '');
  if (!state.plan) return null;
  if (t.includes('DJ20261130001') || t.includes('XFTMS20261130001')) return { ...state.plan };
  return null;
}

/** 按路径匹配返回 data（未匹配返回 DEMO_MISS） */
export function resolveDemo(url = '', method = 'GET', data = {}) {
  const path = String(url).split('?')[0];
  const m = String(method).toUpperCase();

  // 鉴权
  if (path.includes('/auth/anno/login')) {
    return { token: { token: 'demo-token-driver-2026', expire: 7200 }, user: DEMO_USER };
  }
  if (path.includes('/auth/anno/logout')) {
    return {};
  }

  // 待提货 / 历史 分页
  if (path.includes('/business/cargo/wait')) {
    return pageOf(state.tasks.filter((t) => t.status === 1), data);
  }
  if (path.includes('/business/cargo/history')) {
    return pageOf(state.history, data);
  }
  // 在途：页面按数组处理，返回单元素数组
  if (path.includes('/business/cargo/onTheWay')) {
    return state.onTheWay ? [state.onTheWay] : [];
  }

  // 详情 / 关联订单
  if (path.includes('/business/cargo/detail')) {
    return detailOf(data && data.id);
  }
  if (path.includes('/business/cargo/orders')) {
    return ORDERS;
  }

  // 提货 / 送达 / 异常上报
  // 提货：任务从待提货列表消失、转成在途卡片；送达：在途转历史。状态全部落盘。
  if (path.includes('/business/cargo/pickUp')) {
    const key = data && data.id;
    const t = state.tasks.find((x) => x.id === key || x.taskNo === key);
    if (t) {
      t.status = 2;
      t.actualDepartureTime = hoursAgo(0);
      state.tasks = state.tasks.filter((x) => x.id !== t.id);
      state.onTheWay = t;
      commit();
    }
    return { success: true };
  }
  if (path.includes('/business/cargo/finish')) {
    const t = state.onTheWay;
    if (t) {
      t.status = 4;
      t.actualArrivalTime = hoursAgo(0);
      state.history.unshift(t);
      state.onTheWay = null;
      commit();
    }
    return { success: true };
  }
  if (path.includes('/business/cargo/exception/report')) {
    return { success: true, reportNo: 'EX' + Date.now() };
  }

  // 车辆 / 用户
  if (path.includes('/business/car/info')) {
    return { ...CAR };
  }
  if (path.includes('/user/profile')) {
    return { ...DEMO_USER };
  }

  // 配载方案
  if (path.includes('/business/load-plan/task/')) {
    const taskId = path.split('/business/load-plan/task/')[1] || ''
    return planOfTask(taskId)
  }
  if (path.includes('/business/load-plan/') && path.includes('/scan')) {
    // 重复扫码演示：包含 DUPLICATE 的条码返回 false（未重复计数）
    const code = String((data && data.scanCode) || '');
    if (code.includes('DUPLICATE')) return false;
    if (state.plan && state.plan.loadedQuantity < state.plan.plannedQuantity) {
      state.plan.loadedQuantity = Number(state.plan.loadedQuantity || 0) + 1;
      const target = (state.plan.orders || []).find(
        (o) => Number(o.loadedQuantity || 0) < Number(o.plannedQuantity || 0)
      );
      if (target) {
        target.loadedQuantity = Number(target.loadedQuantity || 0) + 1;
        if (target.loadedQuantity >= Number(target.plannedQuantity || 0)) target.loadStatus = 1;
      }
      state.plan.weightUtilization = Math.min(1, Number((state.plan.loadedQuantity / state.plan.plannedQuantity).toFixed(2)));
      commit();
    }
    return true;
  }
  if (path.includes('/business/load-plan/') && path.includes('/seal')) {
    return { sealNo: 'SEAL-20261130-0086' }
  }
  if (path.includes('/business/load-plan/') && path.includes('/exception')) {
    return { success: true }
  }

  // 轨迹
  if (path.includes('/trace/latest')) {
    const last = TRACE_NODES[TRACE_NODES.length - 1];
    return { lng: last.lng, lat: last.lat, time: last.time };
  }
  if (path.includes('/trace/replay')) {
    return TRACE_NODES.map((n, i) => ({ lng: n.lng, lat: n.lat, time: n.time, seq: i + 1 }));
  }

  // 定位上报（不需要返回值内容）
  if (path.includes('/netty/push')) {
    return { success: true };
  }

  // 基础数据
  if (path.includes('/common/area/simple')) {
    return [
      { id: 420100, name: '武汉市', parentId: 420000 },
      { id: 420111, name: '洪山区', parentId: 420100 },
      { id: 420106, name: '武昌区', parentId: 420100 },
      { id: 420105, name: '汉阳区', parentId: 420100 },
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
