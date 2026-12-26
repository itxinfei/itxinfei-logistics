import { createApp } from "vue";
import { ElMessage } from "element-plus";
import "element-plus/es/components/message/style/css";
import App from "./App.vue";

import "element-plus/theme-chalk/dark/css-vars.css";
// 设计 Token（颜色/间距/圆角/字号唯一口径）+ Element Plus 主题接线，须在组件库变量之后加载
import "@/tokens.css";
import "@/theme/lib-bridge.css";
// 全量 Element Plus 样式：一次性 SCSS 编译引入（替代 unplugin 逐组件 importStyle:"sass"，消除 dev 卡死）
import "@/styles/element-plus/index.scss";
import "@/styles/index.scss";
import "uno.css";
import "animate.css";

import { setupDirective } from "@/directives";
import { setupRouter } from "@/router";
import { setupStore, usePermissionStoreHook } from "@/stores";
import { AuthStorage } from "@/utils/auth";
import i18n, { setupI18n } from "@/lang";
import { registerRequestTranslator } from "@/utils/request";
import { registerFormCreateApp } from "@/plugins/form-create";
import * as ElementPlusIcons from "@element-plus/icons-vue";
import { setupPermissionGuard } from "@/router/guards";
import { useSse } from "@/utils/sse";
import { useDictStoreHook } from "@/stores/dict";
import { useSiteStoreHook } from "@/stores/site";
import { setupDemo } from "@/demo";
// 平板宽表横滚后吸附末列的滚动状态接线（副作用模块，配合 page.scss 平板档）
import "@/utils/table-sticky";

const app = createApp(App);

// 全局错误兜底：组件渲染/生命周期异常不再只进 console；3 秒去重防止批量报错刷屏
let lastErrorShownAt = 0;
app.config.errorHandler = (err, _instance, info) => {
  console.error("[app:errorHandler]", info, err);
  const now = Date.now();
  if (now - lastErrorShownAt > 3000) {
    lastErrorShownAt = now;
    ElMessage.error("页面出现异常，请刷新重试；若反复出现请联系管理员");
  }
};

setupDirective(app);
setupI18n(app);
// 请求层 403 提示走 i18n 语言包（注入翻译函数，避免 request 静态依赖 lang 形成循环依赖）
registerRequestTranslator((key) => i18n.global.t(key));
// 先建 pinia，再装 router：动态菜单路由必须在 router 首次解析地址（app.use(router) 触发）之前注册，
// 否则首屏会先按地址栏路径解析一次并打 VUE_ROUTER_R0004「No match found」警告
setupStore(app);
// 演示站装配：接管请求层，VITE_DEMO=false 时是空操作。
// 必须早于站点品牌拉取，否则演示环境的首个 site-profile 请求会打真实网关卡口
setupDemo();
// 站点品牌（系统名/logo/版权等）从后端 sys_config 拉取；不阻塞挂载，失败回落内置默认值
void useSiteStoreHook().load();
// 只登记 app 引用；表单引擎（element-plus 全量 + form-create/设计器及其内置富文本）
// 体积大，首访 dynamic-form/workflow/分享页路由时经 loader 按需加载注册，不再压首屏入口
registerFormCreateApp(app);

Object.entries(ElementPlusIcons).forEach(([name, comp]) => app.component(name, comp));

// 临时关掉：SSE 实时推送和字典同步（心飞后端暂无这些接口）
// useSse().connect();
// useDictStoreHook().setupDictSync();

// 已登录刷新时先把动态菜单路由注册好，再 app.use(router) 触发首次地址解析并挂载：
// 顺序错了首屏会先按地址栏路径解析一次（未注册即打 VUE_ROUTER_R0004 警告），
// 随后守卫补注册重放 —— 页面能用但控制台有噪音。拉菜单失败不阻断挂载，交给路由守卫回登录页。
async function bootstrap() {
  if (AuthStorage.getAccessToken()) {
    try {
      await usePermissionStoreHook().reloadRoutes();
    } catch (error) {
      console.warn("[bootstrap] 预加载菜单路由失败，交由路由守卫处理", error);
    }
  }
  // 守卫必须先于 app.use(router)：install 会立刻发起首次导航，晚注册守卫等于首次导航无鉴权
  setupPermissionGuard();
  setupRouter(app);
  app.mount("#app");
}

void bootstrap();
