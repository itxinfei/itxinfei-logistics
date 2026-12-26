/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：演示站运行时装配——接管 axios 适配器、生成演示验证码、给出演示提示
 */

import type { AxiosAdapter, AxiosResponse } from "axios";
import { ElMessage, ElMessageBox, ElNotification } from "element-plus";

import http from "@/utils/request";
import router from "@/router";
import { AuthStorage } from "@/utils/auth";
import { resolveDemo } from "./mock";
import demoRoutes from "./data/routes.json";
import { isPersistent, resetDemoData } from "./store";

/** 是否演示模式（构建时由 VITE_DEMO 决定，真实环境恒为 false） */
export const isDemo = import.meta.env.VITE_DEMO === "true";

/** 演示账号：任意账号密码都能登录，这里给出页面预填的组合方便访客直接体验 */
export const DEMO_ACCOUNT = { username: "admin", password: "123456" };

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/** 当前这张验证码的标准答案：key 来自前端 captchaId，登录时一次性校验 */
let captchaAnswer = { key: "", text: "" };

/** 画一张演示验证码：不依赖后端，字符随机，带干扰线；同时记下答案供登录校验 */
async function makeCaptcha(key: string): Promise<ArrayBuffer> {
  const canvas = document.createElement("canvas");
  canvas.width = 120;
  canvas.height = 40;
  const ctx = canvas.getContext("2d");
  if (!ctx) return new ArrayBuffer(0);

  ctx.fillStyle = "#f4f7fb";
  ctx.fillRect(0, 0, canvas.width, canvas.height);

  const chars = "ABCDEFGHJKLMNPQRSTUVWXY3456789";
  const text = Array.from({ length: 4 }, () => chars[Math.floor(Math.random() * chars.length)]).join("");
  captchaAnswer = { key, text };

  // 干扰线
  for (let i = 0; i < 6; i++) {
    ctx.strokeStyle = `rgba(31,111,235,${0.08 + Math.random() * 0.12})`;
    ctx.beginPath();
    ctx.moveTo(Math.random() * canvas.width, Math.random() * canvas.height);
    ctx.lineTo(Math.random() * canvas.width, Math.random() * canvas.height);
    ctx.stroke();
  }

  ctx.font = "bold 26px system-ui, sans-serif";
  ctx.textBaseline = "middle";
  [...text].forEach((ch, index) => {
    ctx.save();
    ctx.translate(18 + index * 25, 20 + (Math.random() - 0.5) * 6);
    ctx.rotate((Math.random() - 0.5) * 0.35);
    ctx.fillStyle = ["#1f6feb", "#0f766e", "#b45309", "#7c3aed"][index % 4];
    ctx.fillText(ch, -8, 0);
    ctx.restore();
  });

  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/png"));
  return blob ? await blob.arrayBuffer() : new ArrayBuffer(0);
}

let lastReadonlyToastAt = 0;
let lastSavedToastAt = 0;

/** 没做持久化的模块，写操作照样弹一次提示，免得访客以为自己改成功了 */
function notifyNotPersisted() {
  const now = Date.now();
  if (now - lastReadonlyToastAt < 1200) return;
  lastReadonlyToastAt = now;
  ElMessage.info("该模块仅作演示展示，改动不会保留");
}

/** 真写进浏览器的模块，给一句正向反馈 */
function notifySaved() {
  const now = Date.now();
  if (now - lastSavedToastAt < 1500) return;
  lastSavedToastAt = now;
  ElMessage.success("已保存到本机浏览器，刷新后仍在");
}

/** 从请求里取出提交的字段（axios 正常会先序列化成字符串） */
function readRequestBody(raw: unknown): Record<string, any> {
  if (!raw) return {};
  if (typeof raw === "string") {
    try {
      return JSON.parse(raw);
    } catch {
      return {};
    }
  }
  return raw as Record<string, any>;
}

/** 统一构造 AxiosResponse，保证拦截器拿到同样的结构 */
function buildResponse(config: any, payload: unknown): AxiosResponse {
  return {
    data: payload,
    status: 200,
    statusText: "OK",
    headers: {},
    config,
    request: {},
  } as AxiosResponse;
}

/**
 * 演示适配器：所有请求不出网，按接口路径返回本地假数据
 * 返回体保持后端契约 {code,data,msg}，让业务拦截器照常解包
 */
