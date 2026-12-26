<template>
  <div class="card card--link" @click="emit('click')">
    <div class="card__head">
      <h3 class="card__title">运输任务状态</h3>
      <el-tag size="small" effect="plain">{{ headTag }}</el-tag>
    </div>
    <div class="card__body card__body--chart">
      <el-skeleton v-if="loading" :rows="4" animated class="dash-chart__skeleton" />
      <template v-else>
        <el-result v-if="error" icon="error" title="总览数据加载失败" class="dash-result">
          <template #extra>
            <el-button size="small" type="primary" @click="emit('retry')">重试</el-button>
          </template>
        </el-result>
        <el-empty v-else-if="empty" description="暂无任务状态数据" :image-size="56" />
        <div v-else class="dash-pie-wrap">
          <ECharts :options="options" height="100%" />
          <!-- 中心总数用 HTML 覆盖层钉在环心，避免 echarts graphic 多行文字随画布高度错位压弧；
               「今日新增」已在卡头标签展示，中心不重复放第三行 -->
          <div class="dash-pie-center">
            <span class="dash-pie-center__label">任务总数</span>
            <strong class="dash-pie-center__value">{{ total }}</strong>
          </div>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import type { EChartsCoreOption } from "echarts/core";
import ECharts from "@/components/ECharts/index.vue";

defineProps<{
  options: EChartsCoreOption;
  loading: boolean;
  error: boolean;
  empty: boolean;
  headTag: string;
  total: number | string;
}>();

const emit = defineEmits<{ retry: []; click: [] }>();
</script>

<style lang="scss">
@use "./dashboard-card";
</style>
