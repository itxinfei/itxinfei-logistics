<template>
  <view class="page">
    <u-navbar :title="'运单详情'" :auto-back="true" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" left-icon-color="var(--c-text-1)" placeholder />

    <!-- 三态统一：加载中 / 失败（带诊断文案与重试）/ 不存在 / 正常 -->
    <StatusBlock
      :state="detailState"
      :message="errorMsg"
      empty-text="运单不存在"
      @retry="loadDetail"
    >
      <!-- 状态条 -->
      <view class="status-hero">
        <u-tag :text="displayStatus(detail).label" :type="displayStatus(detail).type" :plain="false" size="large" />
        <view class="status-time">{{ fmtTime(detail.planPickUpTime || detail.actualDispathedTime) }}</view>
      </view>

      <!-- 基本信息 -->
      <view class="card">
        <view class="card-title">订单信息</view>
        <!-- 对外只保留一个用户可懂的号码：运单号；后端详情未给独立订单号，不再拿内部 id 冒充 -->
        <view class="info-row">
          <text class="info-label">运单号</text>
          <view class="info-copy" @click.stop="copyOrderNo">
            <text class="info-value">{{ displayOrderNo }}</text>
            <text v-if="detail.tranOrderId || detail.id" class="copy-btn">复制</text>
          </view>
        </view>
        <view class="info-row"><text class="info-label">计划取件</text><text class="info-value">{{ fmtTime(detail.planPickUpTime) }}</text></view>
        <!-- FEAT-024：超区单显式提示；超区费金额以账单/附加费明细为准，此处不展示内部费用 -->
        <view v-if="detail.outArea" class="info-row">
          <text class="info-label">服务范围</text>
          <u-tag text="超出服务范围" type="warning" size="mini" :plain="true" />
        </view>
        <view v-if="canPickup && detail.pickupCode" class="pickup-qr-block">
          <view class="info-row">
            <text class="info-label">取件码</text>
            <text class="info-value pickup-code">{{ detail.pickupCode }}</text>
          </view>
          <text class="pickup-qr-tip">出示下方二维码，自提点扫码即可核销</text>
          <u-qrcode :val="pickupQrValue" :size="180" />
        </view>
        <view class="info-row"><text class="info-label">派送完成</text><text class="info-value">{{ fmtTime(detail.actualDispathedTime) }}</text></view>
        <view class="info-row"><text class="info-label">取消时间</text><text class="info-value">{{ fmtTime(detail.cancelTime) }}</text></view>
        <view v-if="detail.name" class="info-row">
          <text class="info-label">快递员</text>
          <text class="info-value">{{ maskName(detail.name) }} {{ maskPhone(detail.mobile) }}</text>
        </view>
      </view>

      <!-- 签收回单（B2：客户只见状态/备注/现场照片，手写签名仅管理端可见） -->
      <view class="card" v-if="detail.signStatus === 1 || detail.signStatus === 2 || detail.signStatus === 4">
        <view class="card-title">签收回单</view>
        <view class="info-row">
          <text class="info-label">签收情况</text>
          <text class="info-value" :class="{ 'pod-reject': detail.signStatus === 2 }">
            {{ detail.signStatus === 2 ? '拒收' : detail.signStatus === 4 ? '部分签收' : '已签收' }}
          </text>
        </view>
        <!-- C20 部分签收：实收/计划件数与少签原因（后端权威计划件数，不信前端上报） -->
        <view v-if="receivedPlanText" class="info-row">
          <text class="info-label">实收件数</text>
          <text class="info-value">{{ receivedPlanText }}</text>
        </view>
        <view v-if="detail.partialReason" class="info-row">
          <text class="info-label">少签原因</text>
          <text class="info-value">{{ detail.partialReason }}</text>
        </view>
        <view v-if="detail.signRemark" class="info-row">
          <text class="info-label">{{ detail.signStatus === 2 ? '拒收原因' : '签收备注' }}</text>
          <text class="info-value">{{ detail.signRemark }}</text>
        </view>
        <view v-if="detail.signPictures && detail.signPictures.length" class="pod-photos">
          <image
            v-for="(url, i) in detail.signPictures"
            :key="i"
            :src="url"
            class="pod-img"
            mode="aspectFill"
            @click="previewPod(i)"
          />
        </view>
      </view>

      <!-- 物流时间轴 -->
      <view class="card">
        <view class="card-title">物流动态</view>
        <!-- 「加载失败」不能显示成「暂无」，分开表述并给重试入口 -->
        <view v-if="routeList.length === 0" class="route-empty">
          {{ routeError ? '物流动态加载失败' : '暂无物流动态' }}
          <text v-if="routeError" class="route-retry" @click="loadRoute">重试</text>
        </view>
        <view v-else class="route-timeline">
          <view v-for="(r, i) in routeList" :key="i" class="route-node">
            <view class="node-left">
              <view class="node-dot" :class="{ last: i === 0 }"></view>
              <view v-if="i !== routeList.length - 1" class="node-line"></view>
            </view>
            <view class="node-body">
              <view class="node-msg">{{ r.msg || '节点更新' }}</view>
              <view class="node-time">{{ fmtTime(r.time) }}</view>
            </view>
          </view>
        </view>
      </view>

      <!-- 附近自提点（K1《107》§SPEC-4.3，A 方案）：取设备位置→复用 agency/page→过滤自提点(orgType=5)按距离升序 -->
      <view class="card">
        <view class="card-title">附近自提点</view>
        <view v-if="!nearbyLoaded" class="nearby-idle">
          <text class="nearby-hint">查看距离最近的自提点</text>
          <text class="nearby-act" @click="loadNearby">获取附近自提点</text>
        </view>
        <view v-else-if="nearbyLoading" class="nearby-hint">定位中…</view>
        <view v-else-if="nearbyError" class="nearby-hint">
          {{ nearbyError }}
          <text class="nearby-act" @click="loadNearby">重试</text>
        </view>
        <view v-else-if="nearbyList.length === 0" class="nearby-hint">附近暂无自提点</view>
        <view v-else class="nearby-list">
          <view
            v-for="p in nearbyList"
            :key="p.id"
            class="nearby-item"
            hover-class="nearby-item--hover"
            @click="navToPickup(p)"
          >
            <view class="nearby-head">
              <text class="nearby-name">{{ p.name || '-' }}</text>
              <text class="nearby-dist">{{ p._distText }}</text>
            </view>
            <text class="nearby-addr">{{ p.fullAddress || p.address || '-' }}</text>
          </view>
        </view>
      </view>

      <!-- 底部操作 -->
      <view class="action-bar detail-actions">
        <u-button v-if="canPickup" type="primary" shape="circle" text="确认已取件" class="action-btn" @click="handlePickup" />
        <u-button v-if="canPay" type="primary" shape="circle" text="去支付" class="action-btn" @click="handlePay" />
        <u-button v-if="canCancel" type="error" shape="circle" plain text="取消订单" class="action-btn" @click="handleCancel" />
        <u-button type="primary" shape="circle" plain text="查看实时轨迹" class="action-btn" @click="goTrack" />
        <!-- 电子面单（A-5 WD-04）：签收后由系统生成；未生成时页面自带空态与重试，不在这里隐藏入口 -->
        <u-button type="primary" shape="circle" plain text="电子面单" class="action-btn" @click="goWaybill" />
        <u-button type="primary" shape="circle" plain text="再来一单" class="action-btn" @click="goAgain" />
        <!-- 货损/丢失常在签收后才被发现，所以不按状态收口，任何状态都可发起，由客服核实定责 -->
        <u-button v-if="detail.id" type="warning" shape="circle" plain text="申请理赔" class="action-btn" @click="goClaim" />
      </view>
      <!-- 底部留白由 .page 的 padding-bottom: calc(var(--fixed-bottom-h) + var(--s-6)) 统一承载 -->
    </StatusBlock>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { detail as fetchDetail, route as fetchRoute, pay, cancel, pickupVerify } from '../../../common/api/mailing.js';
