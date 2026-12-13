<template>
  <div class="login-page">
    <div class="login-toolbar">
      <ThemeSwitcher />
      <LangSelect size="text-18px" />
    </div>

    <main class="login-layout">
      <!-- ============================================================
           左栏 · 品牌面板（满铺快递物流实景 + 深色遮罩 + 品牌/定位/能力叠加）
           背景图 object-fit:cover 填满整栏；内容组居中叠加，桌面三列、窄屏单列、移动端仅保留品牌条与标题。
           ============================================================ -->
      <aside class="lp-scene">
        <img
          class="lp-scene__bg"
          :src="loginHero"
          alt=""
          aria-hidden="true"
        />
        <div class="lp-scene__overlay" aria-hidden="true"></div>

        <div class="lp-scene__inner">
          <div class="lp-scene__lockup">
            <img :src="logoMarkSrc" class="lp-scene__mark" alt="" />
            <span class="lp-scene__names">
              <span class="lp-scene__name">{{ siteStore.brand.name }}</span>
              <span class="lp-scene__en">{{ siteStore.brand.nameEn }}</span>
            </span>
          </div>

          <div class="lp-scene__head">
            <h1 class="lp-scene__title">{{ siteStore.brand.sceneTitle }}</h1>
            <p class="lp-scene__desc">{{ t("login.sceneDesc") }}</p>
          </div>
        </div>
      </aside>

      <section class="login-form-zone">
        <div class="login-form-zone__body">
          <div class="login-card">
            <div class="login-card__inner">
              <transition name="fade-slide" mode="out-in">
                <div v-if="component === 'login'" key="login" class="login-card__form">
                  <h1 class="login-card__title">{{ t("login.title") }}</h1>

                  <el-form
                    ref="loginFormRef"
                    :model="loginFormData"
                    :rules="loginRules"
                    size="large"
                    label-position="top"
                    :validate-on-rule-change="false"
                   @submit.prevent>
                    <el-form-item prop="username" :label="t('login.username')">
                      <el-input
                        v-model.trim="loginFormData.username"
                        :placeholder="t('login.usernamePlaceholder')"
                        :aria-label="t('login.usernamePlaceholder')"
                        :prefix-icon="UserIcon"
                        autocomplete="username"
                        @keyup.enter="handleLoginSubmit"
                      />
                    </el-form-item>

                    <el-tooltip
                      :visible="isCapsLock"
                      :content="t('login.capsLock')"
                      placement="right"
                    >
                      <el-form-item prop="password" :label="t('login.password')">
                        <el-input
                          v-model.trim="loginFormData.password"
                          :placeholder="t('login.passwordPlaceholder')"
                          :aria-label="t('login.passwordPlaceholder')"
                          type="password"
                          show-password
                          autocomplete="current-password"
                          @keyup="checkCapsLock"
                          @keyup.enter="handleLoginSubmit"
                        />
                      </el-form-item>
                    </el-tooltip>

                    <el-form-item prop="captchaCode" :label="t('login.captchaCode')">
                      <div class="login-card__captcha-row">
                        <el-input
                          v-model.trim="loginFormData.captchaCode"
                          :placeholder="t('login.captchaPlaceholder')"
                          :aria-label="t('login.captchaPlaceholder')"
                          class="login-card__captcha-input"
                          autocomplete="off"
                          @keyup.enter="handleLoginSubmit"
                        />
                        <div
                          class="login-card__captcha"
                          role="button"
                          tabindex="0"
                          :aria-label="t('login.captchaCode')"
                          @click="getCaptcha"
                          @keydown.enter.prevent="getCaptcha"
                        >
                          <el-icon v-if="codeLoading" class="is-loading" :size="16">
                            <Loading />
                          </el-icon>
                          <img v-else-if="captchaBase64" :src="captchaBase64" alt="验证码" />
                          <el-icon v-else :size="16"><Refresh /></el-icon>
                        </div>
                      </div>
                    </el-form-item>

                    <div class="login-card__options">
                      <el-checkbox v-model="loginFormData.rememberMe">
                        {{ t("login.rememberMe") }}
                      </el-checkbox>
                      <button
                        type="button"
                        class="login-card__forget"
                        @click="component = 'resetPwd'"
                      >
                        {{ t("login.forgetPassword") }}
                      </button>
                    </div>

                    <el-button
                      :loading="loading"
                      type="primary"
                      size="large"
                      class="login-card__submit"
                      @click="handleLoginSubmit"
                    >
                      {{ t("login.login") }}
                    </el-button>

                    <div v-if="isDemo" class="login-card__demo">
                      <el-button
                        text
                        size="small"
                        class="login-card__demo-btn"
                        @click="fillDemoAccount"
                      >
                        {{ t("login.demoLogin") }}
                      </el-button>
                      <p class="login-card__demo-hint">{{ t("login.demoHint") }}</p>
                    </div>
                  </el-form>
                </div>

                <ResetPwd
                  v-else
                  key="resetPwd"
                  class="login-card__form"
                  @update:model-value="component = $event"
                />
              </transition>
            </div>
          </div>
        </div>

        <div class="login-form-zone__foot">
          <p class="login-terms">{{ t("login.terms") }}</p>
          <p class="login-footer">{{ siteStore.brand.footer }}</p>
        </div>
      </section>
    </main>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "LoginPage", inheritAttrs: false });

