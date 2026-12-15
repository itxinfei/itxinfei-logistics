<template>
  <view class="page">
    <u-navbar :title="id ? '编辑地址' : '新增地址'" :auto-back="true" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" left-icon-color="var(--c-text-1)" placeholder />

    <view class="card">
      <u-form :model="form" :rules="rules" ref="formRef">
        <u-form-item label="姓名" prop="name" borderBottom>
          <u-input v-model="form.name" placeholder="收件人/寄件人姓名" border="none" />
        </u-form-item>
        <u-form-item label="电话" prop="phoneNumber" borderBottom>
          <!-- 座机含区号与横线，不能用 type=number（会过滤横线）也不能限 11 位 -->
          <u-input v-model="form.phoneNumber" placeholder="手机号或座机（如 027-88888888）" border="none" type="text" :maxlength="20" />
        </u-form-item>
        <u-form-item label="所在地区" prop="area" borderBottom>
          <view class="area-picker" @click="showAreaPicker = true">
            <text class="area-text">{{ areaText || '省 / 市 / 区县（可再选乡镇、村）' }}</text>
            <u-icon name="arrow-down" color="var(--c-text-3)" size="18" />
          </view>
        </u-form-item>
        <u-form-item label="详细地址" prop="address" borderBottom>
          <u-input v-model="form.address" placeholder="街道、门牌号等" border="none" />
        </u-form-item>
        <u-form-item label="公司" prop="companyName" borderBottom>
          <u-input v-model="form.companyName" placeholder="选填" border="none" />
        </u-form-item>
        <u-form-item label="设为默认" borderBottom>
          <u-switch v-model="form.isDefault" :activeValue="1" :inactiveValue="0" activeColor="var(--c-primary)" />
        </u-form-item>
      </u-form>
    </view>

    <ErrorBar :message="errorText" />
    <!-- 详情加载失败给显式重试，不让用户退出重进 -->
    <view v-if="detailError" class="retry-line">
      <u-button type="primary" plain size="mini" text="重新加载" @click="reloadDetail"></u-button>
    </view>

    <ActionBar>
      <u-button type="primary" shape="circle" :loading="saving" class="save-btn" @click="handleSave">
        保存地址
      </u-button>
    </ActionBar>
    <!-- 底部留白由 .page 的 padding-bottom: calc(var(--fixed-bottom-h) + var(--s-6)) 统一承载 -->

    <!-- 省市区县乡村级联：后两级按需懒加载，选到区县即可保存（乡村可选） -->
    <u-picker :show="showAreaPicker" :columns="areaColumns" :loading="areaLoading" @confirm="onAreaConfirm" @change="onAreaChange" @cancel="showAreaPicker = false" />
  </view>
</template>

<script setup>
import { ref, reactive, computed } from 'vue';
import ActionBar from '../../../components/ActionBar.vue';
import ErrorBar from '@shared/ui/ErrorBar.vue';
import { onLoad } from '@dcloudio/uni-app';
import { save, update, detail } from '../../../common/api/address.js';
import { areaSimple } from '../../../common/api/index.js';
import { debounce } from '../../../common/request/safe.js';

const id = ref('');
const formRef = ref(null);
const saving = ref(false);
const showAreaPicker = ref(false);
const areaLoading = ref(false);
const errorText = ref('');
// 仅「地址详情加载失败」可重试；地区级联失败靠重开选择器
const detailError = ref(false);

const form = reactive({
  name: '',
  phoneNumber: '',
  provinceId: '',
  cityId: '',
  countyId: '',
  townId: '',
  villageId: '',
  address: '',
  companyName: '',
  isDefault: 0,
});

const rules = {
  name: [{ required: true, message: '请输入姓名', type: 'string' }],
  // 手机号或座机（区号 3~4 位，可带横线）都受理，与输入框文案一致
  phoneNumber: [
    { required: true, message: '请输入电话', type: 'string' },
    { pattern: /^(1[3-9]\d{9}|0\d{2,3}-?\d{7,8})$/, message: '电话格式不正确（手机号或座机）', type: 'string' },
  ],
  address: [{ required: true, message: '请输入详细地址', type: 'string' }],
};

// 级联数据：省 / 市 / 区县 / 乡镇 / 村（后两级按需懒加载，乡村可空）
const provinces = ref([]);
const cities = ref([]);
const counties = ref([]);
const towns = ref([]);
const villages = ref([]);
const areaText = ref('');

// 与 picker 列一一对应的表单字段名，下标即列号
const AREA_KEYS = ['provinceId', 'cityId', 'countyId', 'townId', 'villageId'];
const AREA_LEVELS = [provinces, cities, counties, towns, villages];

const areaColumns = computed(() => AREA_LEVELS.map((level) => level.value.map((item) => item.name)));

const loadArea = async (parentId) => {
  const data = await areaSimple(parentId);
  return data || [];
};

// 记录每列当前数据所属的父 id，picker 重复滚动不重复请求
const loadedParent = {};

// 清空 fromCol 及以下的列数据与已选 id
const resetLevelsFrom = (fromCol) => {
  for (let i = fromCol; i < AREA_LEVELS.length; i++) {
    AREA_LEVELS[i].value = [];
    form[AREA_KEYS[i]] = '';
  }
  for (let i = Math.max(0, fromCol - 1); i < AREA_LEVELS.length; i++) {
    loadedParent[i] = null;
  }
};

