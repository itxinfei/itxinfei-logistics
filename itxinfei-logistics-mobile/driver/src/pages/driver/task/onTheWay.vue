<template>
  <view class="page">
    <StatusBlock :state="listState" message="在途任务加载失败，请检查网络后重试" empty-text="当前无在途任务" @retry="loadData()">

    <!-- 修改点：在途为单对象 CargoTranTaskDTO，存在则展示一个卡片 -->
    <view
      v-if="isObject && single"
      class="card order-card"
      hover-class="card-hover"
      @click="goDetail(single.id)"
    >
      <view class="order-head">
        <text class="order-no">{{ single.taskNo || single.id }}</text>
        <u-tag
          v-if="single.status != null"
          :text="taskStatusView(single.status).text"
          :type="taskStatusView(single.status).type"
          size="mini"
        />
      </view>
      <view class="order-body">
        <text class="order-line">运单号：{{ waybillText(single.tranOrderNum) }}</text>
        <text class="order-line">
          起：{{ agencyName(single.startAgency) }} → 终：{{ agencyName(single.endAgency) }}
        </text>
      </view>
      <view class="order-foot">
        <text class="order-tip">当前在途任务，点击查看详情</text>
      </view>
    </view>

    <!-- 修改点：容错，若后端返回列表则按列表渲染 -->
    <template v-if="isArray">
      <view
        v-for="item in list"
        :key="item.id"
        class="card order-card"
        @click="goDetail(item.id)"
      >
        <view class="order-head">
          <text class="order-no">{{ item.taskNo || item.id }}</text>
          <u-tag
            v-if="item.status != null"
            :text="taskStatusView(item.status).text"
            :type="taskStatusView(item.status).type"
            size="mini"
          />
        </view>
        <view class="order-body">
          <text class="order-line">运单号：{{ waybillText(item.tranOrderNum) }}</text>
          <text class="order-line">
            起：{{ agencyName(item.startAgency) }} → 终：{{ agencyName(item.endAgency) }}
          </text>
        </view>
      </view>
    </template>
    </StatusBlock>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import StatusBlock from '@/components/StatusBlock.vue'
import { cargoOnTheWay } from '@/common/api/driver'
import { transportTaskStatusView } from '@/common/constants'
import { agencyName, waybillText } from '@/common/utils/agency'
import { onShow } from '@dcloudio/uni-app'

const loading = ref(false)
const error = ref(false)
const listState = computed(() =>
  loading.value && !hasData.value ? 'loading'
    : error.value ? 'fail'
      : !hasData.value ? 'empty' : 'success'
)
const raw = ref<any>(null)
const list = ref<any[]>([])

const isObject = computed(() => raw.value && !Array.isArray(raw.value))
const isArray = computed(() => Array.isArray(raw.value))
const single = computed(() => (isObject.value ? raw.value : null))
const hasData = computed(() => isObject.value || (isArray.value && list.value.length > 0))

function taskStatusView(s?: number) {
  return transportTaskStatusView(s)
}

async function loadData() {
  loading.value = true
  error.value = false
  try {
    const res = await cargoOnTheWay()
    raw.value = res
    list.value = Array.isArray(res) ? res : []
  } catch (e) {
    raw.value = null
    list.value = []
    error.value = true
  } finally {
    loading.value = false
  }
}

function goDetail(id: string) {
  uni.navigateTo({ url: '/pages/driver/task/detail?id=' + id })
}

onShow(() => loadData())
</script>

<style lang="scss" scoped>
.order-card {
  padding: var(--s-4);
}
.card-hover {
  background-color: var(--c-primary-light);
}
.order-head .u-tag { flex-shrink: 0; }
/* 单号可超长，占主宽并省略，不挤压状态标签（与 wait 页同口径） */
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
  color: var(--c-primary);
}
</style>
