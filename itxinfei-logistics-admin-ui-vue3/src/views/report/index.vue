<template>
  <div class="page-container report-page">
    <div class="report-page__bar">
      <span class="report-page__hint">报表由 SpringReport 引擎提供，数据实时取自业务库只读视图</span>
      <div class="report-page__actions">
        <el-button :disabled="!frameUrl" @click="openInNewWindow">新窗口打开</el-button>
        <el-button type="primary" :loading="loading" @click="open">重新加载</el-button>
      </div>
    </div>

    <div v-loading="loading" class="report-page__body">
      <iframe
        v-if="frameUrl && !errorMsg"
        :src="frameUrl"
        class="report-page__frame"
        title="报表中心"
        allow="fullscreen"
      />
      <el-result v-else-if="errorMsg" icon="warning" title="报表未打开" :sub-title="errorMsg">
        <template #extra>
          <el-button type="primary" @click="open">重试</el-button>
        </template>
      </el-result>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref, shallowRef } from "vue";
import ReportAPI from "@/api/report";

defineOptions({ name: "ReportCenter" });

/**
 * 报表中心：SpringReport 引擎独立部署，这里只做「换票 + iframe 承载」。
 *
 * 票据 300 秒有效，只用来让引擎完成首次校验；引擎验过后会自行缓存一小时，
 * 所以页面内不再定时换票——否则会把用户正在编辑的报表刷新掉。
 */
const loading = ref(false);
const errorMsg = ref("");
const frameUrl = shallowRef("");

async function open() {
  loading.value = true;
  errorMsg.value = "";
  try {
    const data = await ReportAPI.getSsoTicket();
    frameUrl.value = data.url;
  } catch (e) {
    frameUrl.value = "";
    errorMsg.value = (e as Error)?.message || "报表服务暂不可用，请联系管理员";
  } finally {
    loading.value = false;
  }
}

function openInNewWindow() {
  if (frameUrl.value) window.open(frameUrl.value, "_blank", "noopener");
}

onMounted(open);
</script>

<style scoped>
.report-page {
  height: 100%;
  min-height: 0;
}

.report-page__bar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  align-items: center;
  justify-content: space-between;
}

.report-page__hint {
  font-size: var(--el-font-size-small);
  color: var(--el-text-color-secondary);
}

.report-page__actions {
  display: flex;
  gap: var(--space-2);
}

.report-page__body {
  flex: 1 1 0;
  min-height: 0;
  overflow: hidden;
  background: var(--content-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--card-radius);
  box-shadow: var(--card-shadow);
}

.report-page__frame {
  display: block;
  width: 100%;
  height: 100%;
  border: 0;
}
</style>
