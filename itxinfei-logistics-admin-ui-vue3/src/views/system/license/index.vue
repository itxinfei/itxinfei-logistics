<template>
  <div v-loading="loading && !info" class="page-container">
    <el-card class="page-content license-page" shadow="never">
      <div class="license-inner">
        <div class="license-head">
          <div class="license-head__main">
            <h2 class="license-head__title">授权管理</h2>
            <el-tag :type="statusMeta.tag" effect="light" round>{{ statusMeta.text }}</el-tag>
          </div>
          <div class="license-head__aside">
            <span class="license-head__time">{{ refreshedText }}</span>
            <el-button :icon="Refresh" text :loading="loading" @click="reloadStatus">
              刷新
            </el-button>
          </div>
        </div>

        <!-- 总览：状态 / 剩余有效期 / 到期时间 / 来源，一眼看完四个关键结论 -->
        <div class="license-overview">
          <div v-for="cell in overviewCells" :key="cell.label" class="license-overview__cell">
            <span class="license-overview__label">{{ cell.label }}</span>
            <span class="license-overview__value" :class="cell.tone">{{ cell.value }}</span>
            <span v-if="cell.hint" class="license-overview__hint">{{ cell.hint }}</span>
          </div>
        </div>

        <el-alert
          :type="mainAlert.type"
          :closable="false"
          show-icon
          :title="mainAlert.title"
          :description="mainAlert.description"
          class="license-alert"
        />

        <div class="license-body">
          <div class="license-main">
            <!-- 机器码：客户复制后发给供应商签发绑定本机的授权码 -->
            <section class="license-block">
              <div class="license-block__head">
                <h3 class="license-block__title">本机机器码</h3>
                <el-tooltip
                  content="机器码由本机硬件与系统信息推导，换机或重装系统会变；发给供应商后只签发这台机器可用的授权码"
                  placement="top"
                >
                  <el-icon class="license-block__help"><QuestionFilled /></el-icon>
                </el-tooltip>
              </div>
              <code class="license-code">{{ maskedFingerprint }}</code>
              <div class="license-block__actions">
                <el-button :icon="CopyDocument" plain @click="copyFingerprint">
                  复制完整机器码
                </el-button>
                <el-button
                  :icon="Tickets"
                  plain
                  :disabled="!info?.fingerprint"
                  @click="copyRequest"
                >
                  复制申请信息
                </el-button>
              </div>
            </section>

            <!-- 环境变量托管：只读，不允许页面激活或清除 -->
            <el-alert
              v-if="info?.source === 'ENV'"
              type="info"
              :closable="false"
              show-icon
              title="当前授权由环境变量 XINFEI_LICENSE 托管"
              description="环境变量授权为只读模式，不能在页面激活或清除；如需变更，请由运维修改部署配置后重新部署。"
              class="license-alert"
            />

            <section v-else class="license-block">
              <div class="license-block__head">
                <h3 class="license-block__title">激活授权</h3>
                <span class="license-block__tip">
                  粘贴供应商签发的授权码，后端会校验签名与机器绑定
                </span>
              </div>
              <el-form label-width="76px" class="license-form" @submit.prevent>
                <el-form-item label="授权码">
                  <el-input
                    v-model="licenseKey"
                    type="textarea"
                    :rows="5"
                    resize="vertical"
                    placeholder="粘贴形如「载荷.签名」的整串授权码，前后空格会自动去掉"
                  />
                </el-form-item>
                <el-form-item>
                  <el-button
                    type="primary"
                    :loading="loading"
                    :disabled="!licenseKey.trim()"
                    @click="handleActivate"
                  >
                    激活授权
                  </el-button>
                  <el-button v-if="info?.source === 'FILE'" :loading="loading" @click="handleClear">
                    清除授权
                  </el-button>
                </el-form-item>
              </el-form>
            </section>

            <!-- 授权明细：已授权展示明细，试用态给空态说明，把下半屏撑起来而不是留白 -->
            <section v-if="hasLicense" class="license-block license-block--fill">
              <div class="license-block__head">
                <h3 class="license-block__title">授权明细</h3>
              </div>
              <el-descriptions :column="2" border>
                <el-descriptions-item label="授权对象">
                  {{ info?.licensee || "-" }}
                </el-descriptions-item>
                <el-descriptions-item label="许可类型">{{ typeText }}</el-descriptions-item>
                <el-descriptions-item label="授权实例数">
                  {{ info?.instances ?? "-" }}
                </el-descriptions-item>
                <el-descriptions-item label="授权来源">{{ sourceText }}</el-descriptions-item>
                <el-descriptions-item label="签发时间">
                  {{ formatTs(info?.issuedAt) }}
                </el-descriptions-item>
                <el-descriptions-item label="到期时间">{{ expiresText }}</el-descriptions-item>
                <el-descriptions-item label="机器绑定">{{ boundText }}</el-descriptions-item>
                <el-descriptions-item label="剩余有效期">{{ remainText }}</el-descriptions-item>
              </el-descriptions>
            </section>

            <section v-else class="license-block license-block--fill license-block--empty">
              <div class="license-empty">
                <el-icon class="license-empty__icon"><InfoFilled /></el-icon>
                <p class="license-empty__text">
                  当前为试用态。激活正式授权后，这里会显示授权对象、许可类型、机器绑定等明细。
                </p>
              </div>
            </section>
          </div>

          <aside class="license-side">
            <h3 class="license-side__title">获取正式授权</h3>
            <ol class="license-steps">
              <li>
                <span class="license-steps__no">1</span>
                <span>点「复制申请信息」按钮，机器码与联系方式一次带全</span>
              </li>
              <li>
                <span class="license-steps__no">2</span>
                <span>把申请信息发给供应商，按这台机器的机器码签发授权码</span>
              </li>
              <li>
                <span class="license-steps__no">3</span>
                <span>回到本页粘贴授权码并激活，立即生效，无需重启服务</span>
              </li>
            </ol>
            <p class="license-side__note">
              授权码与机器码绑定，换机器或重装系统后要用新机器码重新签发。试用到期不会锁死业务功能，但会持续提示未授权并显示体验版水印。
            </p>
            <div class="license-side__contact">
              <span class="license-side__label">联系邮箱</span>
              <span class="license-side__mail">itxinfei@gmail.com</span>
            </div>
          </aside>
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import {
  CopyDocument,
  InfoFilled,
  QuestionFilled,
  Refresh,
  Tickets,
} from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import type { LicenseStatus } from "@/api/license";
import { useLicenseStore } from "@/stores";

