<template>
  <el-select
    :model-value="modelValue"
    placeholder="请选择自提点"
    clearable
    filterable
    :loading="loading"
    class="field-w260"
    @update:model-value="onChange"
  >
    <el-option v-for="item in options" :key="item.id" :value="item.id" :label="optionLabel(item)" />
  </el-select>
</template>

<script setup lang="ts">
/**
 * 自提点选择器（A-6 /《108》§3.4，管理端统计与到货明细共用）。
 *
 * 数据源＝三级网点库存汇总树（OutletAPI.summary），只保留 orgType=5（自提点）：
 * 到货/核销均按 oms_order.pickup_org_id（sys_org.id，org_type=5）归属，
 * 选非自提点只会查到空数据，故不在下拉里出现（口径与后端一致）。
 */
import { onMounted, ref } from "vue";
import OutletAPI, { type OutletSummaryNode } from "@/api/outlet";

defineOptions({ name: "OutletOrgSelect" });

const props = defineProps<{ modelValue?: string | number }>();
const emit = defineEmits<{ (e: "update:modelValue", value?: string | number): void }>();

const options = ref<OutletSummaryNode[]>([]);
const loading = ref(false);

function optionLabel(node: OutletSummaryNode): string {
  return `${node.name}（#${node.id}）`;
}

/** 深度优先摊平汇总树（父不累加子孙，这里只需要叶子自提点） */
function flatten(nodes: OutletSummaryNode[], acc: OutletSummaryNode[]): OutletSummaryNode[] {
  for (const node of nodes) {
    if (node.orgType === 5) acc.push(node);
    if (node.children?.length) flatten(node.children, acc);
  }
  return acc;
}

async function loadOptions(): Promise<void> {
  loading.value = true;
  try {
    const tree = await OutletAPI.summary();
    const outlets = flatten(tree ?? [], []);
    options.value = outlets;
    const current = props.modelValue;
    const hit = current != null && outlets.some((item) => String(item.id) === String(current));
    if (!hit && outlets.length > 0) {
      emit("update:modelValue", outlets[0].id);
    }
  } catch {
    // 失败由请求拦截器统一提示；清空选项并保留原值，便于重试
    options.value = [];
  } finally {
    loading.value = false;
  }
}

function onChange(value?: string | number): void {
  emit("update:modelValue", value);
}

onMounted(loadOptions);
</script>