import { agencyPage } from '../../../common/api/index.js';
import { displayStatus, fmtTime } from '../../../common/utils/order.js';
import { maskName, maskPhone } from '../../../common/utils/mask.js';
import { requestSafe, RequestState } from '../../../common/request/safe.js';
import StatusBlock from '../../../components/StatusBlock.vue';

const id = ref('');
const detail = ref(null);
// 对外号码统一口径：优先运单号，缺失才回退内部 id
const displayOrderNo = computed(() => {
  const d = detail.value;
  if (!d) return '-';
  return d.tranOrderId || d.id || '-';
});
const routeList = ref([]);
// 区分「真无数据」与「加载失败」，避免失败被显示成暂无
const routeError = ref(false);
const loading = ref(true);
const error = ref(false);
const errorMsg = ref('');

// ===== 附近自提点（A 方案，纯前端复用 agency/page）=====
const nearbyLoaded = ref(false);
const nearbyLoading = ref(false);
const nearbyError = ref('');
const nearbyList = ref([]);

/** Haversine 球面距离（km）；坐标按 wgs84，与库内口径一致 */
function distanceKm(lat1, lng1, lat2, lng2) {
  const R = 6371;
  const toRad = (d) => (d * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(a));
}
function fmtDist(km) {
  if (!isFinite(km)) return '';
  return km < 1 ? `${Math.round(km * 1000)} m` : `${km.toFixed(1)} km`;
}

