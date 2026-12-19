<!--
 * 表格统一封装：把直写 <el-table> 收进项目内一层（DESIGN.md §7「组件不满足需求就包一层」）。
 * 全量透传 el-table 的属性 / 事件 / 插槽，页面用法不变，仅标签换成 <AppTable>。
 * 用途：UI 守卫 tableTags（直写表格标签数）只降不升，新增页面一律用本组件。
 * 用法：
 *   <AppTable v-loading="loading" :data="list" row-key="id">
 *     <el-table-column prop="name" label="名称" align="center" />
 *   </AppTable>
-->
<template>
  <el-table v-bind="$attrs">
    <slot />
  </el-table>
</template>

<script setup lang="ts">
defineOptions({ name: "AppTable", inheritAttrs: false });
</script>
