<template>
  <view class="page">
    <!-- 上报表单 -->
    <view class="card">
      <view class="card-title">现金收款上报</view>

      <view class="field">
        <text class="label"><text class="req">*</text>订单ID</text>
        <input
          aria-label="订单ID"
          v-model="form.orderId"
          class="input"
          type="text"
          placeholder="请输入本单订单ID"
          placeholder-class="ph"
        />
      </view>

      <view class="field">
        <text class="label"><text class="req">*</text>收款金额（元）</text>
        <input
          aria-label="收款金额（元）"
          v-model="form.amount"
          class="input"
          type="digit"
          placeholder="0.00"
          placeholder-class="ph"
        />
      </view>

      <view class="field">
        <text class="label"><text class="req">*</text>收款凭证</text>
        <view class="photo-box" @click="choosePhoto">
          <image v-if="previewUrl" :src="previewUrl" class="photo" mode="aspectFill" />
          <view v-else class="photo-add">
            <text class="photo-plus">＋</text>
            <text class="photo-tip">拍照 / 相册</text>
          </view>
        </view>
        <text class="tip">请拍摄现金、收据或收款凭证，凭证必传后才能提交</text>
      </view>

      <view class="field">
        <text class="label">备注</text>
        <textarea
          aria-label="备注"
          v-model="form.remark"
          class="textarea"
          maxlength="255"
          placeholder="选填，如票面信息、收款说明"
          placeholder-class="ph"
        />
      </view>

      <u-button
        type="primary"
        shape="circle"
        text="提交上报"
        :loading="submitting"
        @click="onSubmit"
      ></u-button>
    </view>

    <!-- 我的最近上报 -->
    <view class="card">
      <view class="card-title">我的上报记录</view>
      <view v-if="loadingList" class="empty">加载中…</view>
      <view v-else-if="listError && records.length === 0" class="empty">上报记录加载失败，请稍后重试</view>
      <view v-else-if="records.length === 0" class="empty">暂无上报记录</view>
      <view v-for="item in records" :key="item.id" class="rec">
        <view class="rec-row">
          <text class="rec-order">订单 {{ item.orderId }}</text>
          <text class="rec-status" :class="'st-' + item.status">{{ statusLabel(item.status) }}</text>
        </view>
        <view class="rec-row">
          <text class="rec-amount">¥{{ item.amount }}</text>
          <text class="rec-time">{{ item.createTime || "" }}</text>
        </view>
        <image
          v-if="item.photoUrl"
          :src="item.photoUrl"
          class="rec-photo"
          mode="aspectFill"
          @click="previewPhoto(item.photoUrl)"
        />
        <text v-if="item.remark" class="rec-remark">备注：{{ item.remark }}</text>
        <text v-if="item.status === 2 && item.remark" class="rec-dispute">争议原因：{{ item.remark }}</text>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
// guard-allow R9: 轻表单（订单ID + 金额 + 凭证照片），金额需数值区间校验、照片需上传完成态，集中在 submit 入口逐项提示，u-form rules 表达不了
import { reactive, ref } from "vue";
import { onShow } from "@dcloudio/uni-app";
import { attachmentUpload } from "@/common/api/driver";
import {
  submitCashReceipt,
  myCashReceipts,
  type CashReceiptItem,
} from "@/common/api/cashReceipt";

const form = reactive({
  orderId: "",
  amount: "",
  remark: "",
});

const submitting = ref(false);
const uploading = ref(false);
const previewUrl = ref("");
const photoUrl = ref("");

const records = ref<CashReceiptItem[]>([]);
const loadingList = ref(false);
const listError = ref(false);

const STATUS_LABELS: Record<number, string> = {
  0: "待核对",
  1: "已确认",
  2: "有争议",
};

function statusLabel(status: number): string {
  return STATUS_LABELS[status] ?? "未知";
}

function choosePhoto() {
  if (uploading.value) return;
  uni.chooseImage({
    count: 1,
    sourceType: ["camera", "album"],
    success: async (res) => {
      const filePath = res.tempFilePaths[0];
      if (!filePath) return;
      previewUrl.value = filePath;
      uploading.value = true;
      uni.showLoading({ title: "上传中…", mask: true });
      try {
        // file-server 无独立附件 id，返回的 id/url 均为可访问 view URL
        const att = await attachmentUpload(filePath, "driver");
        photoUrl.value = att?.url || att?.id || "";
        if (!photoUrl.value) {
          uni.showToast({ title: "凭证上传失败，请重试", icon: "none" });
          previewUrl.value = "";
        }
      } catch (e) {
        previewUrl.value = "";
        uni.showToast({ title: "凭证上传失败，请重试", icon: "none" });
      } finally {
        uploading.value = false;
        uni.hideLoading();
      }
    },
  });
}