const demoAdapter: AxiosAdapter = async (config) => {
  const hit = resolveDemo(config);
  const method = String(config.method ?? "get").toLowerCase();
  const isBinary = config.responseType === "arraybuffer" || config.responseType === "blob";
  const urlPath = String(config.url ?? "").split("?")[0];

  // 轻微延迟，让表格 loading 有过程，观感更接近真实后端
  // 演示接口延迟压到 60–100ms：仅够让 loading 态闪一下，不再让整站每次点击都等 160–400ms
  await sleep(60 + Math.random() * 40);

  // 演示站登录必须手动输入图形验证码：空着或输错直接拒绝，不进入登录流程
  if (!isBinary && /\/api\/auth\/anno\/login$/.test(urlPath)) {
    const body = readRequestBody(config.data);
    const typed = String(body.code ?? "").trim().toUpperCase();
    const expect = captchaAnswer.text.toUpperCase();
    if (!expect || typed !== expect) {
      return buildResponse(config, { code: 4001, data: null, msg: "验证码错误，请重新输入" });
    }
    captchaAnswer = { key: "", text: "" }; // 一次性，用过即失效
  }

  let payload: unknown;
  if (isBinary) {
    // 验证码要 PNG；导出类接口要真 Blob（前端直接 createObjectURL，给 ArrayBuffer 会报重载失败）
    const isCaptcha = /captcha/i.test(String(config.url));
    if (isCaptcha) {
      const key = decodeURIComponent(String(config.url).split("key=")[1] || "");
      payload = await makeCaptcha(key);
    } else {
      payload = new Blob([`心飞物流演示环境导出样例\n生成时间：${new Date().toLocaleString("zh-CN")}\n说明：演示站不生成真实报表文件\n`], {
        type: "application/octet-stream",
      });
    }
  } else {
    const body = hit && "data" in hit ? hit.data : {};
    const isWrite =
      method !== "get" &&
      !/\/page$|\/list$|\/options$|\/orderMsg$|\/export|\/tree$/.test(urlPath);
    // 真落库的模块（订单）由页面自己提示成功，这里只对"看起来成功、其实没存"的模块补一句说明
    if (isWrite) {
      const persisted = hit && "persisted" in hit ? hit.persisted : undefined;
      if (persisted !== true) notifyNotPersisted();
    }
    payload = { code: 0, data: body, msg: "ok" };
  }

  return buildResponse(config, payload);
};

/**
 * 注入演示站兜底样式：
 * 路由过渡在 keep-alive 二次激活时可能停在进入帧（opacity:0），导致页面看起来全白，
 * 演示站直接关掉过渡的透明/位移初态，保证任何页面切过来都立即可见。
 */
function injectDemoStyles(): void {
  if (document.querySelector("style[data-xf-demo]")) return;
  const style = document.createElement("style");
  style.setAttribute("data-xf-demo", "true");
  style.textContent = `
.fade-enter-from, .fade-leave-to,
.fade-slide-enter-from, .fade-slide-leave-to,
.fade-scale-enter-from, .fade-scale-leave-to {
  opacity: 1 !important;
  transform: none !important;
}
.page-container {
  opacity: 1 !important;
  transform: none !important;
}
`;
  document.head.appendChild(style);
}

/**
 * 注入演示水印：铺满视口、斜向重复，明示数据为虚构样例。
 * pointer-events 置空，不挡任何点击；重复注入做幂等处理。
 */
function injectDemoWatermark(): void {
  if (document.getElementById("xf-demo-watermark")) return;
  const layer = document.createElement("div");
  layer.id = "xf-demo-watermark";
  layer.setAttribute("aria-hidden", "true");
  layer.style.cssText =
    "position:fixed;inset:0;z-index:3000;pointer-events:none;overflow:hidden;";

  const inner = document.createElement("div");
  inner.style.cssText =
    "position:absolute;left:-25%;top:-15%;width:150%;height:130%;display:flex;flex-wrap:wrap;transform:rotate(-24deg);";

  const text = "演示环境 · 心飞软件";
  const cells: HTMLDivElement[] = [];
  for (let i = 0; i < 90; i++) {
    const cell = document.createElement("div");
    cell.style.cssText =
      "width:220px;height:104px;display:flex;align-items:center;justify-content:center;font-size:13px;font-weight:600;letter-spacing:1px;white-space:nowrap;user-select:none;";
    cell.textContent = text;
    inner.appendChild(cell);
    cells.push(cell);
  }

  // 深色大屏上，深色水印会浮在亮色柱子上像渲染残影，按路由切换明暗两套水印色
  const applyColor = () => {
    const dark = location.hash.includes("bigscreen");
    const color = dark ? "rgba(200, 222, 255, 0.035)" : "rgba(15, 23, 42, 0.10)";
    for (const c of cells) c.style.color = color;
  };
  applyColor();
  window.addEventListener("hashchange", applyColor);

  layer.appendChild(inner);
  document.body.appendChild(layer);
}

