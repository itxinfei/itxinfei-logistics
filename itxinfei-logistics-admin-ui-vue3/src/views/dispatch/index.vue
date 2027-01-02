<template>
  <div class="page-container">
    <div class="dispatch-board">
      <!-- 顶部统计条（三栏共享） -->
      <div class="dispatch-board__stats" role="status" aria-label="调度概览统计">
        <el-tag type="warning" size="small" effect="plain">待调度 {{ summary.pendingOrderCount }}</el-tag>
        <el-tag type="info" size="small" effect="plain">线路 {{ summary.lineCount }}</el-tag>
        <el-tag type="success" size="small" effect="plain">网点 {{ summary.orgCount }}</el-tag>
      </div>

      <!-- 改派联动（《85》批 22）：车/人异常导致的挂起任务清单，默认折叠，展开才拉数 -->
      <section class="dispatch-board__reassign" aria-label="改派联动">
        <div
          class="dispatch-board__reassign-bar"
          role="button"
          tabindex="0"
          :aria-expanded="showReassign"
          @click="toggleReassignPanel"
          @keydown.enter.prevent="toggleReassignPanel"
          @keydown.space.prevent="toggleReassignPanel"
        >
          <span class="dispatch-board__reassign-title">改派联动</span>
          <el-tag :type="reassignTagType" size="small" effect="plain">{{ reassignTagText }}</el-tag>
          <span class="dispatch-board__reassign-hint">{{ showReassign ? "收起" : "展开" }}</span>
          <el-button
            size="small"
            :icon="Refresh"
            :loading="reassignLoading"
            @click.stop="loadReassignPending"
          >
            刷新
          </el-button>
        </div>

        <div
          v-show="showReassign"
          v-loading="reassignLoading"
          class="dispatch-board__reassign-body"
        >
          <el-alert
            v-if="reassignError"
            type="warning"
            :closable="false"
            show-icon
            :title="reassignError"
            class="dispatch-board__alert"
          />
          <!-- 车辆/司机源头状态（CAP-02 / C14b 第 10 步）：与下方挂起任务共同构成状态联动闭环 -->
          <div class="dispatch-board__linkage-status">
            <span class="dispatch-board__linkage-label">车辆/司机状态</span>
            <el-tag type="danger" size="small" effect="plain">
              故障车辆 {{ statusLinkage.faultTrucks.length }}
            </el-tag>
            <el-tag type="warning" size="small" effect="plain">
              离岗司机 {{ statusLinkage.offDutyDrivers.length }}
            </el-tag>
            <el-tooltip
              v-if="statusLinkage.faultTrucks.length"
              :content="statusLinkage.faultTrucks.map((item) => item.name).join('、')"
              placement="top"
            >
              <el-button link type="primary" size="small">故障车辆</el-button>
            </el-tooltip>
            <el-tooltip
              v-if="statusLinkage.offDutyDrivers.length"
              :content="statusLinkage.offDutyDrivers.map((item) => item.name).join('、')"
              placement="top"
            >
              <el-button link type="primary" size="small">离岗司机</el-button>
            </el-tooltip>
          </div>
          <AppTable :data="reassignPendingList" border size="small" class="dispatch-board__reassign-table">
            <el-table-column label="任务ID" width="110" align="center">
              <template #default="{ row }">
                <el-tooltip :content="row.taskId" placement="top">
                  <span class="dispatch-board__reassign-mono">{{ row.taskId }}</span>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column label="车辆" width="110" align="center">
              <template #default="{ row }">
                <el-tooltip :content="String(row.truckId ?? '-')" placement="top">
                  <span>{{ truckPlateOf(row.truckId) }}</span>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column label="起点 → 终点" min-width="150" align="center" show-overflow-tooltip>
              <template #default="{ row }">{{ orgShort(row.startOrgId) }} → {{ orgShort(row.endOrgId) }}</template>
            </el-table-column>
            <el-table-column label="任务状态" width="90" align="center">
              <template #default="{ row }">
                <el-tag :type="taskStatusTag(row.taskStatus)" size="small" effect="plain">
                  {{ taskStatusText(row.taskStatus) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="挂起原因" min-width="180" align="center" show-overflow-tooltip>
              <template #default="{ row }">{{ row.pauseReason || "-" }}</template>
            </el-table-column>
            <el-table-column label="宽限" min-width="140" align="center">
              <template #default="{ row }">
                <el-tag v-if="!row.graceUntil" type="danger" size="small" effect="plain">已转人工</el-tag>
                <span
                  v-else
                  class="dispatch-board__reassign-grace"
                  :class="{ 'is-due': isGraceDue(row) }"
                >
                  {{ graceCountdown(row) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="货单数" width="80" align="center">
              <template #default="{ row }">{{ row.orderIds?.length ?? 0 }}</template>
            </el-table-column>
            <template #empty>
              <el-empty description="当前无改派挂起任务" :image-size="40" />
            </template>
          </AppTable>
          <div class="dispatch-board__reassign-tip">
            挂起任务请到「配载方案」页对对应方案执行人工改派；司机离岗宽限到期未处理将由定时任务登记异常单并转人工。
          </div>
        </div>
      </section>

      <div class="dispatch-board__main">
      <!-- 左：待调度订单 -->
      <el-card class="dispatch-board__side" shadow="never">
        <template #header>
          <div class="dispatch-board__side-header">
            <el-tooltip :content="`待调度订单（${selected.length}/${orders.length}）`" placement="top">
              <span>待调度订单（{{ selected.length }}/{{ orders.length }}）</span>
            </el-tooltip>
            <el-button
              v-hasPerm="['dispatch:board:assign']"
              type="primary"
              size="small"
              :disabled="!selected.length"
              @click="openAssign"
            >
              一键派单
            </el-button>
          </div>
        </template>

        <div class="dispatch-board__search-wrap">
          <el-input
            ref="dispatchSearchRef"
            v-model="keyword"
            placeholder="扫码或搜索订单号 / 发件人 / 收件人"
            clearable
            size="small"
            class="dispatch-board__search"
          >
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
          <el-button size="small" @click="focusScan">扫码</el-button>
        </div>

        <el-checkbox v-model="selectAll" :disabled="!filteredOrders.length" @change="toggleSelectAll(Boolean($event))">
          全选当前筛选
        </el-checkbox>

        <el-scrollbar class="dispatch-board__list">
          <el-checkbox-group v-model="selected" class="dispatch-board__group">
            <div
              v-for="item in filteredOrders"
              :key="item.id"
              class="dispatch-board__order"
              :class="{ 'is-active': activeOrderId === item.id }"
              role="button"
              tabindex="0"
              :aria-label="`订单 ${item.orderNo || item.id}，${item.senderName || '-'} 至 ${item.receiverName || '-'}`"
              @click="activeOrderId = item.id"
              @keydown.enter.prevent="activeOrderId = item.id"
              @keydown.space.prevent="activeOrderId = item.id"
            >
              <el-checkbox :value="item.id" @click.stop @keydown.space.stop />
              <div class="dispatch-board__order-body">
                <el-tooltip :content="item.orderNo || item.id" placement="top">
                  <div class="dispatch-board__order-no">{{ item.orderNo || item.id }}</div>
                </el-tooltip>
                <el-tooltip
                  :content="`${item.senderName || '-'} → ${item.receiverName || '-'}`"
                  placement="top"
                >
                  <div class="dispatch-board__order-meta">
                    {{ item.senderName || "-" }} → {{ item.receiverName || "-" }}
                  </div>
                </el-tooltip>
                <div class="dispatch-board__order-org">
                  <el-tag size="small" type="info" effect="plain">
                    {{ item.currentOrgName || item.currentOrgId || "-" }}
                  </el-tag>
                  <span v-if="!hasCoord(item)" class="dispatch-board__order-warn">无坐标</span>
                </div>
                <!-- 货物摘要（board 聚合 quantity/totalWeight/totalVolume） -->
                <div class="dispatch-board__order-cargo" :class="{ 'is-empty': !hasCargo(item) }">
                  {{ cargoSummary(item) }}
                </div>
              </div>
            </div>
          </el-checkbox-group>
          <el-empty v-if="!filteredOrders.length" description="暂无待调度订单" :image-size="60" />
        </el-scrollbar>

        <!-- 勾选聚合条：右栏载重匹配的输入源 -->
        <div v-if="selected.length" class="dispatch-board__agg" aria-live="polite">
          已选 {{ selected.length }} 单 · 总重 {{ formatNum(selectedWeight) }} kg · 总体积
          {{ formatNum(selectedVolume) }} m³
        </div>
      </el-card>

      <!-- 右：地图 -->
      <el-card class="dispatch-board__map-card" shadow="never">
        <template #header>
          <div class="dispatch-board__map-header">
            <span class="dispatch-board__title">调度工作台</span>
            <div class="dispatch-board__legend">
              <span><i class="dot dot--order" />待调度订单 {{ orders.length }}</span>
              <span><i class="dot dot--truck-idle" />空闲车辆</span>
              <span><i class="dot dot--truck-duty" />在途车辆</span>
              <span><i class="dot dot--truck-off" />离线车辆</span>
              <span><i class="dot dot--line" />线路 {{ lines.length }}（勾选订单后展示）</span>
              <span v-if="fenceCount">电子围栏 {{ fenceCount }}</span>
              <el-tag v-if="activeTruck" type="success" size="small" effect="dark">
                已选车辆：{{ truckLabel(activeTruck) }}
              </el-tag>
            </div>
            <div class="dispatch-board__actions">
              <el-button size="small" :icon="Refresh" @click="loadAll">刷新</el-button>
              <el-button size="small" @click="showTruckPanel = !showTruckPanel">
                {{ showTruckPanel ? "收起车辆栏" : "展开车辆栏" }}
              </el-button>
            </div>
          </div>
        </template>

        <el-alert
          v-if="mapError"
          type="warning"
          :closable="false"
          show-icon
          :title="mapError"
          class="dispatch-board__alert"
        />
        <div v-else class="dispatch-board__map-wrap">
          <div ref="mapRef" v-loading="loading" class="dispatch-board__map"></div>
          <!-- 电子围栏图层（M5）：复用页面地图实例，按视野拉取机构围栏；演示模式不渲染 -->
          <FenceLayer
            v-if="fenceLayerReady"
            :map="map"
            source="agency"
            @loaded="fenceCount = $event"
          />
          <!-- Shift + 拖拽框选矩形（《90》§SPEC-3.5） -->
          <div v-show="boxSelect.active" ref="boxRectRef" class="dispatch-board__box-select" />
          <!-- 框选批量操作栏 -->
          <div v-if="boxSelectedOrders.length" class="dispatch-board__batch-bar">
            <span>已框选 {{ boxSelectedOrders.length }} 单</span>
            <el-select
              v-model="boxAssignTruckId"
              filterable
              clearable
              size="small"
              placeholder="选择承运车辆"
              class="dispatch-board__batch-truck"
            >
              <el-option
                v-for="card in visibleTruckCards.filter((c) => c.selectable)"
                :key="card.key"
                :label="card.label"
                :value="String(card.key).split('#')[0]"
              />
            </el-select>
            <el-button size="small" @click="clearBoxSelection">取消</el-button>
            <el-button
              type="primary"
              size="small"
              :disabled="!boxAssignTruckId"
              :loading="boxAssigning"
              @click="doBoxAssign"
            >
              一键批量派单
            </el-button>
          </div>
          <!-- 演示模式无 AK：用示意底图替代真实地图，订单/车辆/线路仍按样例数据在侧栏展示 -->
          <DemoMapCanvas v-if="isDemoMode" />
          <!-- 加载失败：明确区分于真空态，提供重试入口 -->
          <div v-if="boardError" class="dispatch-board__map-empty">
            <el-empty :image-size="80" description="调度数据加载失败，请点击重试">
              <el-button type="primary" @click="loadAll">重试</el-button>
            </el-empty>
          </div>
          <!-- 无订单且无车辆定位时给明确引导，避免用户面对空地图不知道要干嘛 -->
          <div v-else-if="mapEmpty" class="dispatch-board__map-empty">
            <el-empty
              :image-size="80"
              description="暂无可展示的订单或车辆：请先在 OMS 入库订单，并确认车辆 GPS 正常上报"
            />
          </div>
        </div>
      </el-card>

      <!-- 右：候选车辆（实时位置 ⋈ 档案载重匹配） -->
      <el-card v-show="showTruckPanel" class="dispatch-board__trucks" shadow="never">
        <template #header>
          <div class="dispatch-board__trucks-header">
            <span>候选车辆（{{ visibleTruckCards.length }}/{{ truckCards.length }}）</span>
            <el-checkbox v-model="assignableOnly" size="small">仅看可派</el-checkbox>
          </div>
        </template>
        <el-scrollbar class="dispatch-board__truck-list">
          <div
            v-for="card in visibleTruckCards"
            :key="card.key"
            class="dispatch-board__truck"
            :class="{ 'is-active': isActiveTruck(card), 'is-disabled': !card.selectable }"
            role="button"
            tabindex="0"
            :aria-label="`${card.label}，${card.statusLabel}，${card.matchLabel}`"
            :title="card.disabledReason || undefined"
            @click="pickTruckCard(card)"
            @keydown.enter.prevent="pickTruckCard(card)"
          >
            <div class="dispatch-board__truck-top">
              <span class="dispatch-board__truck-plate">{{ card.label }}</span>
              <el-tag :type="card.statusTag" size="small" effect="plain">{{ card.statusLabel }}</el-tag>
            </div>
            <div class="dispatch-board__truck-meta">{{ card.fleetName || "-" }} · {{ card.truckTypeName || "-" }}</div>
            <div class="dispatch-board__truck-load">
              载重 {{ formatNum(card.allowableLoad, "未知") }} kg / 容积
              {{ formatNum(card.allowableVolume, "未知") }} m³
            </div>
            <div v-if="card.distanceKm != null" class="dispatch-board__truck-distance">
              <el-icon><Position /></el-icon>
              距装货网点 {{ formatDistanceKm(card.distanceKm) }}
            </div>
            <div class="dispatch-board__truck-badges">
              <el-tag :type="card.matchTag" size="small" effect="light">{{ card.matchLabel }}</el-tag>
            </div>
          </div>
          <el-empty v-if="!visibleTruckCards.length" description="暂无候选车辆" :image-size="60" />
        </el-scrollbar>
        <div v-if="activeTruck" class="dispatch-board__truck-selected" aria-live="polite">
          已选：{{ truckLabel(activeTruck) }}
        </div>
      </el-card>
      </div>
    </div>

    <!-- 派单确认 -->
    <el-dialog v-model="assignVisible" title="一键派单" width="520px" append-to-body @closed="assignVisible = false">
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="待调度订单">
          {{ selected.length }} 张<template v-if="startOrgName"> （起始网点：{{ startOrgName }}）</template>
        </el-descriptions-item>
        <el-descriptions-item label="货物合计">
          {{ formatNum(selectedWeight) }} kg / {{ formatNum(selectedVolume) }} m³
        </el-descriptions-item>
        <el-descriptions-item label="承运车辆">
          <el-select
            v-model="selectedTruckId"
            filterable
            remote
            clearable
            reserve-keyword
            size="small"
            placeholder="输入车牌搜索并选择"
            :remote-method="searchTrucks"
            :loading="truckLoading"
            class="dispatch-board__truck-select"
          >
            <el-option
              v-for="truck in truckOptions"
              :key="truck.id"
              :label="truck.licensePlate || truck.id"
              :value="String(truck.id)"
            >
              <span>{{ truck.licensePlate || truck.id }}</span>
              <span class="dispatch-board__truck-option-meta">
                {{ truck.fleet?.name || truck.truckType?.name || "" }}
              </span>
            </el-option>
          </el-select>
          <div v-if="activeTruck" class="dispatch-board__truck-hint">
            已由车辆栏/地图点选：{{ truckLabel(activeTruck) }}
          </div>
        </el-descriptions-item>
        <el-descriptions-item label="目的网点">{{ targetLine?.endOrgName || "按线路自动匹配" }}</el-descriptions-item>
        <el-descriptions-item v-if="targetLine" label="线路">
          {{ targetLine.name }}（{{ targetLine.distance ?? "-" }} 公里）
        </el-descriptions-item>
      </el-descriptions>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="派单将按所选车辆创建配载方案并生成运输任务，订单进入待分配状态"
        class="dispatch-board__assign-alert"
      />

      <!-- 配载预览：按线路全部可用车辆试算，不落库 -->
      <div v-loading="previewLoading" class="dispatch-board__preview">
        <template v-if="loadPreview">
          <div class="dispatch-board__preview-title">
            配载建议：{{ loadPreview.transportLineName || "线路" }} ·
            {{ loadPreview.orderCount ?? 0 }} 单 · {{ formatNum(loadPreview.plannedWeight) }} kg /
            {{ formatNum(loadPreview.plannedVolume) }} m³
            <el-tag v-if="loadPreview.feasible" type="success" size="small">可一车/多车装载</el-tag>
            <el-tag v-else type="danger" size="small">需人工处理</el-tag>
          </div>
          <!-- 520px 弹窗正文可用宽 ≈480px：车辆(含司机/件数)130 + 载重120 + 容积120 + 利用率90 = 460，避免弹窗底部横向滚动条 -->
          <AppTable :data="loadPreview.bins ?? []" border size="small" class="dispatch-board__preview-table">
            <el-table-column label="车辆" min-width="130" align="center">
              <template #default="{ row }">
                <div class="dispatch-board__preview-plate">{{ row.licensePlate || row.truckId || "-" }}</div>
                <div class="dispatch-board__preview-sub">{{ row.driverName || "-" }} · {{ row.quantity ?? 0 }} 件</div>
              </template>
            </el-table-column>
            <el-table-column label="重量/准载(kg)" width="120" align="center">
              <template #default="{ row }">{{ formatNum(row.weight) }} / {{ formatNum(row.allowableLoad) }}</template>
            </el-table-column>
            <el-table-column label="体积/准容(m³)" width="120" align="center">
              <template #default="{ row }">{{ formatNum(row.volume) }} / {{ formatNum(row.allowableVolume) }}</template>
            </el-table-column>
            <el-table-column label="利用率" width="90" align="center">
              <template #default="{ row }">
                {{ percentText(row.weightUtilization) }} / {{ percentText(row.volumeUtilization) }}
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="无可装车车辆" :image-size="40" />
            </template>
          </AppTable>
          <el-alert
            v-for="(item, idx) in loadPreview.issues ?? []"
            :key="idx"
            type="warning"
            :closable="false"
            show-icon
            :title="`${item.typeName || '异常'}：${item.message || item.guidance || ''}`"
            class="dispatch-board__preview-issue"
          />
        </template>
        <div v-else-if="previewLoaded && !previewLoading" class="dispatch-board__preview-empty">暂无可试算的车辆资源</div>
      </div>

      <template #footer>
        <el-button @click="assignVisible = false">取消</el-button>
        <el-button :loading="previewLoading" @click="handlePreview">配载预览</el-button>
        <el-button type="primary" :loading="assigning" @click="doAssign">确认派单</el-button>
      </template>
    </el-dialog>

    <!-- 右侧 360px 详情抽屉（《90》§SPEC-3.1，替代订单 InfoWindow，不遮挡地图操作） -->
    <el-drawer
      v-model="detailDrawerVisible"
      :title="detailDrawerTitle"
      size="360px"
      append-to-body
      class="dispatch-board__detail-drawer"
    >
      <template v-if="detailDrawer.type === 'order' && detailDrawer.order">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="订单号">{{ detailDrawer.order.orderNo || detailDrawer.order.id }}</el-descriptions-item>
          <el-descriptions-item label="发件人">{{ detailDrawer.order.senderName || "-" }}</el-descriptions-item>
          <el-descriptions-item label="收件人">{{ detailDrawer.order.receiverName || "-" }}</el-descriptions-item>
          <el-descriptions-item label="当前网点">
            {{ detailDrawer.order.currentOrgName || detailDrawer.order.currentOrgId || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="货物">{{ cargoSummary(detailDrawer.order) }}</el-descriptions-item>
          <el-descriptions-item label="下单时间">{{ formatReportTime(detailDrawer.order.createTime) }}</el-descriptions-item>
        </el-descriptions>
        <div class="dispatch-board__detail-section">
          <div class="dispatch-board__detail-title">快速派单</div>
          <el-select
            v-model="detailAssignTruckId"
            filterable
            clearable
            size="small"
            placeholder="选择承运车辆"
            class="dispatch-board__detail-truck"
          >
            <el-option
              v-for="card in visibleTruckCards.filter((c) => c.selectable)"
              :key="card.key"
              :label="card.label"
              :value="String(card.key).split('#')[0]"
            />
          </el-select>
          <el-button
            type="primary"
            size="small"
            class="dispatch-board__detail-assign"
            :disabled="!detailAssignTruckId"
            :loading="detailAssigning"
            @click="doDetailAssign"
          >
            派给所选车辆
          </el-button>
        </div>
      </template>
      <template v-else-if="detailDrawer.type === 'truck' && detailDrawer.truck">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="车牌">{{ truckLabel(detailDrawer.truck) }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ TRUCK_STATE_LABEL[truckState(detailDrawer.truck)] }}</el-descriptions-item>
          <el-descriptions-item label="司机">{{ detailDrawer.truck.name || "-" }}</el-descriptions-item>
          <el-descriptions-item label="联系电话">{{ displayPhone(detailDrawer.truck.phone) }}</el-descriptions-item>
          <el-descriptions-item label="所属车队">{{ detailDrawer.truck.team || "-" }}</el-descriptions-item>
          <el-descriptions-item label="上报时间">{{ formatReportTime(detailDrawer.truck.reportTime) }}</el-descriptions-item>
          <el-descriptions-item label="定位来源">{{ detailDrawer.truck.source || "-" }}</el-descriptions-item>
          <el-descriptions-item label="在途任务">{{ detailDrawer.truck.transportTaskId || "-" }}</el-descriptions-item>
          <el-descriptions-item label="准载/准容">
            {{ formatNum(truckArchives.get(String(detailDrawer.truck.businessId))?.allowableLoad, "未知") }} kg /
            {{ formatNum(truckArchives.get(String(detailDrawer.truck.businessId))?.allowableVolume, "未知") }} m³
          </el-descriptions-item>
        </el-descriptions>
      </template>
      <el-empty v-else description="点击地图上的订单或车辆查看详情" :image-size="60" />
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
/* eslint-disable @typescript-eslint/no-explicit-any */
import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, shallowRef, watch } from "vue";
import { Position, Refresh, Search } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { registerScanHandler } from "@/utils/scan-bus";
import DispatchAPI, {
  type DispatchAssignParams,
  type DispatchAssignResult,
  type DispatchBoard,
  type DispatchLine,
  type DispatchOrderPoint,
} from "@/api/dispatch";
import LoadPlanAPI, {
  type LoadPlanPreview,
  type ReassignPendingTask,
  type StatusLinkageVO,
} from "@/api/load-plan";
import TraceAPI, { type LocationRecordItem } from "@/api/trace";
import TruckAPI, { type TruckRecord } from "@/api/truck";
import MapConfigAPI from "@/api/map-config";
import GeoAPI from "@/api/geo";
import { useVehicleLocationStore } from "@/stores/vehicleLocation";
import { isDemo } from "@/demo";
import DemoMapCanvas from "@/demo/DemoMapCanvas.vue";
import FenceLayer from "@/components/FenceLayer/index.vue";
import {
  bd09ToWgs84,
  createLabeledMarker,
  fitViewport,
  highlightMarker,
  loadBaiduMap,
  loadMarkerClusterer,
  moveMarker,
  wgs84ToBd09,
} from "@/utils/baidu-map";
import { parseBackendTime } from "@/utils/datetime";
import { formatDistanceKm, haversineKm } from "@/utils/geo";
import { displayPhone } from "@/utils/phone-display";

/** SSE 不可用时降级轮询间隔外部化（红线：轮询间隔禁硬编码），与在途监控共用同一 env */
const POLL_INTERVAL_MS = Number(import.meta.env.VITE_MAP_POLL_INTERVAL_MS || 10000);
const vehicleLocation = useVehicleLocationStore();

/** GPS 在线判定阈值（分钟）外部化，与后端 gps.offline.timeout.minutes 同源口径；缺省兜底仅防 env 漏配 */
const GPS_OFFLINE_TIMEOUT_MS = Number(import.meta.env.VITE_GPS_OFFLINE_TIMEOUT_MINUTES || 30) * 60_000;

/** 从 CSS 变量取实际色值（Polyline 为 canvas 渲染，内联 var() 不生效；DOM label 可直接用 var()） */
function cssVar(name: string, fallback: string): string {
  const value = getComputedStyle(document.documentElement).getPropertyValue(name)?.trim();
  return value || fallback;
}

const mapRef = ref<HTMLElement>();
/** 地图实例不进响应式（避免深层代理影响 BMap 内部状态） */
const map = shallowRef<any>(null);
let BMap: any = null;
/** 围栏图层：地图实例就绪后挂载（电子围栏按视野拉取，见 components/FenceLayer） */
const fenceLayerReady = ref(false);
const fenceCount = ref(0);

const loading = ref(false);
const assigning = ref(false);
const mapError = ref("");
/** 首屏/手动刷新拉取失败：与真空态区分，避免把网络故障误报为「暂无数据」 */
const boardError = ref(false);
const orders = ref<DispatchOrderPoint[]>([]);
const lines = ref<DispatchLine[]>([]);
const trucks = ref<LocationRecordItem[]>([]);
const summary = ref({ pendingOrderCount: 0, lineCount: 0, orgCount: 0 });

const keyword = ref("");
const selected = ref<string[]>([]);
const selectAll = ref(false);
const activeOrderId = ref("");
const activeTruck = ref<LocationRecordItem | null>(null);
const assignVisible = ref(false);
/** 派单弹窗里的车辆下拉：地图点选只是快捷方式，最终以本值为准 */
const truckOptions = ref<TruckRecord[]>([]);
const truckLoading = ref(false);
const selectedTruckId = ref("");
/** 右栏候选车辆面板（窄屏默认收起，onMounted 判定） */
const showTruckPanel = ref(true);

/** 上一次视口是否处于宽屏（≥1440）：只在「宽→窄」跨断点时自动收右栏一次，窄屏内手动展开不被 resize 反复打断 */
let dispatchWasWide = typeof window !== "undefined" ? window.innerWidth >= 1440 : true;
function handleDispatchResize(): void {
  const wide = window.innerWidth >= 1440;
  if (dispatchWasWide && !wide) {
    showTruckPanel.value = false;
  }
  dispatchWasWide = wide;
}
/** 仅看可派：隐藏离线/无定位/超限车辆，默认开 */
const assignableOnly = ref(true);
/** 车辆档案（TruckAPI 分页全量，补 latestAll 缺失的载重/容积/车队），key=truckId */
const truckArchives = ref<Map<string, TruckRecord>>(new Map());

const orderMarkers = new Map<string, any>();
const truckMarkers = new Map<string, any>();
/**
 * 线路覆盖物集合：每条线路一条独立 Polyline（旧实现把所有端点压进同一扁平数组
 * 只画一条折线，相邻线路首尾乱连成「毛线网」）。key=线路 id。
 */
const lineOverlays = new Map<string, any>();

const filteredOrders = computed(() => {
  const kw = keyword.value.trim().toLowerCase();
  if (!kw) return orders.value;
  return orders.value.filter((item) =>
    [item.orderNo, item.id, item.senderName, item.receiverName, item.currentOrgName]
      .filter(Boolean)
      .some((field) => String(field).toLowerCase().includes(kw))
  );
});

/** 待调度订单的起始网点（勾选订单须同机构，否则线路无法确定） */
const startOrgId = computed(() => {
  const first = orders.value.find((item) => selected.value.includes(item.id));
  return first?.currentOrgId ?? "";
});
const startOrgName = computed(
  () => orders.value.find((item) => item.currentOrgId === startOrgId.value)?.currentOrgName ?? ""
);
/** 起始网点的第一条可用线路（派单目的网点） */
const targetLine = computed<DispatchLine | undefined>(() =>
  lines.value.find((line) => line.startOrgId === startOrgId.value)
);

/**
 * 装货网点 WGS84 坐标（就近派车的距离基准）。
 * 取所选首单的入库网点坐标；订单坐标缺失时回退主选线起点，同一 WGS84 源。
 */
const startOrgCoord = computed<{ lng: number; lat: number } | null>(() => {
  const first = orders.value.find((item) => selected.value.includes(item.id));
  const lng = Number(first?.longitude);
  const lat = Number(first?.latitude);
  if (Number.isFinite(lng) && Number.isFinite(lat)) return { lng, lat };
  const lineLng = Number(targetLine.value?.startOrgLng);
  const lineLat = Number(targetLine.value?.startOrgLat);
  if (Number.isFinite(lineLng) && Number.isFinite(lineLat)) return { lng: lineLng, lat: lineLat };
  return null;
});

/** 数值格式化：空值回退占位（载重/容积档案缺失时显示"未知"） */
function formatNum(value: number | undefined | null, fallback = "0"): string {
  if (value == null || !Number.isFinite(Number(value))) return fallback;
  const num = Number(value);
  return num % 1 === 0 ? String(num) : num.toFixed(1);
}

/** 利用率格式化：后端为百分数（如 85.5），展示保留一位 */
function percentText(value: number | undefined | null): string {
  if (value == null || !Number.isFinite(Number(value))) return "0.0%";
  return `${Number(value).toFixed(1)}%`;
}

// ===== 配载预览（不落库，仅试算） =====
const previewLoading = ref(false);
const previewLoaded = ref(false);
const loadPreview = ref<LoadPlanPreview | null>(null);

async function handlePreview() {
  if (!selected.value.length) {
    ElMessage.warning("请先勾选待调度订单");
    return;
  }
  previewLoading.value = true;
  try {
    loadPreview.value = await LoadPlanAPI.preview({ orderIds: selected.value });
    previewLoaded.value = true;
  } catch {
    loadPreview.value = null;
    previewLoaded.value = true;
  } finally {
    previewLoading.value = false;
  }
}

/** 货物汇总是否有效（board 聚合 quantity/totalWeight/totalVolume，无数据显示 —） */
function hasCargo(item: DispatchOrderPoint): boolean {
  return Number(item.quantity) > 0 || Number(item.totalWeight) > 0 || Number(item.totalVolume) > 0;
}

function cargoSummary(item: DispatchOrderPoint): string {
  if (!hasCargo(item)) return "-";
  const parts: string[] = [];
  if (Number(item.quantity) > 0) parts.push(`${formatNum(item.quantity)}件`);
  if (Number(item.totalWeight) > 0) parts.push(`${formatNum(item.totalWeight)}kg`);
  if (Number(item.totalVolume) > 0) parts.push(`${formatNum(item.totalVolume)}m³`);
  return parts.join(" / ") || "-";
}

/** 勾选订单货物聚合（右栏载重匹配的输入源） */
const selectedWeight = computed(() =>
  orders.value
    .filter((item) => selected.value.includes(item.id))
    .reduce((sum, item) => sum + (Number(item.totalWeight) || 0), 0)
);
const selectedVolume = computed(() =>
  orders.value
    .filter((item) => selected.value.includes(item.id))
    .reduce((sum, item) => sum + (Number(item.totalVolume) || 0), 0)
);

// ===== 右栏：候选车辆载重匹配 =====
/** 右栏卡片视图模型（latestAll 实时位置 ⋈ TruckAPI 档案合并后的展示态） */
interface TruckCardVM {
  key: string;
  label: string;
  /** latestAll 实时记录（有定位），无定位车辆为 null */
  live: LocationRecordItem | null;
  online: boolean;
  statusLabel: string;
  statusTag: "success" | "info" | "warning";
  matchLabel: string;
  matchTag: "success" | "danger" | "warning" | "info";
  /** 硬约束：超限（DSP-04 口径）+ 离线/无定位（R2-2/FR-36 同口径）禁选 */
  selectable: boolean;
  disabledReason: string;
  onDuty: boolean;
  allowableLoad?: number;
  allowableVolume?: number;
  fleetName?: string;
  truckTypeName?: string;
  /** 到装货网点的直线距离（km），就近派车排序用；未勾选订单或无坐标为 null */
  distanceKm: number | null;
}

/**
 * GPS 在线判定：reportTime 在离线阈值内。
 *
 * 历史坑：netty 的 LocalDateTime 输出 ISO 形态 `2026-10-18T22:10:05`，
 * 旧代码先 replace 成 `2026/10/18T22:10:05`，Chrome 解析为 NaN，
 * 导致全部车辆永远离线、右栏 0 台可派。统一走 parseBackendTime。
 */
function isTruckOnline(item: LocationRecordItem): boolean {
  const time = parseBackendTime(item.reportTime);
  if (time == null) return false;
  return Date.now() - time <= GPS_OFFLINE_TIMEOUT_MS;
}

/** 车辆作业三态：在线空闲可派（绿）/ 有在途任务（橙）/ GPS 离线（灰） */
type TruckState = "available" | "onDuty" | "offline";

function truckState(item: LocationRecordItem): TruckState {
  if (!isTruckOnline(item)) return "offline";
  return item.transportTaskId ? "onDuty" : "available";
}

/** 三态底色（地图车牌标签 + 右栏状态标签同色，Element 状态色兜底） */
const TRUCK_STATE_COLOR: Record<TruckState, string> = {
  available: "#67C23A",
  onDuty: "#E6A23C",
  offline: "#909399",
};

const TRUCK_STATE_LABEL: Record<TruckState, string> = {
  available: "在线",
  onDuty: "在途",
  offline: "离线",
};

// ===== 调度一张图增强（《90》§SPEC-3.4~3.6 / 《134》AC-3） =====
/** 拖拽 hitTest 命中半径（像素，《90》§SPEC-3.3 默认 50） */
const HIT_TEST_RADIUS_PX = 50;
/** 拖拽中候选路径重算本地限流：10 次/秒（与 M1 服务端 5 QPS 配额限流分开） */
const DRAG_RECALC_MIN_MS = 100;
/** 框选订单上限（《90》§SPEC-3.5） */
const BOX_SELECT_LIMIT = 50;
/** 批量路径最大条数（《88》§SPEC-4.2 上限 10） */
const BATCH_ROUTE_LIMIT = 10;

/** 右侧详情抽屉 */
const detailDrawerVisible = ref(false);
const detailDrawer = ref<{
  type: "order" | "truck" | "none";
  order?: DispatchOrderPoint;
  truck?: LocationRecordItem;
}>({ type: "none" });
const detailAssignTruckId = ref("");
const detailAssigning = ref(false);
const detailDrawerTitle = computed(() => {
  if (detailDrawer.value.type === "order") {
    return `订单详情 · ${detailDrawer.value.order?.orderNo || detailDrawer.value.order?.id || ""}`;
  }
  if (detailDrawer.value.type === "truck") {
    return `车辆详情 · ${detailDrawer.value.truck ? truckLabel(detailDrawer.value.truck) : ""}`;
  }
  return "详情";
});

/** Shift + 拖拽框选 */
const boxSelect = ref({ active: false, shift: false, x1: 0, y1: 0, x2: 0, y2: 0 });
const boxSelectedOrders = ref<string[]>([]);
const boxAssignTruckId = ref("");
const boxAssigning = ref(false);
const boxRectRef = ref<HTMLElement>();

/** 框选矩形几何由脚本直接写 DOM（模板禁内联 style，守卫门禁只降不升） */
function syncBoxRect() {
  const el = boxRectRef.value;
  if (!el) return;
  const { x1, y1, x2, y2 } = boxSelect.value;
  el.style.left = `${Math.min(x1, x2)}px`;
  el.style.top = `${Math.min(y1, y2)}px`;
  el.style.width = `${Math.abs(x2 - x1)}px`;
  el.style.height = `${Math.abs(y2 - y1)}px`;
}

let dragRecalcLastAt = 0;
let dragHighlightOrderId: string | null = null;
let dragPreviewLine: any = null;
let clusterOverlay: any = null;
let boxSelectCleanup: (() => void) | null = null;

/** 订单详情抽屉（替代原 InfoWindow） */
function openOrderDetail(item: DispatchOrderPoint, point?: any) {
  detailDrawer.value = { type: "order", order: item };
  detailAssignTruckId.value = "";
  detailDrawerVisible.value = true;
  if (point && map.value) {
    map.value.panTo?.(point);
  }
}

/** 车辆详情抽屉（档案载重/容积增强） */
function openTruckDetail(item: LocationRecordItem) {
  detailDrawer.value = { type: "truck", truck: item };
  detailDrawerVisible.value = true;
}

/** 抽屉内快速派单 */
async function doDetailAssign() {
  const order = detailDrawer.value.order;
  if (!order || !detailAssignTruckId.value) return;
  detailAssigning.value = true;
  try {
    await DispatchAPI.assign({ orderIds: [order.id], truckId: detailAssignTruckId.value });
    ElMessage.success(`订单 ${order.orderNo || order.id} 派单成功`);
    detailDrawerVisible.value = false;
    await loadAll();
  } catch {
    // 错误由请求拦截器统一提示，保留抽屉供换车重试
  } finally {
    detailAssigning.value = false;
  }
}

/** 拖拽松手时的 hitTest：按屏幕像素距离取最近订单 marker */
function hitTestOrderAt(point: any): DispatchOrderPoint | null {
  const instance = map.value;
  if (!instance?.pointToPixel) return null;
  const cursor = instance.pointToPixel(point);
  let best: DispatchOrderPoint | null = null;
  let bestDist = HIT_TEST_RADIUS_PX;
  for (const item of orders.value) {
    const marker = orderMarkers.get(item.id);
    if (!marker?.getPosition) continue;
    const pos = instance.pointToPixel(marker.getPosition());
    const dist = Math.hypot(pos.x - cursor.x, pos.y - cursor.y);
    if (dist <= bestDist) {
      bestDist = dist;
      best = item;
    }
  }
  return best;
}

/** 拖派冲突预校验（在途/离线/载重不足/订单已被派走） */
function checkDragConflict(truck: LocationRecordItem, order: DispatchOrderPoint): string | null {
  const state = truckState(truck);
  if (state === "onDuty") return "此车在途，换一辆";
  if (state === "offline") return "车辆离线，无法派单";
  const archive = truckArchives.value.get(String(truck.businessId));
  const capacity = archive?.allowableLoad;
  const weight = Number(order.totalWeight);
  if (capacity != null && Number.isFinite(weight) && weight > Number(capacity)) {
    return `载重不足：准载 ${formatNum(capacity)} kg，订单需 ${formatNum(weight)} kg`;
  }
  if (!orders.value.some((o) => o.id === order.id)) {
    return "订单已被派走";
  }
  return null;
}

/** 拖拽中限流重算命中订单的候选路径（10 QPS） */
async function onTruckDragMove(point: any) {
  const now = Date.now();
  if (now - dragRecalcLastAt < DRAG_RECALC_MIN_MS) return;
  dragRecalcLastAt = now;
  const instance = map.value;
  if (!instance || !BMap) return;
  const hit = hitTestOrderAt(point);
  if (hit?.id === dragHighlightOrderId) return;
  dragHighlightOrderId = hit?.id ?? null;
  if (dragPreviewLine) {
    instance.removeOverlay(dragPreviewLine);
    dragPreviewLine = null;
  }
  if (!hit || !hasCoord(hit)) return;
  const orderBd = wgs84ToBd09(Number(hit.longitude), Number(hit.latitude));
  const o = bd09ToWgs84(point.lng, point.lat);
  const d = bd09ToWgs84(orderBd.lng, orderBd.lat);
  try {
    const route = await GeoAPI.drivingRoute({
      origin: `${o.lng},${o.lat}`,
      destination: `${d.lng},${d.lat}`,
    });
    if (!map.value || dragHighlightOrderId !== hit.id) return;
    const points = route?.polylinePoints?.filter((p) => Array.isArray(p) && p.length >= 2);
    if (points && points.length > 1) {
      // N-4：单条接口现也会返回直线近似（isFallback=true）——虚线＋警示色，避免被当成真实驾车路径
      const degraded = Boolean(route?.isFallback);
      dragPreviewLine = new BMap.Polyline(
        points.map(([lng, lat]) => new BMap.Point(lng, lat)),
        {
          strokeColor: degraded ? cssVar("--el-color-warning", "#E6A23C") : cssVar("--el-color-danger", "#CC0029"),
          strokeWeight: 4,
          strokeOpacity: 0.8,
          strokeStyle: degraded ? "dashed" : "solid",
        }
      );
      map.value.addOverlay(dragPreviewLine);
    }
  } catch {
    // 拖拽预览失败不阻断拖派
  }
}

/** 拖拽松手：命中订单 → 冲突校验 → 调既有派单端点 */
async function onTruckDragEnd(truck: LocationRecordItem, marker: any) {
  if (dragPreviewLine && map.value) {
    map.value.removeOverlay(dragPreviewLine);
    dragPreviewLine = null;
  }
  dragHighlightOrderId = null;
  if (truckState(truck) !== "available") {
    renderTrucks();
    return;
  }
  const point = marker.getPosition?.();
  if (!point) return;
  const order = hitTestOrderAt(point);
  if (!order) return;
  const conflict = checkDragConflict(truck, order);
  if (conflict) {
    ElMessage.warning(conflict);
    renderTrucks();
    return;
  }
  try {
    await DispatchAPI.assign({ orderIds: [order.id], truckId: String(truck.businessId) });
    ElMessage.success(`订单 ${order.orderNo || order.id} 派单成功`);
    await loadAll();
  } catch {
    // 后端错误双重校验，由拦截器提示；复位 marker 到原位置
    renderTrucks();
  }
}

/** 候选线批量沿道路规划（主选线 + 最多 9 候选线，一次 batch ≤10 对） */
async function renderCandidatePaths(entries: Array<{ polyline: any; lineId: string; start: any; end: any }>) {
  if (!entries.length || !BMap) return;
  const pairs = entries.slice(0, BATCH_ROUTE_LIMIT).map((entry) => {
    const o = bd09ToWgs84(entry.start.lng, entry.start.lat);
    const d = bd09ToWgs84(entry.end.lng, entry.end.lat);
    return { origin: `${o.lng},${o.lat}`, destination: `${d.lng},${d.lat}` };
  });
  try {
    const items = await GeoAPI.drivingRouteBatch(pairs);
    items.forEach((item, index) => {
      const entry = entries[index];
      if (!item?.route || lineOverlays.get(entry.lineId) !== entry.polyline) return;
      const points = item.route.polylinePoints?.filter((p) => Array.isArray(p) && p.length >= 2);
      if (points && points.length > 1) {
        entry.polyline.setPath(points.map(([lng, lat]) => new BMap.Point(lng, lat)));
      }
      if (item.fallback || item.route.isFallback) {
        entry.polyline.setStrokeStyle({ color: cssVar("--el-color-danger", "#CC0029"), width: 2, opacity: 0.5 });
        entry.polyline.setTitle("路径规划降级：直线近似");
      }
    });
  } catch {
    // 批量失败保留直线，不打断线路渲染
  }
}

/** 框选：按屏幕像素矩形收集落入选框的订单 marker */
function applyBoxSelect() {
  const instance = map.value;
  if (!instance?.pointToPixel) return;
  const left = Math.min(boxSelect.value.x1, boxSelect.value.x2);
  const right = Math.max(boxSelect.value.x1, boxSelect.value.x2);
  const top = Math.min(boxSelect.value.y1, boxSelect.value.y2);
  const bottom = Math.max(boxSelect.value.y2, boxSelect.value.y1);
  if (right - left < 8 || bottom - top < 8) return;
  const picked: string[] = [];
  for (const item of orders.value) {
    const marker = orderMarkers.get(item.id);
    if (!marker?.getPosition) continue;
    const p = instance.pointToPixel(marker.getPosition());
    if (p.x >= left && p.x <= right && p.y >= top && p.y <= bottom) picked.push(item.id);
  }
  if (picked.length > BOX_SELECT_LIMIT) {
    ElMessage.warning(`请缩小范围，最多批量 ${BOX_SELECT_LIMIT} 单`);
    return;
  }
  boxSelectedOrders.value = picked;
}

function clearBoxSelection() {
  boxSelectedOrders.value = [];
  boxAssignTruckId.value = "";
}

/** 框选一键批量派单：逐单构造派单表单，后端逐条返回不整批回滚 */
async function doBoxAssign() {
  if (!boxSelectedOrders.value.length || !boxAssignTruckId.value) return;
  boxAssigning.value = true;
  try {
    const forms: DispatchAssignParams[] = boxSelectedOrders.value.map((orderId) => ({
      orderIds: [orderId],
      truckId: boxAssignTruckId.value,
    }));
    const res = await DispatchAPI.assignBatch(forms);
    if (res.failCount > 0) {
      const failed = (res.items ?? []).filter((i) => !i.success).map((i) => i.error || "未知原因");
      ElMessage.warning(`成功 ${res.successCount} 单，失败 ${res.failCount} 单：${failed.slice(0, 3).join("；")}`);
    } else {
      ElMessage.success(`批量派单成功 ${res.successCount} 单`);
    }
    clearBoxSelection();
    await loadAll();
  } catch {
    // 错误由请求拦截器提示
  } finally {
    boxAssigning.value = false;
  }
}

/** Shift + 拖拽框选地图事件绑定（容器级 DOM 事件，不影响地图自身拖拽缩放） */
function bindBoxSelectEvents() {
  const mapEl = mapRef.value;
  // 绑到地图外层容器：框选矩形与容器同坐标系，且不被地图内部事件拦截
  const container = mapEl?.parentElement ?? mapEl;
  if (!container || boxSelectCleanup) return;
  const onKeyDown = (e: KeyboardEvent) => {
    if (e.key === "Shift") boxSelect.value.shift = true;
  };
  const onKeyUp = (e: KeyboardEvent) => {
    if (e.key === "Shift") boxSelect.value.shift = false;
  };
  const onMouseDown = (e: MouseEvent) => {
    if (!boxSelect.value.shift || e.button !== 0) return;
    const rect = container.getBoundingClientRect();
    boxSelect.value.active = true;
    boxSelect.value.x1 = boxSelect.value.x2 = e.clientX - rect.left;
    boxSelect.value.y1 = boxSelect.value.y2 = e.clientY - rect.top;
    // 框选期间禁掉地图拖拽，避免选框与地图平移抢手势
    map.value?.disableDragging?.();
    syncBoxRect();
    e.preventDefault();
  };
  const onMouseMove = (e: MouseEvent) => {
    if (!boxSelect.value.active) return;
    const rect = container.getBoundingClientRect();
    boxSelect.value.x2 = e.clientX - rect.left;
    boxSelect.value.y2 = e.clientY - rect.top;
    syncBoxRect();
  };
  const onMouseUp = () => {
    if (!boxSelect.value.active) return;
    boxSelect.value.active = false;
    map.value?.enableDragging?.();
    applyBoxSelect();
  };
  window.addEventListener("keydown", onKeyDown);
  window.addEventListener("keyup", onKeyUp);
  container.addEventListener("mousedown", onMouseDown);
  window.addEventListener("mousemove", onMouseMove);
  window.addEventListener("mouseup", onMouseUp);
  boxSelectCleanup = () => {
    window.removeEventListener("keydown", onKeyDown);
    window.removeEventListener("keyup", onKeyUp);
    container.removeEventListener("mousedown", onMouseDown);
    window.removeEventListener("mousemove", onMouseMove);
    window.removeEventListener("mouseup", onMouseUp);
  };
}

/** 百度 MarkerClusterer 聚类（库不可用或 GL 不兼容时降级普通 marker） */
async function applyCluster() {
  const instance = map.value;
  if (!instance || !BMap) return;
  if (clusterOverlay) {
    clusterOverlay.clearMarkers?.();
    clusterOverlay = null;
  }
  const Clusterer = await loadMarkerClusterer();
  if (!Clusterer || !map.value) return;
  try {
    clusterOverlay = new Clusterer(instance, {
      markers: [...orderMarkers.values(), ...truckMarkers.values()],
      gridSize: 60,
      maxZoom: 14,
    });
  } catch {
    clusterOverlay = null;
  }
}

/**
 * 车辆三态图标：百度默认 Marker 是红色水滴，与订单红水滴撞色导致车货不分。
 * 车辆改为三态色实心圆点（白描边），订单保留红水滴，地图上一眼可分。
 * 用 canvas 生成 PNG dataURL，每态只生成一次缓存（勿改 baidu-map 封装，避让在途认领）。
 */
const truckIconCache: Partial<Record<TruckState, any>> = {};
function truckIcon(state: TruckState): any {
  const cached = truckIconCache[state];
  if (cached) return cached;
  const size = 22;
  const canvas = document.createElement("canvas");
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext("2d");
  if (ctx && BMap) {
    ctx.beginPath();
    ctx.arc(size / 2, size / 2, size / 2 - 2, 0, Math.PI * 2);
    ctx.fillStyle = TRUCK_STATE_COLOR[state];
    ctx.fill();
    ctx.lineWidth = 2;
    ctx.strokeStyle = "#ffffff";
    ctx.stroke();
    const icon = new BMap.Icon(
      canvas.toDataURL("image/png"),
      new BMap.Size(size, size),
      { anchor: new BMap.Size(size / 2, size / 2) }
    );
    truckIconCache[state] = icon;
    return icon;
  }
  return null;
}

const truckCards = computed<TruckCardVM[]>(() => {
  const cards: TruckCardVM[] = [];
  // 1) 有实时定位的车辆，档案补载重/容积/车队
  trucks.value.forEach((item) => {
    const truckId = item.businessId == null ? "" : String(item.businessId);
    const archive = truckArchives.value.get(truckId);
    const online = isTruckOnline(item);
    const load = archive?.allowableLoad;
    const volume = archive?.allowableVolume;
    let matchLabel = "载重未知";
    let matchTag: TruckCardVM["matchTag"] = "info";
    let overLimit = false;
    if (load != null && Number(load) > 0) {
      if (selectedWeight.value > Number(load)) {
        matchLabel = "超重";
        matchTag = "danger";
        overLimit = true;
      } else if (volume != null && Number(volume) > 0 && selectedVolume.value > Number(volume)) {
        matchLabel = "超容积";
        matchTag = "warning";
        overLimit = true;
      } else {
        matchLabel = "可装";
        matchTag = "success";
      }
    }
    const onDuty = Boolean(item.transportTaskId);
    const state = truckState(item);
    // 就近距离：车辆 WGS84 原始坐标 → 装货网点，直线仅用于排序，非计费里程
    const origin = startOrgCoord.value;
    const distanceKm =
      origin != null
        ? haversineKm(Number(item.latitude), Number(item.longitude), origin.lat, origin.lng)
        : null;
    cards.push({
      key: `${item.businessId}#${item.businessType}`,
      label: item.licensePlate || item.name || truckId || "-",
      live: item,
      online,
      statusLabel: TRUCK_STATE_LABEL[state],
      statusTag: state === "available" ? "success" : state === "onDuty" ? "warning" : "info",
      matchLabel,
      matchTag,
      selectable: online && !overLimit,
      disabledReason: !online
        ? "GPS 离线，禁止派单（FR-36 口径）"
        : overLimit
          ? "已选订单超出准载限制，禁止派单（DSP-04 口径）"
          : "",
      onDuty,
      allowableLoad: load,
      allowableVolume: volume,
      fleetName: archive?.fleet?.name,
      truckTypeName: archive?.truckType?.name,
      distanceKm,
    });
  });
  // 2) 有档案但无实时定位的车辆：无定位禁选，置底保留档案可见性
  truckArchives.value.forEach((archive, truckId) => {
    if (trucks.value.some((item) => String(item.businessId ?? "") === truckId)) return;
    cards.push({
      key: `archive#${truckId}`,
      label: archive.licensePlate || truckId,
      live: null,
      online: false,
      statusLabel: "无定位",
      statusTag: "info",
      matchLabel: "载重未知",
      matchTag: "info",
      selectable: false,
      disabledReason: "无实时定位，禁止派单（FR-36 口径）",
      onDuty: false,
      allowableLoad: archive.allowableLoad,
      allowableVolume: archive.allowableVolume,
      fleetName: archive.fleet?.name,
      truckTypeName: archive.truckType?.name,
      distanceKm: null,
    });
  });
  // 排序：可派空闲 → 在途 → 不可派（离线/超限/无定位）；同档内按距装货网点就近升序，无距离置底
  const rank = (card: TruckCardVM) => (card.selectable ? (card.onDuty ? 1 : 0) : 2);
  return cards.sort((a, b) => {
    const rankDiff = rank(a) - rank(b);
    if (rankDiff !== 0) return rankDiff;
    if (a.distanceKm == null && b.distanceKm == null) return 0;
    if (a.distanceKm == null) return 1;
    if (b.distanceKm == null) return -1;
    return a.distanceKm - b.distanceKm;
  });
});

const visibleTruckCards = computed(() =>
  assignableOnly.value ? truckCards.value.filter((card) => card.selectable) : truckCards.value
);

/** 地图空态：订单与车辆定位均无数据时给引导（加载中或加载失败时不显示，避免误报空态） */
const mapEmpty = computed(() => !loading.value && !boardError.value && orders.value.length === 0 && trucks.value.length === 0);

function isActiveTruck(card: TruckCardVM): boolean {
  return Boolean(
    activeTruck.value && card.live && `${activeTruck.value.businessId}#${activeTruck.value.businessType}` === card.key
  );
}

/** 右栏点选车辆（与地图点选同一入口，回写派单下拉） */
function pickTruckCard(card: TruckCardVM) {
  if (!card.selectable) {
    ElMessage.warning(card.disabledReason || "该车辆当前不可派");
    return;
  }
  if (card.live) {
    selectTruck(card.live);
  }
}

function hasCoord(item: DispatchOrderPoint): boolean {
  return Number.isFinite(Number(item.longitude)) && Number.isFinite(Number(item.latitude));
}

// ===== 数据加载 =====
async function loadBoard() {
  const data: DispatchBoard = await DispatchAPI.board();
  orders.value = data?.orders ?? [];
  lines.value = data?.lines ?? [];
  summary.value = data?.summary ?? { pendingOrderCount: 0, lineCount: 0, orgCount: 0 };
}

async function loadTrucks() {
  // 车辆实时点由 itxinfei-logistics-netty 公开端点提供（定位职责单一，不经调度聚合转发），出参已附 BD09 坐标
  const list = await TraceAPI.latestAll({ type: "truck" });
  trucks.value = list ?? [];
}

/** 车辆档案全量（分页拉取，补载重/容积/车队供右栏匹配；档案变更低频，仅首载+手动刷新） */
async function loadTruckArchives() {
  const res = await TruckAPI.page({ page: 1, pageSize: 200 });
  const map = new Map<string, TruckRecord>();
  (res?.items ?? []).forEach((item) => map.set(String(item.id), item));
  truckArchives.value = map;
}

async function loadAll() {
  loading.value = true;
  boardError.value = false;
  try {
    await loadBoard();
    await loadTrucks();
    // 档案拉取失败不阻断工作台：右栏降级为"载重未知"
    await loadTruckArchives().catch(() => {});
    await nextTick();
    renderAll();
  } catch {
    // 主数据加载失败：拦截器统一弹提示，这里标记错误态供地图区渲染重试入口
    boardError.value = true;
  } finally {
    loading.value = false;
  }
}

// ===== 改派联动（《85》批 22）=====
/** 面板默认折叠：不进页面不拉数，展开才请求，收起即停倒计时时钟 */
const showReassign = ref(false);
const reassignLoading = ref(false);
const reassignError = ref("");
const reassignLoaded = ref(false);
const reassignPendingList = ref<ReassignPendingTask[]>([]);
const statusLinkage = ref<StatusLinkageVO>({ faultTrucks: [], offDutyDrivers: [] });
const reassignNow = ref(Date.now());
let reassignClock: number | null = null;

const reassignTagType = computed<"danger" | "info">(() =>
  reassignPendingList.value.length ? "danger" : "info"
);
const reassignTagText = computed(() => {
  if (reassignPendingList.value.length) return `${reassignPendingList.value.length} 个任务待处理`;
  return reassignLoaded.value ? "无挂起" : "未加载";
});

function startReassignClock() {
  stopReassignClock();
  reassignNow.value = Date.now();
  reassignClock = window.setInterval(() => {
    reassignNow.value = Date.now();
  }, 1000);
}

function stopReassignClock() {
  if (reassignClock != null) {
    window.clearInterval(reassignClock);
    reassignClock = null;
  }
}

function toggleReassignPanel() {
  showReassign.value = !showReassign.value;
  if (showReassign.value) {
    startReassignClock();
    // 首次展开或上次失败才重新拉；重复展开保留已加载结果，由「刷新」手动更新
    if (!reassignLoaded.value || reassignError.value) {
      void loadReassignPending();
    }
  } else {
    stopReassignClock();
  }
}

async function loadReassignPending() {
  reassignLoading.value = true;
  reassignError.value = "";
  // 车辆/司机源头状态独立降级：任一查询失败不影响挂起任务清单的展示与重试
  void LoadPlanAPI.statusLinkage()
    .then((result) => {
      statusLinkage.value = result ?? { faultTrucks: [], offDutyDrivers: [] };
    })
    .catch(() => {
      statusLinkage.value = { faultTrucks: [], offDutyDrivers: [] };
    });
  try {
    // 上限 200：面板只作「发现入口」，全量由配载方案页/后台处理
    reassignPendingList.value = (await LoadPlanAPI.reassignPending(200)) ?? [];
    reassignLoaded.value = true;
  } catch {
    // 失败由拦截器统一提示，这里补错误态供面板内重试
    reassignError.value = "改派挂起数据加载失败，请重试";
    reassignPendingList.value = [];
  } finally {
    reassignLoading.value = false;
  }
}

/** 车辆展示：优先档案车牌，档案缺失回退车辆 id（不编造名称） */
function truckPlateOf(truckId?: string): string {
  if (!truckId) return "-";
  return truckArchives.value.get(String(truckId))?.licensePlate || String(truckId);
}

/** 机构 id 原样展示（后端未提供名称字段），超长由列省略号 + tooltip 兜住 */
function orgShort(orgId?: string): string {
  return orgId ? String(orgId) : "-";
}

/** 运输任务状态文案（TransportTaskStatus：1待执行 2进行中 3待确认 4已完成 5已取消） */
const TASK_STATUS_TEXT: Record<number, string> = {
  1: "待执行",
  2: "进行中",
  3: "待确认",
  4: "已完成",
  5: "已取消",
};

function taskStatusText(status?: number): string {
  if (status == null) return "-";
  return TASK_STATUS_TEXT[status] || String(status);
}

function taskStatusTag(status?: number): "warning" | "primary" | "success" | "info" {
  if (status === 1) return "warning";
  if (status === 2) return "primary";
  if (status === 4) return "success";
  return "info";
}

function graceMs(item: ReassignPendingTask): number | null {
  return item.graceUntil ? parseBackendTime(item.graceUntil) : null;
}

/** 宽限是否已到期（到期仍留在列表＝等待定时任务转人工） */
function isGraceDue(item: ReassignPendingTask): boolean {
  const ms = graceMs(item);
  return ms != null && ms - reassignNow.value <= 0;
}

/** 宽限倒计时：秒级精度足够（定时任务 cron 分钟级），并标注具体到期时间 */
function graceCountdown(item: ReassignPendingTask): string {
  const ms = graceMs(item);
  if (ms == null) return String(item.graceUntil);
  const diff = ms - reassignNow.value;
  const totalSec = Math.floor(Math.abs(diff) / 1000);
  const mm = Math.floor(totalSec / 60);
  const ss = totalSec % 60;
  const span = mm > 0 ? `${mm} 分 ${ss} 秒` : `${ss} 秒`;
  return diff <= 0 ? `已到期 ${span}（${formatReportTime(item.graceUntil)}）` : `${span}后到期（${formatReportTime(item.graceUntil)}）`;
}

/**
 * 实时位置订阅：首载由 loadTrucks 拉全量（含车牌/在线状态档案），
 * 之后由单例 SSE store 推送 500ms 聚合业务帧驱动 marker 平滑移动；
 * SSE 不可用时 store 自动切 10s 轮询 /api/gps/latest-batch 兜底。
 */
function startPolling() {
  vehicleLocation.start([], POLL_INTERVAL_MS);
}

function stopPolling() {
  vehicleLocation.stop();
}

// SSE 帧到达时把 BD09 坐标合并进 trucks 行并重绘车辆 marker（不重建覆盖物，平滑过渡）
watch(
  () => vehicleLocation.locations,
  (map) => {
    if (!Object.keys(map).length) return;
    let changed = false;
    trucks.value = trucks.value.map((item) => {
      const live = map[String(item.businessId)];
      if (!live || live.bd09Lng === undefined || live.bd09Lat === undefined) return item;
      if (item.bd09Lng === live.bd09Lng && item.bd09Lat === live.bd09Lat) return item;
      changed = true;
      return {
        ...item,
        bd09Lng: String(live.bd09Lng),
        bd09Lat: String(live.bd09Lat),
        reportTime: live.locateTime ? String(live.locateTime) : item.reportTime,
      };
    });
    if (changed) renderTrucks();
  },
  { deep: false }
);

// ===== 地图信息窗（旧 baidu-map 封装无 InfoWindow 能力，本页直连 BMapGL，勿随封装搬迁） =====
/** InfoWindow 直接吃 innerHTML，后端字段先转义防注入/破版 */
function escapeHtml(value: unknown): string {
  return String(value ?? "").replace(
    /[&<>"']/g,
    (ch) =>
      ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[ch] as string
  );
}

/** 上报/业务时间紧凑展示（yyyy-MM-dd HH:mm），无法解析回退占位 */
function formatReportTime(value?: string): string {
  const ms = parseBackendTime(value);
  if (ms == null) return "-";
  const d = new Date(ms);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/**
 * 信息窗统一骨架。
 * 注意：百度 BMap 的 InfoWindow 是 JS 注入到地图容器里的，节点不带 scoped 的 data-v 标记，
 * 组件 scoped 样式管不到，所以这里用 page.scss 里的 `.map-info*` 全局类（不要写内联 style）。
 */
function openInfoWindow(point: any, title: string, rows: Array<[string, unknown]>): void {
  const instance = map.value;
  if (!instance || !BMap || !point) return;
  const rowsHtml = rows
    .map(([label, value]) => {
      const text =
        value === null || value === undefined || value === "" ? "-" : escapeHtml(value);
      return `<div class="map-info__row">
        <span class="map-info__label">${escapeHtml(label)}</span>
        <span class="map-info__value">${text}</span>
      </div>`;
    })
    .join("");
  const html = `<div class="map-info">
    <div class="map-info__title map-info__title--accent">${escapeHtml(title)}</div>
    ${rowsHtml}
  </div>`;
  instance.openInfoWindow(new BMap.InfoWindow(html, { width: 280 }), point);
}

/** 车辆详情：右侧 360px 抽屉（含档案载重/容积增强，不遮挡地图操作） */
function openTruckInfo(item: LocationRecordItem): void {
  openTruckDetail(item);
}

/** 订单详情：右侧 360px 抽屉（《90》§SPEC-3.1，替代原 InfoWindow） */
function openOrderInfo(item: DispatchOrderPoint, point: any): void {
  openOrderDetail(item, point);
}

/** 线路信息窗（estimatedTime 线路档案未给单位，不臆造，原值展示） */
function openLineInfo(line: DispatchLine, point: any): void {
  openInfoWindow(point, line.name || "运输线路", [
    ["起点网点", line.startOrgName],
    ["目的网点", line.endOrgName],
    ["里程", line.distance != null ? `${line.distance} km` : "-"],
    ["预计时长", line.estimatedTime],
  ]);
}

// ===== 地图渲染 =====
/** 演示模式不拉 AK、不加载 SDK，模板改渲染示意底图 */
const isDemoMode = isDemo;

async function initMap() {
  if (!mapRef.value) return;
  if (isDemoMode) return;
  const { ak } = await MapConfigAPI.get();
  if (!ak) {
    mapError.value = "未配置百度地图 AK（后端 map-config-manager 返回 ak 为空）";
    return;
  }
  BMap = await loadBaiduMap(ak);
  const instance = new BMap.Map(mapRef.value, { enableMapClick: false });
  instance.centerAndZoom(new BMap.Point(104.19, 35.86), 5);
  instance.enableScrollWheelZoom(true);
  map.value = instance;
  fenceLayerReady.value = true;
  bindBoxSelectEvents();
}

function renderAll() {
  renderOrders();
  renderTrucks();
  renderLines();
  fitView();
  void applyCluster();
}

function renderOrders() {
  const instance = map.value;
  if (!instance) return;
  // 清掉旧点，避免筛选后残留；先清聚类器持有的旧 marker 引用
  clusterOverlay?.clearMarkers?.();
  clusterOverlay = null;
  orderMarkers.forEach((marker) => instance.removeOverlay(marker));
  orderMarkers.clear();

  orders.value.forEach((item) => {
    if (!hasCoord(item)) return;
    // 网点坐标 WGS84 落库，百度地图渲染前转 BD09，否则数百米偏移
    const bd = wgs84ToBd09(Number(item.longitude), Number(item.latitude));
    const point = new BMap.Point(bd.lng, bd.lat);
    const marker = createLabeledMarker(instance, BMap, point,
      `${item.orderNo || item.id}（${item.currentOrgName ?? ""}）`, {
        background: "#f56c6c",
        offset: [12, -12],
        onClick: () => {
          activeOrderId.value = item.id;
          openOrderInfo(item, point);
        },
      });
    orderMarkers.set(item.id, marker);
  });
}

function renderTrucks() {
  const instance = map.value;
  if (!instance) return;

  trucks.value.forEach((item) => {
    const lng = Number(item.bd09Lng);
    const lat = Number(item.bd09Lat);
    if (!Number.isFinite(lng) || !Number.isFinite(lat)) return;
    const key = `${item.businessId}#${item.businessType}`;
    const point = new BMap.Point(lng, lat);
    const state = truckState(item);
    const exist = truckMarkers.get(key);
    if (exist) {
      moveMarker(exist, point);
      // GL 版 Label 是独立覆盖物，moveMarker 只移动 Marker：车牌标签/底色须手动同步，
      // 否则轮询后车点移动、标签滞留旧位置，在线状态变色也不刷新
      exist.__label?.setPosition?.(point);
      exist.__truck = item;
      exist.__label?.setStyle?.({ background: TRUCK_STATE_COLOR[state] });
      // 在线状态变化时换圆点图标（离线灰 → 在线绿）+ 同步拖拽权限
      if (exist.__state !== state) {
        const icon = truckIcon(state);
        if (icon) exist.setIcon(icon);
        exist.__state = state;
        if (state === "available") exist.enableDragging?.();
        else exist.disableDragging?.();
      }
      return;
    }
    const marker = createLabeledMarker(instance, BMap, point, item.licensePlate || item.name || "车辆", {
      // 三态着色：绿=在线空闲 / 橙=在途 / 灰=离线（圆点图标 + 车牌标签同色）
      background: TRUCK_STATE_COLOR[state],
      onClick: () => {
        // 实时坐标会替换数据行，点击时取回挂的最新行，避免抽屉展示过期快照
        const latest = (marker as any).__truck ?? item;
        selectTruck(latest);
        openTruckInfo(latest);
      },
    });
    // 替换默认红水滴为三态圆点，避免与订单红水滴撞色
    const icon = truckIcon(state);
    if (icon) marker.setIcon(icon);
    (marker as any).__truck = item;
    (marker as any).__state = state;
    // 拖拽派单（《90》§SPEC-3.4）：监听统一挂一次，在途/离线车禁拖并提示冲突；
    // 车辆后续由离线变在线时只需 enableDragging，不会缺少监听
    marker.addEventListener?.("dragging", (e: any) => void onTruckDragMove(e?.point ?? marker.getPosition?.()));
    marker.addEventListener?.("dragend", () => void onTruckDragEnd((marker as any).__truck ?? item, marker));
    if (state === "available") {
      marker.enableDragging?.();
    } else {
      marker.disableDragging?.();
      marker.setTitle?.(state === "onDuty" ? "车辆在途，不可拖派" : "车辆离线，无法派单");
    }
    truckMarkers.set(key, marker);
  });
  syncTruckHighlight();
}

/** 车辆标注显示名 */
function truckLabel(item: LocationRecordItem): string {
  return item.licensePlate || item.name || (item.businessId == null ? "-" : String(item.businessId));
}

/**
 * 选中车辆（地图点选的快捷入口）
 *
 * 同时回写派单弹窗的下拉，避免「地图选了、下拉还空」的两处状态不一致；
 * 选中后给标注描边高亮，否则用户无法确认自己到底点没点上。
 */
function selectTruck(item: LocationRecordItem) {
  activeTruck.value = item;
  selectedTruckId.value = item.businessId == null ? "" : String(item.businessId);
  syncTruckHighlight();
  ElMessage.success(`已选择车辆 ${truckLabel(item)}`);
}

/** 同步地图车辆标注的选中态描边 */
function syncTruckHighlight() {
  const activeKey = activeTruck.value
    ? `${activeTruck.value.businessId}#${activeTruck.value.businessType}`
    : "";
  truckMarkers.forEach((marker, key) => highlightMarker(marker, key === activeKey));
}

/** 车辆下拉远程搜索（车牌模糊） */
async function searchTrucks(keyword: string) {
  truckLoading.value = true;
  try {
    const res = await TruckAPI.page({
      page: 1,
      pageSize: 50,
      licensePlate: keyword?.trim() || undefined,
    });
    truckOptions.value = res?.items ?? [];
  } catch {
    // 搜索失败由拦截器统一提示，选项清空避免残留上次结果
    truckOptions.value = [];
  } finally {
    truckLoading.value = false;
  }
}

/**
 * 线路渲染：每条线路独立 Polyline，随勾选订单的起始网点联动。
 *
 * - 未勾选订单：不铺线。全国线路一次性全画且共用一条折线时首尾乱连，
 *   用户根本看不懂地图在表达什么（调度工作台核心槽点）；
 * - 勾选后：只画「该货所在网点 → 各目的网点」的候选线，语义=这批货能走哪些线；
 * - 主选线路（派单目的线）心飞红加粗，其余浅灰；点击线条开窗并聚焦该线。
 */
function renderLines() {
  const instance = map.value;
  if (!instance) return;
  lineOverlays.forEach((overlay) => instance.removeOverlay(overlay));
  lineOverlays.clear();
  const orgId = startOrgId.value;
  if (!orgId) return;
  const pathEntries: Array<{ polyline: any; lineId: string; start: any; end: any }> = [];
  lines.value.forEach((line) => {
    if (line.startOrgId !== orgId) return;
    const start = lineOrgCoord(line.startOrgId, line.startOrgLng, line.startOrgLat);
    const end = lineOrgCoord(line.endOrgId, line.endOrgLng, line.endOrgLat);
    if (!start || !end) return;
    const isTarget = targetLine.value?.id === line.id;
    const polyline = new BMap.Polyline([start, end], {
      strokeColor: isTarget ? "#CC0029" : cssVar("--el-color-info", "#909399"),
      strokeWeight: isTarget ? 3 : 2,
      strokeOpacity: isTarget ? 0.9 : 0.4,
    });
    polyline.addEventListener("click", () => {
      // 信息窗锚在线路中点，视野收至起终两点
      const midpoint = new BMap.Point((start.lng + end.lng) / 2, (start.lat + end.lat) / 2);
      openLineInfo(line, midpoint);
      instance.setViewport([start, end]);
    });
    instance.addOverlay(polyline);
    lineOverlays.set(String(line.id), polyline);
    // 主选线优先放批量队列首位；候选线（最多 9 条）同批走后端 RouteAPI，全部沿道路渲染
    pathEntries.push({ polyline, lineId: String(line.id), start, end });
  });
  if (pathEntries.length) {
    pathEntries.sort((a, b) => (a.lineId === targetLine.value?.id ? -1 : b.lineId === targetLine.value?.id ? 1 : 0));
    void renderCandidatePaths(pathEntries);
  }
}

/** 线路端点坐标：优先线路自带机构坐标，缺失时回退从待调度订单反查（同一 WGS84 源，渲染前转 BD09） */
function lineOrgCoord(orgId: string | undefined, lng?: string, lat?: string): any | null {
  if (orgId && Number.isFinite(Number(lng)) && Number.isFinite(Number(lat))) {
    const bd = wgs84ToBd09(Number(lng), Number(lat));
    return new BMap.Point(bd.lng, bd.lat);
  }
  if (orgId) {
    const order = orders.value.find((item) => item.currentOrgId === orgId);
    if (order && hasCoord(order)) {
      const bd = wgs84ToBd09(Number(order.longitude), Number(order.latitude));
      return new BMap.Point(bd.lng, bd.lat);
    }
  }
  return null;
}

function fitView() {
  const instance = map.value;
  if (!instance) return;
  const points: any[] = [];
  orderMarkers.forEach((marker) => {
    const position = marker?.getPosition?.();
    if (position) points.push(position);
  });
  truckMarkers.forEach((marker) => {
    const position = marker?.getPosition?.();
    if (position) points.push(position);
  });
  fitViewport(instance, points);
}

/** 勾选聚焦：视野收至所选订单点 + 候选线路端点；连续追加勾选不跳动（仅 0→有 时触发） */
function focusSelection() {
  const instance = map.value;
  if (!instance) return;
  const points: any[] = [];
  selected.value.forEach((id) => {
    const position = orderMarkers.get(id)?.getPosition?.();
    if (position) points.push(position);
  });
  lineOverlays.forEach((polyline) => {
    (polyline.getPath?.() ?? []).forEach((point: any) => points.push(point));
  });
  fitViewport(instance, points);
}

// ===== 交互 =====
function toggleSelectAll(checked: boolean) {
  selected.value = checked ? filteredOrders.value.map((item) => item.id) : [];
}

watch(selected, (next, prev) => {
  const ids = new Set(filteredOrders.value.map((item) => item.id));
  selectAll.value = next.length > 0 && next.every((id) => ids.has(id));
  // 勾选变化 → 候选线路重铺；0→有 聚焦本批货与候选线，清空 → 回全图
  renderLines();
  const prevCount = prev?.length ?? 0;
  if (prevCount === 0 && next.length > 0) {
    focusSelection();
  } else if (prevCount > 0 && next.length === 0) {
    fitView();
  }
});

function openAssign() {
  if (!selected.value.length) {
    ElMessage.warning("请先勾选待调度订单");
    return;
  }
  // 勾选订单须同一起始网点，否则后端无法确定唯一线路
  const orgIds = new Set(
    orders.value.filter((item) => selected.value.includes(item.id)).map((item) => item.currentOrgId)
  );
  if (orgIds.size > 1) {
    ElMessage.warning("勾选订单须为同一网点的入库订单，请按网点分别派单");
    return;
  }
  // 车辆改为弹窗内下拉选择，地图上已点选时作为默认值带出（地图点选只是快捷方式）
  if (activeTruck.value) {
    selectedTruckId.value = String(activeTruck.value.businessId ?? "");
  }
  if (!truckOptions.value.length) {
    searchTrucks("");
  }
  assignVisible.value = true;
}

async function doAssign() {
  const truckId =
    selectedTruckId.value ||
    (activeTruck.value ? String(activeTruck.value.businessId ?? "") : "");
  if (!truckId) {
    ElMessage.warning("请选择承运车辆");
    return;
  }
  // 兜底下拉选择的载重硬约束校验（右栏点选已在卡片层拦截；档案缺数据不阻断）
  const archive = truckArchives.value.get(truckId);
  if (archive?.allowableLoad != null && Number(archive.allowableLoad) > 0) {
    if (selectedWeight.value > Number(archive.allowableLoad)) {
      ElMessage.warning(
        `所选车辆准载 ${formatNum(archive.allowableLoad)} kg，超出已选订单总重，禁止派单`
      );
      return;
    }
    if (
      archive.allowableVolume != null &&
      Number(archive.allowableVolume) > 0 &&
      selectedVolume.value > Number(archive.allowableVolume)
    ) {
      ElMessage.warning(
        `所选车辆准载体积 ${formatNum(archive.allowableVolume)} m³，超出已选订单总体积，禁止派单`
      );
      return;
    }
  }
  assigning.value = true;
  try {
    const result = (await DispatchAPI.assign({
      orderIds: selected.value,
      truckId,
    })) as DispatchAssignResult;
    ElMessage.success(
      `派单成功：配载方案 ${result?.planId ?? "-"}，装载 ${result?.orderCount ?? 0} 张订单`
    );
    assignVisible.value = false;
    selected.value = [];
    await loadBoard();
    renderOrders();
    renderTrucks();
    renderLines();
    fitView();
    void applyCluster();
  } catch {
    // 失败（如订单状态已变化/车辆不可用）由拦截器统一提示；保留弹窗与勾选态供用户重试
  } finally {
    assigning.value = false;
  }
}

// ===== 生命周期 =====
onMounted(async () => {
  // 窄屏默认收起右栏（规格：三栏 <1440px 可折叠）
  showTruckPanel.value = window.innerWidth >= 1440;
  window.addEventListener("resize", handleDispatchResize);
  try {
    await initMap();
  } catch (error: any) {
    mapError.value = error?.message || "地图初始化失败";
  }
  await loadAll();
  startPolling();
});

// keepAlive：激活恢复数据与轮询，失活停轮询（与在途监控同模式）
onActivated(async () => {
  if (map.value) {
    try {
      await loadTrucks();
      renderTrucks();
    } catch {
      // 失败已由请求拦截器统一提示，保留旧数据
    }
  }
  startPolling();
});
onDeactivated(() => {
  stopPolling();
});

// 扫码定位订单：Q-2=A 不做扫车牌选车；派单归属与同网点校验保持不变（S11）
const dispatchSearchRef = ref<{ focus?: () => void } | null>(null);

function focusScan(): void {
  dispatchSearchRef.value?.focus?.();
  ElMessage.info("请扫订单条码，内容将自动填入搜索框");
}

const unregisterDispatchScan = registerScanHandler((code) => {
  if (!/^\d{6,24}$/.test(code)) {
    ElMessage.warning("请扫纯数字订单ID");
    return true;
  }
  keyword.value = code;
  const matched = filteredOrders.value;
  if (matched.length === 1) {
    selected.value = [matched[0].id];
    ElMessage.success("已定位并选中订单");
  } else if (matched.length > 1) {
    ElMessage.info(`匹配到 ${matched.length} 条订单，请手动选择`);
  } else {
    ElMessage.warning("当前待派列表未找到该订单");
  }
  return true;
});

onBeforeUnmount(() => {
  unregisterDispatchScan();
  stopPolling();
  stopReassignClock();
  window.removeEventListener("resize", handleDispatchResize);
  boxSelectCleanup?.();
  boxSelectCleanup = null;
  if (dragPreviewLine && map.value) {
    map.value.removeOverlay(dragPreviewLine);
  }
  dragPreviewLine = null;
  clusterOverlay?.clearMarkers?.();
  clusterOverlay = null;
  detailDrawerVisible.value = false;
  map.value = null;
});
</script>

<style lang="scss" scoped>
.dispatch-board {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  height: calc(100vh - 130px);

  // 三栏主体：左订单 / 中地图 / 右候选车辆
  &__main {
    display: flex;
    flex: 1;
    gap: var(--space-3);
    min-height: 0;
  }

  &__side {
    display: flex;
    flex-shrink: 0;
    flex-direction: column;
    width: 312px;
  }

  &__side-header {
    display: flex;
    gap: var(--space-2);
    align-items: center;
    justify-content: space-between;

    // 标题「待调度订单（0/2）」：窄空间省略防与按钮挤压，计数数字等宽不跳动
    > span {
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      font-variant-numeric: tabular-nums;
      white-space: nowrap;
    }

    :deep(.el-button) {
      flex-shrink: 0;
    }
  }

  &__stats {
    display: flex;
    flex-shrink: 0;
    flex-wrap: wrap;
    gap: var(--space-2);

    // 统计数字等宽，刷新跳变时标签不抖
    :deep(.el-tag) {
      font-variant-numeric: tabular-nums;
    }
  }

  &__search-wrap {
    display: flex;
    gap: var(--space-2);
    margin-bottom: var(--space-2);
  }

  &__search {
    flex: 1 1 0;
    min-width: 0;
    margin-bottom: 0;
  }

  &__list {
    flex: 1;
    min-height: 0;
    margin-top: var(--space-2);
  }

  &__group {
    display: flex;
    flex-direction: column;
    gap: var(--space-2);
    width: 100%;
  }

  &__order {
    display: flex;
    gap: var(--space-2);
    align-items: flex-start;
    padding: var(--space-2);
    cursor: pointer;
    border: 1px solid var(--el-border-color-lighter);
    border-radius: var(--radius-xs);

    // 勾选框与首行文字顶对齐（checkbox 默认固定高度会把首行往下顶）
    :deep(.el-checkbox) {
      height: auto;
      margin-right: 0;
    }

    &.is-active {
      background: var(--el-color-primary-light-9);
      border-color: var(--el-color-primary);
    }
  }

  &__order-body {
    flex: 1;
    min-width: 0;
    // Element Plus 的 .el-checkbox-group 默认 line-height:0（消除组内 checkbox 间隙），
    // 纯文本子行只恢复 font-size 会继承 0 行高被压没（订单号/收发人/货物消失），此处显式恢复
    line-height: 1.5;
  }

  // 长订单号单行省略，防撑破 320px 侧栏
  &__order-no {
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--font-aux);
    font-weight: var(--font-weight-semibold);
    font-variant-numeric: tabular-nums;
    white-space: nowrap;
  }

  // 发件人→收件人：块级单行省略。
  // 此前用 display:flex 包纯文本节点，文本失去换行/省略能力，长名字溢出挤压即「文字乱」根因
  &__order-meta {
    margin-top: var(--space-1);
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--el-font-size-extra-small);
    color: var(--el-text-color-secondary);
    white-space: nowrap;
  }

  &__order-org {
    display: flex;
    gap: var(--space-1);
    align-items: center;
    margin-top: var(--space-1);
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }

  &__order-warn {
    color: var(--el-color-warning);
  }

  // 订单卡货物摘要（board 聚合：件数/重量/体积）
  &__order-cargo {
    margin-top: var(--space-1);
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--font-tip);
    font-variant-numeric: tabular-nums;
    color: var(--el-text-color-regular);
    white-space: nowrap;

    &.is-empty {
      color: var(--el-text-color-placeholder);
    }
  }

  // 勾选聚合条（右栏载重匹配的输入源）
  &__agg {
    flex-shrink: 0;
    padding: var(--space-1) var(--space-2);
    margin-top: var(--space-2);
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--font-tip);
    font-variant-numeric: tabular-nums;
    color: var(--el-color-primary);
    white-space: nowrap;
    background: var(--el-color-primary-light-9);
    border-radius: var(--radius-xs);
  }

  // 右栏：候选车辆
  &__trucks {
    display: flex;
    flex-shrink: 0;
    flex-direction: column;
    width: 312px;
  }

  &__trucks-header {
    display: flex;
    align-items: center;
    justify-content: space-between;

    > span {
      overflow: hidden;
      font-variant-numeric: tabular-nums;
      white-space: nowrap;
    }
  }

  &__truck-list {
    flex: 1;
    min-height: 0;
  }

  &__truck {
    padding: var(--space-2);
    margin-bottom: var(--space-2);
    cursor: pointer;
    border: 1px solid var(--el-border-color-lighter);
    border-radius: var(--radius-xs);

    &.is-active {
      background: var(--el-color-primary-light-9);
      border-color: var(--el-color-primary);
    }

    // 不可派车辆弱化展示，悬停提示禁选原因
    &.is-disabled {
      cursor: not-allowed;
      opacity: 0.55;
    }
  }

  &__truck-top {
    display: flex;
    gap: var(--space-2);
    align-items: center;
    justify-content: space-between;
  }

  &__truck-plate {
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--font-aux);
    font-weight: var(--font-weight-semibold);
    white-space: nowrap;
  }

  &__truck-meta {
    margin-top: var(--space-1);
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
    white-space: nowrap;
  }

  &__truck-load {
    margin-top: var(--space-1);
    font-size: var(--font-tip);
    font-variant-numeric: tabular-nums;
    color: var(--el-text-color-regular);
  }

  &__truck-distance {
    display: flex;
    gap: var(--space-1);
    align-items: center;
    margin-top: var(--space-1);
    font-size: var(--font-tip);
    font-variant-numeric: tabular-nums;
    color: var(--el-color-danger);

    .el-icon {
      font-size: var(--font-tip);
    }
  }

  &__truck-badges {
    display: flex;
    gap: var(--space-1);
    margin-top: var(--space-1);
  }

  &__truck-selected {
    flex-shrink: 0;
    padding: var(--space-1) var(--space-2);
    margin-top: var(--space-2);
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--font-tip);
    color: var(--el-color-success);
    white-space: nowrap;
    background: var(--el-color-success-light-9);
    border-radius: var(--radius-xs);
  }

  &__map-card {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;

    // 卡片 body 撑满剩余高度，地图容器才有确定尺寸（height:100% 链不断）
    :deep(.el-card__body) {
      display: flex;
      flex: 1;
      flex-direction: column;
      min-height: 0;
    }
  }

  &__map-header {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-2) var(--space-3);
    align-items: center;
  }

  &__title {
    flex-shrink: 0;
    font-weight: var(--font-weight-semibold);
    white-space: nowrap;
  }

  &__legend {
    display: flex;
    /* 图例单独占一行：卡片头窄时不让它把标题和按钮挤成三行 */
    flex: 1 1 100%;
    flex-wrap: wrap;
    gap: var(--space-1) var(--space-3);
    align-items: center;
    order: 3;
    min-width: 0;
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }

  &__actions {
    display: flex;
    flex-shrink: 0;
    gap: var(--space-2);
    align-items: center;
    order: 2;
    margin-left: auto;
  }

  &__map-wrap {
    position: relative;
    flex: 1;
    min-height: 480px;
  }

  &__map {
    width: 100%;
    height: 100%;
    min-height: 480px;
    border-radius: var(--radius-xs);
  }

  // Shift + 拖拽框选矩形：叠在地图上，不接管鼠标事件
  &__box-select {
    position: absolute;
    z-index: 3;
    pointer-events: none;
    background: var(--el-color-primary-light-8);
    border: 1px dashed var(--el-color-primary);
    border-radius: var(--radius-xs);
  }

  // 框选批量操作栏：浮在地图左上，不遮挡底图拖拽
  &__batch-bar {
    position: absolute;
    top: var(--space-3);
    left: var(--space-3);
    z-index: 4;
    display: flex;
    gap: var(--space-2);
    align-items: center;
    padding: var(--space-2) var(--space-3);
    font-size: var(--font-tip);
    color: var(--text-title);
    background: var(--el-bg-color-overlay);
    border: 1px solid var(--el-border-color-light);
    border-radius: var(--radius-sm);
    box-shadow: var(--el-box-shadow-light);
  }

  &__batch-truck {
    width: 140px;
  }

  // 详情抽屉内快速派单区
  &__detail-section {
    margin-top: var(--space-4);
  }

  &__detail-title {
    margin-bottom: var(--space-2);
    font-size: var(--font-body);
    font-weight: var(--font-weight-semibold);
    color: var(--text-title);
  }

  &__detail-truck {
    width: 100%;
  }

  &__detail-assign {
    margin-top: var(--space-2);
  }

  // 无数据引导浮层：盖在地图上但不挡死（留出地图背景感知）
  &__map-empty {
    position: absolute;
    inset: 0;
    z-index: 2;
    display: flex;
    align-items: center;
    justify-content: center;
    background: var(--el-mask-color);
    border-radius: var(--radius-xs);
  }

  &__alert {
    margin-bottom: var(--space-2);
  }

  &__assign-alert {
    margin-top: var(--space-3);
  }

  // 配载预览区：试算结果表 + 原因码告警
  &__preview {
    min-height: var(--space-6);
    margin-top: var(--space-3);

    &-title {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
      align-items: center;
      margin-bottom: var(--space-2);
      font-size: var(--font-body);
      color: var(--text-title);
    }

    &-table {
      width: 100%;
    }

    // 车牌主行：单行省略，防长车牌撑破单元格
    &-plate {
      overflow: hidden;
      text-overflow: ellipsis;
      font-weight: var(--font-weight-semibold);
      white-space: nowrap;
    }

    // 副行「司机 · 件数」：弱化为辅信息，与原司机列/装载件数列同口径
    &-sub {
      // 原 margin-top:2px 无对应 token，删除后由行高自然分隔
      overflow: hidden;
      text-overflow: ellipsis;
      font-size: var(--el-font-size-extra-small);
      color: var(--el-text-color-secondary);
      white-space: nowrap;
    }

    &-issue {
      margin-top: var(--space-2);
    }

    &-empty {
      padding: var(--space-4) 0;
      font-size: var(--font-aux);
      color: var(--text-caption);
      text-align: center;
    }
  }

  // 派单弹窗车辆下拉：撑满描述项宽度，避免窄栏被挤成两三字符
  &__truck-select {
    width: 100%;
    max-width: 320px;
  }

  // 下拉项右侧的车队/车型副标题，右对齐弱化
  &__truck-option-meta {
    float: right;
    margin-left: var(--space-3);
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }

  &__truck-hint {
    margin-top: var(--space-1);
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }

  // 改派联动面板（《85》批 22）：折叠条 + 展开表格，配色只用 token
  &__reassign {
    flex-shrink: 0;
  }

  &__reassign-bar {
    display: flex;
    gap: var(--space-2);
    align-items: center;
    padding: var(--space-2) var(--space-3);
    cursor: pointer;
    background: var(--el-bg-color-overlay);
    border: 1px solid var(--el-border-color-lighter);
    border-radius: var(--radius-sm);

    &:focus-visible {
      outline: 2px solid var(--el-color-primary);
      outline-offset: 2px;
    }
  }

  &__reassign-title {
    font-size: var(--font-body);
    font-weight: var(--font-weight-semibold);
    color: var(--text-title);
  }

  &__reassign-hint {
    margin-left: auto;
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }

  &__reassign-body {
    padding-top: var(--space-2);
  }

  &__reassign-table {
    width: 100%;
  }

  &__reassign-mono {
    overflow: hidden;
    text-overflow: ellipsis;
    font-variant-numeric: tabular-nums;
    white-space: nowrap;
  }

  &__reassign-grace {
    font-variant-numeric: tabular-nums;
    color: var(--el-color-warning);

    &.is-due {
      font-weight: var(--font-weight-semibold);
      color: var(--el-color-danger);
    }
  }

  &__linkage-status {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-2);
    align-items: center;
    margin-bottom: var(--space-2);
  }

  &__linkage-label {
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }

  &__reassign-tip {
    margin-top: var(--space-2);
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }

  /* 平板/窄窗（≤1100）：三栏改纵向堆叠，避免中栏地图被压到几十像素、AK 提示逐字竖排。
     改自然整页流（板高 auto，交给外层 layout-content 滚动），避免固定高 + 内部滚动在无数据时大片留白、
     以及触摸端嵌套滚动冲突；左右订单/车辆栏固定视口高度由内部 el-scrollbar 滚，地图给足最小高度。 */
  @media (max-width: 1100px) {
    height: auto;
    min-height: calc(100vh - 130px);

    &__main {
      flex-direction: column;
      overflow: visible;
    }

    &__side,
    &__trucks {
      flex: 0 0 auto;
      width: 100%;
      height: 42vh;
    }

    &__map-card {
      flex: 0 0 auto;
    }

    &__map-wrap,
    &__map {
      min-height: 320px;
    }
  }

  @media (max-width: 767px) {
    &__side,
    &__trucks {
      height: 38vh;
    }

    &__map-wrap,
    &__map {
      min-height: 260px;
    }
  }
}

.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  margin-right: var(--space-1);
  border-radius: 50%;

  &--order {
    background: var(--el-color-danger);
  }

  &--truck-idle {
    background: var(--el-color-success);
  }

  &--truck-duty {
    background: var(--el-color-warning);
  }

  &--truck-off {
    background: var(--el-color-info);
  }

  &--line {
    background: var(--el-color-info);
  }
}
</style>