async function loadNearby() {
  nearbyLoaded.value = true;
  nearbyLoading.value = true;
  nearbyError.value = '';
  nearbyList.value = [];
  try {
    const loc = await new Promise((resolve) => {
      uni.getLocation({
        type: 'wgs84',
        success: (r) => resolve({ lat: r.latitude, lng: r.longitude }),
        fail: () => resolve(null),
      });
    });
    if (!loc) {
      nearbyError.value = '未获取到定位，请开启定位权限';
      return;
    }
    // agency/page 已支持按经纬度升序返回（D-05 分页规范化，pagesize≤500）
    const data = await agencyPage({ page: 1, pagesize: 50, latitude: String(loc.lat), longitude: String(loc.lng) });
    const items = (data && data.items) || [];
    nearbyList.value = items
      .filter((o) => Number(o.orgType) === 5 && o.latitude != null && o.longitude != null && o.latitude !== '' && o.longitude !== '')
      .map((o) => ({ ...o, _km: distanceKm(loc.lat, loc.lng, Number(o.latitude), Number(o.longitude)) }))
      .sort((a, b) => a._km - b._km)
      .slice(0, 5)
      .map((o) => ({ ...o, _distText: fmtDist(o._km) }));
  } catch (e) {
    nearbyError.value = '附近自提点加载失败';
  } finally {
    nearbyLoading.value = false;
  }
}

// 自提点导航：有坐标优先原生地图（非 H5），H5 走高德按坐标标记；兜底复制地址
function navToPickup(p) {
  const addr = (p && (p.fullAddress || p.address)) || '';
  const lat = Number(p && p.latitude);
  const lng = Number(p && p.longitude);
  const hasCoord = isFinite(lat) && isFinite(lng);
  // #ifdef H5
  const target = hasCoord
    ? `https://uri.amap.com/marker?position=${lng},${lat}&name=${encodeURIComponent(p.name || '自提点')}`
    : `https://uri.amap.com/search?keyword=${encodeURIComponent(addr)}`;
  window.open(target, '_blank');
  return;
  // #endif
  // #ifndef H5
  if (hasCoord) {
    uni.openLocation({
      latitude: lat,
      longitude: lng,
      name: p.name || '自提点',
      address: addr,
      fail: () => uni.setClipboardData({ data: addr, success: () => uni.showToast({ title: '地址已复制', icon: 'none' }) }),
    });
  } else if (addr) {
    uni.setClipboardData({ data: addr, success: () => uni.showToast({ title: '地址已复制', icon: 'none' }) });
  }
  // #endif
}

