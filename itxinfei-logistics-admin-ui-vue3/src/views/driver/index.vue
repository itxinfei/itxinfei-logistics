<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 + 操作 -->
      <div class="page-toolbar">
      <el-form :model="query" inline @submit.prevent>
        <el-form-item label="姓名" prop="name">
          <el-input v-model="query.name" placeholder="司机姓名" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="工号" prop="username">
          <el-input v-model="query.username" placeholder="工号/账号" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="车队" prop="fleetId">
          <el-select v-model="query.fleetId" placeholder="全部车队" clearable filterable class="field-w160">
            <el-option
              v-for="item in fleetOptions"
              :key="item.id"
              :value="item.id"
              :label="item.name"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="['driver:create']" type="primary" @click="openCreate">新增司机</el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <el-table-column prop="name" label="姓名" min-width="96" show-overflow-tooltip align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.name }}</div>
              <!-- 手机端精简列：工号手机、车队年龄、车辆在线、线路并入主列副标题；桌面端不渲染 -->
              <div v-if="isMobile" class="page-text-sub">{{ scope.row.workNumber || "-" }} · {{ scope.row.mobile || "-" }}</div>
              <div v-if="isMobile" class="page-text-sub">{{ scope.row.fleet?.name || "-" }}<template v-if="scope.row.age"> · {{ scope.row.age }}岁</template></div>
              <div v-if="isMobile" class="page-text-sub">
                <template v-if="scope.row.truck?.licensePlate">
                  {{ scope.row.truck.licensePlate }}
                  <el-tag
                    :type="truckOnlineTagType(scope.row.truck?.onlineStatus)"
                    size="small"
                    class="truck-online-tag"
                  >
                    {{ truckOnlineLabel(scope.row.truck?.onlineStatus) }}
                  </el-tag>
                </template>
                <template v-else>未派车</template>
              </div>
              <div v-if="isMobile" class="page-text-sub">{{ scope.row.transportLine?.name || scope.row.truckTransportLine?.name || "-" }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="workNumber" label="工号" min-width="104" show-overflow-tooltip align="center"/>
          <el-table-column v-if="!isMobile" label="手机号" min-width="124" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.mobile }}</template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="车队" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.fleet?.name || "-" }}</template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="使用车辆" min-width="132" align="center">
            <template #default="scope">
              <template v-if="scope.row.truck?.licensePlate">
                <span>{{ scope.row.truck.licensePlate }}</span>
                <el-tag
                  :type="truckOnlineTagType(scope.row.truck?.onlineStatus)"
                  size="small"
                  class="truck-online-tag"
                >
                  {{ truckOnlineLabel(scope.row.truck?.onlineStatus) }}
                </el-tag>
              </template>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="线路" min-width="152" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.transportLine?.name || scope.row.truckTransportLine?.name || "-" }}</template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="age" label="年龄" min-width="76" align="center" />
          <el-table-column label="操作" :width="isMobile ? 108 : 196" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button type="primary" link size="small" @click="openDetail(scope.row as DriverRecord)">详情</el-button>
                <el-button
                  v-hasPerm="['driver:update', 'driver-license:create']"
                  type="primary"
                  link
                  size="small"
                  @click="openEdit(scope.row as DriverRecord)"
                >编辑</el-button>
                <el-button
                  v-hasPerm="['driver:delete']"
                  type="danger"
                  link
                  size="small"
                  @click="handleDelete(scope.row as DriverRecord)"
                >删除</el-button>
              </div>
            </template>
          </el-table-column>
        </AppTable>
      </div>

      <div class="page-pagination">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          background
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="loadList"
        />
      </div>
    </el-card>

    <!-- 司机详情 -->
    <el-drawer v-model="detailVisible" title="司机详情" size="640px">
      <div v-loading="detailLoading" class="driver-detail">
        <!-- 详情加载失败：明确提示与重试入口，而不是空白抽屉 -->
        <el-alert
          v-if="detailError"
          type="error"
          :closable="false"
          show-icon
          title="司机详情加载失败，请重试"
        >
          <el-button link type="primary" @click="retryLoadDetail">重新加载</el-button>
        </el-alert>

        <template v-if="detail">
          <el-descriptions title="基本信息" :column="2" border>
            <el-descriptions-item label="姓名">{{ detail.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="工号">{{ detail.workNumber || "-" }}</el-descriptions-item>
            <el-descriptions-item label="手机号">{{ detail.mobile }}</el-descriptions-item>
            <el-descriptions-item label="年龄">{{ detail.age ?? "-" }}</el-descriptions-item>
            <el-descriptions-item label="所属机构">{{ detail.agency?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="所属车队">{{ detail.fleet?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="工作状态" :span="2">{{ detail.workStatus || "-" }}</el-descriptions-item>
          </el-descriptions>

          <el-descriptions title="当前车辆与线路" :column="2" border class="driver-detail__block">
            <el-descriptions-item label="使用车辆">{{ detail.truck?.licensePlate || "-" }}</el-descriptions-item>
            <el-descriptions-item label="车牌品牌">{{ detail.truck?.brand || "-" }}</el-descriptions-item>
            <el-descriptions-item label="所属车次">{{ detail.truckTransportTrip?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="发车/到达">
              {{ detail.truckTransportTrip?.departureTime || "-" }} / {{ detail.truckTransportTrip?.arrivalTime || "-" }}
            </el-descriptions-item>
            <el-descriptions-item label="线路" :span="2">{{ detail.transportLine?.name || detail.truckTransportLine?.name || "-" }}</el-descriptions-item>
          </el-descriptions>

          <el-descriptions title="驾驶证信息" :column="2" border class="driver-detail__block">
            <el-descriptions-item label="准驾车型">{{ license?.allowableType || "-" }}</el-descriptions-item>
            <el-descriptions-item label="驾驶证类型">{{ license?.licenseType || "-" }}</el-descriptions-item>
            <el-descriptions-item label="驾驶证号">{{ license?.licenseNumber || "-" }}</el-descriptions-item>
            <el-descriptions-item label="驾龄">{{ license?.driverAge ?? "-" }}</el-descriptions-item>
            <el-descriptions-item label="初次领证日期">{{ license?.initialCertificateDate || "-" }}</el-descriptions-item>
            <el-descriptions-item label="有效期限">{{ license?.validPeriod || "-" }}</el-descriptions-item>
            <el-descriptions-item label="从业资格证" :span="2">{{ license?.qualificationCertificate || "-" }}</el-descriptions-item>
            <el-descriptions-item label="入场证信息" :span="2">{{ license?.passCertificate || "-" }}</el-descriptions-item>
          </el-descriptions>

          <div class="driver-detail__block">
            <el-button
              v-if="!licenseRevealed"
              v-hasPerm="['driver-license:reveal']"
              link
              type="primary"
              @click="handleRevealLicense"
            >
              查看证件明文
            </el-button>
            <span v-else class="page-text-sub">证件号已显示明文</span>
          </div>

          <div v-if="license?.picture" class="driver-detail__block">
            <div class="driver-detail__title">证件图片</div>
            <el-image :src="license.picture" class="driver-detail__image" fit="contain" :preview-src-list="[license.picture]" />
          </div>
        </template>
      </div>
    </el-drawer>

    <!-- 新增司机（账号 + 档案一并建） -->
    <el-dialog v-model="createVisible" title="新增司机" width="560px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="创建后登录账号默认密码为 123456，请在「用户管理」分配“司机”角色与重置密码。"
      />
      <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-width="90px" class="mt-4" @submit.prevent>
        <el-form-item label="登录账号" prop="account">
          <el-input v-model="createForm.account" placeholder="司机端登录账号" maxlength="30" clearable />
        </el-form-item>
        <el-form-item label="司机姓名" prop="name">
          <el-input v-model="createForm.name" placeholder="与证件一致的姓名" maxlength="20" clearable />
        </el-form-item>
        <el-form-item label="手机号" prop="mobile">
          <el-input v-model="createForm.mobile" placeholder="选填" maxlength="11" clearable />
        </el-form-item>
        <el-form-item label="所属车队" prop="fleetId">
          <el-select v-model="createForm.fleetId" placeholder="请选择车队" clearable filterable class="w-full">
            <el-option v-for="item in fleetOptions" :key="item.id" :value="item.id" :label="item.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="年龄" prop="age">
          <el-input-number v-model="createForm.age" :min="18" :max="65" controls-position="right" class="w-full" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="createSubmitting" @click="handleCreate">保存</el-button>
      </template>
    </el-dialog>

    <!-- 编辑司机档案（年龄/车队 + 驾驶证） -->
    <el-dialog v-model="editVisible" title="编辑司机档案" width="640px" :close-on-click-modal="false">
      <el-form ref="editFormRef" v-loading="editLoading" :model="editForm" :rules="editRules" label-width="110px" @submit.prevent>
        <el-divider content-position="left">基本信息</el-divider>
        <el-form-item label="姓名">
          <el-input :model-value="editTarget?.name" disabled />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input :model-value="editTarget?.mobile" disabled placeholder="手机号属用户账号域，请在用户管理中修改" />
        </el-form-item>
        <el-form-item label="年龄" prop="age">
          <el-input-number v-model="editForm.age" :min="18" :max="65" controls-position="right" class="field-w200" />
        </el-form-item>
        <el-form-item label="所属车队" prop="fleetId">
          <el-select v-model="editForm.fleetId" placeholder="请选择车队" clearable filterable class="field-w200">
            <el-option v-for="item in fleetOptions" :key="item.id" :value="item.id" :label="item.name" />
          </el-select>
        </el-form-item>

        <el-divider content-position="left">驾驶证信息</el-divider>
        <el-form-item label="驾驶证号" prop="licenseNumber">
          <el-input v-model="editForm.licenseNumber" placeholder="请输入驾驶证号" maxlength="30" />
        </el-form-item>
        <el-form-item label="准驾车型">
          <el-input v-model="editForm.allowableType" placeholder="如 A2/B2" maxlength="10" class="field-w200" />
        </el-form-item>
        <el-form-item label="驾驶证类型">
          <el-input v-model="editForm.licenseType" placeholder="请输入驾驶证类型" maxlength="20" class="field-w200" />
        </el-form-item>
        <el-form-item label="驾龄" prop="driverAge">
          <el-input-number v-model="editForm.driverAge" :min="0" :max="50" controls-position="right" class="field-w200" />
        </el-form-item>
        <el-form-item label="初次领证日期">
          <el-date-picker
            v-model="editForm.initialCertificateDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择日期"
            class="field-w200"
          />
        </el-form-item>
        <el-form-item label="有效期限">
          <el-input v-model="editForm.validPeriod" placeholder="如 2028-12-31" maxlength="20" class="field-w200" />
        </el-form-item>
        <el-form-item label="从业资格证">
          <el-input v-model="editForm.qualificationCertificate" placeholder="请输入从业资格证号" maxlength="30" />
        </el-form-item>
        <el-form-item label="入场证信息">
          <el-input v-model="editForm.passCertificate" placeholder="请输入入场证信息" maxlength="30" />
        </el-form-item>
        <el-form-item label="证件图片">
          <SingleImageUpload v-model="editForm.picture" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="editSubmitting" @click="handleSaveEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted } from "vue";
import { useIsMobile } from "@/layouts/composables/useLayoutDevice";
import { FormInstance, ElMessage, ElMessageBox } from "element-plus";
import DriverAPI from "@/api/driver";
import CommonSimpleAPI from "@/api/common-simple";
import type { DriverRecord, DriverLicenseRecord, DriverPageQuery } from "@/api/driver";
import type { FleetSimple } from "@/api/common-simple";
import { truckOnlineLabel, truckOnlineTagType } from "@/api/truck";

/** 车队下拉 */
const fleetOptions = ref<FleetSimple[]>([]);

/** 查询与列表状态 */
const isMobile = useIsMobile();
const loading = ref(false);
const loadError = ref(false);
const list = ref<DriverRecord[]>([]);
const total = ref(0);
const query = ref<DriverPageQuery>({ page: 1, pageSize: 10 });

/** 组装查询参数：剔除空字符串/空值，仅提交有效过滤条件 */
function buildParams(): DriverPageQuery {
  const { page, pageSize, ...filters } = query.value;
  const params: DriverPageQuery = { page, pageSize };
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== "" && value !== null && value !== undefined) {
      (params as unknown as Record<string, unknown>)[key] = value;
    }
  });
  return params;
}

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await DriverAPI.page(buildParams());
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
  } catch {
    // 加载失败由拦截器统一提示；清空旧数据并置错误态，避免把过期列表当成当前结果
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  query.value.page = 1;
  loadList();
}

function handleReset() {
  query.value = { page: 1, pageSize: 10 };
  loadList();
}

/** 详情（司机基本信息 + 驾驶证并行加载） */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
const lastDetailUserId = ref<string>();
const detail = ref<DriverRecord>();
const license = ref<DriverLicenseRecord>();
/** 证件明文查看状态（仅本次会话内显示，刷新/重开详情即回落脱敏） */
const licenseRevealed = ref(false);

async function handleRevealLicense() {
  const userId = detail.value?.userId;
  if (!userId) return;
  let plain: Awaited<ReturnType<typeof DriverAPI.getLicensePlaintext>>;
  try {
    plain = await DriverAPI.getLicensePlaintext(userId);
  } catch {
    return; // 失败由拦截器统一提示，保持脱敏态
  }
  license.value = {
    ...(license.value ?? {}),
    licenseNumber: plain.licenseNumber,
    qualificationCertificate: plain.qualificationCertificate,
  };
  licenseRevealed.value = true;
}

async function openDetail(row: DriverRecord) {
  lastDetailUserId.value = row.userId;
  detailVisible.value = true;
  detailLoading.value = true;
  detailError.value = false;
  detail.value = undefined;
  license.value = undefined;
  licenseRevealed.value = false;
  try {
    const [detailRes, licenseRes] = await Promise.all([
      DriverAPI.getDetail(row.userId),
      DriverAPI.getLicense(row.userId),
    ]);
    detail.value = detailRes;
    license.value = licenseRes;
  } catch {
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

/** 按上次打开的司机重试加载详情 */
function retryLoadDetail(): void {
  if (lastDetailUserId.value) {
    openDetail({ userId: lastDetailUserId.value } as DriverRecord);
  }
}

onMounted(() => {
  loadList();
  CommonSimpleAPI.fleetOptions()
    .then((res) => {
      fleetOptions.value = res ?? [];
    })
    .catch(() => {
      // 车队下拉失败由拦截器统一提示，静默降级为空选项
      fleetOptions.value = [];
    });
});

/** 编辑司机档案（基本信息：年龄/车队；驾驶证：按 userId upsert） */
interface DriverEditForm {
  age?: number;
  fleetId?: string;
  licenseNumber?: string;
  allowableType?: string;
  licenseType?: string;
  driverAge?: number;
  initialCertificateDate?: string;
  validPeriod?: string;
  qualificationCertificate?: string;
  passCertificate?: string;
  /** 驾驶证/证件图片 URL（文件服务直传后随驾驶证 upsert） */
  picture?: string;
}

const editVisible = ref(false);
const editLoading = ref(false);
const editSubmitting = ref(false);
const editFormRef = ref<FormInstance>();
const editTarget = ref<DriverRecord>();
const editForm = ref<DriverEditForm>({});

const editRules = {
  age: [{ required: true, message: "请输入年龄", trigger: "blur" }],
  licenseNumber: [
    { required: true, message: "请输入驾驶证号", trigger: "blur" },
    { min: 6, max: 30, message: "长度 6~30 个字符", trigger: "blur" },
  ],
};

async function openEdit(row: DriverRecord) {
  editVisible.value = true;
  editLoading.value = true;
  editTarget.value = row;
  editForm.value = {};
  try {
    // 基本信息来自行数据（姓名/手机号只读），车队与年龄取详情；驾驶证并行加载
    const [detailRes, licenseRes] = await Promise.all([
      DriverAPI.getDetail(row.userId),
      DriverAPI.getLicense(row.userId),
    ]);
    editForm.value = {
      age: detailRes?.age,
      fleetId: detailRes?.fleet?.id,
      licenseNumber: licenseRes?.licenseNumber,
      allowableType: licenseRes?.allowableType,
      licenseType: licenseRes?.licenseType,
      driverAge: licenseRes?.driverAge,
      initialCertificateDate: licenseRes?.initialCertificateDate,
      validPeriod: licenseRes?.validPeriod,
      qualificationCertificate: licenseRes?.qualificationCertificate,
      passCertificate: licenseRes?.passCertificate,
      picture: licenseRes?.picture,
    };
  } catch {
    // 详情/证照拉取失败时关闭弹窗，避免留下可提交空白的表单（对齐其余档案页“失败关窗”口径）
    editVisible.value = false;
  } finally {
    editLoading.value = false;
  }
}

async function handleSaveEdit() {
  const valid = await editFormRef.value?.validate().catch(() => false);
  if (!valid) return;
  editSubmitting.value = true;
  try {
    const form = editForm.value;
    // 档案与驾驶证分两个后端端点，任一失败都会抛错中断提交
    await DriverAPI.update(editTarget.value!.userId, {
      age: form.age,
      fleet: form.fleetId ? { id: form.fleetId } : undefined,
    });
    await DriverAPI.saveLicense({
      userId: editTarget.value!.userId,
      licenseNumber: form.licenseNumber,
      allowableType: form.allowableType,
      licenseType: form.licenseType,
      driverAge: form.driverAge,
      initialCertificateDate: form.initialCertificateDate,
      validPeriod: form.validPeriod,
      qualificationCertificate: form.qualificationCertificate,
      passCertificate: form.passCertificate,
      // 空串可清空既有图片；undefined 会被 JSON 省略导致后端不更新该列
      picture: form.picture?.trim() ?? "",
    });
    ElMessage.success("保存成功");
    editVisible.value = false;
    loadList();
  } catch {
    // 失败（档案/驾驶证任一端点失败）由拦截器统一提示，保持弹窗供修正重试
  } finally {
    editSubmitting.value = false;
  }
}

/** 新增司机（后端一并建登录账号 + 档案） */
interface DriverCreateForm {
  account: string;
  name: string;
  mobile?: string;
  fleetId?: string;
  age?: number;
}

const createVisible = ref(false);
const createSubmitting = ref(false);
const createFormRef = ref<FormInstance>();
const createForm = ref<DriverCreateForm>({ account: "", name: "" });

const createRules = {
  account: [{ required: true, message: "请输入登录账号", trigger: "blur" }],
  name: [{ required: true, message: "请输入司机姓名", trigger: "blur" }],
  // 手机号选填；填了就必须是 11 位手机号
  mobile: [
    {
      pattern: /^1[3-9]\d{9}$/,
      message: "请输入正确的 11 位手机号",
      trigger: "blur",
    },
  ],
};

function resetCreateForm() {
  createFormRef.value?.resetFields();
  createForm.value = { account: "", name: "" };
}

function openCreate() {
  resetCreateForm();
  createVisible.value = true;
}

async function handleCreate() {
  const valid = await createFormRef.value?.validate().catch(() => false);
  if (!valid) return;
  createSubmitting.value = true;
  try {
    const { account, name, mobile, fleetId, age } = createForm.value;
    await DriverAPI.create({
      account: account.trim(),
      name: name.trim(),
      // 空串不提交，避免后端按“已填”处理
      mobile: mobile?.trim() || undefined,
      fleetId: fleetId || undefined,
      age: age ?? undefined,
    });
    ElMessage.success("新增成功");
    createVisible.value = false;
    // 司机列表按账号 id 倒序，新建的账号回第 1 页即可见
    query.value.page = 1;
    loadList();
  } catch {
    // 失败由拦截器统一提示，保持表单供修正重试
  } finally {
    createSubmitting.value = false;
  }
}

async function handleDelete(row: DriverRecord) {
  try {
    await ElMessageBox.confirm(
      `确认删除司机「${row.name}」？删除后其档案与登录账号将一并停用，已被车次安排的司机无法删除。`,
      "删除确认",
      { type: "warning", confirmButtonText: "删除", cancelButtonText: "取消" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await DriverAPI.remove(row.userId);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("删除成功");
  // 删掉的是当前页最后一条时回到上一页，避免停在空白页
  if (list.value.length === 1 && query.value.page > 1) {
    query.value.page -= 1;
  }
  loadList();
}
</script>

<style lang="scss" scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* 使用车辆列：车牌与在线标签并排，留 6px 间距 */
.truck-online-tag {
  margin-left: var(--space-1);
}

/* 司机详情抽屉：容器作为 loading 遮罩定位上下文；区块留白；自定义标题；证件图片尺寸约束 */
.driver-detail {
  position: relative;
  min-height: 100%;
}

.driver-detail__block {
  margin-top: var(--space-4);
}

.driver-detail__title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.driver-detail__image {
  display: block;
  max-width: 100%;
  max-height: 280px;
  border: 1px solid var(--card-border);
  border-radius: var(--card-radius);
}
</style>
