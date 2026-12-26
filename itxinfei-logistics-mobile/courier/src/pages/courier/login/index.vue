<template>
  <view class="page login-page">
    <!-- 品牌区：mark + 端名 + slogan（中性浅底，品牌色克制） -->
    <view class="login-brand">
      <image class="login-mark" src="/static/logo-app.png" mode="aspectFit" />
      <view class="login-end">心飞物流</view>
      <view class="login-slogan">心飞物流，让货运更简单</view>
    </view>

    <!-- 表单卡 -->
    <view class="login-card">
      <!-- #ifdef H5 -->
      <h1 class="login-title">欢迎回来</h1>
      <!-- #endif -->
      <!-- #ifndef H5 -->
      <view class="login-title" role="heading" aria-level="1">欢迎回来</view>
      <!-- #endif -->
      <view class="login-sub">请登录账号，开启高效配送服务</view>

      <u-form ref="formRef" :model="form" :rules="loginRules" errorType="none">
        <FormField prop="account" :borderBottom="false">
          <view class="field" id="field-account">
            <u--input v-model="form.account" placeholder="请输入账号" border="none" clearable prefixIcon="account" />
          </view>
        </FormField>
        <FormField prop="password" :borderBottom="false">
          <view class="field" id="field-password">
            <u--input v-model="form.password" placeholder="请输入密码" type="password" border="none" clearable prefixIcon="lock" />
          </view>
        </FormField>
        <FormField prop="code" :borderBottom="false">
          <view class="field field-captcha" id="field-code">
            <u--input v-model="form.code" placeholder="输入验证码" border="none" class="captcha-input" />
            <view class="captcha-click" role="button" aria-label="验证码图片，点击刷新" @click="refreshCaptcha">
              <image
                class="captcha-img"
                :src="captchaUrl"
                mode="aspectFill"
                @error="onCaptchaError"
                @load="captchaErrorCount = 0"
              />
            </view>
          </view>
        </FormField>
      </u-form>

      <view
        class="field-remember"
        role="checkbox"
        :aria-checked="remember ? 'true' : 'false'"
        aria-label="记住账号"
        @click="remember = !remember"
      >
        <view class="remember-box" :class="{ on: remember }">
          <u-icon v-if="remember" name="checkmark" color="var(--c-primary-on)" size="12"></u-icon>
        </view>
        <text class="remember-text">记住账号</text>
        <text class="forget-link" @click.stop="showForgot">忘记密码？</text>
      </view>

      <u-button
        class="login-btn"
        type="primary"
        shape="circle"
        :text="loading ? '登录中…' : '登 录'"
        :loading="loading"
        :disabled="loading || !privacyAgreed"
        :customStyle="loginBtnStyle"
        @click="onLogin"
      />
      <view v-if="loginError" class="login-error t-aux" role="alert">{{ loginError }}</view>
      <view v-if="!privacyAgreed" class="privacy-tip t-tip" @click="showPrivacy">
        需先同意《隐私政策》才能登录 · 点击重新阅读
      </view>

      <!-- 演示账号一键填充（与管理端登录页同口径）：仅演示构建渲染，生产构建不出现 -->
      <view v-if="SHOW_DEMO_ACCOUNT" class="login-demo">
        <text class="login-demo__btn" role="button" @click="fillDemoAccount">演示登录</text>
        <text class="login-demo__hint">演示账号 {{ DEMO_ACCOUNT.account }}，密码 {{ DEMO_ACCOUNT.password }}（点击自动填充，仅用于演示）</text>
      </view>

      <view class="login-agree">
        登录即代表同意
        <text class="login-agree__link" @click="openAgreement('user')">《用户协议》</text>
        和
        <text class="login-agree__link" @click="openAgreement('privacy')">《隐私政策》</text>
      </view>
    </view>

    <!-- 隐私政策：品牌化底部弹层，替代 uni.showModal 的系统样式（正文可滚动、可跳全文） -->
    <view v-if="privacyVisible" class="privacy-mask">
      <view class="privacy-sheet" role="dialog" aria-modal="true" aria-label="隐私政策提示">
        <view class="privacy-sheet__title">隐私政策提示</view>
        <scroll-view class="privacy-sheet__body" scroll-y>
          <text class="privacy-sheet__text">{{ PRIVACY_TEXT }}</text>
          <text class="privacy-sheet__link" @click="openAgreement('privacy')">查看《隐私政策》全文</text>
        </scroll-view>
        <view class="privacy-sheet__actions">
          <view class="privacy-sheet__btn" @click="declinePrivacy">暂不使用</view>
          <view class="privacy-sheet__btn privacy-sheet__btn--primary" @click="acceptPrivacy">同意并继续</view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
