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
  <el-table v-bind="$attrs">
    <slot />
    <template v-for="name in namedSlots" :key="name" #[name]="slotProps">
      <slot :name="name" v-bind="slotProps || {}" />
    </template>
  </el-table>
</template>

<script setup lang="ts">
import { computed, useSlots } from "vue";

defineOptions({ name: "AppTable", inheritAttrs: false });

const slots = useSlots();

/** 需要转发的具名插槽（排除 default，理由见顶部注释） */
const namedSlots = computed(() => Object.keys(slots).filter((name) => name !== "default"));
</script>