import { Loading, Refresh, User } from "@element-plus/icons-vue";
import type { FormInstance } from "element-plus";
import AuthAPI from "@/api/auth";
import type { LoginRequest } from "@/api/auth";
import router from "@/router";
import { useUserStore, useSiteStore } from "@/stores";
import { AuthStorage } from "@/utils/auth";
import { DEMO_ACCOUNT, isDemo } from "@/demo";
import ResetPwd from "./components/ResetPwd.vue";
import logoMark from "@/assets/images/logo-mark.png";
import loginHero from "@/assets/images/login-hero.png";
import { useI18n } from "vue-i18n";

const { t } = useI18n();
const userStore = useUserStore();
// 品牌名/英文名/场景标题/页脚版权/logo 全部取后台「站点设置」，未配置时回落内置默认
const siteStore = useSiteStore();
const logoMarkSrc = computed(() => siteStore.brand.logoMark || logoMark);
const route = useRoute();
const component = ref<"login" | "resetPwd">("login");

const loginFormRef = ref<FormInstance>();
const loading = ref(false);
const isCapsLock = ref(false);
const captchaBase64 = ref<string>();
const codeLoading = ref(false);

const UserIcon = markRaw(User);

// 仅演示构建预填演示账号；生产构建留空，避免默认弱口令被直接带入登录表单
const loginFormData = ref<LoginRequest>({
  username: isDemo ? DEMO_ACCOUNT.username : "",
  password: isDemo ? DEMO_ACCOUNT.password : "",
  captchaId: "",
  captchaCode: "",
  rememberMe: AuthStorage.getRememberMe(),
});

const loginRules = computed(() => ({
  username: [{ required: true, trigger: "blur", message: t("login.message.username.required") }],
  password: [
    { required: true, trigger: "blur", message: t("login.message.password.required") },
    { min: 6, message: t("login.message.password.min"), trigger: "blur" },
  ],
  captchaCode: [
    { required: true, trigger: "blur", message: t("login.message.captchaCode.required") },
  ],
}));

/**
 * 一键填充演示账号（仅演示构建展示入口）
 */
function fillDemoAccount(): void {
  loginFormData.value.username = DEMO_ACCOUNT.username;
  loginFormData.value.password = DEMO_ACCOUNT.password;
}

/**
 * 刷新验证码
 */