const DAY_MS = 86_400_000;
/** 到期提醒阈值：剩余 ≤30 天开始提示续期 */
const EXPIRE_WARN_DAYS = 30;

const licenseStore = useLicenseStore();
const licenseKey = ref("");
const loading = ref(false);
const loadError = ref(false);
const refreshedAt = ref<number | null>(null);

const info = computed(() => licenseStore.info);
const hasLicense = computed(() => !!info.value && info.value.source !== "NONE");

type TagType = "success" | "danger" | "warning" | "info";
type AlertType = "success" | "error" | "warning" | "info";
interface StatusMeta {
  tag: TagType;
  alert: AlertType;
  text: string;
  hint?: string;
}

const STATUS_META: Record<LicenseStatus, StatusMeta> = {
  VALID: {
    tag: "success",
    alert: "success",
    text: "已授权",
    hint: "授权有效，可正常使用全部已购功能",
  },
  EMERGENCY: {
    tag: "danger",
    alert: "error",
    text: "应急授权中",
    hint: "应急码仅供临时救急，请尽快换成正式授权",
  },
  GRACE: {
    tag: "warning",
    alert: "warning",
    text: "宽限期",
    hint: "授权已到期，宽限期内功能仍可用，请尽快续期",
  },
  TRIAL: {
    tag: "warning",
    alert: "warning",
    text: "试用中（未授权）",
    hint: "试用期内可完整体验，到期后需激活正式授权",
  },
  TRIAL_EXPIRED: {
    tag: "danger",
    alert: "error",
    text: "试用已到期",
    hint: "试用期已结束，业务仍可用但会持续提示未授权；激活正式授权后不再提示",
  },
  MISMATCH: {
    tag: "danger",
    alert: "error",
    text: "机器不匹配",
    hint: "授权码绑定的不是本机，需用本机机器码重新签发",
  },
  EXPIRED: {
    tag: "danger",
    alert: "error",
    text: "授权已过期",
    hint: "授权已到期，续期后重新激活即可恢复",
  },
};