// 登录页：复用 courier 端鉴权接口与用户 store，登录成功后跳快递员首页
import { ref, reactive, onMounted } from 'vue'
import FormField from '@/components/FormField.vue'
import { firstValidateError, focusField } from '@/common/ui-form.js'
import { loginApi, captchaSrc } from '@/common/api/courier'
import { TENANT_CODE, DEMO_ACCOUNT, SHOW_DEMO_ACCOUNT } from '@/common/config'
import { useUserStore } from '@/common/store/user'

const form = reactive({ account: '', password: '', code: '' })
const formRef = ref<any>(null)
const loginRules = {
  account: [{ required: true, message: '请输入账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
  code: [{ required: true, message: '请输入验证码', trigger: 'blur' }],
}
const key = ref('')
const loading = ref(false)
const loginError = ref('')
const userStore = useUserStore()
const captchaUrl = ref('')
// 主按钮统一 50px（var(--s-13)），满足移动端触控 ≥44px，与客户端一致
const loginBtnStyle = { height: 'var(--s-13)' }

// 隐私同意状态按端隔离（同源 H5 演示站不与客户/司机端互相污染）
const PRIVACY_KEY = 'cst_privacy_agreed_courier'
const privacyAgreed = ref(uni.getStorageSync(PRIVACY_KEY) === '1')
const privacyVisible = ref(false)
const PRIVACY_TEXT =
  '为向您提供取派任务、扫码签收、轨迹与异常上报等服务，我们需要收集您的账号、姓名、手机号、所属网点、位置及签收/异常照片等信息（最小必要）。完整政策见《隐私政策》。拒绝授权将无法登录。'

// 打开隐私弹层：已同意则不再打断
const showPrivacy = () => {
  if (privacyAgreed.value) return
  privacyVisible.value = true
}

const acceptPrivacy = () => {
  uni.setStorageSync(PRIVACY_KEY, '1')
  privacyAgreed.value = true
  privacyVisible.value = false
  loginError.value = ''
}

// 「暂不使用」真实拦截：登录按钮保持禁用，文案与行为一致
const declinePrivacy = () => {
  privacyVisible.value = false
  uni.showToast({ title: '未同意隐私政策，暂不能登录', icon: 'none' })
}

// 忘记密码：配送端账号由网点管理员开通与重置，给出可执行路径，避免点了没反应
const showForgot = () => {
  uni.showModal({
    title: '忘记密码',
    content: '请联系所属网点管理员重置登录密码；重置后用新密码登录即可。',
    showCancel: false,
    confirmText: '知道了',
  })
}

// 打开协议/隐私政策页（type=user 或 privacy）
const openAgreement = (type: 'user' | 'privacy') => {
  uni.navigateTo({ url: `/pages/common/agreement/index?type=${type}` })
}

// 记住账号（《70》§3.4.1）：成功登录后保留账号，下次自动回填
// 三端同源 H5 演示站按端隔离 key，避免 localStorage 互相覆盖；旧共用 key 仅一次性迁移
const REMEMBER_KEY = 'itxinfei_logistics_remember_account_courier'
// 旧版共用 remember 键（三端同源时按端隔离前的形态），仅用于兼容读取，不写入
const LEGACY_REMEMBER_KEY = 'xfwl_remember_account'
const remember = ref(false)
let savedAccount = uni.getStorageSync(REMEMBER_KEY)
if (!savedAccount) {
  const legacyAccount = uni.getStorageSync(LEGACY_REMEMBER_KEY)
  if (legacyAccount) {
    savedAccount = legacyAccount
    uni.setStorageSync(REMEMBER_KEY, legacyAccount)
  }
}
if (savedAccount) {
  form.account = savedAccount
  remember.value = true
}

// 一键填入演示账号（仅演示构建渲染该入口）：只填账号密码，验证码仍需手输，不做任何绕过登录的处理
function fillDemoAccount() {
  form.account = DEMO_ACCOUNT.account
  form.password = DEMO_ACCOUNT.password
  if (!privacyAgreed.value) showPrivacy()
}

// 刷新验证码：生成唯一 key 拼到验证码地址
function refreshCaptcha() {
  key.value = 'cap_' + Date.now() + '_' + Math.floor(Math.random() * 10000)
  captchaUrl.value = captchaSrc(key.value)
}

// 验证码图片加载失败兜底：最多自动重试 2 次，避免坏链死循环；仍失败则提示手动点击
const captchaErrorCount = ref(0)
function onCaptchaError() {
  if (captchaErrorCount.value < 2) {
    captchaErrorCount.value += 1
    refreshCaptcha()
    return
  }
  uni.showToast({ title: '验证码加载失败，请点击图片重试', icon: 'none' })
}

onMounted(() => {
  // 已登录直接进工作台（tabBar 页用 switchTab），避免登录页闪烁
  if (userStore.isLogin) {
    uni.switchTab({ url: '/pages/courier/home/index' })
    return
  }
  if (!privacyAgreed.value) showPrivacy()
  refreshCaptcha()
})

async function onLogin() {
  if (!privacyAgreed.value) {
    showPrivacy()
    return
  }
  try {
    await formRef.value?.validate()
  } catch (err: any) {
    const first = firstValidateError(err)
    loginError.value = first.message
    uni.showToast({ title: first.message, icon: 'none' })
    focusField(first.field)
    return
  }
  if (loading.value) return // 连点幂等守卫
  loginError.value = ''
  loading.value = true
  try {
    // 登录返回归一化后的 data：{ token:{token}, user }
    const res = await loginApi({
      account: form.account,
      password: form.password,
      key: key.value,
      code: form.code,
      tenantCode: TENANT_CODE,
    })
    const token = (res && res.token && res.token.token) || (res && res.token)
    if (!token) {
      loginError.value = '登录失败：服务未返回凭证，请稍后重试'
      uni.showToast({ title: loginError.value, icon: 'none' })
      refreshCaptcha()
      return
    }
    userStore.setToken(token)
    if (res.user) userStore.setUserInfo(res.user)
    if (remember.value) uni.setStorageSync(REMEMBER_KEY, form.account)
    else uni.removeStorageSync(REMEMBER_KEY)
    uni.showToast({ title: '登录成功', icon: 'success' })
    setTimeout(() => {
      // 快递员首页是 tabBar，用 switchTab
      uni.switchTab({ url: '/pages/courier/home/index' })
    }, 600)
  } catch (e: any) {
    const msg = String((e && (e.message || e.msg)) || '')
    loginError.value = /验证码|captcha/i.test(msg)
      ? '验证码错误或已过期，请重新输入'
      : /网络|network|timeout|请求失败|请求超时/i.test(msg)
        ? '网络异常，请检查连接后重试'
        : '账号或密码不正确，请核对后重试'
    uni.showToast({ title: loginError.value, icon: 'none' })
    refreshCaptcha()
    form.code = ''
  } finally {
    loading.value = false
  }
}
// 演示站浏览器标题由构建环境注入（仅 H5 生效，生产构建不执行）
// #ifdef H5
if (import.meta.env.VITE_DEMO === 'true' && import.meta.env.VITE_DEMO_TITLE) {
  const demoTitle = import.meta.env.VITE_DEMO_TITLE as string
  setTimeout(function () { document.title = demoTitle }, 300)
}
// #endif
</script>

<style lang="scss" scoped>
.login-page {
  position: relative;
  min-height: 100vh;
  background: var(--c-bg);
  display: flex;
  flex-direction: column;
  // 登录页无固定底栏，覆盖全局 .page 为底栏预留的 padding-bottom，避免底部空洞
  padding-bottom: 0;
  box-sizing: border-box;
}
.login-brand {
  position: relative;
  z-index: 1;
  padding-top: calc(var(--s-13) + env(safe-area-inset-top));
  display: flex;
  flex-direction: column;
  align-items: center;
}
.login-mark {
  width: var(--sz-140);
  height: var(--sz-140);
  border-radius: var(--r-lg);
  box-shadow: var(--shadow-float);
  animation: mark-in var(--dur-slow, 420ms) var(--ease-spring, cubic-bezier(.34,1.4,.5,1)) both;
}
@keyframes mark-in {
  from { opacity: 0; transform: scale(.7) rotate(-6deg); }
  to   { opacity: 1; transform: scale(1) rotate(0); }
}
.login-end {
  margin-top: var(--s-4);
  color: var(--c-text-1);
  font-size: var(--f-title);
  font-weight: var(--fw-semibold);
  letter-spacing: 1rpx;
}
.login-slogan {
  margin-top: var(--s-2);
  color: var(--c-text-3);
  font-size: var(--f-aux);
}
.login-card {
  position: relative;
  z-index: 1;
  // 对齐 DESIGN.md §4.1：页面内边距 16 / 卡片间距（与品牌区）20 / 卡片内边距 16
  margin: var(--s-5) var(--s-4) 0;
  background: var(--c-surface);
  /* DESIGN.md §5：登录卡属“浮层”材质，只用 --shadow-float 一层，不叠描边 */
  border-radius: var(--r-lg);
  padding: var(--s-4);
  box-shadow: var(--shadow-float);
  animation: card-up var(--dur-med, 280ms) var(--ease-out, cubic-bezier(.16,1,.3,1)) both;
}
@keyframes card-up {
  from { opacity: 0; transform: translateY(var(--s-9)); }
  to   { opacity: 1; transform: none; }
}
.login-title {
  margin: 0;
  font-size: var(--f-title);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}
.login-sub {
  margin-top: var(--s-1);
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
.field {
  margin-top: var(--s-5);
  height: var(--sz-92);
  background: var(--c-fill-1);
  border: 1rpx solid transparent;
  border-radius: var(--r-md);
  padding: 0 var(--s-5);
  display: flex;
  align-items: center;
  transition: background-color 150ms ease, border-color 150ms ease, box-shadow 150ms ease;
}
.field:focus-within {
  background: var(--c-surface);
  border-color: var(--c-primary);
  box-shadow: 0 0 0 var(--s-1) var(--c-primary-light);
}
/* 三个输入行左右内边距统一走 .field，验证码图片不再单独收窄右侧，避免同一列出现两种边距 */
.captcha-input {
  flex: 1;
  min-width: 0;
}
.captcha-click {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  /* 撑满输入框高度，点击热区 ≈46px，不靠图片本身那点高度 */
  align-self: stretch;
  padding-block: var(--s-2);
  padding-inline: var(--s-1);
  border-radius: var(--r-sm);
  cursor: pointer;
}
.captcha-img {
  width: var(--sz-200);
  height: var(--sz-72);
  border-radius: var(--r-sm);
  flex-shrink: 0;
  background: var(--c-surface);
  transition: opacity 150ms ease;
}
.captcha-click:active .captcha-img {
  opacity: 0.7;
}
.login-btn { margin-top: var(--s-8); }
.login-error {
  margin-top: var(--s-3);
  color: var(--c-error);
  text-align: center;
}
.privacy-tip {
  /* 整行提示可点：撑到 88rpx 满足触控下限，版面位置不变 */
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: var(--sz-88);
  margin-top: var(--s-3);
  color: var(--c-warning);
  text-align: center;
  text-decoration: underline;
}
.field-remember {
  /* 整行作为勾选热区，高度取 88rpx（≈46px），满足移动端 44px 触控下限 */
  margin-top: var(--s-3);
  min-height: var(--sz-88);
  display: flex;
  align-items: center;
}
.remember-box {
  width: var(--sz-44);
  height: var(--sz-44);
  border-radius: var(--r-round);
  border: 2rpx solid var(--c-text-4);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-right: var(--s-3);
  transition: background-color 150ms var(--ease-spring, cubic-bezier(.34,1.4,.5,1)),
    border-color 150ms var(--ease-spring, cubic-bezier(.34,1.4,.5,1));
}
.remember-box.on {
  background: var(--c-primary);
  border-color: var(--c-primary);
}
.remember-text {
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
/* 忘记密码：低频操作靠右，热区随行高保证可点 */
.forget-link {
  margin-left: auto;
  padding: var(--s-2) var(--s-1);
  font-size: var(--f-aux);
  color: var(--c-primary);
}
.login-agree {
  margin-top: var(--s-6);
  text-align: center;
  color: var(--c-text-3);
  font-size: var(--f-tip);
}
/* ---- 演示入口：文字按钮 + 一行说明，低频操作不抢视觉（与管理端登录页同款口径） ---- */
.login-demo {
  margin-top: var(--s-5);
  display: flex;
  flex-direction: column;
  align-items: center;
}
.login-demo__btn {
  padding: var(--s-2) var(--s-5);
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-round);
  color: var(--c-primary);
  font-size: var(--f-aux);
}
.login-demo__btn:active {
  opacity: 0.7;
}
.login-demo__hint {
  margin-top: var(--s-2);
  color: var(--c-text-4);
  font-size: var(--f-tip);
  text-align: center;
}
.login-agree__link {
  /* 行内协议链接热区补足：inline-block + 内边距撑高，负外边距抵消版面位移 */
  display: inline-block;
  padding: var(--s-2) var(--s-3);
  margin: calc(-1 * var(--s-2)) calc(-1 * var(--s-3));
  color: var(--c-primary);
}
/* ---- 隐私政策弹层：底部品牌化弹窗，正文可滚动 ---- */
.privacy-mask {
  position: fixed;
  inset: 0;
  z-index: var(--z-modal);
  display: flex;
  align-items: flex-end;
  background: var(--c-mask);
}
.privacy-sheet {
  width: 100%;
  padding: var(--s-6) var(--s-5) calc(var(--s-5) + env(safe-area-inset-bottom));
  background: var(--c-surface);
  border-radius: var(--r-lg) var(--r-lg) 0 0;
  animation: sheet-up var(--dur-med, 280ms) var(--ease-out, cubic-bezier(.16, 1, .3, 1)) both;
}
@keyframes sheet-up {
  from { transform: translateY(var(--s-10)); opacity: 0; }
  to   { transform: none; opacity: 1; }
}
.privacy-sheet__title {
  text-align: center;
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}
.privacy-sheet__body {
  max-height: 46vh;
  margin-top: var(--s-4);
}
.privacy-sheet__text {
  display: block;
  font-size: var(--f-aux);
  line-height: var(--lh-body);
  color: var(--c-text-2);
}
.privacy-sheet__link {
  display: block;
  margin-top: var(--s-3);
  font-size: var(--f-aux);
  color: var(--c-primary);
}
.privacy-sheet__actions {
  display: flex;
  gap: var(--s-3);
  margin-top: var(--s-6);
}
.privacy-sheet__btn {
  flex: 1;
  height: var(--sz-88);
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-md);
  font-size: var(--f-body);
  color: var(--c-text-2);
}
.privacy-sheet__btn--primary {
  background: var(--c-primary);
  border-color: var(--c-primary);
  color: var(--c-primary-on);
  font-weight: var(--fw-semibold);
}
/* 系统开启“减弱动态效果”时，关闭本页入场与底部弹层动画 */
@media (prefers-reduced-motion: reduce) {
  .login-mark,
  .login-card,
  .privacy-sheet {
    animation: none;
  }
}
</style>
