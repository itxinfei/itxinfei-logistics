<template>
  <div class="page-container">
    <!-- 顶部统计卡：全量口径前端汇总（dev 量级内准确；量大后应下沉后端聚合接口），三状态可点击下钻 -->
    <el-row :gutter="12" class="stat-row">
      <el-col v-for="card in statCards" :key="card.key" :xs="12" :sm="6">
        <div
          class="stat-card"
          :class="{ 'is-clickable': card.filterable, 'is-active': card.filterable && query.status === card.status }"
          :role="card.filterable ? 'button' : undefined"
          :tabindex="card.filterable ? 0 : undefined"
          :aria-label="`${card.label} ${card.value}，${card.hint}`"
          @click="onStatClick(card)"
          @keydown.enter.prevent="onStatClick(card)"
          @keydown.space.prevent="onStatClick(card)"
        >
          <div class="stat-card__label">{{ card.label }}</div>
          <div class="stat-card__value" :class="`stat-card__value--${card.tone}`">{{ card.value }}</div>
          <div class="stat-card__hint">{{ card.hint }}</div>
        </div>
      </el-col>
    </el-row>

    <el-card class="page-content" shadow="never">
      <!-- 筛选 + 主操作（左筛选右主操作，member 基准范式） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="账单号" prop="billNo">
              <el-input
                v-model="query.billNo"
                placeholder="账单号（FB 开头）"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="客户ID" prop="customerId">
              <el-input
                v-model="query.customerId"
                placeholder="客户 id（散客=GUEST）"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部" clearable class="field-w120">
                <el-option v-for="(label, value) in FREIGHT_BILL_STATUS_LABELS" :key="value" :value="Number(value)" :label="label" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:payable:page'" link type="primary" @click="goCarrierPayable">
            承运商应付 →
          </el-button>
          <el-button v-hasPerm="'finance:freight-bill:generate'" type="primary" :icon="Plus" @click="openGenerate">
            生成账单
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无运费账单" />
          </template>
          <!-- 展开行：备注 / 创建时间（主表瘦身） -->
          <el-table-column type="expand">
            <template #default="scope">
              <div class="expand-row">
                <span class="expand-row__item">备注 <b>{{ (scope.row as FreightBillRecord).remark || "-" }}</b></span>
                <span class="expand-row__item">创建时间 <b>{{ (scope.row as FreightBillRecord).createTime ?? "-" }}</b></span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="billNo" label="账单号" :min-width="isMobile ? 110 : 125" show-overflow-tooltip align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.billNo }}</div>
              <!-- 手机端精简列：客户、账期、应收并入主列副标题；桌面端不渲染 -->
              <div v-if="isMobile" class="page-text-sub">{{ (scope.row as FreightBillRecord).counterparty || (scope.row as FreightBillRecord).customerId || "-" }}</div>
              <div v-if="isMobile" class="page-text-sub">{{ periodRange(scope.row as FreightBillRecord) }} · 到期 {{ (scope.row as FreightBillRecord).dueDate ?? "-" }}</div>
              <div v-if="isMobile" class="page-text-sub">{{ money(scope.row.totalAmount) }} 元 · {{ (scope.row as FreightBillRecord).orderCount ?? 0 }} 单</div>
              <div v-if="isMobile && isLocked(scope.row as FreightBillRecord)" class="page-text-sub">
                已锁定 · {{ (scope.row as FreightBillRecord).lockTime ?? "-" }}
              </div>
            </template>
          </el-table-column>
          <!-- 客户与对手方在列表里是同一实体（对手方为空时回落客户ID），拆两列纯占宽度，
               合并成「主名 + 副ID」两行后，费用分项、账期才不被迫压缩换行 -->
          <el-table-column v-if="!isMobile" label="客户 / 对手方" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as FreightBillRecord).counterparty || (scope.row as FreightBillRecord).customerId || "-" }}</template>
          </el-table-column>
          <!-- 账期与到期日合并：两者同属一条账期信息，分两列时各自都窄，日期必折行 -->
          <el-table-column v-if="!isMobile" label="账期 / 到期" min-width="155" align="center">
            <template #default="scope">
              <div>{{ periodRange(scope.row as FreightBillRecord) }}</div>
              <div class="page-text-sub">{{ periodYear(scope.row as FreightBillRecord) }} 到期 {{ (scope.row as FreightBillRecord).dueDate ?? "-" }}</div>
            </template>
          </el-table-column>
          <!-- 结算单数并进应收总额的副行：它是金额的口径说明，单独一列只占宽度 -->
          <el-table-column v-if="!isMobile" label="应收总额(元)" min-width="110" align="center">
            <template #default="scope">
              <div class="amount-strong">{{ money(scope.row.totalAmount) }}</div>
              <div class="page-text-sub">{{ (scope.row as FreightBillRecord).orderCount ?? 0 }} 单</div>
            </template>
          </el-table-column>
          <!-- FEAT-014：总额口径 = 基础运费 + 取件 + 派送 + 增值/其他，列里直接摊开，避免只看到总数。
               不挂 show-overflow-tooltip：分项本来就要看全，截成省略号等于把信息藏了 -->
          <el-table-column v-if="!isMobile" label="费用分项(元)" min-width="145" align="center">
            <template #default="scope">
              <div class="fee-breakdown">{{ itemBreakdown(scope.row as FreightBillRecord) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" :width="isMobile ? 76 : 88" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ FREIGHT_BILL_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <!-- 月结锁定标志（《139》D-71② A）：与 status 正交，手机端并进主列副标题，不占窄屏宽度 -->
          <el-table-column v-if="!isMobile" label="锁状态" width="92" align="center">
            <template #default="scope">
              <el-tooltip
                v-if="isLocked(scope.row as FreightBillRecord)"
                :content="lockHint(scope.row as FreightBillRecord)"
                placement="top"
              >
                <el-tag type="danger" effect="plain">已锁</el-tag>
              </el-tooltip>
              <span v-else class="page-text-sub">未锁</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" :width="isMobile ? 92 : 341" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="'finance:freight-bill:detail'"
                link
                type="primary"
                @click="openReconcile(scope.row as FreightBillRecord)"
              >
                对账
              </el-button>
              <el-button
                v-hasPerm="'finance:freight-bill:detail'"
                link
                type="primary"
                @click="handleExportStatement(scope.row as FreightBillRecord)"
              >
                导出
              </el-button>
              <el-button
                v-if="scope.row.status === FreightBillStatus.PENDING"
                v-hasPerm="'finance:freight-bill:confirm'"
                link
                type="success"
                @click="handleConfirm(scope.row as FreightBillRecord)"
              >
                确认
              </el-button>
              <el-button
                v-if="scope.row.status === FreightBillStatus.CONFIRMED"
                v-hasPerm="'finance:freight-bill:write-off'"
                link
                type="danger"
                :disabled="isLocked(scope.row as FreightBillRecord)"
                @click="handleWriteOff(scope.row as FreightBillRecord)"
              >
                核销
              </el-button>
              <!-- 月结锁定 / 反锁（《139》）：仅已确认可锁；反锁必填原因并留痕 -->
              <el-button
                v-if="
                  scope.row.status === FreightBillStatus.CONFIRMED &&
                  !isLocked(scope.row as FreightBillRecord)
                "
                v-hasPerm="'finance:freight-bill:lock'"
                link
                type="warning"
                :loading="lockingId === scope.row.id"
                @click="handleLock(scope.row as FreightBillRecord)"
              >
                锁定
              </el-button>
              <el-button
                v-if="isLocked(scope.row as FreightBillRecord)"
                v-hasPerm="'finance:freight-bill:lock'"
                link
                type="primary"
                :loading="unlockingId === scope.row.id"
                @click="handleUnlock(scope.row as FreightBillRecord)"
              >
                反锁
              </el-button>
              <!-- 低频操作收进「更多」，避免操作列撑破列宽预算（作废/争议/解除争议） -->
              <el-dropdown
                v-if="hasMoreActions(scope.row as FreightBillRecord)"
                trigger="click"
                class="op-more"
                @command="(cmd: string) => onMoreCommand(cmd, scope.row as FreightBillRecord)"
              >
                <el-button link type="primary">更多</el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-if="isVoidable(scope.row as FreightBillRecord)"
                      v-hasPerm="'finance:freight-bill:void'"
                      command="void"
                      :disabled="isLocked(scope.row as FreightBillRecord)"
                    >
                      作废账单
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="isDisputable(scope.row as FreightBillRecord)"
                      v-hasPerm="'finance:freight-bill:dispute'"
                      command="dispute"
                      :disabled="isLocked(scope.row as FreightBillRecord)"
                    >
                      标记争议
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="scope.row.status === FreightBillStatus.DISPUTED"
                      v-hasPerm="'finance:freight-bill:dispute'"
                      command="resolve-dispute"
                      :disabled="isLocked(scope.row as FreightBillRecord)"
                    >
                      解除争议
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </template>
          </el-table-column>
        </AppTable>
      </div>

      <div class="page-pagination">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          background
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="loadList"
        />
      </div>
    </el-card>

    <!-- 生成账单弹窗：分区引导（客户与账期 → 归集规则说明） -->
    <el-dialog v-model="generateVisible" title="生成账单" width="520px" append-to-body @closed="resetGenerate">
      <div class="gen-section-title">① 客户与账期</div>
      <el-form ref="generateFormRef" :model="generateForm" :rules="generateRules" label-width="90px" @submit.prevent>
        <el-form-item label="客户ID" prop="customerId">
          <el-input v-model="generateForm.customerId" placeholder="客户 id（对齐结算单 settle_object_id）" />
        </el-form-item>
        <el-form-item label="账期" prop="period">
          <el-date-picker
            v-model="generateForm.period"
            type="daterange"
            value-format="YYYY-MM-DD"
            range-separator="至"
            start-placeholder="账期开始"
            end-placeholder="账期结束"
            class="w-full"
          />
        </el-form-item>
      </el-form>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="gen-empty-alert"
        title="归集规则"
        description="归集该客户账期内「应收且未归账」的结算单生成账单；同客户同账期已有未核销账单时将拒绝重复生成。"
      />
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="generateVisible = false">取消</el-button>
          <el-button type="primary" :loading="generating" @click="handleGenerate">生成</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 作废/争议原因弹窗（原因必填，落库留痕；两种动作共用一套表单） -->
    <el-dialog
      v-model="reasonVisible"
      :title="reasonMode === 'void' ? '作废账单' : '标记争议'"
      width="480px"
      append-to-body
    >
      <el-alert
        v-if="reasonMode === 'void'"
        type="error"
        :closable="false"
        show-icon
        class="reason-alert"
        title="作废不可恢复"
        description="作废后账单为终态；其下结算单会被释放回「待对账」，可重新归集到新账单。此项需财务主管权限。"
      />
      <el-alert
        v-else
        type="warning"
        :closable="false"
        show-icon
        class="reason-alert"
        title="争议期间暂停流转"
        description="争议账单不参与核销统计，结算单仍挂在本账单下；协商一致后可「解除争议」回到已确认。"
      />
      <el-form label-width="80px" @submit.prevent>
        <el-form-item label="账单号">
          <span>{{ reasonTarget?.billNo ?? "-" }}</span>
        </el-form-item>
        <el-form-item label="应收金额">
          <span class="amount-strong">{{ money(reasonTarget?.totalAmount) }} 元</span>
        </el-form-item>
        <el-form-item :label="reasonMode === 'void' ? '作废原因' : '争议原因'" required>
          <el-input
            v-model="reasonForm.reason"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            :placeholder="reasonMode === 'void' ? '例：客户重复开票，账单号与 FBxxxx 重复' : '例：客户对超重费单价有异议，待商务确认'"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="reasonVisible = false">取消</el-button>
          <el-button
            :type="reasonMode === 'void' ? 'danger' : 'warning'"
            :loading="reasonSubmitting"
            @click="handleReasonSubmit"
          >
            {{ reasonMode === "void" ? "确认作废" : "确认标记" }}
          </el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 对账详情抽屉（读操作居右，标题带单号 + 顶部金额高亮卡） -->
    <el-drawer v-model="reconcileVisible" size="min(720px, 92%)" append-to-body>
      <template #header>
        <div class="detail-header">
          <span>对账详情{{ view ? ` · ${view.bill.billNo}` : "" }}</span>
          <el-tag v-if="view" :type="statusTagType(view.bill.status)" size="small" effect="light">
            {{ FREIGHT_BILL_STATUS_LABELS[view.bill.status] ?? view.bill.status }}
          </el-tag>
        </div>
      </template>
      <div v-loading="reconcileLoading">
        <template v-if="view">
          <div class="detail-amount-card">
            <span class="detail-amount-card__label">应收总额</span>
            <span class="detail-amount-card__value">¥{{ money(view.bill.totalAmount) }}</span>
            <span class="detail-amount-card__sub">
              结算单 {{ view.bill.orderCount }} 笔 · 应收合计 ¥{{ money(view.sumReceivable) }}
            </span>
          </div>
          <el-alert
            v-if="isLocked(view.bill)"
            type="warning"
            :closable="false"
            show-icon
            class="mb-3"
            title="账单已锁定（已关账）"
            :description="lockDesc(view.bill)"
          />
          <el-alert
            v-if="view.diff === 0"
            type="success"
            :closable="false"
            show-icon
            title="账实相符：账单总额 = Σ结算单应收 + 当前附加费"
            class="mb-3"
          />
          <el-alert
            v-else
            type="warning"
            :closable="false"
            show-icon
            :title="diffAlertTitle"
            class="mb-3"
          />

          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="账单号">{{ view.bill.billNo }}</el-descriptions-item>
            <el-descriptions-item label="对手方">{{ view.bill.counterparty || view.bill.customerId }}</el-descriptions-item>
            <el-descriptions-item label="客户ID">{{ view.bill.customerId }}</el-descriptions-item>
            <el-descriptions-item label="付款到期日">{{ view.bill.dueDate ?? "-" }}</el-descriptions-item>
            <el-descriptions-item label="账期">{{ periodRange(view.bill) }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag :type="statusTagType(view.bill.status)" effect="plain">
                {{ FREIGHT_BILL_STATUS_LABELS[view.bill.status] ?? view.bill.status }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="锁状态">
              <el-tag v-if="isLocked(view.bill)" type="danger" effect="plain">已锁</el-tag>
              <span v-else class="text-muted">未锁</span>
              <template v-if="view.bill.unlockReason">
                · 上次反锁：{{ view.bill.unlockReason }}
              </template>
            </el-descriptions-item>
            <el-descriptions-item label="账单总额(元)">{{ money(view.bill.totalAmount) }}</el-descriptions-item>
            <el-descriptions-item label="应收合计(元)">{{ money(view.sumReceivable) }}</el-descriptions-item>
            <el-descriptions-item label="差异(元)">
              <span :class="view.diff === 0 ? 'text-success' : 'text-danger'">
                {{ money(view.diff) }}
              </span>
            </el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ view.bill.createTime ?? "-" }}</el-descriptions-item>
            <el-descriptions-item label="备注" :span="2">{{ view.bill.remark || "-" }}</el-descriptions-item>
          </el-descriptions>

          <!-- FEAT-014：总额 = 四类分项之和，摊开看；附加费出账后变动时给出提示 -->
          <div class="detail-section-title">费用分项（出账快照）</div>
          <div class="diff-grid">
            <div class="diff-cell">
              <span class="diff-cell__label">基础运费</span>
              <span class="diff-cell__value">{{ feeMoney(view.freightAmount ?? view.sumReceivable) }}</span>
            </div>
            <div class="diff-cell">
              <span class="diff-cell__label">取件费</span>
              <span class="diff-cell__value">{{ feeMoney(view.pickupAmount) }}</span>
            </div>
            <div class="diff-cell">
              <span class="diff-cell__label">派送费</span>
              <span class="diff-cell__value">{{ feeMoney(view.deliveryAmount) }}</span>
            </div>
            <div class="diff-cell">
              <span class="diff-cell__label">增值/其他</span>
              <span class="diff-cell__value">{{ feeMoney(view.valueAddedAmount) }}</span>
            </div>
          </div>
          <el-alert
            v-if="view.surchargeChanged"
            type="warning"
            :closable="false"
            show-icon
            class="mb-3"
            :title="`出账后附加费有变动（快照 ${feeMoney(view.surchargeSnapshot)} → 当前 ${feeMoney(
              view.surchargeCurrent
            )}），账单金额未同步，差异需人工核实`"
          />

          <!-- FEAT-003：订单计价依据快照——回答"这单按协议价还是标准规则算的、命中哪版规则" -->
          <div class="detail-section-title">计价依据（订单快照）</div>
          <AppTable :data="priceSources" size="small" border>
            <el-table-column prop="orderNo" label="订单号" min-width="150" show-overflow-tooltip align="center" />
            <el-table-column label="金额(元)" width="110" align="center">
              <template #default="{ row }">{{ feeMoney(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="计价方式" width="110" align="center">
              <template #default="{ row }">
                <el-tag
                  v-if="row.priceBasis"
                  size="small"
                  :type="priceBasisTagType(row.priceBasis)"
                >
                  {{ priceBasisLabel(row.priceBasis) }}
                </el-tag>
                <span v-else class="text-muted">历史未知</span>
              </template>
            </el-table-column>
            <el-table-column label="协议ID" width="100" align="center">
              <template #default="{ row }">{{ row.hitAgreementId ?? "-" }}</template>
            </el-table-column>
            <el-table-column label="规则版本" width="120" align="center">
              <template #default="{ row }">{{ row.ruleVersion ?? "-" }}</template>
            </el-table-column>
            <el-table-column label="回落原因" min-width="190" align="center">
              <template #default="{ row }">
                <el-tag
                  v-if="row.fallbackReason"
                  size="small"
                  type="warning"
                >
                  {{ fallbackReasonLabel(row.fallbackReason) }}
                </el-tag>
                <span v-else class="text-muted">-</span>
              </template>
            </el-table-column>
          </AppTable>
          <p class="detail-footnote">
            快照随下单写入；历史单据无快照显示"历史未知"。回落原因表示下单时客户协议未命中或匹配异常，已按标准规则计价。
          </p>

          <div class="detail-section-title">账期毛利口径（应收 − 应付 − 赔付）</div>
          <div v-loading="diffLoading" class="diff-block">
            <template v-if="diff">
              <div class="diff-grid" :class="{ 'is-alert': diff.overThreshold }">
                <div class="diff-cell">
                  <span class="diff-cell__label">应收</span>
                  <span class="diff-cell__value">¥{{ money(diff.receivable) }}</span>
                </div>
                <div class="diff-cell">
                  <span class="diff-cell__label">应付</span>
                  <span class="diff-cell__value">¥{{ money(diff.payable) }}</span>
                  <span class="diff-cell__hint">
                    {{ diff.payableCount }} 趟<template v-if="diff.payableUnconfirmed > 0">
                      · 其中暂估 ¥{{ money(diff.payableUnconfirmed) }}</template>
                  </span>
                </div>
                <div class="diff-cell">
                  <span class="diff-cell__label">赔付</span>
                  <span class="diff-cell__value">¥{{ money(diff.compensation) }}</span>
                  <span class="diff-cell__hint">{{ diff.compensationCount }} 笔已赔付</span>
                </div>
                <div class="diff-cell">
                  <span class="diff-cell__label">毛利差额</span>
                  <span
                    class="diff-cell__value"
                    :class="diff.overThreshold ? 'text-danger' : 'text-success'"
                  >
                    ¥{{ money(diff.grossProfit) }}
                  </span>
                  <span class="diff-cell__hint">
                    差额率 {{ (Number(diff.ratio) * 100).toFixed(2) }}% · 阈值
                    {{ (Number(diff.threshold) * 100).toFixed(0) }}%
                  </span>
                </div>
              </div>

              <el-alert
                v-if="diff.overThreshold"
                type="error"
                :closable="false"
                show-icon
                title="毛利差额超出阈值，需登记差异原因"
                class="mb-3"
              />
              <el-alert type="info" :closable="false" show-icon :title="diff.scopeNote" class="mb-3" />

              <div class="diff-reason-row">
                <el-select v-model="diffReasonForm.reason" placeholder="差异原因（枚举）" clearable class="field-w180">
                  <el-option
                    v-for="(label, value) in DIFF_REASON_LABELS"
                    :key="value"
                    :value="value"
                    :label="label"
                  />
                </el-select>
                <el-input
                  v-model="diffReasonForm.note"
                  placeholder="补充说明（可空，最多 200 字）"
                  maxlength="200"
                  class="diff-reason-row__note"
                />
                <el-button
                  type="primary"
                  :loading="diffReasonSaving"
                  :disabled="!diffReasonForm.reason || isLocked(view.bill)"
                  @click="handleSaveDiffReason"
                >
                  保存
                </el-button>
                <span v-if="diff.diffReason" class="diff-reason-row__current">
                  当前：{{ DIFF_REASON_LABELS[diff.diffReason] ?? diff.diffReason }}
                  <template v-if="diff.diffNote">（{{ diff.diffNote }}）</template>
                </span>
              </div>
            </template>
            <el-empty v-else-if="!diffLoading" description="毛利数据加载失败" :image-size="70" />
          </div>

          <div class="detail-section-title">
            归集的应收结算单（{{ view.settlements.length }} 笔）<template v-if="claimDeductTotal > 0">
              · 赔付抵扣 ¥{{ money(claimDeductTotal) }}</template>
          </div>
          <AppTable :data="view.settlements" border size="small" max-height="420">
            <el-table-column prop="settlementNo" label="结算单号" min-width="170" show-overflow-tooltip align="center"/>
            <el-table-column prop="orderId" label="订单ID" min-width="120" show-overflow-tooltip align="center"/>
            <el-table-column label="应收金额(元)" width="120" align="center">
              <template #default="scope">{{ money(scope.row.receivableAmount) }}</template>
            </el-table-column>
            <el-table-column label="赔付抵扣(元)" width="120" align="center">
              <template #default="scope">
                <span :class="{ 'text-danger': claimDeductOf(scope.row.orderId) > 0 }">
                  {{ claimDeductOf(scope.row.orderId) > 0 ? money(claimDeductOf(scope.row.orderId)) : "-" }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="scope">
                {{ SETTLEMENT_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </template>
            </el-table-column>
            <el-table-column prop="createTime" label="创建时间" width="170" align="center">
              <template #default="scope">{{ scope.row.createTime ?? "-" }}</template>
            </el-table-column>
          </AppTable>
          <p class="detail-footnote">
            赔付抵扣为只读展示：已赔付理赔按订单归集，不冲减应收金额、不参与上方差异计算（金额调整口径随 C4 批次另定）。
          </p>

          <div class="detail-section-title">
            运费审批（申请 → 审批 → 留痕）
            <el-tag
              v-if="approvals.hasPending"
              type="warning"
              size="small"
              effect="light"
              class="approval-title-tag"
            >
              有待审批
            </el-tag>
          </div>
          <p class="detail-footnote">
            审批通过只做内部记账与留痕，<strong>不等于打款</strong>；打款仍走 POD-05 结算与支付渠道。
            同一账单同时只允许一张待审批单，驳回/撤回后可重新申请。
          </p>
          <div class="approval-actions">
            <el-input
              v-model="approvalForm.applyNote"
              placeholder="申请说明（可空，最多 200 字）"
              maxlength="200"
              class="approval-actions__note"
              :disabled="approvals.hasPending"
            />
            <el-button
              type="primary"
              :loading="approvalSubmitting"
              :disabled="approvals.hasPending || !canApplyApproval"
              @click="handleApplyApproval"
            >
              提交付款申请
            </el-button>
            <el-button
              v-if="approvals.hasPending"
              :loading="approvalSubmitting"
              @click="handleWithdrawApproval"
            >
              撤回我的申请
            </el-button>
            <el-button :loading="approvalExporting" @click="handleExportApprovals">导出留痕 CSV</el-button>
          </div>
          <AppTable v-loading="approvalsLoading" :data="approvals.rows" border size="small" max-height="300">
            <el-table-column label="状态" width="90" align="center">
              <template #default="scope">
                <el-tag :type="approvalTagType(scope.row.status)" size="small" effect="light">
                  {{ FREIGHT_APPROVAL_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="申请金额(元)" width="120" align="center">
              <template #default="scope">{{ money(scope.row.applyAmount) }}</template>
            </el-table-column>
            <el-table-column prop="applyTime" label="申请时间" width="170" align="center">
              <template #default="scope">{{ scope.row.applyTime ?? "-" }}</template>
            </el-table-column>
            <el-table-column prop="applyNote" label="申请说明" min-width="150" show-overflow-tooltip align="center">
              <template #default="scope">{{ scope.row.applyNote || "-" }}</template>
            </el-table-column>
            <el-table-column prop="auditTime" label="审批时间" width="170" align="center">
              <template #default="scope">{{ scope.row.auditTime ?? "-" }}</template>
            </el-table-column>
            <el-table-column label="驳回理由" width="130" align="center">
              <template #default="scope">
                {{ scope.row.rejectReason ? REJECT_REASON_LABELS[scope.row.rejectReason] ?? scope.row.rejectReason : "-" }}
              </template>
            </el-table-column>
            <el-table-column prop="auditNote" label="审批意见" min-width="140" show-overflow-tooltip align="center">
              <template #default="scope">{{ scope.row.auditNote || "-" }}</template>
            </el-table-column>
            <el-table-column label="操作" width="150" align="center">
              <template #default="scope">
                <template v-if="scope.row.status === FreightApprovalStatus.SUBMITTED">
                  <el-button link type="primary" size="small" @click="handleAuditApproval(scope.row, true)">通过</el-button>
                  <el-button link type="danger" size="small" @click="openRejectDialog(scope.row)">驳回</el-button>
                </template>
                <span v-else>-</span>
              </template>
            </el-table-column>
          </AppTable>
          <el-empty
            v-if="!approvalsLoading && approvals.rows.length === 0"
            description="暂无审批记录"
            :image-size="60"
          />
        </template>
      </div>
    </el-drawer>

    <!-- 驳回弹窗：理由走枚举白名单，说明可选 -->
    <el-dialog v-model="rejectVisible" title="驳回运费审批" width="min(460px, 92%)" append-to-body>
      <el-form label-width="88px">
        <el-form-item label="驳回理由">
          <el-select v-model="rejectForm.reason" placeholder="必选（枚举白名单）" class="field-w180">
            <el-option
              v-for="(label, value) in REJECT_REASON_LABELS"
              :key="value"
              :value="value"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="审批意见">
          <el-input
            v-model="rejectForm.note"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="补充说明（可空，最多 200 字）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button
          type="danger"
          :loading="rejectSubmitting"
          :disabled="!rejectForm.reason"
          @click="submitReject"
        >
          确认驳回
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { useIsMobile } from "@/layouts/composables/useLayoutDevice";
import { useRouter } from "vue-router";
import { Plus } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import FreightBillAPI, {
  DIFF_REASON_LABELS,
  FALLBACK_REASON_LABELS,
  FREIGHT_BILL_STATUS_LABELS,
  PRICE_BASIS_LABELS,
  SETTLEMENT_STATUS_LABELS,
  STATEMENT_EXPORT_COLUMNS,
  FreightBillLockStatus,
  FreightBillStatus,
  type FreightBillDiffView,
  type FreightBillRecord,
  type ReconcileView,
  type StatementRow,
} from "@/api/freight-bill";
import FreightApprovalAPI, {
  FREIGHT_APPROVAL_STATUS_LABELS,
  REJECT_REASON_LABELS,
  FreightApprovalStatus,
  type FreightApprovalRecord,
} from "@/api/freight-approval";

defineOptions({ name: "FreightBill" });

const router = useRouter();

/** 统计快照分页上限：dev 量级内汇总准确；单量增长后应下沉后端聚合接口 */
const STATS_PAGE_SIZE = 500;

/** 查询与列表状态 */
const query = ref<{ page: number; pageSize: number; billNo?: string; customerId?: string; status?: number }>({
  page: 1,
  pageSize: 10,
});

const isMobile = useIsMobile();
const loading = ref(false);
const loadError = ref(false);
const list = ref<FreightBillRecord[]>([]);
const total = ref(0);

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await FreightBillAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      billNo: query.value.billNo?.trim() || undefined,
      customerId: query.value.customerId?.trim() || undefined,
      status: query.value.status,
    });
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
  } catch {
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  query.value.page = 1;
  loadList();
}

function handleReset() {
  query.value = { page: 1, pageSize: 10 };
  loadList();
}

/** 跳邻近页：客户应收 ↔ 承运商应付（同一财务结算簇，菜单 250/251 相邻） */
function goCarrierPayable() {
  router.push({ path: "/carrier-payable" });
}

function money(value: number | null | undefined): string {
  if (value == null) return "-";
  return Number(value).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function periodRange(row: FreightBillRecord): string {
  if (!row.periodStart && !row.periodEnd) return "-";
  const start = row.periodStart ?? "?";
  const end = row.periodEnd ?? "?";
  // 同年账期省掉重复年份：1280 宽度下列里放不下「2026-11-01 ~ 2026-11-30」，
  // 会被折成两行；年份放到副行，主行只留月日
  const sameYear =
    start.length >= 10 && end.length >= 10 && start.slice(0, 4) === end.slice(0, 4);
  return sameYear ? `${start.slice(5)} ~ ${end.slice(5)}` : `${start} ~ ${end}`;
}

/** 账期年份（跨年时返回空串，由主行完整日期承担） */
function periodYear(row: FreightBillRecord): string {
  const start = row.periodStart ?? "";
  const end = row.periodEnd ?? "";
  if (start.length < 10 || end.length < 10) return "";
  return start.slice(0, 4) === end.slice(0, 4) ? `${start.slice(0, 4)} 年` : "";
}

/** 列表「费用分项」文案：四分项摊开，缺数据回落 '-'，直接核对总额口径（FEAT-014）。
 *  分两行（运费/取件 一行、派送/增值 一行），列宽 1280 档也能看全，不用省略号 */
function itemBreakdown(row: FreightBillRecord): string {
  const freight = `运费 ${money(row.freightAmount)}`;
  const pickup = `取件 ${money(row.pickupAmount)}`;
  const delivery = `派送 ${money(row.deliveryAmount)}`;
  const extra = `增值 ${money(row.valueAddedAmount)}`;
  return `${freight} · ${pickup}\n${delivery} · ${extra}`;
}

/** 金额带 ¥ 前缀；无数据给 '-'，避免出现 "¥-" */
function feeMoney(value: number | null | undefined): string {
  return value == null ? "-" : `¥${money(value)}`;
}

function statusTagType(status: number): "warning" | "success" | "info" | "danger" {
  if (status === FreightBillStatus.PENDING) return "warning";
  if (status === FreightBillStatus.CONFIRMED) return "success";
  if (status === FreightBillStatus.DISPUTED) return "danger";
  return "info";
}

/** ---------- 月结锁定 / 反锁（《139》D-71② A 钱路闭环，m1=独立标志位）---------- */
const lockingId = ref("");
const unlockingId = ref("");

function isLocked(row?: FreightBillRecord | null): boolean {
  return !!row && row.lockStatus === FreightBillLockStatus.LOCKED;
}

/** 「已锁」标签的悬浮说明：锁定人 + 锁定时间 */
function lockHint(row: FreightBillRecord): string {
  return `锁定人 ${row.lockBy ?? "-"} · ${row.lockTime ?? "-"}`;
}

/** 详情抽屉的锁定提示：含最近一次反锁留痕（原因/操作人/时间） */
function lockDesc(bill: FreightBillRecord): string {
  const base = `锁定人 ${bill.lockBy ?? "-"} · ${bill.lockTime ?? "-"}`;
  const history = bill.unlockReason
    ? `；上次反锁：${bill.unlockReason}${bill.unlockBy ? `（${bill.unlockBy} ${bill.unlockTime ?? ""}）` : ""}`
    : "";
  return `${base}${history}。锁定期间核销、作废、争议与差异标记一律拒绝，如需调整请先反锁并填写原因。`;
}

async function handleLock(row: FreightBillRecord) {
  try {
    await ElMessageBox.confirm(
      `锁定后本单全冻：核销、作废、争议与差异标记一律拒绝（对账与导出不受影响）。确认锁定账单 ${row.billNo}？`,
      "月结锁定",
      { type: "warning", confirmButtonText: "锁定", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  lockingId.value = row.id;
  try {
    await FreightBillAPI.lock(row.id);
    ElMessage.success("账单已锁定");
    if (reconcileVisible.value && view.value?.bill.id === row.id) {
      await openReconcile(view.value.bill);
    }
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出（状态变更等场景后端已给明确文案）
  } finally {
    lockingId.value = "";
  }
}

async function handleUnlock(row: FreightBillRecord) {
  let reason = "";
  try {
    const res = await ElMessageBox.prompt(
      "反锁后恢复核销/作废/争议与差异标记，请填写反锁原因（必填，留痕操作人与时间）",
      "反锁账单",
      {
        inputPlaceholder: "如：客户对超重费口径有异议，需重核后再关账",
        inputValidator: (value: string) => !!value.trim() || "反锁原因必填",
        confirmButtonText: "反锁",
        cancelButtonText: "取消",
        type: "warning",
      }
    );
    reason = res.value.trim();
  } catch {
    return;
  }
  unlockingId.value = row.id;
  try {
    await FreightBillAPI.unlock(row.id, reason);
    ElMessage.success("账单已反锁");
    if (reconcileVisible.value && view.value?.bill.id === row.id) {
      await openReconcile(view.value.bill);
    }
    loadList();
    loadStats();
  } catch {
    // 同上
  } finally {
    unlockingId.value = "";
  }
}

/** ---------- 顶部统计卡 ---------- */
const stats = reactive({
  total: 0,
  totalAmount: 0,
  pendingCount: 0,
  pendingAmount: 0,
  confirmedCount: 0,
  confirmedAmount: 0,
  writtenOffCount: 0,
  writtenOffAmount: 0,
});

async function loadStats() {
  try {
    const res = await FreightBillAPI.page({ page: 1, pageSize: STATS_PAGE_SIZE });
    const rows = res?.records ?? [];
    // 累计字段必须显式归零：{...stats} 会带入上次快照，否则搜索/翻页/重置时在上次结果上叠加翻倍
    const acc = {
      ...stats,
      // total 在循环内按「非作废」累加，这里必须显式归零
      total: 0,
      totalAmount: 0,
      pendingCount: 0,
      pendingAmount: 0,
      confirmedCount: 0,
      confirmedAmount: 0,
      writtenOffCount: 0,
      writtenOffAmount: 0,
    };
    for (const r of rows) {
      // 已作废不计入任何统计（作废单不是应收，也不该占"共 N 张账单"）
      if (r.status === FreightBillStatus.VOIDED) {
        continue;
      }
      const amount = Number(r.totalAmount ?? 0);
      acc.total += 1;
      acc.totalAmount += amount;
      if (r.status === FreightBillStatus.PENDING) {
        acc.pendingCount += 1;
        acc.pendingAmount += amount;
      } else if (r.status === FreightBillStatus.CONFIRMED) {
        acc.confirmedCount += 1;
        acc.confirmedAmount += amount;
      } else if (r.status === FreightBillStatus.WRITTEN_OFF) {
        acc.writtenOffCount += 1;
        acc.writtenOffAmount += amount;
      }
    }
    Object.assign(stats, acc);
  } catch {
    /* 统计失败不打断列表主流程，保留上次快照 */
  }
}

interface StatCard {
  key: string;
  label: string;
  value: string;
  hint: string;
  tone: "primary" | "warning" | "success" | "info";
  filterable?: boolean;
  status?: number;
}

const statCards = computed<StatCard[]>(() => [
  {
    key: "pending",
    label: "待确认账单",
    value: String(stats.pendingCount),
    hint: `待确认金额 ¥${money(stats.pendingAmount)}`,
    tone: "warning",
    filterable: true,
    status: FreightBillStatus.PENDING,
  },
  {
    key: "confirmed",
    label: "已确认待核销",
    value: String(stats.confirmedCount),
    hint: `待核销金额 ¥${money(stats.confirmedAmount)}`,
    tone: "primary",
    filterable: true,
    status: FreightBillStatus.CONFIRMED,
  },
  {
    key: "writtenOff",
    label: "已核销",
    value: String(stats.writtenOffCount),
    hint: `累计核销 ¥${money(stats.writtenOffAmount)}`,
    tone: "success",
    filterable: true,
    status: FreightBillStatus.WRITTEN_OFF,
  },
  {
    key: "totalAmount",
    label: "应收总额",
    value: `¥${money(stats.totalAmount)}`,
    hint: `共 ${stats.total} 张账单`,
    tone: "info",
  },
]);

/** 统计卡点击下钻：再次点击同卡取消筛选 */
function onStatClick(card: StatCard) {
  if (!card.filterable || card.status == null) return;
  query.value.status = query.value.status === card.status ? undefined : card.status;
  query.value.page = 1;
  loadList();
}

/** ---------- 生成账单弹窗 ---------- */
const generateVisible = ref(false);
const generating = ref(false);
const generateFormRef = ref<FormInstance>();
const generateForm = reactive<{ customerId: string; period: [string, string] | null }>({
  customerId: "",
  period: null,
});

const generateRules: FormRules = {
  customerId: [{ required: true, message: "客户ID不能为空", trigger: "blur" }],
  period: [{ required: true, message: "请选择账期起止", trigger: "change" }],
};

function openGenerate() {
  resetGenerate();
  generateVisible.value = true;
}

function resetGenerate() {
  generateForm.customerId = "";
  generateForm.period = null;
}

async function handleGenerate() {
  const valid = await generateFormRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid || !generateForm.period) return;
  generating.value = true;
  try {
    const bill = await FreightBillAPI.generate(
      generateForm.customerId.trim(),
      generateForm.period[0],
      generateForm.period[1]
    );
    ElMessage.success(`账单已生成：${(bill as FreightBillRecord | undefined)?.billNo ?? "成功"}`);
    generateVisible.value = false;
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    generating.value = false;
  }
}

/** ---------- 对账详情抽屉（读操作居右） ---------- */
const reconcileVisible = ref(false);
const reconcileLoading = ref(false);
const view = ref<ReconcileView | null>(null);

/**
 * 差异提示口径（FEAT-014）：diff = 账单总额 − Σ应收 − 当前附加费。
 * 附加费出账后变动时明确点出"账单未同步"，避免被读成结算单漏算。
 */
const diffAlertTitle = computed(() => {
  const v = view.value;
  if (!v) return "";
  const base = `存在差异：账单总额 − Σ结算单应收 − 当前附加费 = ${money(v.diff)} 元`;
  return v.surchargeChanged ? `${base}；出账后附加费有变动，账单未同步` : `${base}，请人工核实`;
});

/** ---------- FEAT-003：订单计价依据快照（协议价 / 标准规则 + 回落原因） ---------- */
const priceSources = computed(() => view.value?.priceSources ?? []);

function priceBasisLabel(basis: string): string {
  return PRICE_BASIS_LABELS[basis] ?? basis;
}

function fallbackReasonLabel(reason: string): string {
  return FALLBACK_REASON_LABELS[reason] ?? reason;
}

function priceBasisTagType(basis: string): "success" | "info" {
  return basis === "AGREEMENT" ? "success" : "info";
}

/** ---------- 赔付抵扣（卡 B ⑤，只读展示，不冲减应收） ---------- */
/** 本账单已赔付合计，供明细表标题提示；后端口径按订单归集 */
const claimDeductTotal = computed(() => Number(view.value?.claimDeductTotal ?? 0));

/**
 * 取某订单的赔付抵扣金额。
 *
 * <p>后端 claimDeductByOrder 的键是订单ID字符串（订单ID 是雪花 Long，前端 settlement.orderId
 * 为 number，直接下标会因精度/类型不一致取不到，故统一转字符串再查）；缺失按 0 处理。</p>
 */
function claimDeductOf(orderId: number | string | null | undefined): number {
  if (orderId === null || orderId === undefined) {
    return 0;
  }
  const map = view.value?.claimDeductByOrder;
  return Number(map?.[String(orderId)] ?? 0);
}

/** ---------- 运费审批（《79》卡 H-4，审批通过≠打款 D-27） ---------- */
const approvals = reactive<{ rows: FreightApprovalRecord[]; hasPending: boolean }>({ rows: [], hasPending: false });
const approvalsLoading = ref(false);
const approvalSubmitting = ref(false);
const approvalExporting = ref(false);
const approvalForm = reactive<{ applyNote: string }>({ applyNote: "" });
const rejectVisible = ref(false);
const rejectSubmitting = ref(false);
const rejectForm = reactive<{ id: string; reason: string; note: string }>({ id: "", reason: "", note: "" });

/** 只有待确认/已确认的账单可发起付款申请（与后端 apply 校验同口径） */
const canApplyApproval = computed(() => {
  const status = view.value?.bill.status;
  return status === FreightBillStatus.PENDING || status === FreightBillStatus.CONFIRMED;
});

function approvalTagType(status: number) {
  if (status === FreightApprovalStatus.APPROVED) {
    return "success";
  }
  if (status === FreightApprovalStatus.REJECTED) {
    return "danger";
  }
  if (status === FreightApprovalStatus.SUBMITTED) {
    return "warning";
  }
  return "info";
}

async function loadApprovals(billId: string) {
  approvalsLoading.value = true;
  try {
    const res = await FreightApprovalAPI.listByBill(billId);
    approvals.rows = res?.rows ?? [];
    approvals.hasPending = Boolean(res?.hasPending);
  } catch {
    // 审批留痕是辅助信息：失败不清空已有数据，页面保留脚注说明
    approvals.rows = [];
    approvals.hasPending = false;
  } finally {
    approvalsLoading.value = false;
  }
}

async function handleApplyApproval() {
  if (!view.value) {
    return;
  }
  approvalSubmitting.value = true;
  try {
    await FreightApprovalAPI.apply(view.value.bill.id, approvalForm.applyNote || undefined);
    ElMessage.success("付款审批申请已提交，等待审批");
    approvalForm.applyNote = "";
    await loadApprovals(view.value.bill.id);
  } finally {
    approvalSubmitting.value = false;
  }
}

async function handleWithdrawApproval() {
  const pending = approvals.rows.find((row) => row.status === FreightApprovalStatus.SUBMITTED);
  if (!pending || !view.value) {
    ElMessage.warning("当前没有可撤回的待审批申请");
    return;
  }
  await ElMessageBox.confirm("撤回后该申请作废，需重新提交才能再走审批，确定撤回？", "撤回审批申请", {
    type: "warning",
  });
  approvalSubmitting.value = true;
  try {
    await FreightApprovalAPI.withdraw(pending.id);
    ElMessage.success("已撤回");
    await loadApprovals(view.value.bill.id);
  } finally {
    approvalSubmitting.value = false;
  }
}

async function handleAuditApproval(row: FreightApprovalRecord, pass: boolean) {
  if (!view.value) {
    return;
  }
  await ElMessageBox.confirm(
    pass
      ? "通过后本单只做内部记账与留痕，不会触发打款（D-27）。确定通过？"
      : "确定驳回该申请？",
    pass ? "通过审批" : "驳回审批",
    { type: pass ? "info" : "warning" },
  );
  approvalSubmitting.value = true;
  try {
    await FreightApprovalAPI.audit(row.id, pass);
    ElMessage.success(pass ? "已通过（未触发打款）" : "已驳回");
    await loadApprovals(view.value.bill.id);
  } finally {
    approvalSubmitting.value = false;
  }
}

function openRejectDialog(row: FreightApprovalRecord) {
  rejectForm.id = row.id;
  rejectForm.reason = "";
  rejectForm.note = "";
  rejectVisible.value = true;
}

async function submitReject() {
  if (!view.value || !rejectForm.reason) {
    return;
  }
  rejectSubmitting.value = true;
  try {
    await FreightApprovalAPI.audit(rejectForm.id, false, rejectForm.reason, rejectForm.note || undefined);
    ElMessage.success("已驳回");
    rejectVisible.value = false;
    await loadApprovals(view.value.bill.id);
  } finally {
    rejectSubmitting.value = false;
  }
}

/** 审批留痕导出 CSV：带 BOM 头，Excel 打开中文不乱码（与本仓卡 F 导出同做法） */
async function handleExportApprovals() {
  if (!view.value) {
    return;
  }
  approvalExporting.value = true;
  try {
    const res = await FreightApprovalAPI.exportRows(view.value.bill.id);
    const rows = res?.rows ?? [];
    const header = ["账单号", "申请金额(元)", "状态", "申请时间", "申请说明", "审批时间", "驳回理由", "审批意见"];
    const lines = rows.map((row) =>
      [
        row.billNo,
        row.applyAmount ?? "",
        FREIGHT_APPROVAL_STATUS_LABELS[row.status] ?? row.status,
        row.applyTime ?? "",
        row.applyNote ?? "",
        row.auditTime ?? "",
        row.rejectReason ? REJECT_REASON_LABELS[row.rejectReason] ?? row.rejectReason : "",
        row.auditNote ?? "",
      ]
        .map((cell) => `"${String(cell).replace(/"/g, '""')}"`)
        .join(","),
    );
    const csv = `\uFEFF${header.join(",")}\n${lines.join("\n")}`;
    const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = `运费审批留痕_${view.value.bill.billNo}.csv`;
    link.click();
    URL.revokeObjectURL(url);
    ElMessage.success(`已导出 ${rows.length} 条审批留痕`);
  } finally {
    approvalExporting.value = false;
  }
}

