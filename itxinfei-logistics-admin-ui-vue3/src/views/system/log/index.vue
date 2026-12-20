<template>
  <div class="page-container">
    <el-card class="page-search" shadow="never">
      <el-form ref="queryFormRef" :model="params" :inline="true" label-width="auto" @submit.prevent>
        <el-form-item prop="keywords" label="关键字">
          <el-input
            v-model="params.keywords"
            placeholder="IP/操作人"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>

        <el-form-item prop="logType" label="日志类型">
          <el-select
            v-model="params.logType"
            placeholder="全部"
            clearable
            class="field-w120"
            @change="handleQuery"
          >
            <el-option label="登录日志" value="LOGIN" />
            <el-option label="操作日志" value="OPER" />
          </el-select>
        </el-form-item>

        <el-form-item prop="module" label="模块">
          <el-input
            v-model="params.module"
            placeholder="如 users/oms"
            clearable
            class="field-w120"
            @keyup.enter="handleQuery"
          />
        </el-form-item>

        <el-form-item prop="actionType" label="动作类型">
          <el-select
            v-model="params.actionType"
            placeholder="全部"
            clearable
            class="field-w120"
            @change="handleQuery"
          >
            <el-option label="新增" value="新增" />
            <el-option label="修改" value="修改" />
            <el-option label="删除" value="删除" />
            <el-option label="导出" value="导出" />
            <el-option label="查看明文" value="查看明文" />
          </el-select>
        </el-form-item>

        <el-form-item prop="objectType" label="对象类型">
          <el-input
            v-model="params.objectType"
            placeholder="如 orders"
            clearable
            class="field-w120"
            @keyup.enter="handleQuery"
          />
        </el-form-item>

        <el-form-item prop="objectId" label="对象ID">
          <el-input
            v-model="params.objectId"
            placeholder="业务对象ID"
            clearable
            class="field-w120"
            @keyup.enter="handleQuery"
          />
        </el-form-item>

        <el-form-item prop="createTime" label="操作时间">
          <el-date-picker
            v-model="params.createTime"
            :editable="false"
            type="daterange"
            range-separator="~"
            start-placeholder="开始时间"
            end-placeholder="截止时间"
            value-format="YYYY-MM-DD"
            class="field-w260"
          />
        </el-form-item>

        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="handleResetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card ref="tableWrapperRef" class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__right toolbar-spacer">
          <el-button
            v-hasPerm="'sys:log:export'"
            type="primary"
            plain
            :loading="exporting"
            @click="handleExport"
          >
            <el-icon class="mr-1"><Download /></el-icon>
            导出
          </el-button>
          <el-tooltip content="刷新" placement="top">
            <el-button class="page-icon-btn" @click="fetchData">
              <el-icon><Refresh /></el-icon>
            </el-button>
          </el-tooltip>
          <el-tooltip content="全屏" placement="top">
            <el-button class="page-icon-btn" @click="toggleFullscreen">
              <el-icon><FullScreen /></el-icon>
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
          border
        >
          <template #empty>
            <el-empty v-if="error" description="加载失败">
              <el-button type="primary" @click="fetchData">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <el-table-column label="操作标题" prop="title" min-width="170" show-overflow-tooltip align="center"/>
          <el-table-column label="状态" prop="status" width="75" align="center">
            <template #default="{ row }">
              <el-tag :type="row.status === OperateLogStatus.SUCCESS ? 'success' : 'danger'" size="small">
                {{ row.status === OperateLogStatus.SUCCESS ? "成功" : "失败" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column
            label="请求路径"
            prop="requestUri"
            min-width="170"
            show-overflow-tooltip align="center"/>
          <el-table-column label="请求方法" prop="requestMethod" width="85" align="center">
            <template #default="{ row }">
              <el-tag :type="getMethodTagType(row.requestMethod)" size="small" effect="plain">
                {{ row.requestMethod }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="执行时间(ms)" prop="executionTime" width="110" align="center" />
          <!-- 操作人与 IP 合并双行，1280 下不再横向滚动 -->
          <el-table-column label="操作人 / IP" min-width="120" align="center">
            <template #default="{ row }">
              <div>{{ row.operatorName || "-" }}</div>
              <div class="page-text-sub">{{ row.ip || "-" }}</div>
            </template>
          </el-table-column>
          <el-table-column label="操作时间" prop="createTime" width="170" align="center">
            <template #default="{ row }">
              <span class="page-cell-nowrap">{{ row.createTime || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="75" align="center">
            <template #default="{ row }">
              <div class="table-actions">
                <el-button type="primary" link size="small" @click="handleDetail(row as LogItem)">
                  详情
                </el-button>
              </div>
            </template>
          </el-table-column>
        </AppTable>
      </div>

      <pagination
        v-if="total > 0"
        v-model:total="total"
        v-model:page="params.pageNum"
        v-model:limit="params.pageSize"
        class="page-pagination"
        @pagination="fetchData"
      />
    </el-card>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" title="日志详情" width="720px">
      <el-descriptions :column="2" border>
        <el-descriptions-item label="操作标题" :span="2">
          {{ detailData.title }}
        </el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag
            :type="detailData.status === OperateLogStatus.SUCCESS ? 'success' : 'danger'"
            size="small"
          >
            {{ detailData.status === OperateLogStatus.SUCCESS ? "成功" : "失败" }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="执行时间">
          {{ detailData.executionTime }}ms
        </el-descriptions-item>
        <el-descriptions-item label="操作人">{{ detailData.operatorName }}</el-descriptions-item>
        <el-descriptions-item label="操作时间">{{ detailData.createTime }}</el-descriptions-item>
        <el-descriptions-item label="IP地址">{{ detailData.ip }}</el-descriptions-item>
        <el-descriptions-item label="请求方法">{{ detailData.requestMethod }}</el-descriptions-item>
        <el-descriptions-item label="请求路径" :span="2">
          {{ detailData.requestUri }}
        </el-descriptions-item>
        <el-descriptions-item label="对象类型">
          {{ detailData.objectType || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="对象ID">
          {{ detailData.objectId || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="浏览器">{{ detailData.browser }}</el-descriptions-item>
        <el-descriptions-item label="操作系统">{{ detailData.os }}</el-descriptions-item>
        <el-descriptions-item label="自定义内容" :span="2">
          <div v-if="detailData.content" class="whitespace-pre-wrap">{{ detailData.content }}</div>
          <span v-else class="color-text-placeholder">无</span>
        </el-descriptions-item>
        <el-descriptions-item v-if="detailData.beforeValue" label="变更前值" :span="2">
          <div class="whitespace-pre-wrap">{{ detailData.beforeValue }}</div>
        </el-descriptions-item>
        <el-descriptions-item v-if="detailData.afterValue" label="变更后值" :span="2">
          <div class="whitespace-pre-wrap">{{ detailData.afterValue }}</div>
        </el-descriptions-item>
        <el-descriptions-item v-if="detailData.errorMsg" label="错误信息" :span="2">
          <span class="color-danger">{{ detailData.errorMsg }}</span>
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { useFullscreen } from "@vueuse/core";
import { type FormInstance, type TagProps } from "element-plus";
import { Download, FullScreen, Refresh } from "@element-plus/icons-vue";

import LogAPI from "@/api/system/log";
import type { LogItem, LogQueryParams } from "@/api/system/log";
import { usePageTable } from "@/composables";
import { OperateLogStatus } from "@/enums";

defineOptions({
  name: "Log",
  inheritAttrs: false,
});

const tableWrapperRef = ref<HTMLElement | null>(null);
const { toggle: toggleFullscreen } = useFullscreen(tableWrapperRef);

const queryFormRef = ref<FormInstance>();

// 分页表格数据管理
const { loading, error, list, total, params, fetchData, handleQuery, handleResetQuery } =
  usePageTable<LogItem, LogQueryParams>({
    initialParams: {
      pageNum: 1,
      pageSize: 10,
      keywords: "",
      createTime: undefined,
      logType: undefined,
      module: "",
      actionType: "",
      objectType: "",
      objectId: "",
    },
    request: LogAPI.getPage,
    onBeforeReset: () => queryFormRef.value?.resetFields(),
  });

// 导出（D-30 可导出审计痕迹）：按当前筛选条件下载 xlsx
const exporting = ref(false);
const handleExport = async () => {
  exporting.value = true;
  try {
    const blob = await LogAPI.export({ ...params } as LogQueryParams);
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = `审计日志_${new Date().toISOString().slice(0, 19).replace(/[T:]/g, "")}.xlsx`;
    link.click();
    URL.revokeObjectURL(url);
  } catch {
    // 失败由请求拦截器统一提示，静默返回
    return;
  } finally {
    exporting.value = false;
  }
};

const detailVisible = ref(false);
const detailData = ref<Partial<LogItem>>({});

/**
 * 请求方法 → el-tag 类型映射
 *
 * @param method HTTP 方法（GET/POST/PUT/DELETE/PATCH 等）
 */
function getMethodTagType(method: string): TagProps["type"] {
  const map: Record<string, TagProps["type"]> = {
    GET: undefined,
    POST: "success",
    PUT: "warning",
    DELETE: "danger",
    PATCH: "info",
  };
  return map[method?.toUpperCase()] ?? "info";
}

/**
 * 打开日志详情弹窗
 *
 * @param row 当前日志行
 */
function handleDetail(row: LogItem): void {
  detailData.value = row;
  detailVisible.value = true;
}

onMounted(() => {
  handleQuery();
});
</script>

<style scoped lang="scss">
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */
.field-w120 {
  width: 120px;
}

.field-w260 {
  width: 260px;
}

.toolbar-spacer {
  margin-left: auto;
}

</style>
