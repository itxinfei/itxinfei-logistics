<template>
  <el-dialog v-model="modelValue" title="写入本地项目" width="640px" class="write-local-dialog">
    <div class="dialog-body">
      <!-- 浏览器不支持提示 -->
      <el-alert
        v-if="!supportsFSAccess"
        title="当前浏览器不支持本地文件写入"
        description="请使用 Chrome 或 Edge 最新版本，或点击「下载 ZIP」替代"
        type="warning"
        show-icon
        :closable="false"
        class="mb-4"
      />

      <!-- 目录选择 -->
      <div class="dir-section">
        <div class="section-title">
          <el-icon><Folder /></el-icon>
          <span>选择项目目录</span>
        </div>

        <div class="dir-item">
          <div class="dir-label">
            <el-tag size="small" type="success" effect="light">前端</el-tag>
          </div>
          <el-input
            :model-value="frontendDirPath"
            placeholder="点击右侧按钮选择前端项目根目录"
            readonly
            class="dir-input"
          >
            <template #prefix>
              <el-icon><FolderOpened /></el-icon>
            </template>
          </el-input>
          <el-button :disabled="!supportsFSAccess" @click="emit('pickFrontendDir')">
            <el-icon><FolderAdd /></el-icon>
            选择
          </el-button>
        </div>

        <div class="dir-item">
          <div class="dir-label">
            <el-tag size="small" type="warning" effect="light">后端</el-tag>
          </div>
          <el-input
            :model-value="backendDirPath"
            placeholder="点击右侧按钮选择后端项目根目录"
            readonly
            class="dir-input"
          >
            <template #prefix>
              <el-icon><FolderOpened /></el-icon>
            </template>
          </el-input>
          <el-button :disabled="!supportsFSAccess" @click="emit('pickBackendDir')">
            <el-icon><FolderAdd /></el-icon>
            选择
          </el-button>
        </div>
      </div>

      <!-- 写入选项 -->
      <div class="option-section">
        <div class="section-title">
          <el-icon><SetUp /></el-icon>
          <span>写入选项</span>
        </div>

        <div class="option-row">
          <span class="option-label">写入范围</span>
          <el-radio-group
            :model-value="writeScope"
            size="small"
            @update:model-value="emit('update:writeScope', $event as any)"
          >
            <el-radio-button value="all">
              <el-icon><Grid /></el-icon>
              全部
            </el-radio-button>
            <el-radio-button value="frontend">
              <el-icon><Monitor /></el-icon>
              仅前端
            </el-radio-button>
            <el-radio-button value="backend">
              <el-icon><Cpu /></el-icon>
              仅后端
            </el-radio-button>
          </el-radio-group>
        </div>

        <div class="option-row">
          <span class="option-label">覆盖策略</span>
          <el-radio-group
            :model-value="overwriteMode"
            size="small"
            @update:model-value="emit('update:overwriteMode', $event as any)"
          >
            <el-radio-button value="overwrite">直接覆盖</el-radio-button>
            <el-radio-button value="skip">跳过已存在</el-radio-button>
            <el-radio-button value="ifChanged">有变更才覆盖</el-radio-button>
          </el-radio-group>
        </div>
      </div>

      <!-- 进度条 -->
      <div v-if="writeProgress.total > 0" class="progress-section">
        <div class="progress-header">
          <span class="progress-title">写入进度</span>
          <span class="progress-count">{{ writeProgress.done }} / {{ writeProgress.total }}</span>
        </div>
        <el-progress
          :percentage="writeProgress.percent"
          :stroke-width="8"
          :status="writeProgress.percent === 100 ? 'success' : ''"
          striped
          striped-flow
        />
        <div class="progress-file">{{ writeProgress.current }}</div>
      </div>
    </div>

    <template #footer>
      <el-button @click="modelValue = false">取消</el-button>
      <el-button type="primary" :disabled="writeRunning || !dirReady" @click="emit('confirmWrite')">
        <el-icon><Download /></el-icon>
        开始写入
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
const modelValue = defineModel<boolean>({ required: true });

/**
 * 写入本地弹窗：选择目录并落盘
 */
const props = defineProps<{
  supportsFSAccess: boolean;
  frontendDirPath: string;
  backendDirPath: string;
  writeScope: "all" | "frontend" | "backend";
  overwriteMode: "overwrite" | "skip" | "ifChanged";
  writeProgress: { total: number; done: number; percent: number; current: string };
  writeRunning: boolean;
  canWriteToLocal: boolean;
}>();

/**
 * 上抛写入范围、覆盖模式与目录选择
 */
const emit = defineEmits<{
  "update:writeScope": [val: "all" | "frontend" | "backend"];
  "update:overwriteMode": [val: "overwrite" | "skip" | "ifChanged"];
  pickFrontendDir: [];
  pickBackendDir: [];
  confirmWrite: [];
}>();

// 根据写入范围检查目录是否都选好了
const dirReady = computed(() => {
  if (props.writeScope === "all") {
    return !!props.frontendDirPath && !!props.backendDirPath;
  }
  if (props.writeScope === "frontend") {
    return !!props.frontendDirPath;
  }
  return !!props.backendDirPath;
});
</script>

<style scoped lang="scss">
.write-local-dialog {
  :deep(.el-dialog__body) {
    padding: var(--space-2) var(--space-6) var(--space-4);
  }

  .dialog-body {
    .section-title {
      display: flex;
      gap: var(--space-2);
      align-items: center;
      padding-bottom: var(--space-2);
      margin-bottom: var(--space-3);
      font-size: var(--font-body);
      font-weight: var(--font-weight-semibold);
      color: var(--el-text-color-primary);
      border-bottom: 1px solid var(--el-border-color-lighter);

      .el-icon {
        font-size: var(--font-sub);
        color: var(--el-color-primary);
      }
    }

    .dir-section {
      margin-bottom: var(--space-5);

      .dir-item {
        display: flex;
        gap: var(--space-2);
        align-items: center;
        margin-bottom: var(--space-2);

        .dir-label {
          flex-shrink: 0;
          width: 50px;
        }

        .dir-input {
          flex: 1;
        }

        :deep(.el-button) {
          display: inline-flex;
          gap: var(--space-1);
          align-items: center;
        }
      }
    }

    .option-section {
      margin-bottom: var(--space-4);

      .option-row {
        display: flex;
        gap: var(--space-4);
        align-items: center;
        margin-bottom: var(--space-3);

        .option-label {
          flex-shrink: 0;
          width: 60px;
          font-size: var(--font-aux);
          color: var(--el-text-color-regular);
        }

        :deep(.el-radio-button__inner) {
          display: inline-flex;
          gap: var(--space-1);
          align-items: center;
        }
      }
    }

    .progress-section {
      padding: var(--space-3) var(--space-4);
      background: var(--el-fill-color-light);
      border-radius: var(--radius-sm);

      .progress-header {
        display: flex;
        align-items: center;
        justify-content: space-between;
        margin-bottom: var(--space-2);

        .progress-title {
          font-size: var(--font-aux);
          font-weight: var(--font-weight-medium);
          color: var(--el-text-color-primary);
        }

        .progress-count {
          font-size: var(--font-tip);
          color: var(--el-text-color-secondary);
        }
      }

      .progress-file {
        margin-top: var(--space-1);
        overflow: hidden;
        text-overflow: ellipsis;
        font-family: "JetBrains Mono", monospace;
        font-size: var(--font-tip);
        color: var(--el-text-color-secondary);
        white-space: nowrap;
      }
    }
  }
}
</style>