// 仅"待取件(1)"可取消、可支付（《07》§一紧凑码）
const canCancel = computed(() => detail.value && detail.value.status === 1);
const canPay = computed(() => detail.value && detail.value.status === 1);
// 待自取（VLG-03）：后端派生档，展示档为「待自取」时可确认已取件
const canPickup = computed(() => detail.value && detail.value.customerStatus === '待自取');
// 取件二维码内容：orderId:pickupCode，与后端 PICKUP_VERIFY 载荷对齐
const pickupQrValue = computed(() => `${id.value || ''}:${detail.value?.pickupCode || ''}`);
// C20 部分签收件数展示：实收与计划都有时显示「实收 X / 计划 Y 件」，缺项只展示已知值
const receivedPlanText = computed(() => {
  const d = detail.value;
  if (!d || d.receivedCount == null) return '';
  if (d.planQuantity != null) return `实收 ${d.receivedCount} / 计划 ${d.planQuantity} 件`;
  return `实收 ${d.receivedCount} 件`;
});

// 三态出口：加载中 / 失败（带诊断文案与重试）/ 不存在（无重试意义）/ 正常
const detailState = computed(() =>
  (loading.value && !detail.value) ? 'loading'
    : error.value ? 'fail'
      : !detail.value ? 'empty'
        : 'success'
);

const loadDetail = async () => {
  loading.value = true;
  error.value = false;
  errorMsg.value = '';
  // 三值返回：失败不再被吞成空对象，统一由 StatusBlock 展示诊断文案与重试
  const result = await requestSafe(() => fetchDetail(id.value), {
    fallback: '运单详情加载失败，请检查网络后重试',
  });
  if (result.state === RequestState.FAIL) {
    error.value = true;
    errorMsg.value = result.message;
  } else {
    detail.value = result.data || null;
  }
  loading.value = false;
};

const loadRoute = async () => {
  routeError.value = false;
  try {
    const data = await fetchRoute(id.value);
    const list = data || [];
    routeList.value = list.slice().sort((a, b) => (a.time > b.time ? 1 : -1));
  } catch (e) {
    errorMsg.value = "物流信息加载失败，请重试";
    routeList.value = [];
    routeError.value = true;
  }
};

// 支付：按渠道决定后续动作。原实现不管接口返回什么都提示「支付成功」——
// 走模拟渠道时后端确实在创建支付单时就完成了支付，提示是对的；但换成微信/支付宝后，
// 这一步只是「建好支付单」，钱还没付，必须把用户真正带去付款，不能谎报成功。
const handlePay = async () => {
  uni.showModal({
    title: '确认支付',
    content: '确定支付该订单运费吗？',
    success: async (res) => {
      if (!res.confirm) return;
      try {
        const payment = await pay(id.value);
        const channel = payment && payment.payChannel;
        let prepay = {};
        try {
          prepay = payment && payment.prepayParams ? JSON.parse(payment.prepayParams) : {};
        } catch (e) {
          // guard-allow R1: prepayParams 解析失败按空对象处理，支付结果以外层接口返回为准
          prepay = {};
        }

        // 模拟渠道（演示模式返回空对象也走这里）：后端创建支付单时已直接完成支付
        if (!channel || channel === 'mock') {
          uni.showToast({ title: '支付成功', icon: 'success' });
          loadDetail();
          loadRoute();
          return;
        }

        // 微信 NATIVE：codeUrl 是 weixin:// 协议，H5 下直接跳转即可唤起微信
        if (channel === 'wechat' && prepay.codeUrl) {
          if (typeof window !== 'undefined') {
            window.location.href = prepay.codeUrl;
          } else {
            uni.setClipboardData({ data: prepay.codeUrl });
            uni.showToast({ title: '支付链接已复制', icon: 'none' });
          }
          return;
        }

        // 支付宝：SDK 生成的收银台表单，写入当前页即提交跳转
        if (channel === 'alipay' && prepay.formHtml) {
          if (typeof document !== 'undefined') {
            document.open();
            document.write(prepay.formHtml);
            document.close();
            return;
          }
          uni.showToast({ title: '请到浏览器完成支付', icon: 'none' });
          return;
        }

        // 真实渠道但没拿到拉起参数：不谎报成功，提示稍后刷新查看真实结果
        uni.showToast({ title: '支付已发起，请稍后刷新查看', icon: 'none' });
        setTimeout(() => {
          loadDetail();
          loadRoute();
        }, 2000);
      } catch (e) {
        errorMsg.value = "运单操作失败，请重试";
      }
    },
  });
};