/** ---------- 对账单导出（FEAT-014，GET /statement/{id}/export） ---------- */
const statementExporting = ref(false);

/**
 * 对账单 CSV 下载：列顺序/表头与后端 STATEMENT_EXPORT_COLUMNS 白名单一致，
 * 带 BOM 头防 Excel 中文乱码；行内差异原因/说明由后端填充。
 */
async function handleExportStatement(row: FreightBillRecord) {
  if (statementExporting.value) return;
  statementExporting.value = true;
  try {
    const res: StatementRow[] = (await FreightBillAPI.statementExport(row.id)) ?? [];
    const lines = res.map((item) =>
      STATEMENT_EXPORT_COLUMNS.map((col) => `"${String(item[col] ?? "").replace(/"/g, '""')}"`).join(",")
    );
    const csv = `\uFEFF${STATEMENT_EXPORT_COLUMNS.join(",")}\n${lines.join("\n")}`;
    const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = `对账单_${row.billNo}.csv`;
    link.click();
    URL.revokeObjectURL(url);
    ElMessage.success(`已导出 ${res.length} 行对账单`);
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    statementExporting.value = false;
  }
}

/** ---------- 账期毛利口径（卡 D ②，2026-12-15 拍板：应收−应付−赔付） ---------- */
const diff = ref<FreightBillDiffView | null>(null);
const diffLoading = ref(false);
const diffReasonSaving = ref(false);
const diffReasonForm = reactive<{ reason: string; note: string }>({ reason: "", note: "" });

