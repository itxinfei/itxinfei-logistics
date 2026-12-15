<script>
// 心飞物流TMS 客户端 App 入口
import { safeReLaunch } from './common/nav.js';
export default {
  onLaunch: function () {
    // 登录守卫：无 token 引导回登录页（与 driver/courier 一致）
    const token = uni.getStorageSync('xfwl_token');
    if (!token) {
      // 首屏与路由初始化并发跳转时 reLaunch 会被取消并 reject，交给 safeReLaunch 静默处理
      safeReLaunch('/pages/customer/login/index');
    }
  },
  onShow: function () {},
  onHide: function () {},
}
</script>

<style lang="scss">
/* uview-plus 全局样式 */
@import "uview-plus/index.scss";
/* 设计令牌唯一真源：itxinfei-logistics-mobile/shared/styles/tokens.scss，经薄壳注入一次 */
@import "@/common/styles/variables.scss";
/* 按压态交给 uview-plus 按 type 取主题变量；不再用全局 !important 覆盖。 */
</style>