function getCaptcha() {
  codeLoading.value = true;
  AuthAPI.getCaptcha()
    .then((d) => {
      loginFormData.value.captchaId = d.captchaId;
      captchaBase64.value = d.captchaBase64;
      // 验证码一律由访客看图手输：换了新图就清空上一次的输入，避免拿旧值蒙对
      loginFormData.value.captchaCode = "";
    })
    .catch(() => {
      // 错误提示已由请求拦截器统一弹出；这里只复位图片，避免 unhandled rejection
      captchaBase64.value = undefined;
    })
    .finally(() => (codeLoading.value = false));
}

/**
 * 提交登录表单
 */
async function handleLoginSubmit() {
  const valid = await loginFormRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid) return;

  loading.value = true;
  try {
    await userStore.login(loginFormData.value).then(
      async () => {
        await router.push(resolveSafeRedirect(route.query.redirect));
      },
      () => getCaptcha()
    );
  } finally {
    loading.value = false;
  }
}

/**
 * 登录后回跳地址只允许站内绝对路径：拒绝协议相对地址（//host）与外部 URL，
 * 解码失败或非法时回退首页，避免开放重定向。
 */
function resolveSafeRedirect(raw: unknown): string {
  if (typeof raw !== "string" || !raw) return "/";
  let path: string;
  try {
    path = decodeURIComponent(raw);
  } catch {
    return "/";
  }
  if (!path.startsWith("/") || path.startsWith("//")) return "/";
  return path;
}

/**
 * 检测大写锁定是否打开
 */
function checkCapsLock(event: KeyboardEvent) {
  if (event instanceof KeyboardEvent) {
    isCapsLock.value = event.getModifierState("CapsLock");
  }
}

onMounted(() => getCaptcha());
</script>

<style lang="scss" scoped>
/* ============================================================
 * 登录页 · 品牌面板版（B 端规范 + 企业级物流入口页）
 * 规则：b-end-design-system —— 页面默认平 / 单一强调色 / 4px 网格 /
 *       字号 ≤4 档 / 标签置顶 / 按钮 6 态 / 禁止营销文案
 * 数值：全部走 src/tokens.css 变量（禁裸值，npm run ui:check 守卫）
 * 明暗：左右栏统一走 --el-* 语义变量，Element 暗色主题自动接管；
 *       品牌红仅用于 logo 与特性图标块等小面积强调。
 * 动效：入场错峰淡入，统一走 tokens 的 --ease-out，并给 prefers-reduced-motion 留降级口。
 * ============================================================ */
.login-page {
  /* 输入类控件圆角：按设计系统规范取 4px。
     只在本页局部生效，不动全站 --el-border-radius-base（那是 Element 控件基准）。 */
  --lp-radius-input: 4px;
  display: flex;
  flex-direction: column;

  min-height: 100vh;
  background: var(--el-bg-color-page);
}

/* 主题 / 语言切换：贴右上角，不与表单争夺视觉重心 */
.login-toolbar {
  position: absolute;
  top: var(--space-4);
  right: var(--space-4);
  z-index: 10;
  display: flex;
  gap: var(--space-3);
  align-items: center;
}

.login-layout {
  position: relative;
  display: flex;
  flex: 1;
  align-items: stretch;
}

/* ============================================================
   左栏 · 品牌面板（满铺快递物流实景 + 深色遮罩，内容叠加）
   ============================================================ */
.lp-scene {
  position: relative;
  display: flex;
  flex: 0 0 54%;
  flex-direction: column;
  padding: var(--space-10);
  overflow: hidden;
  /* 图片加载前/失败时的底色兜底，随明暗主题；右缘分隔线让满铺图与表单区边界干净 */
  background: var(--el-bg-color);
  border-right: 1px solid var(--el-border-color);
}

/* ---- 满铺背景图：cover 填满整栏，不写死高度 ---- */
.lp-scene__bg {
  position: absolute;
  inset: 0;
  z-index: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center;
}

