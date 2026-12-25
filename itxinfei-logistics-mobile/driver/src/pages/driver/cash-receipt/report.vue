<template>
  <view class="page">
    <!-- 上报表单 -->
    <view class="card">
      <view class="card-title">现金收款上报</view>

      <view class="field">
        <text class="label"><text class="req">*</text>订单ID</text>
        <input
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
  loadingList.value = true;
  try {
    const page = await myCashReceipts({ page: 1, pageSize: 10 });
    records.value = page?.records ?? [];
  } catch (e) {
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
  padding: 24rpx;
  background: var(--c-bg, #f5f6f8);
  box-sizing: border-box;
}

.card {
  margin-bottom: 24rpx;
  padding: 28rpx;
  background: var(--c-card-bg, #ffffff);
  border-radius: 20rpx;
}

.card-title {
  margin-bottom: 24rpx;
  font-size: 32rpx;
  font-weight: 600;
  color: var(--c-text-1, #1f2329);
}

.field {
  margin-bottom: 28rpx;
}

.label {
  display: block;
  margin-bottom: 12rpx;
  font-size: 28rpx;
  color: var(--c-text-1, #1f2329);
}

.req {
  margin-right: 6rpx;
  color: var(--c-danger, #f56c6c);
}

.input {
  width: 100%;
  height: 84rpx;
  padding: 0 20rpx;
  font-size: 28rpx;
  background: var(--c-fill, #f7f8fa);
  border-radius: 12rpx;
  box-sizing: border-box;
}

.textarea {
  width: 100%;
  height: 140rpx;
  padding: 16rpx 20rpx;
  font-size: 28rpx;
  background: var(--c-fill, #f7f8fa);
  border-radius: 12rpx;
  box-sizing: border-box;
}

.ph {
  color: var(--c-text-4, #b0b6bf);
}

.photo-box {
  width: 180rpx;
  height: 180rpx;
  overflow: hidden;
  background: var(--c-fill, #f7f8fa);
  border: 2rpx dashed var(--c-border, #dcdfe6);
  border-radius: 12rpx;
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
  font-size: 48rpx;
  color: var(--c-text-4, #b0b6bf);
  line-height: 1;
}

.photo-tip {
  margin-top: 10rpx;
  font-size: 22rpx;
  color: var(--c-text-4, #909399);
}

.tip {
  display: block;
  margin-top: 10rpx;
  font-size: 22rpx;
  color: var(--c-text-4, #909399);
}

.empty {
  padding: 32rpx 0;
  font-size: 26rpx;
  text-align: center;
  color: var(--c-text-4, #909399);
}

.rec {
  padding: 20rpx 0;
  border-bottom: 1rpx solid var(--c-border-light, #f0f1f3);
}

.rec:last-child {
  border-bottom: none;
}

.rec-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10rpx;
}

.rec-order {
  font-size: 28rpx;
  color: var(--c-text-1, #1f2329);
}

.rec-status {
  font-size: 24rpx;
  padding: 2rpx 16rpx;
  border-radius: 999rpx;
}

.st-0 {
  color: var(--c-warning, #b88230);
  background: var(--c-warning-bg, #fdf6ec);
}

.st-1 {
  color: var(--c-success, #529b2e);
  background: var(--c-success-bg, #f0f9eb);
}

.st-2 {
  color: var(--c-danger, #c45656);
  background: var(--c-danger-bg, #fef0f0);
}

.rec-amount {
  font-size: 30rpx;
  font-weight: 600;
  color: var(--c-danger, #f56c6c);
}

.rec-time {
  font-size: 22rpx;
  color: var(--c-text-4, #909399);
}

.rec-photo {
  width: 120rpx;
  height: 120rpx;
  margin: 10rpx 0;
  border-radius: 10rpx;
}

.rec-remark,
.rec-dispute {
  display: block;
  margin-top: 6rpx;
  font-size: 24rpx;
  color: var(--c-text-4, #606266);
}

.rec-dispute {
  color: var(--c-danger, #f56c6c);
}
</style>