// uview-plus u-picker 没有 columnchange，用 change 事件做下一级懒加载
const onAreaChange = debounce(async (e) => {
  const col = e.columnIndex;
  if (col == null || col >= AREA_LEVELS.length - 1) return;
  const node = AREA_LEVELS[col].value[(e.indexs || [])[col]];
  if (!node) return;
  if (loadedParent[col] === String(node.id)) return;
  loadedParent[col] = String(node.id);
  let children;
  try {
    children = await loadArea(node.id);
  } catch {
    // 失败已由请求层统一提示；保留当前级数据并展示内联错误供重试
    errorText.value = '地区加载失败，请重试';
    detailError.value = false;
    return;
  }
  if (col === 0) {
    cities.value = children;
    resetLevelsFrom(1);
  } else if (col === 1) {
    counties.value = children;
    resetLevelsFrom(2);
  } else if (col === 2) {
    towns.value = children;
    resetLevelsFrom(3);
  } else if (col === 3) {
    villages.value = children;
  }
}, 300);

// 确认时按各列选中项回填：取不到的级别视为未选（清空其及其后级的残留值）
const onAreaConfirm = (e) => {
  showAreaPicker.value = false;
  const idxs = e.indexs || [];
  if (!idxs.length) return;
  let end = 0;
  for (let i = 0; i < AREA_LEVELS.length; i++) {
    const node = AREA_LEVELS[i].value[idxs[i]];
    if (node) {
      form[AREA_KEYS[i]] = node.id;
      end = i + 1;
    }
  }
  for (let i = end; i < AREA_KEYS.length; i++) {
    form[AREA_KEYS[i]] = '';
  }
  const names = [];
  for (let i = 0; i < end; i++) {
    const node = AREA_LEVELS[i].value[idxs[i]];
    if (node) names.push(node.name);
  }
  areaText.value = names.join(' ');
};

const loadDetail = async (editId) => {
  detailError.value = false;
  errorText.value = '';
  try {
    const data = await detail(editId);
    form.name = data.name || '';
    form.phoneNumber = data.phoneNumber || '';
    form.provinceId = data.provinceId || '';
    form.cityId = data.cityId || '';
    form.countyId = data.countyId || '';
    form.townId = data.townId || '';
    form.villageId = data.villageId || '';
    form.address = data.address || '';
    form.companyName = data.companyName || '';
    form.isDefault = data.isDefault === 1 ? 1 : 0;
    // 回显地区名（用局部变量取详情值，避免逐级加载覆盖已选 id）
    const dProvince = data.provinceId;
    const dCity = data.cityId;
    const dCounty = data.countyId;
    const dTown = data.townId;
    const dVillage = data.villageId;
    if (dProvince) {
      provinces.value = await loadArea(0);
      const p = provinces.value.find((x) => String(x.id) === String(dProvince));
      if (p) {
        areaText.value = p.name;
        cities.value = await loadArea(p.id);
        const c = cities.value.find((x) => String(x.id) === String(dCity));
        if (c) {
          areaText.value = `${p.name} ${c.name}`;
          counties.value = await loadArea(c.id);
          const ct = counties.value.find((x) => String(x.id) === String(dCounty));
          if (ct) {
            areaText.value = `${p.name} ${c.name} ${ct.name}`;
            towns.value = await loadArea(ct.id);
            const t = towns.value.find((x) => String(x.id) === String(dTown));
            if (t) {
              form.townId = t.id;
              areaText.value = `${p.name} ${c.name} ${ct.name} ${t.name}`;
              villages.value = await loadArea(t.id);
              const v = villages.value.find((x) => String(x.id) === String(dVillage));
              if (v) {
                form.villageId = v.id;
                areaText.value = `${p.name} ${c.name} ${ct.name} ${t.name} ${v.name}`;
              }
            }
          }
        }
      }
    }
  } catch {
    // 失败已由请求层统一提示；保留表单内容并展示内联错误供重试
    errorText.value = '地址信息加载失败，请重试';
    detailError.value = true;
  }
};

// 重试走完整初始化：既要重拉地区列，也要按 id 回填详情（无 id 时只拉地区）
const reloadDetail = () => {
  detailError.value = false;
  errorText.value = '';
  initArea();
};

const handleSave = async () => {
  try {
    await formRef.value.validate();
  } catch {
    // 校验未过不是保存失败，文案不能误导
    uni.showToast({ title: '请检查标红的必填项', icon: 'none' });
    return;
  }
  if (!form.provinceId || !form.cityId || !form.countyId) {
    uni.showToast({ title: '请选择完整省市区', icon: 'none' });
    return;
  }
  saving.value = true;
  try {
    if (id.value) {
      await update(id.value, { ...form });
    } else {
      await save({ ...form });
    }
    uni.showToast({ title: '保存成功', icon: 'success' });
    setTimeout(() => uni.navigateBack({ delta: 1 }), 500);
  } catch {
    // 失败已由请求层统一提示；保留表单内容并展示内联错误供重试
    errorText.value = '地址保存失败，请稍后重试';
  } finally {
    saving.value = false;
  }
};

// 初始地区列 + （有 id 时）详情回显；新增地址只拉地区列
const initArea = async () => {
  areaLoading.value = true;
  try {
    provinces.value = await loadArea(0);
    if (id.value) {
      await loadDetail(id.value);
    }
  } catch {
    // 失败已由请求层统一提示；地区列保持空态并展示内联错误供重试
    errorText.value = '地区数据加载失败，请重试';
    detailError.value = true;
  } finally {
    areaLoading.value = false;
  }
};

onLoad(async (options) => {
  id.value = options.id || '';
  await initArea();
});
</script>

<style lang="scss" scoped>
.area-picker {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
/* 省市区拼接可超长，单行省略，避免把右侧箭头挤出 */
.area-text {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.save-btn { height: var(--sz-88); }
.retry-line {
  display: flex;
  justify-content: center;
  padding: var(--s-2) 0;
}
</style>