const handleCancel = async () => {
  uni.showModal({
    title: '取消订单',
    content: '取消后订单将关闭并全额退款，确定取消吗？',
    success: async (res) => {
      if (!res.confirm) return;
      try {
        await cancel(id.value);
        uni.showToast({ title: '已取消', icon: 'success' });
        loadDetail();
        loadRoute();
      } catch (e) {
        errorMsg.value = "运单操作失败，请重试";
      }
    },
  });
};

const handlePickup = () => {
  // 《108》§3.2.1：客户自取是「取件码 + 收件人手机号后 4 位」双因子，后端缺尾号直接 400，
  // 所以必须分两步收齐再提交（第二步留 120ms 间隔，避开上一弹窗关闭动画）
  uni.showModal({
    title: '确认已取件',
    editable: true,
    placeholderText: '请输入自提点出示的 6 位取件码',
    success: (res1) => {
      if (!res1.confirm) return;
      const code = String(res1.content || '').trim();
      if (!code) {
        uni.showToast({ title: '请输入取件码', icon: 'none' });
        return;
      }
      setTimeout(() => {
        uni.showModal({
          title: '核对收件人',
          editable: true,
          placeholderText: '请输入收件人手机号后 4 位',
          success: async (res2) => {
            if (!res2.confirm) return;
            const suffix = String(res2.content || '').trim();
            if (!/^\d{4}$/.test(suffix)) {
              uni.showToast({ title: '请填写手机号后 4 位数字', icon: 'none' });
              return;
            }
            try {
              await pickupVerify(id.value, code, suffix);
              uni.showToast({ title: '已确认取件', icon: 'success' });
              loadDetail();
              loadRoute();
            } catch (e) {
              // Q-V25：具体失败原因（「还可尝试 N 次」/「已锁定 X 分钟」）由请求层统一 toast，
              // 这里只兜页面态，避免同一个提示弹两遍
              errorMsg.value = (e && (e.msg || e.message)) || '取件码或手机尾号不正确';
            }
          },
        });
      }, 120);
    },
  });
};

const goTrack = () => uni.navigateTo({ url: `/pages/customer/mailing/track?id=${id.value}` });

// 电子面单：orderId 是后端 OrderAccess 归属校验的唯一依据（与理赔入口同口径）
const goWaybill = () =>
  uni.navigateTo({ url: `/pages/customer/waybill/detail?orderId=${id.value}` });

// 申请理赔：带运单号过去便于核对；orderId 是 BFF 归属校验的唯一依据
const goClaim = () =>
  uni.navigateTo({
    url: `/pages/customer/claim/create?orderId=${id.value}&orderNo=${encodeURIComponent(displayOrderNo.value || '')}`,
  });

// 再来一单：带原寄件/收件地址跳下单页预填（《70》§3.1③）
const goAgain = () => {
  const d = detail.value;
  if (!d) return;
  const sender = d.senderFullAddress || d.senderAddress || '';
  const receiver = d.receiverFullAddress || d.receiverAddress || '';
  uni.navigateTo({
    url:
      '/pages/customer/mailing/create?again=1' +
      '&senderAddress=' + encodeURIComponent(sender) +
      '&receiverAddress=' + encodeURIComponent(receiver),
  });
};

