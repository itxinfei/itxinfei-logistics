<!--
  运单分享链接弹窗（《79》卡 H-5 / FR-109）

  用途：客服在运单列表点「分享链接」，生成一条 7 天有效、只读、脱敏的链接发给收件人。
  - 生成：同一订单已有未过期有效链接时后端直接复用（返回 reused=true），避免一人一链；
  - 复制：只复制 H5 分享页相对路径，域名由使用方按部署环境拼；
  - 撤销：立即失效，记录保留供审计；列表里能看到查看次数与状态。

  权限：生成/查看受 share:link:create 控制（父页面按钮已 gate），撤销受 share:link:revoke 控制。
-->
<template>
  <el-dialog
    :model-value="modelValue"
    title="运单分享链接"
    width="640px"
    append-to-body
    destroy-on-close
    @update:model-value="(val: boolean) => emit('update:modelValue', val)"
  >
    <div class="share-body">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="收件人打开链接无需登录，只能看到脱敏后的运单状态与时效；不显示电话、详细地址与运费。"
      />

      <el-form label-width="96px" class="share-form" @submit.prevent>
        <el-form-item label="有效期">
          <el-select v-model="form.expireHours" class="share-field">
            <el-option v-for="opt in EXPIRE_OPTIONS" :key="opt.value" :value="opt.value" :label="opt.label" />
          </el-select>
        </el-form-item>
        <el-form-item label="查看次数上限">
          <el-input-number v-model="form.maxViews" :min="0" :max="9999" :step="1" controls-position="right" />
          <span class="share-hint">0 表示不限次数，只受有效期约束</span>
        </el-form-item>
      </el-form>

      <div class="share-actions">
        <el-button
          type="primary"
          :loading="creating"
          v-hasPerm="'share:link:create'"
          @click="handleCreate"
        >
          生成链接
        </el-button>
        <el-button :loading="loading" @click="loadLinks">刷新列表</el-button>
      </div>

      <AppTable :data="links" size="small" empty-text="还没有生成分享链接" class="share-table">
        <el-table-column label="链接（相对路径）" min-width="240" show-overflow-tooltip align="center">
          <template #default="scope">
            <span class="page-cell-nowrap">{{ scope.row.sharePath || scope.row.token }}</span>
          </template>
        </el-table-column>
        <el-table-column label="过期时间" width="170" align="center">
          <template #default="scope">{{ scope.row.expireTime || "-" }}</template>
        </el-table-column>
        <el-table-column label="查看" width="92" align="center">
          <template #default="scope">
            {{ scope.row.viewCount ?? 0 }} / {{ scope.row.maxViews ?? "不限" }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="88" align="center">
          <template #default="scope">
            <el-tag :type="scope.row.status === 1 ? 'success' : 'info'" size="small">
              {{ scope.row.status === 1 ? "有效" : "已撤销" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="132" align="center">
          <template #default="scope">
            <div class="table-actions">
              <el-button type="primary" link size="small" @click="copyLink(scope.row as ShareLinkInfo)">
                复制
              </el-button>
              <el-button
                v-if="scope.row.status === 1"
                type="danger"
                link
                size="small"
                v-hasPerm="'share:link:revoke'"
                @click="handleRevoke(scope.row as ShareLinkInfo)"
              >
                撤销
              </el-button>
            </div>
          </template>
        </el-table-column>
      </AppTable>
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import ShareLinkAPI, { type ShareLinkInfo } from "@/api/share-link";

const props = defineProps<{ modelValue: boolean; orderId?: string }>();
const emit = defineEmits<{ (e: "update:modelValue", val: boolean): void }>();

/** 有效期候选（小时）：1 天 / 3 天 / 7 天 / 30 天；与后端 max-expire-hours=720 对齐 */
const EXPIRE_OPTIONS = [
  { value: 24, label: "1 天" },
  { value: 72, label: "3 天" },
  { value: 168, label: "7 天（默认）" },
  { value: 720, label: "30 天（上限）" },
];

const form = ref<{ expireHours: number; maxViews: number }>({ expireHours: 168, maxViews: 0 });
const links = ref<ShareLinkInfo[]>([]);
const loading = ref(false);
const creating = ref(false);

async function loadLinks() {
  if (!props.orderId) {
    links.value = [];
    return;
  }
  loading.value = true;
  try {
    links.value = (await ShareLinkAPI.list(props.orderId)) ?? [];
  } catch {
    // 失败已由拦截器提示，这里只保证表格不残留旧数据
    links.value = [];
  } finally {
    loading.value = false;
  }
}

async function handleCreate() {
  if (!props.orderId) return;
  creating.value = true;
  try {
    const info = await ShareLinkAPI.create({
      orderId: props.orderId,
      expireHours: form.value.expireHours,
      // 0 传 undefined：后端把 0 视为不限次数，显式不传更清楚
      maxViews: form.value.maxViews > 0 ? form.value.maxViews : undefined,
    });
    ElMessage.success(info?.reused ? "已复用未过期的分享链接" : "分享链接已生成");
    await loadLinks();
  } catch {
    // 失败已由拦截器统一提示
  } finally {
    creating.value = false;
  }
}

async function copyLink(row: ShareLinkInfo) {
  const text = row.sharePath || row.token;
  try {
    await navigator.clipboard.writeText(text);
    ElMessage.success("已复制，粘贴到消息里发给对方即可");
  } catch {
    // 非 https / 无权限时剪贴板不可用，退化为让用户手动选
    ElMessage.warning(`复制失败，请手动复制：${text}`);
  }
}

async function handleRevoke(row: ShareLinkInfo) {
  try {
    await ElMessageBox.confirm("撤销后该链接立即失效，已发出的消息里的链接会打不开，确认撤销？", "撤销分享链接", {
      confirmButtonText: "确认撤销",
      cancelButtonText: "取消",
      type: "warning",
    });
  } catch {
    return;
  }
  try {
    await ShareLinkAPI.revoke(row.id);
    ElMessage.success("已撤销");
    await loadLinks();
  } catch {
    // 失败已由拦截器统一提示
  }
}

onMounted(loadLinks);
</script>

<style scoped>
.share-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.share-form {
  margin-top: var(--space-1);
}

.share-field {
  width: 240px;
}

.share-hint {
  margin-left: var(--space-2);
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.share-actions {
  display: flex;
  gap: var(--space-2);
}

.share-table {
  width: 100%;
}
</style>