const LOADING_META: StatusMeta = { tag: "info", alert: "info", text: "获取中" };
/** 拉取失败：与「获取中」区分，避免接口故障时永久转圈式误导 */
const ERROR_META: StatusMeta = { tag: "danger", alert: "error", text: "获取失败" };

const statusMeta = computed<StatusMeta>(() => {
  if (loadError.value) {
    return ERROR_META;
  }
  const s = info.value?.status;
  return s ? STATUS_META[s] : LOADING_META;
});

const TYPE_TEXT: Record<string, string> = {
  PERSONAL: "个人版",
  ENTERPRISE: "企业版",
  OEM: "OEM 定制版",
  EMERGENCY: "应急码",
};
const typeText = computed(() =>
  info.value?.type ? (TYPE_TEXT[info.value.type] ?? info.value.type) : "-"
);

const sourceText = computed(() => {
  switch (info.value?.source) {
    case "ENV":
      return "环境变量（只读）";
    case "FILE":
      return "页面激活";
    default:
      return "无";
  }
});

const expiresText = computed(() => {
  if (!hasLicense.value) return "-";
  return info.value?.expiresAt ? formatTs(info.value.expiresAt) : "永久有效";
});

/** 机器码展示：优先用后端分段值，没有就按 4 位分组本机指纹 */
const maskedFingerprint = computed(() => {
  const masked = info.value?.fingerprintMasked;
  if (masked) return masked;
  const fp = info.value?.fingerprint;
  if (!fp) return "生成中…";
  return (fp.match(/.{1,4}/g) ?? [fp]).join(" ");
});

/** 剩余天数：正式授权按到期时间算，试用/宽限/应急用后端给的剩余天数 */
const daysLeft = computed<number | null>(() => {
  const i = info.value;
  if (!i) return null;
  if (i.expiresAt) {
    return Math.ceil((i.expiresAt - Date.now()) / DAY_MS);
  }
  return i.trialDaysLeft ?? i.graceDaysLeft ?? i.emergencyDaysLeft ?? null;
});

const remainText = computed(() => {
  const i = info.value;
  if (!hasLicense.value) {
    const trial = i?.trialDaysLeft;
    return trial === undefined || trial === null ? "-" : `试用剩余 ${trial} 天`;
  }
  if (!i?.expiresAt) return "永久有效";
  const d = daysLeft.value;
  if (d === null) return "-";
  return d > 0 ? `剩余 ${d} 天` : `已过期 ${Math.abs(d)} 天`;
});

const boundText = computed(() => {
  const i = info.value;
  if (!hasLicense.value) return "未绑定";
  if (!i?.boundMachineId) return "未绑定（应急码）";
  return i.fingerprint && i.boundMachineId.toLowerCase() === i.fingerprint.toLowerCase()
    ? "已绑定本机"
    : "绑定其他机器";
});

/** 到期提醒：正式授权 ≤30 天提示续期；试用 ≤3 天单独加急 */
const expiryAlert = computed<{ type: AlertType; title: string; description: string } | null>(() => {
  const i = info.value;
  if (!i) return null;
  const d = daysLeft.value;
  if (d === null) return null;
  if (i.status === "TRIAL" && d <= 3) {
    return {
      type: "warning",
      title: `试用仅剩 ${Math.max(d, 0)} 天`,
      description:
        "试用到期后业务功能不锁死，但会持续提示未授权并显示体验版水印。把本机机器码发给供应商，激活正式授权后即不再提示。",
    };
  }
  if (hasLicense.value && i.expiresAt && d > 0 && d <= EXPIRE_WARN_DAYS) {
    return {
      type: "warning",
      title: `授权将在 ${d} 天后到期`,
      description: "请提前联系供应商续期，续期后在本页粘贴新授权码即可，无需重装。",
    };
  }
  return null;
});