// 签收现场照片全屏预览（客户只见照片，不见手写签名）
const previewPod = (index) => {
  const urls = (detail.value && detail.value.signPictures) || [];
  if (!urls.length) return;
  uni.previewImage({ current: index, urls });
};

const copyOrderNo = () => {
  const no = displayOrderNo.value;
  if (!no) return;
  uni.setClipboardData({
    data: String(no),
    success: () => uni.showToast({ title: '运单号已复制', icon: 'success' }),
  });
};

onLoad((options) => {
  id.value = options.id || '';
  loadDetail();
  loadRoute();
});
</script>

<style lang="scss" scoped>
.status-hero {
  margin: var(--s-6);
  padding: var(--s-8);
  background: var(--c-surface);
  border-radius: var(--r-md);
  box-shadow: var(--shadow-card);
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.status-time {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.card-title {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
  margin-bottom: var(--s-4);
}
.info-row {
  display: flex;
  justify-content: space-between;
  padding: var(--s-2) 0;
  font-size: var(--f-body);
}
.info-label { color: var(--c-text-3); }
.info-value { color: var(--c-text-1); }
.pickup-code {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-primary);
}
.pickup-qr-block {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--s-2);
}
.pickup-qr-tip {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.info-copy {
  display: flex;
  align-items: center;
  gap: var(--s-3);
}
.copy-btn {
  font-size: var(--f-tip);
  color: var(--c-primary);
}
.pod-reject { color: var(--c-error); }
.pod-photos {
  display: flex;
  flex-wrap: wrap;
  gap: var(--s-4);
  padding-top: var(--s-3);
}
.pod-img {
  width: var(--sz-200);
  height: var(--sz-200);
  border-radius: var(--r-sm);
  background: var(--c-bg);
}
.route-empty {
  padding: var(--s-8) 0;
  text-align: center;
  color: var(--c-text-3);
  font-size: var(--f-aux);
}
.route-retry {
  margin-left: var(--s-2);
  color: var(--c-primary);
}
.route-timeline { padding: var(--s-2) 0; }
.route-node { display: flex; }
.node-left {
  width: var(--s-8);
  display: flex;
  flex-direction: column;
  align-items: center;
  margin-right: var(--s-3);
}
.node-dot {
  width: var(--s-4);
  height: var(--s-4);
  border-radius: var(--r-round);
  background: var(--c-primary);
  margin-top: var(--s-2);
  flex-shrink: 0;
}
.node-dot.last { background: var(--c-success); }
.node-line {
  flex: 1;
  width: 2rpx;
  background: var(--c-border);
  min-height: var(--s-9);
}
.node-body { padding-bottom: var(--s-7); }
.node-msg {
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.node-time {
  margin-top: var(--s-1);
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
/* 底栏保持全局口径：单行不换行、安全区占位由 .action-bar 统一承载；
   按钮多时横向滑动（真源「宁可滑也不换行」），不换行顶破 .page 固定预留 */
.detail-actions { gap: var(--s-4); }
.action-btn {
  flex: 0 1 auto;
  min-width: 0;
  white-space: nowrap;
}
.nearby-idle {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.nearby-hint {
  display: inline;
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
.nearby-act {
  margin-left: var(--s-2);
  font-size: var(--f-aux);
  color: var(--c-primary);
}
.nearby-list {
  display: flex;
  flex-direction: column;
  gap: var(--s-3);
}
.nearby-item {
  padding: var(--s-3) 0;
  border-bottom: 1rpx solid var(--c-border);
}
.nearby-item:last-child {
  border-bottom: none;
}
.nearby-item--hover {
  background-color: var(--c-primary-light);
}
.nearby-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.nearby-name {
  font-size: var(--f-body);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}
.nearby-dist {
  font-size: var(--f-tip);
  color: var(--c-primary);
  font-variant-numeric: tabular-nums;
}
.nearby-addr {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-tip);
  color: var(--c-text-3);
  line-height: 1.4;
}
</style>
