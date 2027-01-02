// 登录态 Pinia store：token + 角色 + 用户信息，三端复用
import { defineStore } from 'pinia'
import { TOKEN_KEY, USER_INFO_KEY, ROLE } from '../config'
import { stopOnLogout } from '../utils/backgroundLocation'

export const useUserStore = defineStore('user', {
  state: () => ({
    token: (uni.getStorageSync(TOKEN_KEY) as string) || '',
    userInfo: (uni.getStorageSync(USER_INFO_KEY) as any) || null,
    role: ROLE,
  }),
  getters: {
    isLogin: (s) => !!s.token,
  },
  actions: {
    setToken(token: string) {
      this.token = token
      uni.setStorageSync(TOKEN_KEY, token)
    },
    setUserInfo(info: any) {
      this.userInfo = info
      uni.setStorageSync(USER_INFO_KEY, info)
    },
    logout() {
      this.token = ''
      this.userInfo = null
      uni.removeStorageSync(TOKEN_KEY)
      uni.removeStorageSync(USER_INFO_KEY)
      // 退出登录立即停止后台持续定位并清除上报开关，避免换账号后继续上报
      stopOnLogout()
    },
  },
})