/* ---- 深色遮罩：压暗照片保证白色文字对比（token 收口，见 tokens.css） ---- */
.lp-scene__overlay {
  position: absolute;
  inset: 0;
  z-index: 1;
  background: var(--login-scene-overlay);
}

/* ---- 内容组：在左栏水平+垂直居中（§7.7），叠加于背景之上；桌面内部整体居中对称 ---- */
.lp-scene__inner {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 100%;
  max-width: 880px;
  margin: auto;
  text-align: center;
}

/* ---- 段 1 · 品牌锁定（桌面品牌锚点：logo 80 + 品牌名 32/700，层级高于主标题） ---- */
.lp-scene__lockup {
  display: flex;
  gap: var(--space-5);
  align-items: center;
  justify-content: center;
  width: 100%;
  animation: lp-fade-up 0.5s var(--ease-out) both;
}

.lp-scene__mark {
  display: block;
  width: auto;
  height: var(--login-mark-size);
  border-radius: var(--radius-md);
  box-shadow: var(--login-mark-shadow);
}

.lp-scene__names {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.lp-scene__name {
  font-size: var(--login-brand-name-size);
  font-weight: 700;
  line-height: 1.2;
  color: var(--login-scene-title);
  letter-spacing: 0.1em;
  text-shadow: var(--login-scene-text-shadow);
}

.lp-scene__en {
  font-size: var(--login-brand-en-size);
  line-height: 1.4;
  color: var(--login-scene-en);
  text-transform: uppercase;
  letter-spacing: 0.32em;
  text-shadow: var(--login-scene-text-shadow);
  opacity: 0.9;
}

/* ---- 段 2 · 产品定位 ---- */
.lp-scene__head {
  width: 100%;
  margin-top: var(--space-9);
  text-align: center;
  animation: lp-fade-up 0.55s var(--ease-out) 0.08s both;
}

.lp-scene__title {
  margin: 0;
  font-size: var(--font-display);
  font-weight: 700;
  line-height: 1.25;
  color: var(--login-scene-title);
  letter-spacing: -0.01em;
  text-shadow: var(--login-scene-text-shadow);
}

.lp-scene__desc {
  max-width: 600px;
  margin: var(--space-4) auto 0;
  font-size: var(--font-sub);
  line-height: 1.7;
  color: var(--login-scene-sub);
  text-wrap: balance;
  text-shadow: var(--login-scene-text-shadow);
}

/* ---- 段 3 · 核心能力（已按需求移除，保留占位注释便于回溯） ---- */

/* ============================================================
   右栏 · 表单
   ============================================================ */
.login-form-zone {
  position: relative;
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  /* 上下对称 padding，保证卡片 margin:auto 居中时中心与栏中心重合（§7.7） */
  padding: var(--space-8);
}

/* 卡片在右栏剩余空间内垂直居中：上下 auto 均分，空间不足时回落顶部不被裁切 */
.login-form-zone__body {
  width: 100%;
  max-width: 400px;
  margin: auto 0;
  animation: lp-fade-up 0.55s var(--ease-out) 0.12s both;
}

/* 版权贴底：桌面端脱离流绝对定位，不挤占卡片居中空间；移动端在媒体查询里回到正常流 */
.login-form-zone__foot {
  position: absolute;
  right: 0;
  bottom: var(--space-8);
  left: 0;
  width: 100%;
  max-width: 400px;
  margin: 0 auto;
  text-align: center;
}

/* 卡片：纯平，不挂阴影，只用微边框切分层级 */
.login-card {
  width: 100%;
  max-width: 400px;
  padding: var(--space-8);
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: var(--radius-lg);

  /* Element 控件口径：44px 高 */
  --el-component-size-large: 44px;

  /* 输入类控件圆角：按设计系统规范取 4px。
     只在本页局部生效，不动全站 --el-border-radius-base（那是 Element 控件基准）。 */
  --lp-radius-input: 4px;
}

.login-card__inner,
.login-card__form {
  width: 100%;
}

.login-card__title {
  margin: 0 0 var(--space-6);
  font-size: var(--font-title);
  font-weight: 600;
  line-height: 28px;
  color: var(--el-text-color-primary);
  text-wrap: balance;
}

/* ---- Element 控件口径收敛 ---- */
.login-card :deep(.el-form-item) {
  margin-bottom: var(--space-5);
}

.login-card :deep(.el-form-item .el-form-item__label) {
  height: auto;
  padding-bottom: var(--space-2);
  margin-bottom: 0;
  font-size: var(--font-body);
  line-height: 20px;
  color: var(--el-text-color-secondary);
}

/* 三个字段全为必填，红星零信息量；且星号是第二个红色元素，去掉只保留品牌红给主按钮 */
.login-card :deep(.el-form-item__required) {
  display: none;
}

.login-card :deep(.el-input__wrapper) {
  border-radius: var(--lp-radius-input);
}

/* 聚焦：品牌红描边，键盘可见（Element 默认 inset 外圈保留） */
.login-card :deep(.el-input__wrapper.is-focus) {
  border-color: var(--brand);
}

/* ---- 验证码 ---- */
.login-card__captcha-row {
  display: flex;
  gap: var(--space-3);
  width: 100%;
}

.login-card__captcha-input {
  flex: 1;
  min-width: 0;
}

.login-card__captcha {
  display: flex;
  flex: 0 0 116px;
  align-items: center;
  justify-content: center;
  height: 44px;
  overflow: hidden;
  cursor: pointer;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color);
  border-radius: var(--lp-radius-input);
}