/** 总览四格 */
const overviewCells = computed(() => {
  const i = info.value;
  const tone = (s?: LicenseStatus): string => {
    if (loadError.value) return "is-danger";
    if (!s) return "";
    return s === "VALID"
      ? "is-success"
      : s === "EMERGENCY" || s === "GRACE"
        ? "is-warning"
        : statusMeta.value.tag === "danger"
          ? "is-danger"
          : "";
  };
  return [
    { label: "当前状态", value: statusMeta.value.text, tone: tone(i?.status), hint: "" },
    {
      label: "剩余有效期",
      value: remainText.value,
      tone: daysLeft.value !== null && daysLeft.value <= 0 ? "is-danger" : "",
      hint: "",
    },
    {
      label: "到期时间",
      value: expiresText.value,
      tone: "",
      hint: i?.expiresAt ? "以授权码内到期时间为准" : "",
    },
    {
      label: "授权来源",
      value: sourceText.value,
      tone: "",
      hint: i?.source === "ENV" ? "部署配置托管，页面只读" : "",
    },
  ];
});

/** 主体提示条：一条说完当前结论，避免「状态」「到期」两条同类警告叠着刷屏 */
const mainAlert = computed<{ type: AlertType; title: string; description: string }>(() => {
  if (loadError.value) {
    return {
      type: "error",
      title: "授权状态获取失败",
      description: "未能读取后端授权状态，页面数据可能不是最新。请点右上角「刷新」重试。",
    };
  }
  if (expiryAlert.value) {
    return expiryAlert.value;
  }
  return {
    type: statusMeta.value.alert,
    title: statusMeta.value.text,
    description: info.value?.message || statusMeta.value.hint || "",
  };
});

const refreshedText = computed(() => {
  if (!refreshedAt.value) return "";
  return `更新于 ${formatTs(refreshedAt.value)}`;
});

onMounted(() => {
  reloadStatus();
});

/** 拉取授权状态：失败时标记错误态并给重试入口，不再静默吞错 */
async function reloadStatus() {
  loading.value = true;
  try {
    await licenseStore.fetchStatus();
    loadError.value = false;
    refreshedAt.value = Date.now();
  } catch {
    // 拦截器统一弹提示，这里只置错误态
    loadError.value = true;
  } finally {
    loading.value = false;
  }
}

async function handleActivate() {
  const key = licenseKey.value.trim();
  if (!key) {
    ElMessage.warning("请先粘贴授权码");
    return;
  }
  loading.value = true;
  try {
    const data = await licenseStore.activate(key);
    licenseKey.value = "";
    refreshedAt.value = Date.now();
    ElMessage.success(`授权激活成功（${data.licensee ?? "未知授权对象"}）`);
  } catch {
    // 失败提示由请求拦截器统一弹出，此处静默返回，仅复位 loading
  } finally {
    loading.value = false;
  }
}

async function handleClear() {
  try {
    await ElMessageBox.confirm("清除后将回到试用态，确定继续？", "提示", { type: "warning" });
  } catch {
    return; // 用户取消
  }
  loading.value = true;
  try {
    await licenseStore.clear();
    refreshedAt.value = Date.now();
    ElMessage.success("已清除授权，回到试用态");
  } catch {
    // 失败提示由请求拦截器统一弹出，此处静默返回，仅复位 loading
  } finally {
    loading.value = false;
  }
}

async function copyFingerprint() {
  const fp = info.value?.fingerprint;
  if (!fp) {
    ElMessage.warning("机器码尚未生成，请稍后再试");
    return;
  }
  const ok = await copyText(fp);
  if (ok) {
    ElMessage.success("完整机器码已复制");
  } else {
    ElMessage.warning("复制失败，请手动选中机器码复制");
  }
}

