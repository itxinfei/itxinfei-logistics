<template>
  <div class="page-container">
    <el-card v-loading="loading" class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <span class="site-tip">保存后管理端立即生效；其他端刷新页面后生效。留空表示使用内置默认值。</span>
        </div>
        <div class="page-toolbar__right">
          <el-button :disabled="saving" @click="handleReload">重新加载</el-button>
          <el-button :disabled="saving" @click="handleClear">恢复默认</el-button>
          <el-button v-hasPerm="['sys:site:update']" :loading="saving" type="primary" @click="handleSave">
            保存
          </el-button>
        </div>
      </div>

      <el-alert
        v-if="error"
        :closable="false"
        class="site-alert"
        title="站点配置加载失败，当前展示的是内置默认值"
        type="error"
      >
        <template #default>
          <el-button link type="primary" @click="handleReload">重试</el-button>
        </template>
      </el-alert>

      <el-form class="site-form" label-suffix=":" label-width="130px">
        <section class="site-section">
          <h2 class="site-section__title">品牌文案</h2>
          <p class="site-section__desc">系统名、标语、版权等文字，替换后无需重新构建前端。</p>
          <div class="site-grid">
            <el-form-item label="系统名称">
              <el-input v-model="form.name" :maxlength="50" placeholder="心飞物流" show-word-limit />
            </el-form-item>
            <el-form-item label="英文名称">
              <el-input v-model="form.nameEn" :maxlength="50" placeholder="XINFEI LOGISTICS" show-word-limit />
            </el-form-item>
            <el-form-item label="品牌标语">
              <el-input v-model="form.slogan" :maxlength="60" placeholder="心飞物流 速达天下" />
            </el-form-item>
            <el-form-item label="浏览器标题">
              <el-input v-model="form.title" :maxlength="60" placeholder="心飞物流TMS" />
            </el-form-item>
            <el-form-item label="登录页场景标题">
              <el-input v-model="form.sceneTitle" :maxlength="60" placeholder="物流运输协同管理平台" />
            </el-form-item>
            <el-form-item label="登录页说明">
              <el-input v-model="form.desc" :maxlength="120" placeholder="心飞物流运输管理系统" />
            </el-form-item>
            <el-form-item label="版权信息">
              <el-input v-model="form.copyright" :maxlength="80" placeholder="© 2020-2026 心飞物流集团" />
            </el-form-item>
            <el-form-item label="页脚版权">
              <el-input v-model="form.footer" :maxlength="80" placeholder="Copyright © 2020-2026 心飞物流TMS" />
            </el-form-item>
            <el-form-item label="大屏标题">
              <el-input v-model="form.bigscreenTitle" :maxlength="60" placeholder="心飞物流TMS 运营监控中心" />
            </el-form-item>
            <el-form-item label="品牌主色">
              <div class="site-color">
                <el-color-picker v-model="form.themePrimary" />
                <el-input v-model="form.themePrimary" :maxlength="9" class="site-color__input" placeholder="#CC0029" />
                <span class="site-color__hint">对所有用户生效，会覆盖个人主题主色</span>
              </div>
            </el-form-item>
          </div>
        </section>

        <section class="site-section">
          <h2 class="site-section__title">品牌图片</h2>
          <p class="site-section__desc">上传后存为附件 URL；清空则回落打包内置图片。</p>
          <div class="site-grid site-grid--image">
            <el-form-item label="横版 Logo">
              <div class="site-image">
                <div class="site-image__box site-image__box--wide">
                  <img v-if="preview.logoFull" :src="preview.logoFull" alt="横版 Logo 预览" />
                  <span v-else class="site-image__empty">未上传</span>
                </div>
                <div class="site-image__ops">
                  <el-upload
                    :http-request="(options) => handleUpload(options, 'logoFull')"
                    :show-file-list="false"
                    accept="image/png,image/jpeg,image/svg+xml"
                  >
                    <el-button :loading="uploading.logoFull" size="small">上传</el-button>
                  </el-upload>
                  <el-button v-if="form.logoFull" link size="small" type="danger" @click="form.logoFull = ''">
                    清除
                  </el-button>
                  <span class="site-image__hint">建议 240×64 透明 PNG</span>
                </div>
              </div>
            </el-form-item>

            <el-form-item label="方形 Logo">
              <div class="site-image">
                <div class="site-image__box site-image__box--square">
                  <img v-if="preview.logoMark" :src="preview.logoMark" alt="方形 Logo 预览" />
                  <span v-else class="site-image__empty">未上传</span>
                </div>
                <div class="site-image__ops">
                  <el-upload
                    :http-request="(options) => handleUpload(options, 'logoMark')"
                    :show-file-list="false"
                    accept="image/png,image/jpeg,image/svg+xml"
                  >
                    <el-button :loading="uploading.logoMark" size="small">上传</el-button>
                  </el-upload>
                  <el-button v-if="form.logoMark" link size="small" type="danger" @click="form.logoMark = ''">
                    清除
                  </el-button>
                  <span class="site-image__hint">建议 120×120 透明 PNG</span>
                </div>
              </div>
            </el-form-item>

            <el-form-item label="浏览器图标">
              <div class="site-image">
                <div class="site-image__box site-image__box--square">
                  <img v-if="preview.favicon" :src="preview.favicon" alt="浏览器图标预览" />
                  <span v-else class="site-image__empty">未上传</span>
                </div>
                <div class="site-image__ops">
                  <el-upload
                    :http-request="(options) => handleUpload(options, 'favicon')"
                    :show-file-list="false"
                    accept="image/png,image/x-icon,image/svg+xml"
                  >
                    <el-button :loading="uploading.favicon" size="small">上传</el-button>
                  </el-upload>
                  <el-button v-if="form.favicon" link size="small" type="danger" @click="form.favicon = ''">
                    清除
                  </el-button>
                  <span class="site-image__hint">建议 64×64 PNG</span>
                </div>
              </div>
            </el-form-item>
          </div>
        </section>
      </el-form>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import type { UploadRequestOptions } from "element-plus";

