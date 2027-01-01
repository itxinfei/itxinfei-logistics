<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-tabs v-model="activeTab">
        <!-- ==================== 包月协议 ==================== -->
        <el-tab-pane label="包月协议" name="monthly">
          <el-form class="page-search" :model="query" inline>
            <el-form-item label="关键字">
              <el-input
                v-model="query.keyword"
                placeholder="承运商 / 线路 / 备注"
                clearable
                class="route-monthly-field-lg"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="承运商">
              <el-select v-model="query.carrierId" placeholder="全部" clearable filterable class="route-monthly-field-md">
                <el-option v-for="item in carrierOptions" :key="item.id" :value="item.id" :label="item.name" />
              </el-select>
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="query.status" placeholder="全部" clearable class="route-monthly-field-sm">
                <el-option
                  v-for="(label, value) in ROUTE_MONTHLY_STATUS_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="固定线路">
              <el-select
                v-model="query.transportLineId"
                placeholder="全部"
                clearable
                filterable
                class="route-monthly-field-lg"
              >
                <el-option v-for="item in lineOptions" :key="item.id" :value="item.id" :label="item.name" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
            <el-form-item>
              <el-button v-hasPerm="'carrierroute:operate'" type="primary" plain @click="openMonthlyForm()">
                新增协议
              </el-button>
            </el-form-item>
          </el-form>

          <div class="page-table-wrapper">
            <AppTable v-loading="loading" :data="monthlyList" class="page-table" border>
              <template #empty>
                <el-empty v-if="loadError" description="加载失败">
                  <el-button type="primary" @click="loadMonthly">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无包月协议" />
              </template>
              <el-table-column label="承运商" min-width="150" show-overflow-tooltip>
                <template #default="scope">{{ scope.row.carrierName || `承运商 ${scope.row.carrierId}` }}</template>
              </el-table-column>
              <el-table-column label="固定线路" min-width="160" show-overflow-tooltip>
                <template #default="scope">
                  {{ scope.row.transportLineName || `线路 ${scope.row.transportLineId}` }}
                </template>
              </el-table-column>
              <el-table-column label="车次" min-width="140" show-overflow-tooltip>
                <template #default="scope">{{ scope.row.tripsName || "整条线路全部车次" }}</template>
              </el-table-column>
              <el-table-column label="包月周期" min-width="190" align="center">
                <template #default="scope">{{ periodText(scope.row) }}</template>
              </el-table-column>
              <el-table-column label="月包干费" width="120" align="right">
                <template #default="scope">{{ toMoney(scope.row.monthlyAmount) }}</template>
              </el-table-column>
              <el-table-column label="含趟次" width="96" align="center">
                <template #default="scope">{{ scope.row.includedTrips ?? "不限" }}</template>
              </el-table-column>
              <el-table-column label="超趟单价" width="110" align="right">
                <template #default="scope">
                  {{ scope.row.includedTrips ? toMoney(scope.row.excessUnitPrice) : "-" }}
                </template>
              </el-table-column>
              <el-table-column label="出账日" width="88" align="center">
                <template #default="scope">{{ scope.row.settleDay ? `每月 ${scope.row.settleDay} 日` : "-" }}</template>
              </el-table-column>
              <el-table-column label="状态" width="90" align="center">
                <template #default="scope">
                  <el-tag :type="scope.row.status === RouteMonthlyStatus.ACTIVE ? 'success' : 'info'" effect="plain">
                    {{ ROUTE_MONTHLY_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="190" align="center">
                <template #default="scope">
                  <el-button type="primary" link @click="openPreview(scope.row as RouteMonthlyRecord)">试算</el-button>
                  <el-button
                    v-hasPerm="'carrierroute:operate'"
                    type="primary"
                    link
                    :disabled="scope.row.status !== RouteMonthlyStatus.ACTIVE"
                    @click="openMonthlyForm(scope.row as RouteMonthlyRecord)"
                  >
                    编辑
                  </el-button>
                  <el-button
                    v-hasPerm="'carrierroute:operate'"
                    type="danger"
                    link
                    :disabled="scope.row.status !== RouteMonthlyStatus.ACTIVE"
                    @click="openTerminate(scope.row as RouteMonthlyRecord)"
                  >
                    终止
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </div>

          <div class="page-pagination">
            <el-pagination
              v-model:current-page="query.page"
              v-model:page-size="query.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="monthlyTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="handleMonthlySizeChange"
              @current-change="loadMonthly"
            />
          </div>
        </el-tab-pane>

        <!-- ==================== 月度核销单 ==================== -->
        <el-tab-pane label="月度核销单" name="bill">
          <el-form class="page-search" :model="billQuery" inline>
            <el-form-item label="计费月">
              <el-date-picker
                v-model="billQuery.billingMonth"
                type="month"
                value-format="YYYY-MM"
                placeholder="全部"
                clearable
                class="route-monthly-field-month"
              />
            </el-form-item>
            <el-form-item label="承运商">
              <el-select v-model="billQuery.carrierId" placeholder="全部" clearable filterable class="route-monthly-field-md">
                <el-option v-for="item in carrierOptions" :key="item.id" :value="item.id" :label="item.name" />
              </el-select>
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="billQuery.status" placeholder="全部" clearable class="route-monthly-field-sm">
                <el-option
                  v-for="(label, value) in ROUTE_MONTHLY_BILL_STATUS_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleBillSearch">查询</el-button>
              <el-button @click="handleBillReset">重置</el-button>
            </el-form-item>
          </el-form>

          <div class="page-table-wrapper">
            <AppTable v-loading="billLoading" :data="billList" class="page-table" border>
              <template #empty>
                <el-empty v-if="billLoadError" description="加载失败">
                  <el-button type="primary" @click="loadBill">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无核销单，请到「包月协议」试算并出账" />
              </template>
              <el-table-column prop="billNo" label="核销单号" width="160" show-overflow-tooltip />
              <el-table-column label="承运商" min-width="140" show-overflow-tooltip>
                <template #default="scope">{{ scope.row.carrierName || `承运商 ${scope.row.carrierId}` }}</template>
              </el-table-column>
              <el-table-column label="固定线路" min-width="150" show-overflow-tooltip>
                <template #default="scope">
                  {{ scope.row.transportLineName || `线路 ${scope.row.transportLineId}` }}
                </template>
              </el-table-column>
              <el-table-column prop="billingMonth" label="计费月" width="96" align="center" />
              <el-table-column label="本期趟次" width="100" align="center">
                <template #default="scope">{{ scope.row.tripCount ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="超趟" width="88" align="center">
                <template #default="scope">{{ scope.row.excessTrips ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="超趟金额" width="110" align="right">
                <template #default="scope">{{ toMoney(scope.row.excessAmount) }}</template>
              </el-table-column>
              <el-table-column label="应付合计" width="120" align="right">
                <template #default="scope">
                  <span class="route-monthly-total">{{ toMoney(scope.row.totalAmount) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="92" align="center">
                <template #default="scope">
                  <el-tag :type="billTagType(scope.row.status)" effect="plain">
                    {{ ROUTE_MONTHLY_BILL_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="190" align="center">
                <template #default="scope">
                  <el-button type="primary" link @click="openBillDetail(scope.row as RouteMonthlyBillRecord)">
                    详情
                  </el-button>
                  <el-button
                    v-hasPerm="'carrierroute:operate'"
                    type="primary"
                    link
                    :disabled="scope.row.status !== RouteMonthlyBillStatus.PENDING"
                    @click="handleConfirmBill(scope.row as RouteMonthlyBillRecord)"
                  >
                    确认
                  </el-button>
                  <el-button
                    v-hasPerm="'carrierroute:operate'"
                    type="primary"
                    link
                    :disabled="scope.row.status !== RouteMonthlyBillStatus.CONFIRMED"
                    @click="handleSettleBill(scope.row as RouteMonthlyBillRecord)"
                  >
                    结算
                  </el-button>
                  <el-button
                    v-hasPerm="'carrierroute:operate'"
                    type="danger"
                    link
                    :disabled="
                      scope.row.status !== RouteMonthlyBillStatus.PENDING &&
                      scope.row.status !== RouteMonthlyBillStatus.CONFIRMED
                    "
                    @click="openVoid(scope.row as RouteMonthlyBillRecord)"
                  >
                    作废
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </div>

          <div class="page-pagination">
            <el-pagination
              v-model:current-page="billQuery.page"
              v-model:page-size="billQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="billTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="handleBillSizeChange"
              @current-change="loadBill"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 新增 / 编辑协议 -->
    <el-dialog
      v-model="formVisible"
      :title="form.id ? '编辑包月协议' : '新增包月协议'"
      width="640px"
      append-to-body
      @closed="resetForm"
    >
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="110px">
        <el-form-item label="承运商" prop="carrierId">
          <el-select
            v-model="form.carrierId"
            placeholder="请选择承运商"
            filterable
            :disabled="!!form.id"
            class="route-monthly-field-full"
            @change="onCarrierChange"
          >
            <el-option
              v-for="item in carrierOptions"
              :key="item.id"
              :value="item.id"
              :label="`${item.name}（${item.code}）`"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="固定线路" prop="transportLineId">
          <el-select
            v-model="form.transportLineId"
            placeholder="请选择固定线路"
            filterable
            :disabled="!!form.id"
            class="route-monthly-field-full"
            @change="onLineChange"
          >
            <el-option v-for="item in lineOptions" :key="item.id" :value="item.id" :label="item.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="限定车次" prop="tripsId">
          <el-select
            v-model="form.tripsId"
            placeholder="留空＝整条线路所有车次"
            filterable
            clearable
            :loading="tripsLoading"
            class="route-monthly-field-full"
          >
            <el-option
              v-for="item in tripsOptions"
              :key="item.id"
              :value="item.id"
              :label="`${item.name}${item.departureTime ? ` ${item.departureTime}` : ''}`"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="包月周期" prop="periodStart">
          <el-date-picker
            v-model="periodRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            range-separator="至"
            start-placeholder="起始日"
            end-placeholder="截止日"
            class="route-monthly-field-full"
            @change="onPeriodChange"
          />
        </el-form-item>
        <el-form-item label="月包干费" prop="monthlyAmount">
          <el-input-number v-model="form.monthlyAmount" :min="0" :precision="2" :step="100" class="route-monthly-field-lg" />
          <span class="route-monthly-unit">元/月</span>
        </el-form-item>
        <el-form-item label="每期含趟次" prop="includedTrips">
          <el-input-number v-model="form.includedTrips" :min="1" :precision="0" :step="1" class="route-monthly-field-lg" />
          <span class="route-monthly-unit">趟（留空＝不限趟）</span>
        </el-form-item>
        <el-form-item label="超趟单价" prop="excessUnitPrice">
          <el-input-number
            v-model="form.excessUnitPrice"
            :min="0"
            :precision="2"
            :step="10"
            :disabled="!form.includedTrips"
            class="route-monthly-field-lg"
          />
          <span class="route-monthly-unit">元/趟（含趟次之外加收）</span>
        </el-form-item>
        <el-form-item label="出账日" prop="settleDay">
          <el-input-number v-model="form.settleDay" :min="1" :max="28" :precision="0" class="route-monthly-field-lg" />
          <span class="route-monthly-unit">每月 1-28 日</span>
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 终止协议 -->
    <el-dialog v-model="terminateVisible" title="终止包月协议" width="480px" append-to-body>
      <el-alert
        type="warning"
        :closable="false"
        title="终止后该协议不再可编辑，仅保留历史核销单。改线路或周期请终止后新建协议。"
        class="route-monthly-alert"
      />
      <el-form label-width="90px" class="route-monthly-alert">
        <el-form-item label="终止原因" required>
          <el-input v-model="terminateReason" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="terminateVisible = false">取消</el-button>
        <el-button type="danger" :loading="terminating" @click="handleTerminate">确认终止</el-button>
      </template>
    </el-dialog>

    <!-- 月度试算 / 出账 -->
    <el-drawer v-model="previewVisible" title="月度核销试算" size="620px" append-to-body>
      <div v-loading="previewLoading" class="route-monthly-preview">
        <el-alert
          v-if="previewTarget && previewTarget.status !== RouteMonthlyStatus.ACTIVE"
          type="warning"
          :closable="false"
          show-icon
          title="该包月协议已终止，仅可查看试算结果，不能再出账"
          class="route-monthly-preview-tip"
        />
        <div class="route-monthly-preview-filter">
          <span class="route-monthly-preview-filter-label">计费月</span>
          <el-date-picker
            v-model="billingMonth"
            type="month"
            value-format="YYYY-MM"
            :clearable="false"
            class="route-monthly-field-month-sm"
            @change="loadPreview"
          />
          <el-button link type="primary" @click="loadPreview">重新试算</el-button>
        </div>
        <el-empty v-if="previewError" :description="previewErrorText">
          <el-button type="primary" @click="loadPreview">重试</el-button>
        </el-empty>
        <template v-else-if="preview">
          <div class="route-monthly-preview-head">
            <div class="route-monthly-preview-title">
              {{ preview.carrierName || "-" }} · {{ preview.transportLineName || "-" }}
            </div>
            <div class="route-monthly-preview-sub">
              计费月 {{ preview.billingMonth }}（{{ preview.billingStart }} 至 {{ preview.billingEnd }}）
              <template v-if="preview.tripsName">，限定车次 {{ preview.tripsName }}</template>
            </div>
          </div>

          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="月包干费">{{ toMoney(preview.monthlyAmount) }} 元</el-descriptions-item>
            <el-descriptions-item label="本期趟次">{{ preview.tripCount ?? 0 }} 趟</el-descriptions-item>
            <el-descriptions-item label="含趟次">
              {{ preview.includedTrips ?? "不限" }}
            </el-descriptions-item>
            <el-descriptions-item label="超趟">{{ preview.excessTrips ?? 0 }} 趟</el-descriptions-item>
            <el-descriptions-item label="超趟单价">{{ toMoney(preview.excessUnitPrice) }} 元/趟</el-descriptions-item>
            <el-descriptions-item label="超趟金额">{{ toMoney(preview.excessAmount) }} 元</el-descriptions-item>
            <el-descriptions-item label="应付合计" :span="2">
              <span class="route-monthly-total">{{ toMoney(preview.totalAmount) }} 元</span>
            </el-descriptions-item>
          </el-descriptions>

          <el-alert
            v-if="preview.settledExcludedCount"
            type="info"
            :closable="false"
            :title="`本期还有 ${preview.settledExcludedCount} 趟已被其它核销单结算，本次不再重复计入`"
            class="route-monthly-alert"
          />

          <div class="route-monthly-preview-table">
            <div class="route-monthly-preview-table-title">逐趟明细（按计划发车时间升序）</div>
            <AppTable :data="preview.trips ?? []" class="page-table" border max-height="380">
              <template #empty>
                <el-empty description="本期没有可计入的趟次，出账只收月包干费" />
              </template>
              <el-table-column prop="tripSeq" label="序号" width="70" align="center" />
              <el-table-column prop="planNo" label="配载方案号" min-width="150" show-overflow-tooltip />
              <el-table-column prop="departTime" label="计划发车" width="160" align="center" />
              <el-table-column label="计费" width="100" align="center">
                <template #default="scope">
                  <el-tag :type="scope.row.excessFlag ? 'warning' : 'info'" effect="plain">
                    {{ scope.row.excessFlag ? "超趟" : "含趟内" }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="金额" width="100" align="right">
                <template #default="scope">{{ toMoney(scope.row.amount) }}</template>
              </el-table-column>
            </AppTable>
          </div>
        </template>
      </div>
      <template #footer>
        <el-button @click="previewVisible = false">关闭</el-button>
        <el-button
          type="primary"
          :loading="generating"
          :disabled="!preview || !!previewError || (!!previewTarget && previewTarget.status !== RouteMonthlyStatus.ACTIVE)"
          @click="handleGenerate"
        >
          按此结果出账
        </el-button>
      </template>
    </el-drawer>

    <!-- 核销单详情 -->
    <el-dialog v-model="detailVisible" title="核销单详情" width="760px" append-to-body>
      <div v-loading="detailLoading" class="route-monthly-detail">
        <el-descriptions v-if="detailBill" :column="2" border size="small">
          <el-descriptions-item label="核销单号">{{ detailBill.billNo || "-" }}</el-descriptions-item>
          <el-descriptions-item label="计费月">{{ detailBill.billingMonth || "-" }}</el-descriptions-item>
          <el-descriptions-item label="承运商">
            {{ detailBill.carrierName || `承运商 ${detailBill.carrierId}` }}
          </el-descriptions-item>
          <el-descriptions-item label="固定线路">
            {{ detailBill.transportLineName || `线路 ${detailBill.transportLineId}` }}
          </el-descriptions-item>
          <el-descriptions-item label="计费区间" :span="2">
            {{ detailBill.billingStart || "-" }} 至 {{ detailBill.billingEnd || "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="月包干费">{{ toMoney(detailBill.monthlyAmount) }} 元</el-descriptions-item>
          <el-descriptions-item label="超趟">
            {{ detailBill.excessTrips ?? 0 }} 趟 / {{ toMoney(detailBill.excessAmount) }} 元
          </el-descriptions-item>
          <el-descriptions-item label="本期趟次">{{ detailBill.tripCount ?? 0 }} 趟</el-descriptions-item>
          <el-descriptions-item label="应付合计">
            <span class="route-monthly-total">{{ toMoney(detailBill.totalAmount) }} 元</span>
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            {{ ROUTE_MONTHLY_BILL_STATUS_LABELS[detailBill.status] ?? detailBill.status }}
          </el-descriptions-item>
          <el-descriptions-item label="作废原因">{{ detailBill.voidReason || "-" }}</el-descriptions-item>
        </el-descriptions>

        <div class="route-monthly-preview-table">
          <div class="route-monthly-preview-table-title">逐趟明细</div>
          <AppTable :data="detailRows" class="page-table" border max-height="360">
            <template #empty>
              <el-empty description="本期无趟次，仅收月包干费" />
            </template>
            <el-table-column prop="tripSeq" label="序号" width="70" align="center" />
            <el-table-column prop="planNo" label="配载方案号" min-width="150" show-overflow-tooltip />
            <el-table-column prop="departTime" label="计划发车" width="160" align="center" />
            <el-table-column label="计费" width="100" align="center">
              <template #default="scope">
                <el-tag :type="scope.row.excessFlag ? 'warning' : 'info'" effect="plain">
                  {{ scope.row.excessFlag ? "超趟" : "含趟内" }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="金额" width="100" align="right">
              <template #default="scope">{{ toMoney(scope.row.amount) }}</template>
            </el-table-column>
          </AppTable>
        </div>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 作废核销单 -->
    <el-dialog v-model="voidVisible" title="作废核销单" width="480px" append-to-body>
      <el-alert
        type="warning"
        :closable="false"
        title="作废会释放本单已计入的趟次，可重新试算出账；已结算的核销单不可作废。"
        class="route-monthly-alert"
      />
      <el-form label-width="90px" class="route-monthly-alert">
        <el-form-item label="作废原因" required>
          <el-input v-model="voidReason" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="voidVisible = false">取消</el-button>
        <el-button type="danger" :loading="voiding" @click="handleVoid">确认作废</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import CarrierRouteMonthlyAPI, {
  ROUTE_MONTHLY_BILL_STATUS_LABELS,
  ROUTE_MONTHLY_STATUS_LABELS,
  RouteMonthlyBillStatus,
  RouteMonthlyStatus,
  toMoney,
  type RouteMonthlyBillDetailRow,
  type RouteMonthlyBillPreview,
  type RouteMonthlyBillRecord,
  type RouteMonthlyRecord,
  type RouteMonthlySavePayload,
} from "@/api/carrier-route-monthly";
import CarrierAPI from "@/api/carrier";
import TransportLineAPI from "@/api/transport-line";
import TransportTripsAPI, { type TransportTripsRecord } from "@/api/transport-trips";

/** 当前自然月，yyyy-MM（试算默认值） */
function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

const activeTab = ref<"monthly" | "bill">("monthly");

// ==================== 协议列表 ====================
const loading = ref(false);
const loadError = ref(false);
const monthlyList = ref<RouteMonthlyRecord[]>([]);
const monthlyTotal = ref(0);
const query = reactive({
  page: 1,
  pageSize: 10,
  keyword: undefined as string | undefined,
  carrierId: undefined as string | undefined,
  status: undefined as number | undefined,
  transportLineId: undefined as string | undefined,
});

// ==================== 下拉选项 ====================
const carrierOptions = ref<Array<{ id: string; name: string; code: string }>>([]);
const lineOptions = ref<Array<{ id: string; name: string }>>([]);
const tripsOptions = ref<TransportTripsRecord[]>([]);
const tripsLoading = ref(false);

async function loadOptions() {
  try {
    const carrierRes = await CarrierAPI.page({ page: 1, pageSize: 500 });
    // 承运商分页走 MyBatis-Plus IPageResult（records/total），与线路的 items/counts 不同
    carrierOptions.value = (carrierRes?.records ?? []).map((item) => ({
      id: item.id,
      name: item.name,
      code: item.code,
    }));
  } catch {
    // 下拉加载失败由拦截器提示，页面仍可查看列表
  }
  try {
    const lineRes = await TransportLineAPI.page({ page: 1, pageSize: 500 });
    lineOptions.value = (lineRes?.items ?? []).map((item) => ({ id: item.id, name: item.name }));
  } catch {
    // 同上
  }
}

async function loadTrips(transportLineId: string | undefined) {
  tripsOptions.value = [];
  if (!transportLineId) return;
  tripsLoading.value = true;
  try {
    const list = await TransportTripsAPI.list({ transportLineId });
    tripsOptions.value = Array.isArray(list) ? list : [];
  } catch {
    tripsOptions.value = [];
  } finally {
    tripsLoading.value = false;
  }
}

// ==================== 协议表单 ====================
const formVisible = ref(false);
const saving = ref(false);
const formRef = ref<FormInstance>();
const periodRange = ref<[string, string] | null>(null);
const form = reactive<RouteMonthlySavePayload>({
  id: undefined,
  carrierId: "",
  carrierName: undefined,
  transportLineId: "",
  transportLineName: undefined,
  tripsId: null,
  tripsName: null,
  periodStart: "",
  periodEnd: "",
  monthlyAmount: 0,
  includedTrips: null,
  excessUnitPrice: null,
  settleDay: null,
  remark: "",
});

const formRules: FormRules = {
  carrierId: [{ required: true, message: "请选择承运商", trigger: "change" }],
  transportLineId: [{ required: true, message: "请选择固定线路", trigger: "change" }],
  periodStart: [{ required: true, message: "请选择包月周期", trigger: "change" }],
  monthlyAmount: [
    {
      validator: (_rule, value, callback) => {
        if (value === null || value === undefined) {
          callback(new Error("请填写月包干费"));
          return;
        }
        if (Number(value) < 0) {
          callback(new Error("月包干费不能为负数"));
          return;
        }
        callback();
      },
      trigger: "change",
    },
  ],
  excessUnitPrice: [
    {
      validator: (_rule, value, callback) => {
        if (form.includedTrips && (value === null || value === undefined)) {
          callback(new Error("设置了含趟次就必须填超趟单价"));
          return;
        }
        if (value !== null && value !== undefined && Number(value) < 0) {
          callback(new Error("超趟单价不能为负数"));
          return;
        }
        callback();
      },
      trigger: "change",
    },
  ],
};

function resetForm() {
  form.id = undefined;
  form.carrierId = "";
  form.carrierName = undefined;
  form.transportLineId = "";
  form.transportLineName = undefined;
  form.tripsId = null;
  form.tripsName = null;
  form.periodStart = "";
  form.periodEnd = "";
  form.monthlyAmount = 0;
  form.includedTrips = null;
  form.excessUnitPrice = null;
  form.settleDay = null;
  form.remark = "";
  periodRange.value = null;
  tripsOptions.value = [];
}

function openMonthlyForm(row?: RouteMonthlyRecord) {
  resetForm();
  if (row) {
    form.id = row.id;
    form.carrierId = String(row.carrierId ?? "");
    form.carrierName = row.carrierName ?? undefined;
    form.transportLineId = String(row.transportLineId ?? "");
    form.transportLineName = row.transportLineName ?? undefined;
    form.tripsId = row.tripsId ? String(row.tripsId) : null;
    form.tripsName = row.tripsName ?? null;
    form.periodStart = row.periodStart ?? "";
    form.periodEnd = row.periodEnd ?? "";
    form.monthlyAmount = Number(row.monthlyAmount ?? 0);
    form.includedTrips = row.includedTrips ?? null;
    form.excessUnitPrice = row.excessUnitPrice ?? null;
    form.settleDay = row.settleDay ?? null;
    form.remark = row.remark ?? "";
    if (row.periodStart && row.periodEnd) {
      periodRange.value = [row.periodStart, row.periodEnd];
    }
    loadTrips(form.transportLineId);
  }
  formVisible.value = true;
}

function onCarrierChange(value: string) {
  form.carrierName = carrierOptions.value.find((item) => item.id === value)?.name;
}

function onLineChange(value: string) {
  form.transportLineName = lineOptions.value.find((item) => item.id === value)?.name;
  form.tripsId = null;
  form.tripsName = null;
  loadTrips(value);
}

function onPeriodChange(value: [string, string] | null) {
  form.periodStart = value?.[0] ?? "";
  form.periodEnd = value?.[1] ?? "";
}

async function handleSave() {
  try {
    await formRef.value?.validate();
  } catch {
    return;
  }
  const trips = tripsOptions.value.find((item) => item.id === form.tripsId);
  const payload: RouteMonthlySavePayload = {
    ...form,
    tripsId: form.tripsId || null,
    tripsName: trips?.name ?? form.tripsName ?? null,
    includedTrips: form.includedTrips ?? null,
    excessUnitPrice: form.includedTrips ? form.excessUnitPrice ?? null : null,
    settleDay: form.settleDay ?? null,
  };
  saving.value = true;
  try {
    await CarrierRouteMonthlyAPI.save(payload);
    ElMessage.success(form.id ? "协议已更新" : "协议已创建");
    formVisible.value = false;
    loadMonthly();
  } catch {
    // 失败由拦截器提示，弹窗保留供修正
  } finally {
    saving.value = false;
  }
}

// ==================== 终止 ====================
const terminateVisible = ref(false);
const terminating = ref(false);
const terminateReason = ref("");
const terminateTarget = ref<RouteMonthlyRecord | null>(null);

function openTerminate(row: RouteMonthlyRecord) {
  terminateTarget.value = row;
  terminateReason.value = "";
  terminateVisible.value = true;
}

async function handleTerminate() {
  if (!terminateReason.value.trim()) {
    ElMessage.warning("请填写终止原因");
    return;
  }
  if (!terminateTarget.value) return;
  terminating.value = true;
  try {
    await CarrierRouteMonthlyAPI.terminate(terminateTarget.value.id, terminateReason.value.trim());
    ElMessage.success("协议已终止");
    terminateVisible.value = false;
    loadMonthly();
  } catch {
    // 拦截器已提示
  } finally {
    terminating.value = false;
  }
}

// ==================== 试算 ====================
const previewVisible = ref(false);
const previewLoading = ref(false);
const previewError = ref(false);
const previewErrorText = ref("加载失败");
const preview = ref<RouteMonthlyBillPreview | null>(null);
const previewTarget = ref<RouteMonthlyRecord | null>(null);
const billingMonth = ref(currentMonth());
const generating = ref(false);

function openPreview(row: RouteMonthlyRecord) {
  previewTarget.value = row;
  preview.value = null;
  previewError.value = false;
  billingMonth.value = currentMonth();
  previewVisible.value = true;
  loadPreview();
}

async function loadPreview() {
  if (!previewTarget.value) return;
  previewLoading.value = true;
  previewError.value = false;
  try {
    preview.value = await CarrierRouteMonthlyAPI.billPreview(previewTarget.value.id, billingMonth.value);
  } catch (e) {
    previewError.value = true;
    preview.value = null;
    // 业务拒绝（如计费月不在协议周期内）后端在 msg 里给了原因，这里原样呈现
    const apiError = e as { message?: string } | undefined;
    previewErrorText.value = apiError?.message || "试算失败，请稍后重试";
  } finally {
    previewLoading.value = false;
  }
}

async function handleGenerate() {
  if (!previewTarget.value || !preview.value) return;
  try {
    await ElMessageBox.confirm(
      `确认按 ${preview.value.billingMonth} 出核销单，应付合计 ${toMoney(preview.value.totalAmount)} 元？`,
      "出账确认",
      { type: "warning" },
    );
  } catch {
    return;
  }
  generating.value = true;
  try {
    await CarrierRouteMonthlyAPI.generateBill(previewTarget.value.id, billingMonth.value);
    ElMessage.success("核销单已生成");
    previewVisible.value = false;
    activeTab.value = "bill";
    loadBill();
  } catch {
    // 拦截器已提示；保留抽屉便于重新试算
  } finally {
    generating.value = false;
  }
}

// ==================== 核销单列表 ====================
const billLoading = ref(false);
const billLoadError = ref(false);
const billList = ref<RouteMonthlyBillRecord[]>([]);
const billTotal = ref(0);
const billQuery = reactive({
  page: 1,
  pageSize: 10,
  billingMonth: undefined as string | undefined,
  carrierId: undefined as string | undefined,
  status: undefined as number | undefined,
});

function billTagType(status?: number): "warning" | "primary" | "success" | "info" {
  if (status === RouteMonthlyBillStatus.SETTLED) return "success";
  if (status === RouteMonthlyBillStatus.CONFIRMED) return "primary";
  if (status === RouteMonthlyBillStatus.PENDING) return "warning";
  return "info";
}

function periodText(row: RouteMonthlyRecord): string {
  if (!row.periodStart && !row.periodEnd) return "-";
  return `${row.periodStart || "-"} 至 ${row.periodEnd || "-"}`;
}

async function loadMonthly() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await CarrierRouteMonthlyAPI.page({ ...query });
    monthlyList.value = res?.records ?? [];
    monthlyTotal.value = res?.total ?? 0;
  } catch {
    loadError.value = true;
    monthlyList.value = [];
    monthlyTotal.value = 0;
  } finally {
    loading.value = false;
  }
}

async function loadBill() {
  billLoading.value = true;
  billLoadError.value = false;
  try {
    const res = await CarrierRouteMonthlyAPI.billPage({ ...billQuery });
    billList.value = res?.records ?? [];
    billTotal.value = res?.total ?? 0;
  } catch {
    billLoadError.value = true;
    billList.value = [];
    billTotal.value = 0;
  } finally {
    billLoading.value = false;
  }
}

function handleSearch() {
  query.page = 1;
  loadMonthly();
}

function handleReset() {
  query.keyword = undefined;
  query.carrierId = undefined;
  query.status = undefined;
  query.transportLineId = undefined;
  handleSearch();
}

function handleMonthlySizeChange() {
  query.page = 1;
  loadMonthly();
}

function handleBillSearch() {
  billQuery.page = 1;
  loadBill();
}

function handleBillReset() {
  billQuery.billingMonth = undefined;
  billQuery.carrierId = undefined;
  billQuery.status = undefined;
  handleBillSearch();
}

function handleBillSizeChange() {
  billQuery.page = 1;
  loadBill();
}

// ==================== 核销单操作 ====================
const detailVisible = ref(false);
const detailLoading = ref(false);
const detailBill = ref<RouteMonthlyBillRecord | null>(null);
const detailRows = ref<RouteMonthlyBillDetailRow[]>([]);

async function openBillDetail(row: RouteMonthlyBillRecord) {
  detailBill.value = row;
  detailRows.value = [];
  detailVisible.value = true;
  detailLoading.value = true;
  try {
    const res = await CarrierRouteMonthlyAPI.billDetail(row.id);
    detailBill.value = res?.bill ?? row;
    detailRows.value = res?.details ?? [];
  } catch {
    // 拦截器已提示；保留表头基本信息
  } finally {
    detailLoading.value = false;
  }
}

async function handleConfirmBill(row: RouteMonthlyBillRecord) {
  try {
    await ElMessageBox.confirm(`确认核销单 ${row.billNo}（${toMoney(row.totalAmount)} 元）？`, "确认核销单", {
      type: "warning",
    });
  } catch {
    return;
  }
  try {
    await CarrierRouteMonthlyAPI.confirmBill(row.id);
    ElMessage.success("核销单已确认");
    loadBill();
  } catch {
    // 拦截器已提示
  }
}

async function handleSettleBill(row: RouteMonthlyBillRecord) {
  try {
    await ElMessageBox.confirm(`登记核销单 ${row.billNo} 已结算？（仅记录状态，不含付款流程）`, "登记结算", {
      type: "warning",
    });
  } catch {
    return;
  }
  try {
    await CarrierRouteMonthlyAPI.settleBill(row.id);
    ElMessage.success("已登记结算");
    loadBill();
  } catch {
    // 拦截器已提示
  }
}

const voidVisible = ref(false);
const voiding = ref(false);
const voidReason = ref("");
const voidTarget = ref<RouteMonthlyBillRecord | null>(null);

function openVoid(row: RouteMonthlyBillRecord) {
  voidTarget.value = row;
  voidReason.value = "";
  voidVisible.value = true;
}

async function handleVoid() {
  if (!voidReason.value.trim()) {
    ElMessage.warning("请填写作废原因");
    return;
  }
  if (!voidTarget.value) return;
  voiding.value = true;
  try {
    await CarrierRouteMonthlyAPI.voidBill(voidTarget.value.id, voidReason.value.trim());
    ElMessage.success("核销单已作废，趟次已释放");
    voidVisible.value = false;
    loadBill();
  } catch {
    // 拦截器已提示
  } finally {
    voiding.value = false;
  }
}

onMounted(() => {
  loadOptions();
  loadMonthly();
  loadBill();
});
</script>

<style scoped>
.route-monthly-field-lg {
  width: 200px;
}
.route-monthly-field-md {
  width: 180px;
}
.route-monthly-field-month {
  width: 150px;
}
.route-monthly-field-month-sm {
  width: 140px;
}
.route-monthly-field-sm {
  width: 120px;
}
.route-monthly-field-full {
  width: 100%;
}
.route-monthly-unit {
  margin-left: var(--space-2);
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-extra-small);
}
.route-monthly-total {
  font-weight: var(--el-font-weight-primary);
  color: var(--el-color-primary);
}
.route-monthly-alert {
  margin-top: var(--space-4);
}
.route-monthly-preview {
  min-height: 240px;
}
.route-monthly-preview-filter {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
}
.route-monthly-preview-filter-label {
  color: var(--el-text-color-regular);
  font-size: var(--el-font-size-small);
}
.route-monthly-preview-head {
  margin-bottom: var(--space-4);
}
.route-monthly-preview-title {
  font-size: var(--el-font-size-medium);
  font-weight: var(--el-font-weight-primary);
  line-height: 1.5;
}
.route-monthly-preview-sub {
  margin-top: var(--space-1);
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-extra-small);
}
.route-monthly-preview-table {
  margin-top: var(--space-4);
}
.route-monthly-preview-table-title {
  margin-bottom: var(--space-2);
  color: var(--el-text-color-regular);
  font-size: var(--el-font-size-small);
}
.route-monthly-detail {
  min-height: 200px;
}
</style>

