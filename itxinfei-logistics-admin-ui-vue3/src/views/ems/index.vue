<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <!-- ============ EMS-01 收件清单 ============ -->
        <el-tab-pane label="收件清单" name="intake">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-form :model="intakeQuery" inline @submit.prevent>
                <el-form-item label="运单号">
                  <el-input
                    v-model="intakeQuery.waybillNo"
                    placeholder="精确匹配运单号"
                    clearable
                    class="filter-w200"
                    @keyup.enter="handleIntakeSearch"
                  />
                </el-form-item>
                <el-form-item label="分拣状态">
                  <el-select v-model="intakeQuery.sortStatus" placeholder="全部" clearable class="filter-w140">
                    <el-option v-for="item in INTAKE_SORT_STATUS_LABELS" :key="item" :value="item" :label="INTAKE_SORT_STATUS_LABELS[item]" />
                  </el-select>
                </el-form-item>
                <el-form-item>
                  <el-button type="primary" :loading="intakeLoading" @click="handleIntakeSearch">查询</el-button>
                  <el-button @click="handleIntakeReset">重置</el-button>
                </el-form-item>
              </el-form>
            </div>
            <div class="page-toolbar__right">
              <el-button type="primary" @click="openIntakeDialog">批量收件登记</el-button>
            </div>
          </div>

          <div class="page-table-wrapper">
            <AppTable v-loading="intakeLoading" :data="intakeList" class="page-table" border>
              <template #empty>
                <el-empty v-if="intakeLoadError" description="加载失败" :image-size="56">
                  <el-button type="primary" @click="loadIntake">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无收件记录" :image-size="56" />
              </template>
              <el-table-column prop="waybillNo" label="运单号" min-width="139" show-overflow-tooltip align="center"/>
              <el-table-column prop="pieceCount" label="件数" width="79" align="center" />
              <el-table-column label="称重复核(kg)" width="113" align="center">
                <template #default="scope">{{ money(scope.row.grossWeight) }}</template>
              </el-table-column>
              <el-table-column prop="receiverName" label="收件人" min-width="105" show-overflow-tooltip align="center"/>
              <el-table-column prop="receiverPhone" label="收件电话" width="121" show-overflow-tooltip align="center"/>
              <el-table-column prop="destinationText" label="目的地" min-width="114" show-overflow-tooltip align="center"/>
              <el-table-column label="分拣状态" width="96" align="center">
                <template #default="scope">
                  <el-tag :type="scope.row.sortStatus === IntakeSortStatus.SORTED ? 'success' : 'info'" size="small">
                    {{ INTAKE_SORT_STATUS_LABELS[scope.row.sortStatus] }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="交接" width="79" align="center">
                <template #default="scope">
                  <el-tag :type="scope.row.handoverStatus === 1 ? 'success' : 'info'" size="small" effect="plain">
                    {{ scope.row.handoverStatus === 1 ? "已交接" : "未交接" }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="createTime" label="收件时间" width="154" align="center">
                <template #default="scope">
                  <span class="page-cell-nowrap">{{ formatTime(scope.row.createTime) }}</span>
                </template>
              </el-table-column>
            </AppTable>
          </div>

          <div class="page-pagination">
            <el-pagination
              v-model:current-page="intakeQuery.page"
              v-model:page-size="intakeQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="intakeTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadIntake"
              @current-change="loadIntake"
            />
          </div>
        </el-tab-pane>

        <!-- ============ EMS-02 分拣路由 ============ -->
        <el-tab-pane label="分拣路由" name="sort">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-form :model="ruleQuery" inline @submit.prevent>
                <el-form-item label="规则名称">
                  <el-input
                    v-model="ruleQuery.ruleName"
                    placeholder="规则名称"
                    clearable
                    class="filter-w180"
                    @keyup.enter="handleRuleSearch"
                  />
                </el-form-item>
                <el-form-item label="状态">
                  <el-select v-model="ruleQuery.status" placeholder="全部" clearable class="filter-w120">
                    <el-option v-for="item in RULE_STATUS_LABELS" :key="item" :value="item" :label="RULE_STATUS_LABELS[item]" />
                  </el-select>
                </el-form-item>
                <el-form-item>
                  <el-button type="primary" :loading="ruleLoading" @click="handleRuleSearch">查询</el-button>
                  <el-button @click="handleRuleReset">重置</el-button>
                </el-form-item>
              </el-form>
            </div>
            <div class="page-toolbar__right">
              <el-button type="primary" @click="openRuleDialog()">新增规则</el-button>
              <el-button type="success" :loading="sorting" @click="handleSortRun">执行分拣</el-button>
            </div>
          </div>

          <div class="page-table-wrapper">
            <AppTable v-loading="ruleLoading" :data="ruleList" class="page-table" border>
              <template #empty>
                <el-empty v-if="ruleLoadError" description="加载失败" :image-size="56">
                  <el-button type="primary" @click="loadRules">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无路由规则" :image-size="56" />
              </template>
              <el-table-column prop="ruleName" label="规则名称" min-width="140" show-overflow-tooltip align="center"/>
              <el-table-column prop="destinationPrefix" label="目的地前缀" min-width="120" show-overflow-tooltip align="center"/>
              <el-table-column prop="lineId" label="命中线路" width="100" align="center" />
              <el-table-column label="时效档" width="90" align="center">
                <template #default="scope">{{ TIME_LEVEL_LABELS[scope.row.timeLevel] }}</template>
              </el-table-column>
              <el-table-column prop="priority" label="优先级" width="90" align="center" />
              <el-table-column label="状态" width="90" align="center">
                <template #default="scope">
                  <el-tag :type="scope.row.status === RuleStatus.ENABLED ? 'success' : 'info'" size="small">
                    {{ RULE_STATUS_LABELS[scope.row.status] }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip align="center"/>
              <el-table-column label="操作" width="150" align="center">
                <template #default="scope">
                  <el-button link type="primary" size="small" @click="openRuleDialog(scope.row)">编辑</el-button>
                  <el-button
                    link
                    :type="scope.row.status === RuleStatus.ENABLED ? 'danger' : 'success'"
                    size="small"
                    @click="handleRuleToggle(scope.row)"
                  >
                    {{ scope.row.status === RuleStatus.ENABLED ? "停用" : "启用" }}
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </div>

          <div class="page-pagination">
            <el-pagination
              v-model:current-page="ruleQuery.page"
              v-model:page-size="ruleQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="ruleTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadRules"
              @current-change="loadRules"
            />
          </div>

          <el-divider content-position="left">装车清单（分拣结果）</el-divider>
          <div class="page-table-wrapper">
            <AppTable v-loading="loadLoading" :data="loadList" class="page-table" border>
              <template #empty>
                <el-empty description="暂无装车清单，执行分拣后生成" :image-size="56" />
              </template>
              <el-table-column prop="lineId" label="线路" width="100" align="center" />
              <el-table-column prop="loadNo" label="装车序号" width="100" align="center" />
              <el-table-column prop="waybillNo" label="运单号" min-width="150" show-overflow-tooltip align="center"/>
              <el-table-column prop="sortTime" label="分拣时间" width="168" align="center">
                <template #default="scope">
                  <span class="page-cell-nowrap">{{ formatTime(scope.row.sortTime) }}</span>
                </template>
              </el-table-column>
            </AppTable>
          </div>
        </el-tab-pane>

        <!-- ============ EMS-03 发运交接 ============ -->
        <el-tab-pane label="发运交接" name="handover">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-button type="primary" @click="openHandoverDialog">登记交接</el-button>
            </div>
            <div class="page-toolbar__right">
              <el-tag effect="light">交接后自动为每张运单生成派件任务，并回写运单交接状态</el-tag>
            </div>
          </div>
          <div class="page-table-wrapper">
            <AppTable v-loading="handoverLoading" :data="handoverList" class="page-table" border>
              <template #empty>
                <el-empty v-if="handoverLoadError" description="加载失败" :image-size="56">
                  <el-button type="primary" @click="loadHandoverList">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无交接记录" :image-size="56" />
              </template>
              <el-table-column prop="handoverNo" label="交接单号" min-width="180" show-overflow-tooltip align="center"/>
              <el-table-column prop="lineId" label="线路" width="90" align="center" />
              <el-table-column prop="waybillCount" label="运单数" width="90" align="center" />
              <el-table-column label="总重(kg)" width="110" align="center">
                <template #default="scope">{{ money(scope.row.totalWeight) }}</template>
              </el-table-column>
              <el-table-column prop="fromStationId" label="交出网点" width="110" align="center" />
              <el-table-column prop="toStationId" label="接收网点" width="110" align="center" />
              <el-table-column label="交接时间" width="168" align="center">
                <template #default="scope">
                  <span class="page-cell-nowrap">{{ formatTime(scope.row.handoverTime) }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip align="center"/>
            </AppTable>
          </div>
          <div class="page-pagination">
            <el-pagination
              v-model:current-page="handoverQuery.page"
              v-model:page-size="handoverQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="handoverTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadHandoverList"
              @current-change="loadHandoverList"
            />
          </div>
        </el-tab-pane>

        <!-- ============ EMS-04 快递对账 ============ -->
        <el-tab-pane label="快递对账" name="reconcile">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-form :model="reconcileQuery" inline @submit.prevent>
                <el-form-item label="渠道编码">
                  <el-input
                    v-model="reconcileQuery.providerCode"
                    placeholder="如 SF"
                    clearable
                    @keyup.enter="handleReconcileSearch"
                  />
                </el-form-item>
                <el-form-item label="账期">
                  <el-date-picker
                    v-model="reconcileQuery.billMonth"
                    type="month"
                    value-format="YYYY-MM"
                    placeholder="选择账期"
                  />
                </el-form-item>
                <el-form-item label="状态">
                  <el-select v-model="reconcileQuery.status" placeholder="全部" clearable>
                    <el-option
                      v-for="(label, value) in RECONCILE_STATUS_LABELS"
                      :key="value"
                      :label="label"
                      :value="Number(value)"
                    />
                  </el-select>
                </el-form-item>
                <el-form-item>
                  <el-button type="primary" @click="handleReconcileSearch">查询</el-button>
                  <el-button @click="handleReconcileReset">重置</el-button>
                </el-form-item>
              </el-form>
            </div>
            <div class="page-toolbar__right">
              <el-button type="primary" @click="openReconcileImport">导入账单</el-button>
            </div>
          </div>
          <el-alert
            class="page-alert"
            type="info"
            :closable="false"
            show-icon
            title="对账口径：渠道月度账单逐票比对收件清单，一致 / 仅账单 / 仅系统 / 重量差异四分类；差异处理完才能确认，确认后才能结算"
          />
          <div class="page-table-wrapper">
            <AppTable v-loading="reconcileLoading" :data="reconcileList" class="page-table" border>
              <template #empty>
                <el-empty v-if="reconcileLoadError" description="加载失败" :image-size="56">
                  <el-button type="primary" @click="loadReconcileList">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无对账单，先导入渠道月度账单" :image-size="56" />
              </template>
              <el-table-column prop="billNo" label="对账单号" min-width="150" show-overflow-tooltip align="center" />
              <el-table-column label="渠道" min-width="150" show-overflow-tooltip align="center">
                <template #default="scope">
                  {{ scope.row.providerName || scope.row.providerCode || "-" }}
                </template>
              </el-table-column>
              <el-table-column prop="billMonth" label="账期" width="100" align="center" />
              <el-table-column prop="totalCount" label="票数" width="80" align="center" />
              <el-table-column label="账单金额" width="120" align="center">
                <template #default="scope">{{ money(scope.row.totalAmount) }}</template>
              </el-table-column>
              <el-table-column label="命中/差异" width="110" align="center">
                <template #default="scope">{{ scope.row.matchCount ?? 0 }} / {{ scope.row.diffCount ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="状态" width="100" align="center">
                <template #default="scope">
                  <el-tag :type="RECONCILE_STATUS_TYPES[scope.row.status]" effect="light">
                    {{ RECONCILE_STATUS_LABELS[scope.row.status] ?? "-" }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="对账时间" width="168" align="center">
                <template #default="scope">
                  <span class="page-cell-nowrap">{{ formatTime(scope.row.reconcileTime) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="90" align="center">
                <template #default="scope">
                  <el-button link type="primary" @click="openReconcileDetail(scope.row)">详情</el-button>
                </template>
              </el-table-column>
            </AppTable>
          </div>
          <div class="page-pagination">
            <el-pagination
              v-model:current-page="reconcileQuery.page"
              v-model:page-size="reconcileQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="reconcileTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadReconcileList"
              @current-change="loadReconcileList"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 批量收件登记弹窗 -->
    <el-dialog v-model="intakeDialogVisible" title="批量收件登记" width="720px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="收件即建运单：逐行填写收发件信息，系统按站点自寄路径创建订单并生成收件清单"
      />
      <div class="intake-scan-bar">
        <el-button plain @click="onIntakeScanHint">扫码枪逐单录入</el-button>
        <el-button plain :loading="intakeOcrLoading" @click="openIntakeOcrPicker">拍照识别面单</el-button>
        <input
          ref="intakeOcrFileRef"
          type="file"
          accept="image/*"
          class="intake-ocr-file"
          @change="handleIntakeOcrChange"
        />
        <span class="intake-scan-tip">扫纯数字订单ID带出历史收件信息，连续扫自动加行</span>
      </div>
      <el-alert
        v-if="intakeOcrRaw"
        class="intake-ocr-raw"
        type="warning"
        :closable="true"
        show-icon
        title="识别原文（请核对下方预填内容）"
        :description="intakeOcrRaw"
        @close="intakeOcrRaw = ''"
      />
      <AppTable :data="intakeForm.items" border class="intake-form-table" max-height="320">
        <el-table-column label="收件人" min-width="140" align="center">
          <template #default="scope">
            <el-input v-model="scope.row.receiverName" placeholder="收件人姓名" />
          </template>
        </el-table-column>
        <el-table-column label="收件电话" min-width="140" align="center">
          <template #default="scope">
            <el-input v-model="scope.row.receiverPhone" placeholder="收件人电话" />
          </template>
        </el-table-column>
        <el-table-column label="收件地址" min-width="200" align="center">
          <template #default="scope">
            <el-input v-model="scope.row.receiverAddress" placeholder="收件地址（必填）" />
          </template>
        </el-table-column>
        <el-table-column label="目的地" min-width="120" align="center">
          <template #default="scope">
            <el-input v-model="scope.row.destinationText" placeholder="如：湖北武汉" />
          </template>
        </el-table-column>
        <el-table-column label="重量(kg)" width="110" align="center">
          <template #default="scope">
            <el-input-number v-model="scope.row.grossWeight" :min="0" :precision="2" :controls="false" class="w-full" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" align="center">
          <template #default="scope">
          <el-button link type="danger" size="small" @click="removeIntakeRow(scope.$index)">删除</el-button>
        </template>
        </el-table-column>
      </AppTable>
      <div class="intake-form-actions">
        <el-button @click="addIntakeRow">增加一行</el-button>
      </div>
      <template #footer>
        <el-button @click="intakeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="intakeSubmitting" @click="submitIntake">确认登记</el-button>
      </template>
    </el-dialog>

    <!-- 路由规则弹窗 -->
    <el-dialog v-model="ruleDialogVisible" :title="ruleForm.id ? '编辑规则' : '新增规则'" width="560px" :close-on-click-modal="false">
      <el-form :model="ruleForm" label-width="100px">
        <el-form-item label="规则名称" required>
          <el-input v-model="ruleForm.ruleName" placeholder="如：湖北件走沪蓉线" />
        </el-form-item>
        <el-form-item label="目的地前缀" required>
          <el-input v-model="ruleForm.destinationPrefix" placeholder="如：湖北（收件目的地 startsWith 匹配）" />
        </el-form-item>
        <el-form-item label="命中线路" required>
          <el-select v-model="ruleForm.lineId" placeholder="选择发运线路" filterable class="w-full">
            <el-option v-for="line in lineOptions" :key="line.id" :value="line.id" :label="line.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="时效档">
          <el-select v-model="ruleForm.timeLevel" class="w-full">
            <el-option v-for="item in TIME_LEVEL_LABELS" :key="item" :value="item" :label="TIME_LEVEL_LABELS[item]" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="ruleForm.priority" :min="1" :max="999" class="w-full" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="ruleForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ruleDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="ruleSubmitting" @click="submitRule">保存</el-button>
      </template>
    </el-dialog>

    <!-- 发运交接弹窗 -->
    <el-dialog v-model="handoverDialogVisible" title="登记发运交接" width="520px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="按线路汇总：该线路已分拣且未交接的运单一次性交接，交接单号与总重在服务端生成留痕"
      />
      <el-form :model="handoverForm" label-width="100px">
        <el-form-item label="发运线路" required>
          <el-select v-model="handoverForm.lineId" placeholder="选择线路" filterable class="w-full">
            <el-option v-for="line in lineOptions" :key="line.id" :value="line.id" :label="line.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="交出网点ID" required>
          <el-input v-model="handoverForm.fromStationId" placeholder="网点ID（sys_org）" />
        </el-form-item>
        <el-form-item label="接收网点ID" required>
          <el-input v-model="handoverForm.toStationId" placeholder="接收网点/转运中心ID" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="handoverForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handoverDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="handoverSubmitting" @click="submitHandover">确认交接</el-button>
      </template>
    </el-dialog>

    <!-- EMS-04 导入账单弹窗 -->
    <el-dialog v-model="reconcileImportVisible" title="导入快递渠道账单" width="720px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="每行一票：运单号 重量(kg) 金额，用空格、逗号或制表符分隔；导入后立即按收件清单完成一次匹配"
      />
      <el-form :model="reconcileImportForm" label-width="96px">
        <el-form-item label="渠道编码" required>
          <el-input v-model="reconcileImportForm.providerCode" placeholder="与快递渠道档案编码一致，如 SF" />
        </el-form-item>
        <el-form-item label="渠道名称">
          <el-input v-model="reconcileImportForm.providerName" placeholder="选填，导入后作为快照留痕" />
        </el-form-item>
        <el-form-item label="账期" required>
          <el-date-picker
            v-model="reconcileImportForm.billMonth"
            type="month"
            value-format="YYYY-MM"
            placeholder="选择账期"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="reconcileImportForm.remark" placeholder="选填" />
        </el-form-item>
        <el-form-item label="账单行" required>
          <el-input
            v-model="reconcileImportText"
            type="textarea"
            :rows="8"
            placeholder="SF1234567890 10.5 18.00&#10;SF1234567891 2.3 9.50"
          />
        </el-form-item>
        <el-form-item label="解析结果">
          <span class="page-cell-nowrap">共 {{ reconcileImportRows.length }} 条有效行（空行自动跳过）</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reconcileImportVisible = false">取消</el-button>
        <el-button type="primary" :loading="reconcileImportSubmitting" @click="submitReconcileImport">
          导入并匹配
        </el-button>
      </template>
    </el-dialog>

    <!-- EMS-04 对账单详情抽屉 -->
    <el-drawer v-model="reconcileDetailVisible" title="对账单详情" size="76%" :destroy-on-close="true">
      <div v-loading="reconcileDetailLoading" class="page-drawer">
        <template v-if="reconcileDetail">
          <el-descriptions :column="3" border size="small">
            <el-descriptions-item label="对账单号">{{ reconcileDetail.bill.billNo }}</el-descriptions-item>
            <el-descriptions-item label="渠道">
              {{ reconcileDetail.bill.providerName || reconcileDetail.bill.providerCode || "-" }}
            </el-descriptions-item>
            <el-descriptions-item label="账期">{{ reconcileDetail.bill.billMonth }}</el-descriptions-item>
            <el-descriptions-item label="账单票数">{{ reconcileDetail.bill.totalCount ?? 0 }}</el-descriptions-item>
            <el-descriptions-item label="账单金额">{{ money(reconcileDetail.bill.totalAmount) }}</el-descriptions-item>
            <el-descriptions-item label="命中系统">{{ reconcileDetail.bill.systemCount ?? 0 }}</el-descriptions-item>
            <el-descriptions-item label="完全一致">{{ reconcileDetail.bill.matchCount ?? 0 }}</el-descriptions-item>
            <el-descriptions-item label="差异票数">{{ reconcileDetail.bill.diffCount ?? 0 }}</el-descriptions-item>
            <el-descriptions-item label="待处理差异">{{ reconcileDetail.pendingDiff ?? 0 }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag :type="RECONCILE_STATUS_TYPES[reconcileDetail.bill.status]" effect="light">
                {{ RECONCILE_STATUS_LABELS[reconcileDetail.bill.status] ?? "-" }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="对账时间">
              <span class="page-cell-nowrap">{{ formatTime(reconcileDetail.bill.reconcileTime) }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="作废原因">{{ reconcileDetail.bill.voidReason || "-" }}</el-descriptions-item>
          </el-descriptions>
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-button
                :disabled="reconcileDetail.voided"
                :loading="reconcileActionLoading"
                @click="runReconcileRerun"
              >
                重新匹配
              </el-button>
              <el-button
                type="primary"
                :disabled="reconcileDetail.voided || reconcileDetail.bill.status !== ReconcileBillStatus.RECONCILED"
                :loading="reconcileActionLoading"
                @click="runReconcileConfirm"
              >
                确认对账
              </el-button>
              <el-button
                type="success"
                :disabled="reconcileDetail.voided || reconcileDetail.bill.status !== ReconcileBillStatus.CONFIRMED"
                :loading="reconcileActionLoading"
                @click="runReconcileSettle"
              >
                标记已结算
              </el-button>
              <el-button
                type="danger"
                plain
                :disabled="reconcileDetail.voided || reconcileDetail.bill.status >= ReconcileBillStatus.SETTLED"
                :loading="reconcileActionLoading"
                @click="runReconcileVoid"
              >
                作废
              </el-button>
            </div>
            <div class="page-toolbar__right">
              <el-tag effect="plain">明细最多展示 1000 条</el-tag>
            </div>
          </div>
          <div class="page-table-wrapper">
            <AppTable :data="reconcileDetail.items" class="page-table" border>
              <template #empty>
                <el-empty description="暂无对账明细" :image-size="56" />
              </template>
              <el-table-column prop="waybillNo" label="运单号" min-width="160" show-overflow-tooltip align="center" />
              <el-table-column label="差异类型" width="110" align="center">
                <template #default="scope">
                  <el-tag :type="DIFF_TYPE_TYPES[scope.row.diffType]" effect="light">
                    {{ DIFF_TYPE_LABELS[scope.row.diffType] ?? "-" }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="账单重量" width="110" align="center">
                <template #default="scope">{{ money(scope.row.billWeight) }}</template>
              </el-table-column>
              <el-table-column label="系统重量" width="110" align="center">
                <template #default="scope">{{ money(scope.row.systemWeight) }}</template>
              </el-table-column>
              <el-table-column label="件数" width="80" align="center">
                <template #default="scope">{{ scope.row.systemPieceCount ?? "-" }}</template>
              </el-table-column>
              <el-table-column label="账单金额" width="110" align="center">
                <template #default="scope">{{ money(scope.row.billAmount) }}</template>
              </el-table-column>
              <el-table-column label="处理状态" width="100" align="center">
                <template #default="scope">
                  {{ HANDLE_STATUS_LABELS[scope.row.handleStatus] ?? "-" }}
                </template>
              </el-table-column>
              <el-table-column prop="handleRemark" label="处理说明" min-width="140" show-overflow-tooltip align="center" />
              <el-table-column label="操作" width="150" align="center">
                <template #default="scope">
                  <template
                    v-if="scope.row.diffType !== ReconcileDiffType.MATCH && scope.row.handleStatus === ReconcileHandleStatus.PENDING && !reconcileDetail?.voided"
                  >
                    <el-button link type="primary" @click="handleReconcileItem(scope.row, ReconcileHandleStatus.DONE)">
                      已处理
                    </el-button>
                    <el-button link type="info" @click="handleReconcileItem(scope.row, ReconcileHandleStatus.IGNORED)">
                      忽略
                    </el-button>
                  </template>
                  <span v-else class="page-cell-nowrap">—</span>
                </template>
              </el-table-column>
            </AppTable>
          </div>
        </template>
        <el-empty v-else description="暂无明细" :image-size="56" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onBeforeUnmount } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import OrderAPI from "@/api/order";
import { registerScanHandler } from "@/utils/scan-bus";
import { recognizeWaybill, disposeOcrWorker } from "@/utils/waybill-ocr";
import EmsAPI, {
  IntakeSortStatus,
  INTAKE_SORT_STATUS_LABELS,
  RuleStatus,
  RULE_STATUS_LABELS,
  TimeLevel,
  TIME_LEVEL_LABELS,
  DIFF_TYPE_LABELS,
  DIFF_TYPE_TYPES,
  HANDLE_STATUS_LABELS,
  RECONCILE_STATUS_LABELS,
  RECONCILE_STATUS_TYPES,
  ReconcileBillStatus,
  ReconcileDiffType,
  ReconcileHandleStatus,
  type BatchIntakeItem,
  type HandoverRecord,
  type IntakeRecord,
  type ReconcileBill,
  type ReconcileBillDetail,
  type ReconcileImportItem,
  type ReconcileItem,
  type SortRule,
  type SortResult,
} from "@/api/ems";
import TransportLineAPI, { type TransportLineRecord } from "@/api/transport-line";

defineOptions({ name: "Ems" });

/** ---------- 通用 ---------- */
function money(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function formatTime(value?: string | null): string {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 19);
}

const activeTab = ref<"intake" | "sort" | "handover" | "reconcile">("intake");

/** ---------- EMS-01 收件清单 ---------- */
const intakeLoading = ref(false);
const intakeLoadError = ref(false);
const intakeList = ref<IntakeRecord[]>([]);
const intakeTotal = ref(0);
const intakeQuery = ref<{ page: number; pageSize: number; waybillNo?: string; sortStatus?: number }>({
  page: 1,
  pageSize: 10,
});

async function loadIntake() {
  intakeLoading.value = true;
  intakeLoadError.value = false;
  try {
    const res = await EmsAPI.intakePage(intakeQuery.value);
    intakeList.value = res?.items ?? [];
    intakeTotal.value = res?.total ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态，避免残留上页结果
    intakeLoadError.value = true;
    intakeList.value = [];
    intakeTotal.value = 0;
  } finally {
    intakeLoading.value = false;
  }
}

function handleIntakeSearch() {
  intakeQuery.value.page = 1;
  loadIntake();
}

function handleIntakeReset() {
  intakeQuery.value = { page: 1, pageSize: 10 };
  loadIntake();
}

/** 批量收件弹窗 */
const intakeDialogVisible = ref(false);
const intakeSubmitting = ref(false);
const intakeForm = reactive<{ items: BatchIntakeItem[] }>({ items: [] });

function openIntakeDialog() {
  intakeForm.items = [newIntakeRow()];
  intakeScannedIds.value = [];
  intakeOcrRaw.value = "";
  intakeDialogVisible.value = true;
}

function newIntakeRow(): BatchIntakeItem {
  return {
    pieceCount: 1,
    senderAddress: "",
    receiverName: "",
    receiverPhone: "",
    receiverAddress: "",
    destinationText: "",
    grossWeight: null,
  };
}

function addIntakeRow() {
  intakeForm.items.push(newIntakeRow());
}

// ===== 批量收件扫码 / OCR 预填（《131》S10）=====
const intakeScannedIds = ref<string[]>([]);
const intakeOcrLoading = ref(false);
const intakeOcrRaw = ref("");
const intakeOcrFileRef = ref<HTMLInputElement | null>(null);

function onIntakeScanHint(): void {
  ElMessage.info("请直接扫纯数字订单ID，识别后自动加行");
}

async function applyIntakeScan(code: string): Promise<void> {
  if (intakeScannedIds.value.includes(code)) {
    ElMessage.warning("当前批次已录入，未重复加行");
    return;
  }
  try {
    const res = await OrderAPI.page({ id: code, page: 1, pageSize: 10 } as any);
    const order = res?.items?.[0];
    const row = newIntakeRow();
    if (order) {
      row.receiverName = order.receiverName ?? "";
      row.receiverPhone = order.receiverPhone ?? "";
      row.receiverAddress = [
        order.receiverProvince?.name,
        order.receiverCity?.name,
        order.receiverCounty?.name,
        order.receiverAddress,
      ].filter(Boolean).join("");
      row.destinationText = [order.receiverProvince?.name, order.receiverCity?.name].filter(Boolean).join("");
      ElMessage.success("已带出历史收件信息，请核对");
    } else {
      ElMessage.info("未找到历史客户，请补录新行");
    }
    intakeForm.items.push(row);
    intakeScannedIds.value.push(code);
  } catch {
    ElMessage.error("查询历史订单失败，请手动补录");
    intakeForm.items.push(newIntakeRow());
  }
}

const unregisterIntakeScan = registerScanHandler((code) => {
  if (!intakeDialogVisible.value) return false;
  if (!/^\d{6,24}$/.test(code)) {
    ElMessage.warning("请扫纯数字订单ID");
    return true;
  }
  void applyIntakeScan(code);
  return true;
});

function openIntakeOcrPicker(): void {
  intakeOcrFileRef.value?.click();
}

async function handleIntakeOcrChange(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;
  intakeOcrLoading.value = true;
  try {
    const result = await recognizeWaybill(file);
    const row = newIntakeRow();
    row.receiverName = result.receiverName;
    row.receiverPhone = result.receiverPhone;
    row.receiverAddress = result.receiverAddress;
    intakeForm.items.push(row);
    intakeOcrRaw.value = result.rawText || "未识别到文字，请手动录入";
    ElMessage.success(`识别完成，命中 ${result.matchedFields} 项，请核对后提交`);
  } catch {
    ElMessage.error("识别失败，请手动录入");
  } finally {
    intakeOcrLoading.value = false;
  }
}

function removeIntakeRow(index: number) {
  intakeForm.items.splice(index, 1);
  if (intakeForm.items.length === 0) {
    ElMessage.warning("至少保留一行收件明细");
    intakeForm.items.push(newIntakeRow());
  }
}

async function submitIntake() {
  const rows = intakeForm.items.filter((item) => item.receiverName && item.receiverAddress);
  if (rows.length === 0) {
    ElMessage.warning("请至少填写一行完整的收件明细（收件人+收件地址）");
    return;
  }
  intakeSubmitting.value = true;
  try {
    const res = await EmsAPI.batchIntake({ items: rows });
    ElMessage.success(`收件登记完成：成功 ${res?.count ?? rows.length} 单`);
    intakeDialogVisible.value = false;
    loadIntake();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    intakeSubmitting.value = false;
  }
}

/** ---------- EMS-02 分拣路由 ---------- */
const ruleLoading = ref(false);
const ruleLoadError = ref(false);
const ruleList = ref<SortRule[]>([]);
const ruleTotal = ref(0);
const ruleQuery = ref<{ page: number; pageSize: number; ruleName?: string; status?: number }>({
  page: 1,
  pageSize: 10,
});

/** 规则分页 */
async function loadRuleList() {
  ruleLoading.value = true;
  ruleLoadError.value = false;
  try {
    const res = await EmsAPI.rulePage(ruleQuery.value);
    ruleList.value = res?.items ?? [];
    ruleTotal.value = res?.total ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态
    ruleLoadError.value = true;
    ruleList.value = [];
    ruleTotal.value = 0;
  } finally {
    ruleLoading.value = false;
  }
}

function handleRuleSearch() {
  ruleQuery.value.page = 1;
  loadRuleList();
}

function handleRuleReset() {
  ruleQuery.value = { page: 1, pageSize: 10 };
  loadRuleList();
}

/** 线路下拉选项（规则与交接共用） */
const lineOptions = ref<TransportLineRecord[]>([]);

async function loadLineOptions() {
  try {
    const res = await TransportLineAPI.page({ page: 1, pageSize: 100 });
    lineOptions.value = res?.items ?? [];
  } catch {
    lineOptions.value = [];
  }
}

/** 规则弹窗 */
const ruleDialogVisible = ref(false);
const ruleSubmitting = ref(false);
const ruleForm = reactive<Partial<SortRule>>({});

function openRuleDialog(row?: SortRule) {
  Object.assign(ruleForm, row ? { ...row } : { ruleName: "", destinationPrefix: "", lineId: undefined, timeLevel: TimeLevel.STANDARD, priority: 100, remark: "" });
  ruleDialogVisible.value = true;
}

async function submitRule() {
  if (!ruleForm.ruleName || !ruleForm.destinationPrefix || !ruleForm.lineId) {
    ElMessage.warning("规则名称/目的地前缀/命中线路为必填");
    return;
  }
  ruleSubmitting.value = true;
  try {
    await EmsAPI.saveRule({ ...ruleForm });
    ElMessage.success("规则已保存");
    ruleDialogVisible.value = false;
    loadRuleList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    ruleSubmitting.value = false;
  }
}

async function handleRuleToggle(row: SortRule) {
  const next = row.status === RuleStatus.ENABLED ? RuleStatus.DISABLED : RuleStatus.ENABLED;
  try {
    await EmsAPI.toggleRuleStatus(row.id, next);
  } catch {
    return; // 失败由拦截器统一提示，列表保持原状
  }
  ElMessage.success(`规则已${RULE_STATUS_LABELS[next]}`);
  loadRuleList();
}

/** 执行分拣 */
const sorting = ref(false);

async function handleSortRun() {
  sorting.value = true;
  try {
    const sorted = await EmsAPI.sortAll();
    ElMessage.success(`分拣完成：本次路由 ${sorted} 单`);
    loadRuleList();
    loadLoadList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    sorting.value = false;
  }
}

/** 装车清单 */
const loadLoading = ref(false);
const loadList = ref<SortResult[]>([]);

async function loadLoadList() {
  loadLoading.value = true;
  try {
    const res = await EmsAPI.sortResultPage({ page: 1, pageSize: 50 });
    loadList.value = res?.items ?? [];
  } catch {
    loadList.value = [];
  } finally {
    loadLoading.value = false;
  }
}

/** ---------- EMS-03 发运交接 ---------- */
const handoverDialogVisible = ref(false);
const handoverSubmitting = ref(false);
const handoverForm = reactive<{ lineId?: number; fromStationId?: string; toStationId?: string; remark?: string }>({});

/** 交接记录（交接留痕列表） */
const handoverLoading = ref(false);
const handoverLoadError = ref(false);
const handoverList = ref<HandoverRecord[]>([]);
const handoverTotal = ref(0);
const handoverQuery = ref<{ page: number; pageSize: number }>({ page: 1, pageSize: 10 });

async function loadHandoverList() {
  handoverLoading.value = true;
  handoverLoadError.value = false;
  try {
    const res = await EmsAPI.handoverPage(handoverQuery.value);
    handoverList.value = res?.items ?? [];
    handoverTotal.value = res?.total ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态
    handoverLoadError.value = true;
    handoverList.value = [];
    handoverTotal.value = 0;
  } finally {
    handoverLoading.value = false;
  }
}

function openHandoverDialog() {
  Object.assign(handoverForm, { lineId: undefined, fromStationId: "", toStationId: "", remark: "" });
  handoverDialogVisible.value = true;
}

async function submitHandover() {
  if (!handoverForm.lineId || !handoverForm.fromStationId || !handoverForm.toStationId) {
    ElMessage.warning("发运线路与交出/接收网点为必填");
    return;
  }
  handoverSubmitting.value = true;
  try {
    const res = await EmsAPI.handover({
      lineId: handoverForm.lineId,
      fromStationId: Number(handoverForm.fromStationId),
      toStationId: Number(handoverForm.toStationId),
      remark: handoverForm.remark,
    });
    const created = Number(res?.dispatchTaskCreated ?? 0);
    ElMessage.success(
      created > 0
        ? `交接已登记，已生成 ${created} 条派件任务，运单交接状态已回写`
        : "交接已登记，运单交接状态已回写（无新增派件任务）"
    );
    handoverDialogVisible.value = false;
    loadIntake();
    handoverQuery.value.page = 1;
    loadHandoverList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    handoverSubmitting.value = false;
  }
}

/** ---------- EMS-04 快递对账 ---------- */
const reconcileLoading = ref(false);
const reconcileLoadError = ref(false);
const reconcileList = ref<ReconcileBill[]>([]);
const reconcileTotal = ref(0);
const reconcileQuery = ref<{
  page: number;
  pageSize: number;
  providerCode?: string;
  billMonth?: string;
  status?: number;
}>({ page: 1, pageSize: 10 });

async function loadReconcileList() {
  reconcileLoading.value = true;
  reconcileLoadError.value = false;
  try {
    const res = await EmsAPI.reconcileBillPage(reconcileQuery.value);
    reconcileList.value = res?.items ?? [];
    reconcileTotal.value = res?.total ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态
    reconcileLoadError.value = true;
    reconcileList.value = [];
    reconcileTotal.value = 0;
  } finally {
    reconcileLoading.value = false;
  }
}

function handleReconcileSearch() {
  reconcileQuery.value.page = 1;
  loadReconcileList();
}

function handleReconcileReset() {
  Object.assign(reconcileQuery.value, {
    page: 1,
    providerCode: "",
    billMonth: "",
    status: undefined,
  });
  loadReconcileList();
}

/** 导入账单弹窗 */
const reconcileImportVisible = ref(false);
const reconcileImportSubmitting = ref(false);
const reconcileImportText = ref("");
const reconcileImportForm = reactive<{
  providerCode?: string;
  providerName?: string;
  billMonth?: string;
  remark?: string;
}>({});

/** 解析粘贴的账单行：运单号 重量 金额（空格/逗号/分号/制表符分隔），缺列留空 */
function parseReconcileLines(text: string): ReconcileImportItem[] {
  return String(text ?? "")
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.length > 0)
    .map((line) => {
      const cols = line.split(/[\s,;\t]+/).filter((col) => col.length > 0);
      const weight = cols[1] != null ? Number(cols[1]) : Number.NaN;
      const amount = cols[2] != null ? Number(cols[2]) : Number.NaN;
      return {
        waybillNo: cols[0] ?? "",
        weight: Number.isFinite(weight) ? weight : null,
        amount: Number.isFinite(amount) ? amount : null,
      };
    })
    .filter((row) => String(row.waybillNo ?? "").length > 0);
}

const reconcileImportRows = computed(() => parseReconcileLines(reconcileImportText.value));

/** 当月账期 yyyy-MM */
function currentBillMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

function openReconcileImport() {
  reconcileImportText.value = "";
  Object.assign(reconcileImportForm, {
    providerCode: "",
    providerName: "",
    billMonth: currentBillMonth(),
    remark: "",
  });
  reconcileImportVisible.value = true;
}

async function submitReconcileImport() {
  const providerCode = String(reconcileImportForm.providerCode ?? "").trim();
  const billMonth = String(reconcileImportForm.billMonth ?? "").trim();
  if (!providerCode) {
    ElMessage.warning("渠道编码必填");
    return;
  }
  if (!billMonth) {
    ElMessage.warning("账期必填");
    return;
  }
  if (reconcileImportRows.value.length === 0) {
    ElMessage.warning("账单行不能为空，按「运单号 重量 金额」每行一票填写");
    return;
  }
  reconcileImportSubmitting.value = true;
  try {
    const bill = await EmsAPI.reconcileImport({
      providerCode,
      providerName: String(reconcileImportForm.providerName ?? "").trim() || undefined,
      billMonth,
      remark: String(reconcileImportForm.remark ?? "").trim() || undefined,
      items: reconcileImportRows.value,
    });
    ElMessage.success(
      `账单 ${bill?.billNo ?? ""} 已导入：${bill?.totalCount ?? 0} 票，一致 ${bill?.matchCount ?? 0}，差异 ${bill?.diffCount ?? 0}`
    );
    reconcileImportVisible.value = false;
    handleReconcileSearch();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    reconcileImportSubmitting.value = false;
  }
}

/** 对账单详情抽屉 */
const reconcileDetailVisible = ref(false);
const reconcileDetailLoading = ref(false);
const reconcileActionLoading = ref(false);
const reconcileDetail = ref<ReconcileBillDetail | null>(null);

async function loadReconcileDetail(billId: string) {
  reconcileDetailLoading.value = true;
  try {
    reconcileDetail.value = (await EmsAPI.reconcileBillDetail(billId)) ?? null;
  } catch {
    reconcileDetail.value = null;
  } finally {
    reconcileDetailLoading.value = false;
  }
}

function openReconcileDetail(row: ReconcileBill) {
  reconcileDetail.value = null;
  reconcileDetailVisible.value = true;
  loadReconcileDetail(row.id);
}

/** 差异处理：带处理说明，处理完刷新详情与列表 */
async function handleReconcileItem(item: ReconcileItem, handleStatus: number) {
  const label = handleStatus === ReconcileHandleStatus.IGNORED ? "忽略" : "处理";
  try {
    const { value } = await ElMessageBox.prompt(
      `请填写${label}说明（运单号 ${item.waybillNo}），最多 255 字`,
      `${label}差异`,
      { inputPlaceholder: "如：渠道确认漏计费 / 已按实重改单", inputValidator: (val) => (String(val ?? "").trim() ? true : "说明不能为空") }
    );
    await EmsAPI.reconcileHandleItem(item.id, handleStatus, String(value ?? "").trim());
    ElMessage.success(`已标记${label}`);
    if (reconcileDetail.value) await loadReconcileDetail(reconcileDetail.value.bill.id);
    loadReconcileList();
  } catch {
    // 取消或接口失败：取消不提示，接口错误由拦截器统一提示
  }
}

/** 重新匹配 */
async function runReconcileRerun() {
  if (!reconcileDetail.value) return;
  reconcileActionLoading.value = true;
  try {
    await EmsAPI.reconcileRerun(reconcileDetail.value.bill.id);
    ElMessage.success("已重新匹配");
    await loadReconcileDetail(reconcileDetail.value.bill.id);
    loadReconcileList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    reconcileActionLoading.value = false;
  }
}

/** 确认对账 */
async function runReconcileConfirm() {
  if (!reconcileDetail.value) return;
  const pending = reconcileDetail.value.pendingDiff ?? 0;
  if (pending > 0) {
    ElMessage.warning(`还有 ${pending} 条差异未处理，处理或忽略后才能确认`);
    return;
  }
  try {
    await ElMessageBox.confirm("确认后差异不可再改，且才能结算，是否继续？", "确认对账", { type: "warning" });
  } catch {
    return;
  }
  reconcileActionLoading.value = true;
  try {
    await EmsAPI.reconcileConfirm(reconcileDetail.value.bill.id);
    ElMessage.success("对账单已确认");
    await loadReconcileDetail(reconcileDetail.value.bill.id);
    loadReconcileList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    reconcileActionLoading.value = false;
  }
}

/** 标记已结算 */
async function runReconcileSettle() {
  if (!reconcileDetail.value) return;
  try {
    await ElMessageBox.confirm("结算即视为本账期与渠道的金额已确定，是否继续？", "标记已结算", { type: "warning" });
  } catch {
    return;
  }
  reconcileActionLoading.value = true;
  try {
    await EmsAPI.reconcileSettle(reconcileDetail.value.bill.id);
    ElMessage.success("对账单已结算");
    await loadReconcileDetail(reconcileDetail.value.bill.id);
    loadReconcileList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    reconcileActionLoading.value = false;
  }
}

/** 作废 */
async function runReconcileVoid() {
  if (!reconcileDetail.value) return;
  try {
    const { value } = await ElMessageBox.prompt("请填写作废原因（最多 200 字），作废后明细清空、可重新导入", "作废对账单", {
      inputPlaceholder: "如：渠道重复出账 / 账单口径错误",
      inputValidator: (val) => (String(val ?? "").trim() ? true : "作废原因不能为空"),
    });
    const reason = String(value ?? "").trim();
    if (reason.length > 200) {
      ElMessage.warning("作废原因最多 200 字");
      return;
    }
    reconcileActionLoading.value = true;
    await EmsAPI.reconcileVoid(reconcileDetail.value.bill.id, reason);
    ElMessage.success("对账单已作废");
    await loadReconcileDetail(reconcileDetail.value.bill.id);
    loadReconcileList();
  } catch {
    // 取消或接口失败：取消不提示，接口错误由拦截器统一提示
  } finally {
    reconcileActionLoading.value = false;
  }
}

/** ---------- Tab 懒加载 ---------- */
function handleTabChange(name: string | number) {
  if (name === "sort" && ruleList.value.length === 0) {
    loadRuleList();
    loadLoadList();
  }
  if (name === "handover") {
    if (lineOptions.value.length === 0) {
      loadLineOptions();
    }
    loadHandoverList();
  }
  if (name === "reconcile" && reconcileList.value.length === 0) {
    loadReconcileList();
  }
}

onMounted(() => {
  loadIntake();
  loadLineOptions();
});

onBeforeUnmount(() => {
  unregisterIntakeScan();
  void disposeOcrWorker();
});
</script>

<style scoped lang="scss">
/* 筛选区控件宽度（原模板内联 style 收口为类，遵 UI 三铁律） */
.filter-w200 {
  width: 200px;
}

.filter-w180 {
  width: 180px;
}

.filter-w140 {
  width: 140px;
}

.filter-w120 {
  width: 120px;
}

.intake-scan-bar {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  margin-top: var(--space-3);
}
.intake-scan-tip {
  font-size: var(--el-font-size-small);
  color: var(--el-text-color-secondary);
}
.intake-ocr-file {
  display: none;
}
.intake-ocr-raw {
  margin-top: var(--space-3);
}
.intake-form-table {
  margin-top: var(--space-4);
}

.intake-form-actions {
  margin-top: var(--space-3);
  text-align: right;
}

</style>
