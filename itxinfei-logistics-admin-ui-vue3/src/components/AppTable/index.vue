<!--
 * 表格统一封装：把直写 <el-table> 收进项目内一层（DESIGN.md §7「组件不满足需求就包一层」）。
 * 全量透传 el-table 的属性 / 事件 / 插槽，页面用法不变，仅标签换成 <AppTable>。
 * 用途：UI 守卫 tableTags（直写表格标签数）只降不升，新增页面一律用本组件。
 * 用法：
 *   <AppTable v-loading="loading" :data="list" row-key="id">
 *     <el-table-column prop="name" label="名称" align="center" />
 *     <template #empty><el-empty description="暂无数据" /></template>
 *   </AppTable>
 *
 * 【插槽透传，别踩这个坑】el-table 除默认插槽还有 empty / append / default 等具名插槽。
 * 本组件只写 <slot /> 的话具名插槽会被静默丢弃——页面里写的 <template #empty>
 * （加载失败 + 重试、暂无 XX 的定制空态）永远不渲染，表格始终显示默认「暂无数据」，
 * 且不报错、不告警，只能靠跑页面发现（2026-12-21 决策留痕页就是这么排查出来的）。
 * 所以下面用 v-for 把除 default 之外的具名插槽全量转出去：
 *   - default 必须排除：它已由 <slot /> 承载，再按具名转一次会让列内容渲染两遍；
 *   - slotProps 用 v-bind 透传，empty 这类无参插槽传空对象即可。
-->
<template>
  <el-table ref="innerRef" v-bind="$attrs">
    <slot />
    <template v-for="name in namedSlots" :key="name" #[name]="slotProps">
      <slot :name="name" v-bind="slotProps || {}" />
    </template>
  </el-table>
</template>

<script setup lang="ts">
import { computed, ref, useSlots } from "vue";

defineOptions({ name: "AppTable", inheritAttrs: false });

const innerRef = ref();

const slots = useSlots();

/** 需要转发的具名插槽（排除 default，理由见顶部注释） */
const namedSlots = computed(() => Object.keys(slots).filter((name) => name !== "default"));

/**
 * 【实例方法必须显式转发，别踩这个坑】页面写 ref="tableRef" 拿到的是本组件实例，
 * 不是 el-table。不 defineExpose 的话 tableRef.value?.toggleRowExpansion(...)
 * 会静默抛 "is not a function"，被页面 fetchData 的 catch 吞成「加载失败」空态
 * （2026-12-21 菜单管理/部门管理两页就是这么整片空白、接口却 200 的）。
 * 下面按运维中实际用到的顺序显式转发；tableRef.value.table 可拿原生实例做兜底。
 */
defineExpose({
  /** 展开/折叠树节点（菜单、部门等树表用） */
  toggleRowExpansion: (row: unknown, expanded?: boolean) =>
    innerRef.value?.toggleRowExpansion(row, expanded),
  /** 清空多选 */
  clearSelection: () => innerRef.value?.clearSelection(),
  /** 选中/取消单行 */
  toggleRowSelection: (row: unknown, selected?: boolean) =>
    innerRef.value?.toggleRowSelection(row, selected),
  /** 当前选中行数组 */
  getSelectionRows: () => innerRef.value?.getSelectionRows?.() ?? [],
  /** 高亮当前行（TableSelect 回填用） */
  setCurrentRow: (row?: unknown) => innerRef.value?.setCurrentRow(row),
  /** 清除排序 */
  clearSort: () => innerRef.value?.clearSort(),
  /** 重新计算布局（弹窗内表格变宽变窄后调用） */
  doLayout: () => innerRef.value?.doLayout(),
  /** 滚动到指定位置/行 */
  scrollTo: (options: unknown) => innerRef.value?.scrollTo?.(options as never),
  scrollToRow: (row: unknown, strategy?: unknown, fixed?: boolean) =>
    innerRef.value?.scrollToRow?.(row as never, strategy as never, fixed),
  /** 原生 el-table 实例（上面没覆盖的方法从这里取） */
  get table() {
    return innerRef.value;
  },
});
</script>