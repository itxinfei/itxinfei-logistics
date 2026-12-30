<template>
  <el-dialog
    :model-value="modelValue"
    title="发起退款申请"
    width="560px"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @open="resetForm"
  >
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      class="refund-hint"
      title="退款需两级审批（初审 → 终审），通过后才登记线下退款"
      description="本流程为登记态：登记完成只代表线下退款已记录，不代表资金已原路退回；金额上限由后端按支付单与已登记合计校验。"
    />
    <el-form :model="form" label-width="118px">
      <el-form-item label="订单号">
        <span>{{ order?.id }}</span>
      </el-form-item>
      <el-form-item label="订单金额(元)">
        <span>{{ money(order?.amount) }}</span>
      </el-form-item>
      <el-form-item label="退款金额(元)" required>
        <el-input-number
          v-model="form.refundAmount"
          :min="0.01"
          :precision="2"
          :step="100"
          controls-position="right"
          placeholder="请输入退款金额"
          class="amount-input"
        />
      </el-form-item>
      <el-form-item label="退款原因" required>
        <el-input
          v-model="form.refundReason"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="必填，例如：客户取消下单、重复收款、货损协商退款"
        />
      </el-form-item>
      <el-form-item label="冲正金额(元)">
        <el-input-number
          v-model="form.reverseAmount"
          :min="0.01"
          :precision="2"
          :step="100"
          controls-position="right"
          placeholder="选填，账单已对账/已核销时必填"
          class="amount-input"
        />
      </el-form-item>
      <el-form-item label="冲正原因">
        <el-input
          v-model="form.reverseReason"
          type="textarea"
          :rows="2"
          maxlength="500"
          show-word-limit
          placeholder="选填，账单已对账/已核销时必填"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <div class="dialog-footer">
        <el-button @click="emit('update:modelValue', false)">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">提交申请</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import PayRefundAPI, { type RefundSubmitPayload } from "@/api/orderRefund";
import type { OrderRecord } from "@/api/order";

const props = defineProps<{
  modelValue: boolean;
  order?: OrderRecord;
}>();

const emit = defineEmits<{
  (e: "update:modelValue", value: boolean): void;
  (e: "submitted"): void;
}>();

const submitting = ref(false);
const form = reactive<{ refundAmount?: number; refundReason: string; reverseAmount?: number; reverseReason: string }>({
  refundAmount: undefined,
  refundReason: "",
  reverseAmount: undefined,
  reverseReason: "",
});

function resetForm() {
  if (!props.order) return;
  form.refundAmount = Number(props.order.amount ?? 0) || undefined;
  form.refundReason = "";
  form.reverseAmount = undefined;
  form.reverseReason = "";
}

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

async function handleSubmit() {
  if (!props.order?.id) {
    ElMessage.warning("缺少订单信息，请刷新后重试");
    return;
  }
  const amount = form.refundAmount;
  if (typeof amount !== "number" || !(amount > 0)) {
    ElMessage.warning("请填写正确的退款金额");
    return;
  }
  const reason = form.refundReason.trim();
  if (!reason) {
    ElMessage.warning("请填写退款原因");
    return;
  }
  const payload: RefundSubmitPayload = {
    orderId: props.order.id,
    refundAmount: amount,
    refundReason: reason,
    reverseAmount: form.reverseAmount ?? undefined,
    reverseReason: form.reverseReason.trim() || undefined,
  };
  submitting.value = true;
  try {
    await PayRefundAPI.submit(payload);
    ElMessage.success("已提交，等待初审");
    emit("update:modelValue", false);
    emit("submitted");
  } catch {
    // 失败提示由请求拦截器统一弹出，弹窗保持打开便于改单重试
  } finally {
    submitting.value = false;
  }
}
</script>

<style scoped>
/* 提示条与输入框间距：统一走 tokens.css，禁止裸值 */
.refund-hint {
  margin-bottom: var(--space-4);
}

.amount-input {
  width: 100%;
}
</style>
