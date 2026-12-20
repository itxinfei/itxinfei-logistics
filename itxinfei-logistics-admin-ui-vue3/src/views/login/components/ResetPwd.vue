<template>
  <div>
    <h3 text-center m-0 mb-20px>{{ t("login.resetPassword") }}</h3>
    <el-form ref="formRef" :model="model" :rules="rules" size="large" label-position="top">
      <!-- 用户名"-->
      <el-form-item prop="username" :label="t('login.username')">
        <el-input
          v-model.trim="model.username"
          :placeholder="t('login.usernamePlaceholder')"
          :aria-label="t('login.usernamePlaceholder')"
          autocomplete="username"
        >
          <template #prefix>
            <el-icon><User /></el-icon>
          </template>
        </el-input>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" class="w-full" @click="submit">
          {{ t("login.resetPassword") }}
        </el-button>
      </el-form-item>
    </el-form>

    <!-- 自助重置需短信/邮件验证码通道，平台暂未开通；给出可执行的管理员路径，避免"点了没反应" -->
    <el-alert class="reset-alert" type="info" :closable="false" show-icon>
      <template #title>{{ t("login.adminResetTip") }}</template>
      <div class="reset-hint">{{ t("login.adminResetPath") }}</div>
    </el-alert>

    <div class="reset-back">
      <button type="button" class="reset-back__btn" @click="toLogin">
        {{ t("login.backToLogin") }}
      </button>
    </div>
  </div>
</template>
<script setup lang="ts">
import { useI18n } from "vue-i18n";
import type { FormInstance } from "element-plus";

const { t } = useI18n();

/**
 * 切换登录或重置密码表单
 */
const emit = defineEmits(["update:modelValue"]);
/**
 * 切回登录表单
 */
const toLogin = () => emit("update:modelValue", "login");

const model = ref({
  username: "",
});

const rules = computed(() => {
  return {
    username: [
      {
        required: true,
        trigger: "blur",
        message: t("login.message.username.required"),
      },
    ],
  };
});

const formRef = ref<FormInstance>();

/**
 * 提交重置密码表单
 *
 * <p>平台未开通短信/邮件验证码通道，自助重置暂不可用：这里不静默失败，
 * 明确引导用户联系系统管理员（管理员可在「系统管理 → 用户管理 → 重置密码」完成）。</p>
 */
const submit = async () => {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) {
    return;
  }
  const username = model.value.username.trim();
  try {
    // 平台未开通自助重置：弹窗回显用户输入的账号，明确引导联系管理员，不谎称"已记录"
    await ElMessageBox.alert(t("login.resetDoneUser", { username }), t("login.resetDone"), {
      confirmButtonText: t("login.backToLogin"),
      type: "info",
    });
  } catch {
    // 用户通过 ×/ESC 关闭提示：仍由 finally 回到登录页，不产生未处理的 Promise rejection
  } finally {
    // 提示完回到登录页，避免停留在无后续动作的表单上
    toLogin();
  }
};
</script>

<style scoped lang="scss">
/* 与登录页同口径：输入类控件圆角 4px（--lp-radius-input 由 .login-card 提供） */
:deep(.el-input__wrapper) {
  border-radius: var(--lp-radius-input);
}

:deep(.el-checkbox__inner) {
  border-radius: var(--lp-radius-input);
}

/* 提示条走中性灰，全屏只保留品牌红一个强调色 */
.reset-alert {
  background: var(--el-fill-color-light);
}

.reset-alert :deep(.el-alert__icon) {
  color: var(--el-text-color-secondary);
}

.reset-alert :deep(.el-alert__title) {
  font-weight: var(--font-weight-medium);
  color: var(--el-text-color-regular);
}

.reset-hint {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

/* 返回登录：次级操作收敛为中性灰幽灵按钮 */
.reset-back {
  display: flex;
  justify-content: center;
  margin-top: var(--space-4);
}

.reset-back__btn {
  padding: var(--space-1) var(--space-2);
  font-family: inherit;
  font-size: var(--font-body);
  line-height: 20px;
  color: var(--el-text-color-secondary);
  appearance: none;
  cursor: pointer;
  background: transparent;
  border: 0;
  border-radius: var(--radius-sm);
  transition:
    color 0.15s ease,
    background-color 0.15s ease;
}

.reset-back__btn:hover {
  color: var(--el-text-color-primary);
  background: var(--el-fill-color-light);
}

.reset-back__btn:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}
</style>