import SiteAPI from "@/api/system/site";
import FileAPI from "@/api/file";
import {
  DEFAULT_SITE_BRAND,
  toBrand,
  toProfile,
  useSiteStore,
  type SiteBrand,
} from "@/stores/site";
import logoFullFallback from "@/assets/images/logo-full.png";
import logoMarkFallback from "@/assets/images/logo-mark.png";

defineOptions({ name: "SiteSetting", inheritAttrs: false });

const siteStore = useSiteStore();

const loading = ref(false);
const saving = ref(false);
const error = ref(false);

/** 表单：可编辑的品牌字段（空串=未配置，回落内置默认） */
const form = reactive<SiteBrand>({ ...DEFAULT_SITE_BRAND });

const uploading = reactive({
  logoFull: false,
  logoMark: false,
  favicon: false,
});

/** 预览：未上传时展示内置图片，避免空白框 */
const preview = computed(() => ({
  logoFull: form.logoFull || logoFullFallback,
  logoMark: form.logoMark || logoMarkFallback,
  favicon: form.favicon,
}))

/**
 * 从后端读取已保存的配置，回填表单
 */
async function loadData(): Promise<void> {
  loading.value = true;
  error.value = false;
  try {
    const profile = await SiteAPI.getSettings();
    Object.assign(form, toBrand(profile ?? {}));
  } catch {
    error.value = true;
  } finally {
    loading.value = false;
  }
}

/**
 * 重新加载（放弃未保存的改动）
 */
function handleReload(): void {
  void loadData();
}

/**
 * 恢复默认：清空全部字段，保存后回落内置默认值
 */
function handleClear(): void {
  Object.assign(form, DEFAULT_SITE_BRAND);
  ElMessage.info("已填入内置默认值，点击「保存」后生效");
}

/**
 * 上传图片并把返回的附件 URL 写回对应字段
 */
async function handleUpload(options: UploadRequestOptions, field: "logoFull" | "logoMark" | "favicon") {
  const file = options.file as File;
  if (!file) return;
  if (file.size > 2 * 1024 * 1024) {
    ElMessage.warning("图片不能超过 2MB");
    return;
  }
  uploading[field] = true;
  try {
    const info = await FileAPI.uploadFile(file);
    if (!info.url) {
      ElMessage.error("上传失败：未返回图片地址");
      return;
    }
    form[field] = info.url;
    ElMessage.success("上传成功，保存后生效");
  } catch {
    // 失败提示由请求拦截器统一弹出
  } finally {
    uploading[field] = false;
  }
}

/**
 * 保存：写库成功后立即把新品牌应用到当前页面（无需刷新）
 */
async function handleSave(): Promise<void> {
  if (form.themePrimary && !/^#[0-9a-fA-F]{6}$/.test(form.themePrimary)) {
    ElMessage.warning("品牌主色需为 #RRGGBB 格式，例如 #CC0029");
    return;
  }
  saving.value = true;
  try {
    await SiteAPI.saveSettings(toProfile({ ...form }));
    siteStore.apply(toProfile({ ...form }));
    ElMessage.success("保存成功，已即时生效");
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    saving.value = false;
  }
}

onMounted(() => {
  void loadData();
});
</script>

<style lang="scss" scoped>
.site-tip {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.site-alert {
  margin-bottom: var(--space-4);
}

.site-form {
  padding-top: var(--space-2);
}

.site-section {
  & + & {
    padding-top: var(--space-5);
    margin-top: var(--space-6);
    border-top: 1px solid var(--line);
  }

  &__title {
    margin: 0 0 var(--space-1);
    font-size: var(--font-sub);
    font-weight: var(--font-weight-semibold);
    color: var(--text-title);
  }

  &__desc {
    margin: 0 0 var(--space-4);
    font-size: var(--font-tip);
    color: var(--text-caption);
  }
}

.site-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 var(--space-6);

  &--image {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

.site-color {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  min-width: 0;

  &__input {
    width: 120px;
  }

  &__hint {
    font-size: var(--font-tip);
    color: var(--text-caption);
  }
}

.site-image {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  min-width: 0;

  &__box {
    display: flex;
    flex: 0 0 auto;
    align-items: center;
    justify-content: center;
    height: 48px;
    overflow: hidden;
    background: var(--surface-page);
    border: 1px dashed var(--line-strong);
    border-radius: var(--radius-sm);

    &--wide {
      width: 96px;
    }

    &--square {
      width: 48px;
    }

    img {
      max-width: 100%;
      max-height: 100%;
      object-fit: contain;
    }
  }

  &__empty {
    font-size: var(--font-tip);
    color: var(--text-placeholder);
  }

  &__ops {
    display: flex;
    flex-direction: column;
    gap: var(--space-1);
    align-items: flex-start;
    min-width: 0;
  }

  &__hint {
    font-size: var(--font-tip);
    color: var(--text-caption);
    white-space: nowrap;
  }
}

@media (max-width: 1280px) {
  .site-grid {
    grid-template-columns: minmax(0, 1fr);

    &--image {
      grid-template-columns: minmax(0, 1fr);
    }
  }
}
</style>