/** 一键生成给供应商的整段申请信息，省掉客户自己拼邮件 */
async function copyRequest() {
  const fp = info.value?.fingerprint;
  if (!fp) {
    ElMessage.warning("机器码尚未生成，请稍后再试");
    return;
  }
  const text = [
    "【心飞物流TMS 授权申请】",
    `机器码：${fp}`,
    `机器码（分段）：${maskedFingerprint.value}`,
    `联系邮箱：itxinfei@gmail.com`,
    "请按上述机器码签发绑定本机的授权码，谢谢。",
  ].join("\n");
  const ok = await copyText(text);
  if (ok) {
    ElMessage.success("申请信息已复制，可直接粘贴发送");
  } else {
    ElMessage.warning("复制失败，请手动复制机器码");
  }
}

/**
 * 复制兜底：管理端常以 http://IP 访问，非安全上下文下 navigator.clipboard 不存在，
 * 只写 clipboard API 会导致「复制」永久失效，故降级到临时 textarea + execCommand。
 */
async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // 落到兜底方案
  }
  try {
    const ta = document.createElement("textarea");
    ta.value = text;
    ta.setAttribute("readonly", "");
    ta.style.position = "fixed";
    ta.style.top = "-1000px";
    ta.style.opacity = "0";
    document.body.appendChild(ta);
    ta.select();
    const ok = document.execCommand("copy");
    document.body.removeChild(ta);
    return ok;
  } catch {
    return false;
  }
}

function formatTs(ts?: number | null): string {
  if (!ts) return "-";
  const d = new Date(ts);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}
</script>

<style lang="scss" scoped>
/*
 * 口径：itxinfei-logistics-admin-ui-vue3/DESIGN.md（token 只在 src/tokens.css）
 * 本页全部取值走 token，不写字面量；状态色用 el-tag / el-alert 语义色，不手写色值。
 */
/* 整页撑满：卡片、卡片内容、两栏主体都吃满可用高度，底部不再留一大片页面底色 */
.license-page {
  flex: 1 1 auto;
  width: 100%;
  /* 内容超一屏时卡片跟着长高、由外层滚动，不被卡片裁掉 */
  min-height: min-content;
}

.license-inner {
  /* 卡片体内是 3 行网格，跨满整段才能真正吃满卡片高度 */
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  grid-row: 1 / -1;
  min-width: 0;
  min-height: 0;
}

/* 主体两栏：左侧执行区（机器码 / 明细 / 激活），右侧操作指引面板 */
.license-body {
  display: grid;
  flex: 1 1 auto;
  grid-template-columns: minmax(0, 1fr) minmax(0, 340px);
  gap: var(--space-8);
  align-items: stretch;
  min-height: 0;
}

.license-main {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.license-side {
  display: flex;
  flex-direction: column;
  align-self: start;
  min-width: 0;
  padding: var(--space-4) var(--space-5);
  background: var(--fill-hover);
  border-radius: var(--radius-sm);

  &__title {
    margin: 0 0 var(--space-3);
    font-size: var(--font-body);
    font-weight: var(--font-weight-semibold);
    color: var(--text-title);
  }

  &__note {
    margin: var(--space-4) 0 0;
    font-size: var(--font-tip);
    line-height: 1.7;
    color: var(--text-caption);
  }

  &__contact {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-2);
    align-items: baseline;
    padding-top: var(--space-3);
    margin-top: auto;
    border-top: 1px solid var(--line);
  }

  &__label {
    font-size: var(--font-tip);
    color: var(--text-caption);
  }

  &__mail {
    font-family: var(--font-num);
    font-size: var(--font-body);
    color: var(--text-title);
  }
}

.license-steps {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: 0;
  margin: 0;
  list-style: none;

  li {
    display: flex;
    gap: var(--space-2);
    align-items: flex-start;
    font-size: var(--font-body);
    line-height: 1.6;
    color: var(--text-body);
  }

  &__no {
    display: flex;
    flex: 0 0 20px;
    align-items: center;
    justify-content: center;
    width: 20px;
    height: 20px;
    font-size: var(--font-tip);
    font-weight: var(--font-weight-semibold);
    color: var(--brand);
    background: var(--brand-tint);
    border-radius: var(--radius-round);
  }
}

