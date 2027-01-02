<script>
// 启动守卫：无 token 跳司机端登录页
import { safeReLaunch } from './common/nav.js'
import { migrateLegacyStorage } from '@shared/storage/legacyKeys'
import { TOKEN_KEY } from './common/config'
import { syncLocationReporter } from './common/utils/backgroundLocation'
export default {
  onLaunch: function () {
    // 旧版 xfwl_* 存储键一次性迁移（ xf* → itxinfei-*），须在读取 token 前执行
    migrateLegacyStorage()
    const token = uni.getStorageSync(TOKEN_KEY)
    if (!token) {
      // 首屏与路由初始化并发跳转时 reLaunch 会被取消并 reject，交给 safeReLaunch 静默处理
      safeReLaunch('/pages/driver/login/index')
    }
    // 已登录且用户此前开启上报时，App 启动即恢复后台持续定位（DRV-02）
    syncLocationReporter()
  },
  onShow: function () {
    // 从后台回到前台时校验守护是否仍在，不在这里停止（切后台须持续上报）
    syncLocationReporter()
  },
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