async function openReconcile(row: FreightBillRecord) {
  reconcileVisible.value = true;
  reconcileLoading.value = true;
  view.value = null;
  diff.value = null;
  diffReasonForm.reason = "";
  diffReasonForm.note = "";
  // 两个读接口并行：对账视图（客户口径）与毛利视图（账期口径）互不依赖
  diffLoading.value = true;
  const [viewRes, diffRes] = await Promise.allSettled([
    FreightBillAPI.reconcile(row.id),
    FreightBillAPI.diff(row.id),
  ]);
  if (viewRes.status === "fulfilled") {
    view.value = viewRes.value;
  }
  if (diffRes.status === "fulfilled") {
    diff.value = diffRes.value;
    diffReasonForm.reason = diffRes.value?.diffReason ?? "";
    diffReasonForm.note = diffRes.value?.diffNote ?? "";
  }
  reconcileLoading.value = false;
  diffLoading.value = false;
  // 审批留痕单独拉取（不参与上面两个视图的失败判定，审批不可用不影响对账阅读）
  approvals.rows = [];
  approvals.hasPending = false;
  approvalForm.applyNote = "";
  void loadApprovals(row.id);
}

/** ---------- 账期毛利口径：保存差异原因 ---------- */
async function handleSaveDiffReason() {
  const bill = view.value?.bill;
  if (!bill || !diffReasonForm.reason) return;
  diffReasonSaving.value = true;
  try {
    await FreightBillAPI.markDiffReason(bill.id, diffReasonForm.reason, diffReasonForm.note || undefined);
    // 本地回填已保存值，避免为一次标记再拉一遍整页
    if (diff.value) {
      diff.value.diffReason = diffReasonForm.reason;
      diff.value.diffNote = diffReasonForm.note || undefined;
    }
    ElMessage.success("差异原因已保存");
  } catch {
    // 失败提示由请求拦截器统一弹出
  } finally {
    diffReasonSaving.value = false;
  }
}