async function onSubmit() {
  const orderId = form.orderId.trim();
  const amount = form.amount.trim();
  if (!orderId) {
    uni.showToast({ title: "请填写订单ID", icon: "none" });
    return;
  }
  const amountNum = Number(amount);
  if (!amount || !Number.isFinite(amountNum) || amountNum <= 0) {
    uni.showToast({ title: "请填写正确的收款金额", icon: "none" });
    return;
  }
  if (!photoUrl.value) {
    uni.showToast({ title: "请上传收款凭证照片", icon: "none" });
    return;
  }
  if (submitting.value) return;
  submitting.value = true;
  try {
    await submitCashReceipt({
      orderId,
      amount: amountNum,
      photoUrl: photoUrl.value,
      remark: form.remark.trim() || undefined,
    });
    uni.showToast({ title: "上报成功，待财务核对", icon: "success" });
    form.orderId = "";
    form.amount = "";
    form.remark = "";
    photoUrl.value = "";
    previewUrl.value = "";
    await loadList();
  } catch (e) {
    // 请求层已统一提示，这里兜底避免未捕获
    uni.showToast({ title: "上报失败，请稍后重试", icon: "none" });
  } finally {
    submitting.value = false;
  }
}

async function loadList() {
  loadingList.value = true
  listError.value = false
  try {
    const page = await myCashReceipts({ page: 1, pageSize: 10 });
    records.value = page?.records ?? [];
  } catch (e) {
    // 查询失败不能显示成「暂无上报记录」，否则司机会以为上报丢了而重复提交
    listError.value = true;
    records.value = [];
  } finally {
    loadingList.value = false;
  }
}

function previewPhoto(url: string) {
  if (!url) return;
  uni.previewImage({ urls: [url], current: url });
}

onShow(() => {
  loadList();
});
</script>

<style lang="scss" scoped>
.page {
  min-height: 100vh;
  padding: var(--s-6);
  background: var(--c-bg);
  box-sizing: border-box;
}

.card {
  margin-bottom: var(--s-6);
  padding: var(--s-7);
  background: var(--c-surface);
  border-radius: var(--r-md);
}

.card-title {
  margin-bottom: var(--s-6);
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}

.field {
  margin-bottom: var(--s-7);
}

.label {
  display: block;
  margin-bottom: var(--s-3);
  font-size: var(--f-body);
  color: var(--c-text-1);
}

.req {
  margin-right: var(--sz-6);
  color: var(--c-error);
}

.input {
  width: 100%;
  height: var(--sz-88);
  padding: 0 var(--s-5);
  font-size: var(--f-body);
  background: var(--c-fill-1);
  border-radius: var(--r-sm);
  box-sizing: border-box;
}

.textarea {
  width: 100%;
  height: var(--sz-140);
  padding: var(--s-4) var(--s-5);
  font-size: var(--f-body);
  background: var(--c-fill-1);
  border-radius: var(--r-sm);
  box-sizing: border-box;
}

.ph {
  color: var(--c-text-4);
}

.photo-box {
  width: var(--sz-180);
  height: var(--sz-180);
  overflow: hidden;
  background: var(--c-fill-1);
  border: 2rpx dashed var(--c-border);
  border-radius: var(--r-sm);
}

.photo {
  width: 100%;
  height: 100%;
}

.photo-add {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  height: 100%;
}

.photo-plus {
  font-size: var(--f-hero);
  color: var(--c-text-4);
  line-height: var(--lh-tight);
}

.photo-tip {
  margin-top: var(--sz-10);
  font-size: var(--f-tip);
  color: var(--c-text-3);
}

.tip {
  display: block;
  margin-top: var(--sz-10);
  font-size: var(--f-tip);
  color: var(--c-text-3);
}

.empty {
  padding: var(--s-8) 0;
  font-size: var(--f-aux);
  text-align: center;
  color: var(--c-text-3);
}

.rec {
  padding: var(--s-5) 0;
  border-bottom: 1rpx solid var(--c-border);
}

.rec:last-child {
  border-bottom: none;
}

.rec-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--sz-10);
}

.rec-order {
  font-size: var(--f-body);
  color: var(--c-text-1);
}

.rec-status {
  font-size: var(--f-tip);
  padding: 2rpx var(--s-4);
  border-radius: var(--r-round);
}

.st-0 {
  color: var(--c-warning);
  background: var(--c-warning-light);
}

.st-1 {
  color: var(--c-success);
  background: var(--c-success-light);
}

.st-2 {
  color: var(--c-error);
  background: var(--c-error-light);
}

.rec-amount {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-error);
}

.rec-time {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}

.rec-photo {
  width: var(--sz-120);
  height: var(--sz-120);
  margin: var(--sz-10) 0;
  border-radius: var(--r-sm);
}

.rec-remark,
.rec-dispute {
  display: block;
  margin-top: var(--sz-6);
  font-size: var(--f-tip);
  color: var(--c-text-3);
}

.rec-dispute {
  color: var(--c-error);
}
</style>
