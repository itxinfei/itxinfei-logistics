<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-tabs v-model="activeTab">
        <!-- ============ 机构业务范围 ============ -->
        <el-tab-pane label="机构业务范围" name="agency" lazy>
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-form inline @submit.prevent>
                <el-form-item label="机构">
                  <el-tree-select
                    v-model="agencyId"
                    :data="orgTree"
                    :props="{ label: 'name', children: 'children' }"
                    node-key="id"
                    check-strictly
                    filterable
                    :render-after-expand="false"
                    placeholder="请选择机构"
                    class="picker-w"
                  />
                </el-form-item>
              </el-form>
            </div>
          </div>
          <ScopeAreas kind="agency" :subject-id="agencySubjectId" :subject-name="agencyName" />
        </el-tab-pane>

        <!-- ============ 快递员业务范围 ============ -->
        <el-tab-pane label="快递员业务范围" name="courier" lazy>
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-form inline @submit.prevent>
                <el-form-item label="快递员">
                  <el-select
                    v-model="courierUserId"
                    filterable
                    remote
                    clearable
                    :remote-method="searchCourier"
                    :loading="courierLoading"
                    placeholder="输入姓名或手机号搜索快递员"
                    class="picker-w"
                  >
                    <el-option
                      v-for="item in courierOptions"
                      :key="item.userId"
                      :label="courierLabel(item)"
                      :value="item.userId"
                    />
                  </el-select>
                </el-form-item>
              </el-form>
            </div>
          </div>
          <ScopeAreas kind="courier" :subject-id="courierUserId ?? ''" :subject-name="courierName" />
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted } from "vue";
import OrgAPI from "@/api/org";
import type { OrgNode } from "@/api/org";
import ScopeAPI from "@/api/scope";
import type { CourierUserRow } from "@/api/scope";
import ScopeAreas from "./components/scope-areas.vue";

const activeTab = ref<"agency" | "courier">("agency");

/* ---------------- 机构 ---------------- */

const orgTree = ref<OrgNode[]>([]);
/** el-tree-select 绑定 number 型机构 id；空值用 undefined */
const agencyId = ref<number>();

const agencySubjectId = computed(() => (agencyId.value != null ? String(agencyId.value) : ""));

/** 由树回查机构名称；找不到时至少显示当前 id，避免空白 */
const agencyName = computed(() => {
  if (agencyId.value == null) return "";
  const hit = findOrg(orgTree.value, agencyId.value);
  return hit?.name ?? String(agencyId.value);
});

function findOrg(nodes: OrgNode[], id: number): OrgNode | undefined {
  for (const node of nodes ?? []) {
    if (node.id === id) return node;
    const childHit = node.children?.length ? findOrg(node.children, id) : undefined;
    if (childHit) return childHit;
  }
  return undefined;
}

onMounted(async () => {
  try {
    orgTree.value = (await OrgAPI.getTree()) ?? [];
  } catch {
    // 错误提示由请求拦截器统一弹出；树留空时下拉为空
  }
});

/* ---------------- 快递员 ---------------- */

const courierUserId = ref<string>();
const courierOptions = ref<CourierUserRow[]>([]);
const courierLoading = ref(false);

/** 姓名 + 手机号拼展示，只有其一时只显示有的部分 */
function courierLabel(row: CourierUserRow): string {
  const parts = [row.name, row.mobile].filter(Boolean);
  return parts.length ? parts.join(" / ") : row.userId;
}

/** 记住选中快递员姓名：远程搜索会覆盖候选列表，避免选中后名称丢失 */
const courierNameMap = ref<Record<string, string>>({});

watch(courierUserId, (id) => {
  if (!id) return;
  const hit = courierOptions.value.find((r) => r.userId === id);
  if (hit?.name != null && !courierNameMap.value[id]) {
    courierNameMap.value = { ...courierNameMap.value, [id]: hit.name };
  }
});

const courierName = computed(() => {
  const id = courierUserId.value;
  if (!id) return "";
  return courierOptions.value.find((r) => r.userId === id)?.name ?? courierNameMap.value[id] ?? "";
});

async function searchCourier(keyword?: string) {
  courierLoading.value = true;
  try {
    const kw = keyword?.trim() ?? "";
    // 全数字且≥6 位视为手机号，其余按姓名，与 placeholder「输入姓名或手机号」一致
    const isMobile = /^\d{6,}$/.test(kw);
    const res = await ScopeAPI.courierPage({
      page: 1,
      pageSize: 20,
      ...(kw ? (isMobile ? { mobile: kw } : { name: kw }) : {}),
    });
    courierOptions.value = res?.items ?? [];
  } catch {
    courierOptions.value = [];
  } finally {
    courierLoading.value = false;
  }
}
</script>

<style scoped lang="scss">
/* 选择控件固定宽度（项目有 unocss 原子类兜底，这里统一收口一处） */
.picker-w {
  width: 320px;
}
</style>