.login-card__captcha img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.login-card__captcha:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}

/* ---- 记住我 / 忘记密码 ---- */
.login-card__options {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 0 0 var(--space-6);
}

/* 次级操作收敛为中性灰，唯一强调色留给登录按钮 */
.login-card__forget {
  padding: 0;
  font-family: inherit;
  font-size: var(--font-body);
  line-height: 20px;
  color: var(--el-text-color-secondary);
  appearance: none;
  cursor: pointer;
  background: transparent;
  border: 0;
  transition: color 0.15s ease;
}

.login-card__forget:hover {
  color: var(--el-text-color-primary);
}

.login-card__forget:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}

/* 勾选框与输入框同属输入类控件，圆角统一 4px */
.login-card :deep(.el-checkbox__inner) {
  border-radius: var(--lp-radius-input);
}

/* ---- 主操作：全页唯一 Primary ---- */
.login-card__submit {
  width: 100%;
  /* 覆盖 Element large 档的 40px，统一到 44px 触控最小值 */
  height: var(--el-component-size-large);
  font-weight: 500;
  /* 圆角沿用 Element 默认 6px（= 规范 radius-md「标准按钮」档），高于输入框 4px 保留层级差 */
  transition: transform 0.12s var(--ease-out);
}

/* 按压即时反馈（Apple 设计原则：pointer-down 即响应），仅缩放不破坏布局 */
.login-card__submit:active {
  transform: scale(0.98);
}

/* ---- 演示入口：幽灵按钮，低频操作不抢视觉 ---- */
.login-card__demo {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  align-items: center;
  margin-top: var(--space-4);
}

/* 演示账号提示：与按钮同处一栏，替代原先压住登录按钮的右下角浮层 */
.login-card__demo-hint {
  margin: 0;
  font-size: var(--font-tip);
  line-height: 16px;
  color: var(--el-text-color-secondary);
  text-align: center;
}

.login-card__demo-btn {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.login-card__demo-btn:hover {
  color: var(--el-text-color-primary);
  background: var(--el-fill-color-light);
}

.login-card__demo-btn:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}

.login-terms {
  margin: 0 0 var(--space-2);
  font-size: var(--font-tip);
  line-height: 16px;
  color: var(--el-text-color-secondary);
}

