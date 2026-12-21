<template>
  <div class="page-container">
    <el-card class="page-search" shadow="never">
      <el-form :inline="true" label-width="auto" @submit.prevent>
        <el-form-item label="关键字">
          <el-input
            v-model="keywords"
            placeholder="服务名（如 itxinfei-logistics-auth）"
            clearable
            @keyup.enter="fetchData"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="fetchData">探测</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <el-tag type="success">运行中 {{ overview.upCount }}</el-tag>
        <el-tag type="danger">异常 {{ overview.downCount }}</el-tag>
        <el-tag type="info">共 {{ overview.total }}</el-tag>
        <div class="page-toolbar__right">
          <el-tooltip content="重新探测" placement="top">
            <el-button class="page-icon-btn" :loading="loading" @click="fetchData">
              <el-icon><Refresh /></el-icon>
            </el-button>
          </el-tooltip>
        </div>
      </div>
      <div class="page-table-wrapper">
        <AppTable
          v-loading="loading"
          class="page-table"
          :data="list"
          highlight-current-row
        >
          <el-table-column label="服务名" prop="serviceName" min-width="160" align="center"/>
          <el-table-column label="状态" width="100" align="center">
            <template #default="{ row }">
              <el-tag :type="statusTag(row.status)" size="small">
                {{ statusText(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="实例数" prop="instances" width="90" align="center" />
          <el-table-column label="实例地址" prop="instanceList" min-width="220" show-overflow-tooltip align="center"/>
          <el-table-column label="探测耗时(ms)" width="120" align="center">
            <template #default="{ row }">
              {{ row.latency ?? "-" }}
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="服务健康探测失败">
              <el-button type="primary" @click="fetchData">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无服务实例" :image-size="60" />
          </template>
        </AppTable>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { Refresh } from "@element-plus/icons-vue";
import { onMounted } from "vue";

import HealthAPI from "@/api/system/health";
import type { HealthItem, HealthOverview } from "@/api/system/health";

defineOptions({
  name: "ServiceHealth",
  inheritAttrs: false,
});

const loading = ref(false);
const loadError = ref(false);
const keywords = ref("");
const list = ref<HealthItem[]>([]);
const overview = ref<HealthOverview>({ total: 0, upCount: 0, downCount: 0 });

// 后端/演示数据的状态口径不统一（"UP" | 1 | 0），统一收敛成展示文案与标签色
const isUp = (status: unknown) =>
  status === "UP" || status === 1 || status === "1" || status === true;

const statusText = (status: unknown) => {
  if (isUp(status)) return "UP";
  if (status === "DOWN" || status === 0 || status === "0" || status === false) return "DOWN";
  return "--";
};

const statusTag = (status: unknown) => (isUp(status) ? "success" : "danger");

const fetchData = async () => {
  loading.value = true;
  loadError.value = false;
  try {
    const params = { keywords: keywords.value || undefined };
    const [items, ov] = await Promise.all([
      HealthAPI.getList(params),
      HealthAPI.getOverview(params),
    ]);
    list.value = items;
    // 后端/演示数据的概览字段可能缺省（拿到 0 或 undefined 时顶部只剩"运行中/异常/共"没数字），
    // 以列表为准重算，概览接口只在列表为空时兜底
    const counted: HealthOverview = {
      total: items.length,
      upCount: items.filter((i) => isUp(i.status)).length,
      downCount: items.filter((i) => !isUp(i.status)).length,
    };
    overview.value = items.length || !ov ? counted : ov;
  } catch {
    // 拦截器统一提示；清空旧数据并置错误态，避免残留实例掩盖失败
    loadError.value = true;
    list.value = [];
    overview.value = { total: 0, upCount: 0, downCount: 0 };
  } finally {
    loading.value = false;
  }
};

onMounted(fetchData);
</script>