/**
 * 右下角固定一枚「重置演示数据」按钮，只在仪表盘首页出现：
 * 演示者把数据点乱了，回首页一键恢复到出厂样例，不用教他去清浏览器缓存。
 * 内页不挂该按钮，避免压住内页右下角的分页、抽屉手柄等操作区。
 */
function injectDemoResetButton(isHome: () => boolean): () => void {
  // 已注入过就复用：返回 no-op，保证调用方拿到函数也不会报错
  if (document.getElementById("xf-demo-reset")) return () => undefined;
  const btn = document.createElement("button");
  btn.id = "xf-demo-reset";
  btn.type = "button";
  btn.textContent = "重置演示数据";
  btn.title = "清空本机保存的演示数据，回到出厂样例";
  // 运营大屏是整屏深色场景，白色胶囊按钮会像贴上去的一张标签，按路由切到深色皮肤
  // 该按钮曾钉在左下角：侧栏二级菜单展开后会一直排到侧栏底部，按钮压住"服务健康"等末位菜单项
  // （Playwright 实测点击被拦截），因此统一改钉右下角，不再与侧栏、菜单项抢位置
  const applySkin = () => {
    // 只在首页：内页不显示，回首页再重置
    if (!isHome()) {
      btn.style.display = "none";
      return;
    }
    const onBigScreen = location.hash.includes("bigscreen");
    // 大屏是纯展示场景，左下角浮一颗按钮会压在轨迹回放面板上，直接隐藏
    if (onBigScreen) {
      btn.style.display = "none";
      return;
    }
    btn.style.display = "";
    const base = [
      "padding:6px 12px",
      "border-radius:999px",
      "border:1px solid rgba(15,23,42,0.16)",
      "background:rgba(255,255,255,0.94)",
      "color:#475569",
      "font-size:12px",
      "line-height:18px",
      "cursor:pointer",
      "box-shadow:0 2px 10px rgba(15,23,42,0.12)",
    ];
    if (window.innerWidth <= 640) {
      // 后台管理端以桌面为目标，小屏仅兜底；该演示辅助按钮在小屏隐藏，
      // 避免 fixed 悬浮压住登录页版权/表单，也避免 static 被 body flex 挤到卡片右侧
      btn.style.display = "none";
      return;
    }
    btn.style.cssText = ["position:fixed", "bottom:16px", "right:16px", "z-index:3001", ...base].join(";");
  };
  applySkin();
  window.addEventListener("hashchange", applySkin);
  window.addEventListener("resize", applySkin);
  btn.addEventListener("click", () => {
    ElMessageBox.confirm("将清空本机保存的所有演示改动，恢复到样例数据。", "重置演示数据", {
      confirmButtonText: "重置",
      cancelButtonText: "取消",
      type: "warning",
    })
      .then(() => {
        resetDemoData();
        location.reload();
      })
      .catch(() => undefined);
  });
  document.body.appendChild(btn);
  return applySkin;
}

/**
 * 装配演示模式：只在 VITE_DEMO=true 时生效，真实环境调用后立即返回
 */