.login-footer {
  margin: 0;
  font-size: var(--font-tip);
  line-height: 16px;
  /* 暗色底上 placeholder 色对比不足，版权改用 secondary 语义色保证可读 */
  color: var(--el-text-color-secondary);
}

/* ============================================================
   动效
   ============================================================ */
@keyframes lp-fade-up {
  from {
    opacity: 0;
    transform: translateY(12px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

/* 系统开了「减弱动态效果」就只保留静态画面 */
@media (prefers-reduced-motion: reduce) {
  .lp-scene__lockup,
  .lp-scene__head,
  .login-form-zone__body {
    animation: none;
  }
}

/* ---- 视图切换过渡 ---- */
.fade-slide-enter-active,
.fade-slide-leave-active {
  transition:
    opacity 0.15s ease,
    transform 0.15s ease;
}

.fade-slide-enter-from {
  opacity: 0;
  transform: translateY(8px);
}

.fade-slide-leave-to {
  opacity: 0;
  transform: translateY(-8px);
}

/* ---- 响应式 ---- */
/* 中窄桌面（≤1500，覆盖 1440/1366/1280）：标题保持居中，logo 与品牌名收敛 */
@media (max-width: 1500px) {
  .lp-scene__mark {
    height: var(--login-mark-size-md);
  }

  .lp-scene__name {
    font-size: var(--login-brand-name-size-md);
  }
}

@media (max-width: 1200px) {
  .lp-scene {
    flex: 0 0 46%;
    padding: var(--space-8) var(--space-6);
  }
}

@media (max-width: 1024px) {
  .lp-scene {
    flex: 0 0 42%;
  }
}

/* 矮屏（笔记本 768/800 高）：收紧标题间距，不缩字号（§7.7） */
@media (max-height: 840px) and (min-width: 641px) {
  .lp-scene__head {
    margin-top: var(--space-5);
  }
}

/* ---- 移动端：品牌条 + 表单优先，主视觉与特性收起 ---- */
@media (max-width: 640px) {
  /* 切换器回到正常流：上方是页面底色，深浅主题下都看得清 */
  .login-toolbar {
    position: static;
    justify-content: flex-end;
    padding: var(--space-4) var(--space-4) 0;
  }

  .login-layout {
    flex-direction: column;
  }

  .lp-scene {
    flex: 0 0 auto;
    padding: var(--space-6) var(--space-5);
  }

  /* 移动端品牌条较矮，背景聚焦中下部的卡车与快递员主体 */
  .lp-scene__bg {
    object-position: center 62%;
  }

  .lp-scene__inner {
    align-items: flex-start;
    margin: 0;
    text-align: left;
  }

  .lp-scene__lockup {
    gap: var(--space-3);
    justify-content: flex-start;
  }

  .lp-scene__mark {
    height: var(--login-mark-size-sm);
  }

  .lp-scene__name {
    font-size: var(--font-hero);
  }

  .lp-scene__en {
    font-size: var(--font-tip);
  }

  .lp-scene__names {
    gap: var(--space-1);
  }

  .lp-scene__head {
    text-align: left;
  }

  .lp-scene__title {
    font-size: var(--font-hero);
  }

  .lp-scene__desc {
    max-width: none;
    margin-right: 0;
    margin-left: 0;
    font-size: var(--font-body);
  }

  .lp-scene__head {
    margin-top: var(--space-5);
  }

  .login-form-zone {
    padding: var(--space-6) var(--space-4) var(--space-8);
  }

  .login-form-zone__body {
    margin: var(--space-6) 0 0;
  }

  .login-card {
    padding: var(--space-6) var(--space-5);
    border-radius: var(--radius-md);
  }

  /* 移动端版权回到正常流，避免 absolute 与滚动内容重叠；底部加大让位给 fixed 重置按钮 */
  .login-form-zone__foot {
    position: static;
    padding-bottom: calc(var(--space-10) + var(--space-2));
    margin-top: var(--space-6);
  }
}
</style>
