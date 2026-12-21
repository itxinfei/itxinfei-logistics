<template>
  <div class="section-title">
    <span>{{ title }}</span>
    <span v-if="tip" class="section-title__tip">{{ tip }}</span>
  </div>
</template>

<script setup lang="ts">
/**
 * 分区标题
 * 表单中划分区块的小标题：竖线 + 标题，标题右侧可跟说明文字
 */
defineOptions({ name: "SectionTitle" });

/**
 * 区块标题
 */
defineProps<{
  /** 分区标题 */
  title: string;
  /** 标题右侧说明 */
  tip?: string;
}>();
</script>

<style scoped lang="scss">
.section-title {
  display: flex;
  gap: var(--space-1);
  align-items: center;
  margin: var(--space-1) 0 var(--space-3);
  font-size: var(--font-aux);
  font-weight: 600;
  color: var(--el-text-color-primary);

  &::before {
    flex: none;
    width: 3px;
    height: 12px;
    content: "";
    background: var(--el-color-primary);
    border-radius: var(--radius-xs);
  }
}

.section-title__tip {
  font-size: var(--font-tip);
  font-weight: 400;
  color: var(--el-text-color-secondary);
}
</style>
