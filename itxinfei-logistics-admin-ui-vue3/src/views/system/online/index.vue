<template>
  <div class="page-container">
    <el-card class="page-search" shadow="never">
      <el-form :model="params" :inline="true" label-width="auto" @submit.prevent>
        <el-form-item prop="keywords" label="关键字">
          <el-input
            v-model="params.keywords"
            placeholder="账号/姓名/租户编码"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>

        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="handleResetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__right">
          <el-tooltip content="刷新" placement="top">
            <el-button class="page-icon-btn" @click="fetchData">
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
          <template #empty>
            <el-empty v-if="error" description="加载失败">
              <el-button type="primary" @click="fetchData">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <!-- 弹性列用 min-width：列宽总和小于容器时由 Element Plus 按比例补满，避免右侧留大白块 -->
          <el-table-column label="账号" prop="account" min-width="140" show-overflow-tooltip align="center"/>
          <el-table-column label="姓名" prop="name" min-width="120" show-overflow-tooltip align="center"/>
          <el-table-column label="租户" prop="tenantCode" min-width="110" show-overflow-tooltip align="center"/>
          <el-table-column label="用户ID" prop="userId" width="100" align="center"/>
          <el-table-column label="会话凭证" prop="tokenMask" min-width="160" show-overflow-tooltip align="center"/>
          <el-table-column label="登录时间" prop="loginTime" width="180" align="center"/>
          <el-table-column label="操作" width="120" align="center">
            <template #default="{ row }">
              <el-popconfirm
                title="确认强制下线该会话？"
                confirm-button-text="强制下线"
                cancel-button-text="取消"
                @confirm="handleKickout(row as OnlineItem)"
              >
                <template #reference>
                  <el-button v-hasPerm="['sys:online:kickout']" type="danger" link size="small">
                    强制下线
                  </el-button>
                </template>
              </el-popconfirm>
            </template>
          </el-table-column>
        </AppTable>
      </div>
      <Pagination
        v-if="total > 0"
        v-model:total="total"
        v-model:page="params.pageNum"
        v-model:limit="params.pageSize"
        @pagination="fetchData"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { Refresh } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";

import OnlineAPI from "@/api/system/online";
import type { OnlineItem, OnlineQueryParams } from "@/api/system/online";
import { usePageTable } from "@/composables";

defineOptions({
  name: "Online",
  inheritAttrs: false,
});

const { loading, error, list, total, params, fetchData, handleQuery, handleResetQuery } =
  usePageTable<OnlineItem, OnlineQueryParams>({
    initialParams: {
      pageNum: 1,
      pageSize: 10,
      keywords: "",
    },
    request: OnlineAPI.getPage,
  });

const handleKickout = async (row: OnlineItem) => {
  try {
    await OnlineAPI.kickout(row.token);
  } catch {
    // 失败由请求拦截器统一提示，静默返回
    return;
  }
  ElMessage.success(`已强制下线：${row.account || row.userId}`);
  fetchData();
};

// 进页即拉一次会话列表，否则表格永远停在空态
onMounted(() => {
  handleQuery();
});
</script>