/** 确认（0→1） */
async function handleConfirm(row: FreightBillRecord) {
  try {
    await ElMessageBox.confirm(
      `确认账单 ${row.billNo}？确认后其下 ${row.orderCount} 笔结算单将联动置为「已对账」。`,
      "确认账单",
      { type: "warning", confirmButtonText: "确认账单", cancelButtonText: "取消" }
    );
  } catch {
    // 用户取消
    return;
  }
  try {
    await FreightBillAPI.confirm(row.id);
    ElMessage.success("账单已确认");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

/** 核销（1→2，不可逆） */
async function handleWriteOff(row: FreightBillRecord) {
  try {
    await ElMessageBox.confirm(
      `核销账单 ${row.billNo}（应收 ¥${money(row.totalAmount)} 元）？核销后不可恢复，其下结算单将联动置为「已结算」。`,
      "核销账单",
      { type: "warning", confirmButtonText: "确认核销", cancelButtonText: "取消" }
    );
  } catch {
    // 用户取消
    return;
  }
  try {
    await FreightBillAPI.writeOff(row.id);
    ElMessage.success("账单已核销");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

/** ---------- 作废 / 争议（《79》卡 D ③） ---------- */
/** 作废仅待确认/已确认可做；已核销与已作废为终态 */
function isVoidable(row: FreightBillRecord): boolean {
  return row.status === FreightBillStatus.PENDING || row.status === FreightBillStatus.CONFIRMED;
}

/** 争议同理：争议中的单只能「解除争议」，不能重复标记 */
function isDisputable(row: FreightBillRecord): boolean {
  return row.status === FreightBillStatus.PENDING || row.status === FreightBillStatus.CONFIRMED;
}

/** 有无下拉可选项（无权限时下拉里会是空的，先按业务状态判断，避免出现空菜单） */
function hasMoreActions(row: FreightBillRecord): boolean {
  return isVoidable(row) || row.status === FreightBillStatus.DISPUTED;
}

const reasonVisible = ref(false);
const reasonSubmitting = ref(false);
const reasonMode = ref<"void" | "dispute">("void");
const reasonTarget = ref<FreightBillRecord | null>(null);
const reasonForm = reactive<{ reason: string }>({ reason: "" });

function onMoreCommand(cmd: string, row: FreightBillRecord) {
  if (cmd === "void") {
    openReason("void", row);
  } else if (cmd === "dispute") {
    openReason("dispute", row);
  } else if (cmd === "resolve-dispute") {
    handleResolveDispute(row);
  }
}

function openReason(mode: "void" | "dispute", row: FreightBillRecord) {
  reasonMode.value = mode;
  reasonTarget.value = row;
  reasonForm.reason = "";
  reasonVisible.value = true;
}

async function handleReasonSubmit() {
  const row = reasonTarget.value;
  if (!row) return;
  const reason = reasonForm.reason.trim();
  if (!reason) {
    ElMessage.warning("请填写原因");
    return;
  }
  reasonSubmitting.value = true;
  try {
    if (reasonMode.value === "void") {
      await FreightBillAPI.voidBill(row.id, reason);
      ElMessage.success("账单已作废，其下结算单已释放回「待对账」");
    } else {
      await FreightBillAPI.dispute(row.id, reason);
      ElMessage.success("已标记争议");
    }
    reasonVisible.value = false;
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，弹窗保留便于重试
  } finally {
    reasonSubmitting.value = false;
  }
}

async function handleResolveDispute(row: FreightBillRecord) {
  try {
    await ElMessageBox.confirm(
      `解除账单 ${row.billNo} 的争议？解除后状态回到「已确认」，可继续核销。`,
      "解除争议",
      { type: "info", confirmButtonText: "解除", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await FreightBillAPI.resolveDispute(row.id);
    ElMessage.success("已解除争议");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

onMounted(() => {
  loadList();
  loadStats();
});
</script>

<style scoped lang="scss">
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* 作废/争议弹窗顶部说明与操作列「更多」下拉的间距 */
.reason-alert {
  margin-bottom: var(--space-3);
}

.op-more {
  margin-left: var(--space-2);
  vertical-align: middle;
}

/* ---------- 统计卡（参照 transport-board stage-card 范式） ---------- */
.stat-row {
  flex-shrink: 0;
}

.stat-card {
  padding: var(--space-3) var(--space-4);
  background: var(--content-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--card-radius);
  box-shadow: var(--card-shadow);
  transition:
    transform 0.15s ease,
    border-color 0.15s ease;

  &.is-clickable {
    cursor: pointer;

    &:hover {
      transform: translateY(-2px);
    }
  }

  &.is-active {
    border-color: var(--el-color-primary);

    .stat-card__label {
      color: var(--el-color-primary);
    }
  }

  &__label {
    font-size: var(--font-aux);
    color: var(--el-text-color-secondary);
  }

  &__value {
    margin-top: var(--space-1);
    font-size: var(--font-hero);
    font-weight: var(--font-weight-bold);
    font-variant-numeric: tabular-nums;
    line-height: 1.2;
    color: var(--el-text-color-primary);

    &--warning {
      color: var(--el-color-warning);
    }

    &--primary {
      color: var(--el-color-primary);
    }

    &--success {
      color: var(--el-color-success);
    }

    &--info {
      color: var(--el-text-color-primary);
    }
  }

  &__hint {
    margin-top: var(--space-1);
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }
}

/* ---------- 展开行 ---------- */
.expand-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-6);
  align-items: center;
  padding: var(--space-1) var(--space-4);
  font-size: var(--font-aux);
  color: var(--el-text-color-regular);

  &__item b {
    margin-left: var(--space-1);
    font-weight: var(--font-weight-semibold);
    color: var(--el-text-color-primary);
  }
}

/* ---------- 生成弹窗分区 ---------- */
.gen-section-title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);

  &:first-child {
    margin-top: 0;
  }
}

.gen-empty-alert {
  margin-top: var(--space-1);
}

/* ---------- 对账抽屉 ---------- */
.detail-header {
  display: flex;
  gap: var(--space-2);
  align-items: center;
}

.detail-amount-card {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-3);
  align-items: baseline;
  padding: var(--space-3) var(--space-4);
  margin-bottom: var(--space-3);
  background: var(--el-fill-color-light);
  border-radius: var(--card-radius);

  &__label {
    font-size: var(--font-aux);
    color: var(--el-text-color-secondary);
  }

  &__value {
    font-size: var(--font-hero);
    font-weight: var(--font-weight-bold);
    font-variant-numeric: tabular-nums;
    color: var(--el-color-danger);
  }

  &__sub {
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }
}

/* ---------- 账期毛利口径区块（卡 D ②） ---------- */
.diff-block {
  margin-bottom: var(--space-4);
}

.diff-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
  padding: var(--space-3);
  margin-bottom: var(--space-3);
  background: var(--content-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-md);

  &.is-alert {
    border-color: var(--el-color-danger);
  }
}

.diff-cell {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
}

.diff-cell__label {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.diff-cell__value {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
}

.diff-cell__hint {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.diff-reason-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: center;
  margin-bottom: var(--space-3);

  &__note {
    width: 320px;
  }

  &__current {
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }
}

.text-danger {
  color: var(--el-color-danger);
}

.text-success {
  color: var(--el-color-success);
}

.detail-section-title {
  margin: var(--space-4) 0 var(--space-2);
  font-size: var(--font-aux);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.detail-footnote {
  margin: var(--space-2) 0 0;
  font-size: var(--font-tip);
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.text-muted {
  color: var(--el-text-color-secondary);
}

.approval-title-tag {
  margin-left: var(--space-2);
}

.approval-actions {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  margin-bottom: var(--space-2);
}

.approval-actions__note {
  flex: 1 1 auto;
  min-width: 0;
}

.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  // 整列金额都刷成 danger 红时，一屏红字反而看不出哪个该处理；金额走正文色，
  // 真需要告警的金额由状态标签/异常标记表达
  color: var(--el-text-color-primary);
}

/* 费用分项：两行固定排布（运费/取件、派送/增值），不省略、不截断 */
.fee-breakdown {
  font-size: var(--font-aux);
  line-height: 1.45;
  word-break: break-word;
  white-space: pre-line;
}
</style>