.license-head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  align-items: center;
  justify-content: space-between;
  padding-bottom: var(--space-3);
  margin-bottom: var(--space-4);
  border-bottom: 1px solid var(--line);

  &__main {
    display: flex;
    gap: var(--space-3);
    align-items: center;
  }

  &__title {
    margin: 0;
    font-size: var(--font-sub);
    font-weight: var(--font-weight-semibold);
    color: var(--text-title);
  }

  &__aside {
    display: flex;
    gap: var(--space-2);
    align-items: center;
  }

  &__time {
    font-size: var(--font-tip);
    color: var(--text-caption);
  }
}

.license-overview {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-4);

  &__cell {
    display: flex;
    flex-direction: column;
    gap: var(--space-1);
    min-width: 0;
    padding: var(--space-3) var(--space-4);
    background: var(--fill-hover);
    border-radius: var(--radius-sm);
  }

  &__label {
    font-size: var(--font-tip);
    color: var(--text-caption);
  }

  &__value {
    font-size: var(--font-sub);
    font-weight: var(--font-weight-semibold);
    color: var(--text-title);
    overflow-wrap: anywhere;

    &.is-success {
      color: var(--state-success);
    }

    &.is-warning {
      color: var(--state-warning);
    }

    &.is-danger {
      color: var(--state-danger);
    }
  }

  &__hint {
    font-size: var(--font-tip);
    color: var(--text-caption);
  }
}

.license-block {
  padding-top: var(--space-4);
  margin-bottom: var(--space-4);
  border-top: 1px solid var(--line);

  /* 主栏第一块与右栏面板顶部对齐，省掉多余的顶部分割线 */
  &:first-child {
    padding-top: 0;
    border-top: 0;
  }

  &:last-child {
    margin-bottom: 0;
  }

  &__head {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-2);
    align-items: center;
    margin-bottom: var(--space-3);
  }

  &__title {
    margin: 0;
    font-size: var(--font-body);
    font-weight: var(--font-weight-semibold);
    color: var(--text-title);
  }

  &__help {
    color: var(--text-caption);
    cursor: help;
  }

  &__tip {
    font-size: var(--font-tip);
    color: var(--text-caption);
  }

  &__actions {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-2);
    margin-top: var(--space-3);
  }

  /* 明细/空态区块吃掉主栏剩余高度，底部不再留一片空白 */
  &--fill {
    display: flex;
    flex: 1 1 auto;
    flex-direction: column;
    min-height: 0;
  }

  &--empty {
    align-items: center;
    justify-content: center;
    padding: var(--space-4);
    overflow: hidden;
    border: 1px dashed var(--line-strong);
    border-radius: var(--radius-sm);
  }
}

.license-empty {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  align-items: center;
  max-width: 420px;
  text-align: center;

  &__icon {
    font-size: var(--font-title);
    color: var(--text-placeholder);
  }

  &__text {
    margin: 0;
    font-size: var(--font-tip);
    line-height: 1.7;
    color: var(--text-caption);
  }
}

.license-code {
  display: block;
  padding: var(--space-3) var(--space-4);
  font-family: var(--font-num);
  font-size: var(--font-body);
  line-height: 1.6;
  color: var(--text-body);
  word-break: break-all;
  user-select: all;
  background: var(--surface-page);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
}

.license-alert {
  margin-bottom: var(--space-4);
}

.license-form {
  max-width: 100%;
}

@media (max-width: 1200px) {
  .license-body {
    grid-template-columns: minmax(0, 1fr);
    gap: var(--space-4);
  }
}

/* 矮屏先保证一屏装下，不靠占位块硬撑出竖向滚动 */
@media (max-height: 899px) {
  .license-block--empty {
    display: none;
  }
}

@media (max-width: 900px) {
  .license-overview {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
