<template>
  <view class="page">
    <view class="list-wrap">
      <StatusBlock :state="listState" message="待接任务加载失败，请检查网络后重试" empty-text="暂无任务，请保持接单状态" @retry="loadData()">
      <view
        v-for="item in list"
        :key="item.id"
        class="card order-card"
        hover-class="card-hover"
        @click="goDetail(item.id)"
      >
        <view class="order-head">
          <text class="order-no">{{ item.taskNo || item.id }}</text>
          <u-tag
            :text="statusView(item.status).text"
            :type="statusView(item.status).type"
            size="mini"
          />
        </view>
        <view class="order-body">
          <text class="order-line">
            运单号：{{ waybillText(item.tranOrderNum) }}
          </text>
          <text class="order-line">
            起：{{ agencyName(item.startAgency) }} → 终：{{ agencyName(item.endAgency) }}
          </text>
          <text v-if="item.planPickUpGoodsTime" class="order-line order-time">
            计划提货：{{ formatTime(item.planPickUpGoodsTime) }}
          </text>
        </view>
        <view class="order-foot">
          <!-- 修改点：disable 标识是否可提货，置灰提示 -->
          <text class="order-tip" :class="{ off: item.disable }">
            {{ item.disable ? '暂不可提货' : '可提货' }}
          </text>
        </view>
      </view>
      <u-loadmore v-if="list.length > 0" :status="loadStatus"></u-loadmore>
      </StatusBlock>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import StatusBlock from '@/components/StatusBlock.vue'
import { cargoWait } from '@/common/api/driver'
import { driverJobStatusView } from '@/common/constants'
import { onShow, onReachBottom, onPullDownRefresh } from '@dcloudio/uni-app'

const list = ref<any[]>([])
const loading = ref(false)
const error = ref(false)
const listState = computed(() =>
  loading.value && list.value.length === 0 ? 'loading'
    : error.value ? 'fail'
      : list.value.length === 0 ? 'empty' : 'success'
)
const loadStatus = ref('loadmore')
const page = ref(1)
const pageSize = 10
const total = ref(0)

function statusView(s?: number) {
  return driverJobStatusView(s)
}

// 网点名：后端 DTO 放在 transport（网点名称），这里兼容可能的 name 字段
function agencyName(a: any): string {
  return (a && (a.name || a.transport)) || '—'
}
// 待提货阶段 tranOrderNum 可能为 0 / null（尚未关联运单），不能让 0 被 || 当成空值显示成「—」
function waybillText(n: any): string {
  return n && Number(n) > 0 ? String(n) : '待生成'
}
// "2026-10-12 12:00:00" → "10-12 12:00"，户外列表只保留月日时分
function formatTime(t: string): string {
  const m = String(t || '').match(/\d{4}-(\d{2}-\d{2})[ ](\d{2}:\d{2})/)
  return m ? `${m[1]} ${m[2]}` : String(t || '')
}

async function loadData(refresh = true) {
  if (refresh) {
    page.value = 1
    list.value = []
  }
  loading.value = true
  error.value = false
  try {
    // 修改点：分页 pagesize 全小写，读 res.items / res.counts
    const res = await cargoWait({ page: page.value, pagesize: pageSize })
    const items = (res && res.items) || []
    list.value = refresh ? items : list.value.concat(items)
    total.value = (res && res.counts) || 0
    loadStatus.value = list.value.length >= total.value ? 'nomore' : 'loadmore'
  } catch (e) {
    // 首屏失败进入错态（保留已加载数据，避免整页清空）
    if (list.value.length === 0) {
      error.value = true
      return false
    }
    // 续页失败：页码回滚并明确提示，不静默丢一页
    page.value -= 1
    uni.showToast({ title: '加载更多失败，请重试', icon: 'none' })
    return false
  } finally {
    loading.value = false
    uni.stopPullDownRefresh()
  }
  return true
}

function goDetail(id: string) {
  // 修改点：id 为 DriverJobId
  uni.navigateTo({ url: '/pages/driver/task/detail?id=' + id })
}

onShow(() => loadData())
onPullDownRefresh(() => loadData())
onReachBottom(() => {
  if (!loading.value && list.value.length < total.value) {
    page.value += 1
    loadData(false)
  }
})
</script>

<style lang="scss" scoped>
.list-wrap {
  margin-top: var(--s-3);
}
.order-card {
  padding: var(--s-4);
}
.card-hover {
  background-color: var(--c-primary-light);
}
.order-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.order-head .u-tag { flex-shrink: 0; }
/* 单号可超长，占主宽并省略，不挤压状态标签 */
.order-no {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.order-body {
  margin-top: var(--s-2);
}
.order-line {
  display: block;
  font-size: var(--f-aux);
  color: var(--c-text-2);
  margin-top: var(--s-1);
}
.order-foot {
  margin-top: var(--s-3);
}
.order-tip {
  font-size: var(--f-tip);
  color: var(--c-success);
}
.order-tip.off {
  color: var(--c-text-3);
}
</style>