export function setupDemo(): void {
  if (!isDemo) return;

  http.defaults.adapter = demoAdapter;

  // 水印全站铺满（明示虚构数据的合规标识）；重置按钮与首屏通知只在仪表盘首页
  // 首页口径与路由守卫 findFirstMenuPath 一致：菜单顺序里第一个可见叶子（演示样例为 /dashboard 仪表盘），
  // 根 / 会被守卫重定向到该页；不写死路径，菜单顺序调整后自动跟随。
  const findFirstLeafPath = (list: readonly any[], basePath = ""): string => {
    for (const route of list ?? []) {
      if (route?.meta?.hidden) continue;
      const fullPath: string =
        typeof route.path === "string" && route.path.startsWith("/")
          ? route.path
          : `${basePath}/${route.path ?? ""}`.replace(/\/{2,}/g, "/");
      if (Array.isArray(route.children) && route.children.length) {
        const childPath = findFirstLeafPath(route.children, fullPath);
        if (childPath) return childPath;
        continue;
      }
      if (fullPath && fullPath !== "/" && !fullPath.startsWith("/redirect")) return fullPath;
    }
    return "";
  };
  const homePath = findFirstLeafPath(demoRoutes) || "/dashboard";

  // 路由 path 归一化：去掉 query 与末尾斜杠（登录落地可能被规范化成 /dashboard/）
  const normalizePath = (path: string): string =>
    (path || "/").split("?")[0].replace(/\/+$/, "") || "/";
  const isHomePath = (path: string) => {
    const normalized = normalizePath(path);
    return normalized === "/" || normalized === normalizePath(homePath);
  };
  const currentIsHome = () => isHomePath(location.hash.replace(/^#/, ""));

  injectDemoStyles();
  injectDemoWatermark();
  // vue-router 用 pushState 跳转，不触发 hashchange，按钮显隐必须由路由钩子驱动
  const refreshDemoResetButton = injectDemoResetButton(currentIsHome);

  // 清掉真实环境遗留的令牌，避免带着过期 token 去请求演示数据
  const token = AuthStorage.getAccessToken();
  if (token && token !== "demo-session-token") {
    AuthStorage.clearAuth();
  }

  // 演示站不做自动登录：hash 会在路由初始化时被规范成 #/，据此判断"有深链"会误判，
  // 导致访客一进来就落在后台首页、看不到登录流程。统一走登录页，账号密码见下方通知。


  const baseTitle = document.title.replace(/ · 演示$/, "");
  document.title = `${baseTitle} · 演示`;

  // 通知实例与“本次加载是否已弹过”：整个页面生命周期最多自动弹一次，避免反复打扰
  let noticeHandle: ReturnType<typeof ElNotification> | null = null;
  let hasShownNotice = false;

  const showNotice = () =>
    ElNotification({
      title: "在线演示环境",
      message: isPersistent()
        ? `订单等模块可以直接新建、修改、取消，数据保存在本机浏览器，刷新不会丢；点右下角「重置演示数据」可回到样例。登录用 ${DEMO_ACCOUNT.username} / ${DEMO_ACCOUNT.password}，验证码按图片里的字符填写。`
        : `当前浏览器禁用了本地存储，改动只在本次会话内有效。登录用 ${DEMO_ACCOUNT.username} / ${DEMO_ACCOUNT.password}，验证码按图片里的字符填写。`,
      type: "info",
      duration: 5000,
      position: "bottom-right",
      onClose: () => {
        noticeHandle = null;
      },
    });


  const tryShowNoticeOnHome = (path: string) => {
    if (hasShownNotice || !isHomePath(path)) return;
    hasShownNotice = true;
    noticeHandle = showNotice();
  };

  // 通知停留期间若离开主页，立即收起，保证其他页面不残留该浮层
  const closeNoticeWhenLeaveHome = (path: string) => {
    if (noticeHandle && !isHomePath(path)) {
      noticeHandle.close();
      noticeHandle = null;
    }
  };

  // 必须用路由钩子而不是 window hashchange：登录 push、菜单点击、守卫重定向都走 pushState，
  // 不会触发原生 hashchange；afterEach 统一覆盖登录落地、菜单切换、前进后退与刷新后的首次导航。
  // setupDemo 早于 app.use(router) 执行，这里注册的 afterEach 能收到首次导航。
  router.afterEach((to) => {
    refreshDemoResetButton();
    closeNoticeWhenLeaveHome(to.path);
    tryShowNoticeOnHome(to.path);
  });
  // 兜底：若注册时首次导航已完成，isReady 后按当前路由补判一次（hasShown 去重，不会重复弹）
  void router.isReady().then(() => {
    const path = router.currentRoute.value.path;
    refreshDemoResetButton();
    closeNoticeWhenLeaveHome(path);
    tryShowNoticeOnHome(path);
  });
}
