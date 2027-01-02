<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选区 -->
      <el-form class="page-search" :model="query" inline @submit.prevent>
        <el-form-item label="方案号" prop="planNo">
          <el-input v-model="query.planNo" placeholder="方案号（模糊）" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-select v-model="query.status" placeholder="全部状态" clearable>
            <el-option v-for="item in STATUS_OPTIONS" :key="item.value" :value="item.value" :label="item.label" />
          </el-select>
        </el-form-item>
        <el-form-item label="来源" prop="source">
          <el-select v-model="query.source" placeholder="全部来源" clearable>
            <el-option :value="LoadPlanSource.AUTO" label="自动调度" />
            <el-option :value="LoadPlanSource.MANUAL" label="人工调度" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <!-- 展开行：装载明细（原 10 个宽列下沉，主表只留 8 列） -->
          <el-table-column type="expand">
            <template #default="scope">
              <div class="lp-expand">
                <div class="lp-expand__grid">
                  <span class="lp-expand__item">任务号 <b>{{ scope.row.taskId || "-" }}</b></span>
                  <span class="lp-expand__item">
                    起 → 止
                    <b>{{ orgText(scope.row.startOrgName, scope.row.startOrgId) }} → {{ orgText(scope.row.endOrgName, scope.row.endOrgId) }}</b>
                  </span>
                  <span class="lp-expand__item">车型 <b>{{ scope.row.truckTypeName || "-" }}</b></span>
                  <span class="lp-expand__item">司机 <b>{{ scope.row.driverName || scope.row.driverId || "-" }}</b></span>
                  <span class="lp-expand__item">
                    件数 已装/计划
                    <b>{{ scope.row.loadedQuantity ?? 0 }} / {{ scope.row.plannedQuantity ?? 0 }}</b>
                  </span>
                  <span class="lp-expand__item">
                    重量 kg 已装/计划
                    <b>{{ num(scope.row.loadedWeight) }} / {{ num(scope.row.plannedWeight) }}</b>
                  </span>
                  <span class="lp-expand__item">
                    体积 m³ 已装/计划
                    <b>{{ num(scope.row.loadedVolume) }} / {{ num(scope.row.plannedVolume) }}</b>
                  </span>
                  <span class="lp-expand__item">
                    载重利用率 <b>{{ percent(scope.row.weightUtilization) }}</b>
                  </span>
                  <span class="lp-expand__item">
                    容积利用率 <b>{{ percent(scope.row.volumeUtilization) }}</b>
                  </span>
                  <span class="lp-expand__item">封签号 <b>{{ scope.row.sealNo || "-" }}</b></span>
                  <span class="lp-expand__item">
                    装载状态
                    <b v-if="scope.row.loadingStatus">{{ loadingLabel(scope.row.loadingStatus) }}</b>
                    <b v-else>-</b>
                  </span>
                  <span class="lp-expand__item">调度来源 <b>{{ sourceLabel(scope.row.source) }}</b></span>
                </div>
                <div v-if="scope.row.failReason" class="lp-expand__fail">
                  失败原因：{{ scope.row.failReason }}
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="planNo" label="方案号" min-width="180" show-overflow-tooltip align="center"/>
          <el-table-column prop="transportLineName" label="线路" min-width="120" show-overflow-tooltip align="center">
            <template #default="{ row }">{{ row.transportLineName || row.transportLineId || "-" }}</template>
          </el-table-column>
          <el-table-column prop="tripsName" label="车次" min-width="108" show-overflow-tooltip align="center">
            <template #default="{ row }">{{ row.tripsName || row.tripsId || "-" }}</template>
          </el-table-column>
          <el-table-column label="车辆" min-width="124" show-overflow-tooltip align="center">
            <template #default="{ row }">{{ row.licensePlate || row.truckId || "-" }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="96" align="center">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.status)" effect="plain">{{ statusLabel(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="planDepartureTime" label="计划发车" width="168" align="center">
            <template #default="{ row }">
              <span class="page-cell-nowrap">{{ formatTime(row.planDepartureTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="异常" width="72" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.failReason" type="danger" size="small">异常</el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="130" align="center">
            <template #default="{ row }">
              <el-button type="primary" link size="small" @click="openDetail(row as LoadPlan)">详情</el-button>
              <el-dropdown
                v-if="hasRowActions(row as LoadPlan)"
                trigger="click"
                @command="(cmd: string) => handleRowCommand(cmd, row as LoadPlan)"
              >
                <el-button type="primary" link size="small">更多</el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-if="canSeal(row as LoadPlan)" command="seal">封签</el-dropdown-item>
                    <el-dropdown-item v-if="row.status === LoadPlanStatus.SEALED" command="unseal">解封</el-dropdown-item>
                    <el-dropdown-item v-if="row.status === LoadPlanStatus.SEALED" command="departure">发车</el-dropdown-item>
                    <el-dropdown-item v-if="row.status === LoadPlanStatus.DEPARTED" command="arrival">到车</el-dropdown-item>
                    <el-dropdown-item v-if="canReassign(row as LoadPlan)" command="reassign" divided>人工改派</el-dropdown-item>
                    <el-dropdown-item v-if="canCancel(row as LoadPlan)" command="cancel">取消方案</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无配载方案" :image-size="60" />
          </template>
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

    <!-- 方案详情抽屉 -->
    <el-drawer v-model="detailVisible" title="配载方案详情" size="720px">
      <div v-loading="detailLoading" class="lp-detail">
        <el-result v-if="detailError" icon="error" title="详情加载失败" sub-title="请检查网络后重试">
          <template #extra>
            <el-button type="primary" @click="reloadDetail">重新加载</el-button>
          </template>
        </el-result>
        <template v-else-if="detail">
          <div class="lp-detail__header">
            <div>
              <div class="lp-detail__title">{{ detail.planNo || detail.id }}</div>
              <div class="page-text-sub">任务号 {{ detail.taskId ?? "-" }} · {{ sourceLabel(detail.source) }}</div>
            </div>
            <el-button v-hasPerm="['loadplan:operate']" @click="handlePrint">打印装车单</el-button>
          </div>

          <el-descriptions :column="2" border>
            <el-descriptions-item label="状态">
              <el-tag :type="statusTagType(detail.status)" effect="plain">{{ statusLabel(detail.status) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="装载状态">
              <el-tag v-if="detail.loadingStatus" :type="loadingTagType(detail.loadingStatus)">
                {{ loadingLabel(detail.loadingStatus) }}
              </el-tag>
              <span v-else>-</span>
            </el-descriptions-item>
            <el-descriptions-item label="线路">
              {{ detail.transportLineName || detail.transportLineId || "-" }}
            </el-descriptions-item>
            <el-descriptions-item label="车次">{{ detail.tripsName || detail.tripsId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="车辆">
              {{ detail.licensePlate || detail.truckId || "-" }}
              <span class="page-text-sub">{{ detail.truckTypeName }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="司机">{{ detail.driverName || detail.driverId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="起始机构">{{ orgText(detail.startOrgName, detail.startOrgId) }}</el-descriptions-item>
            <el-descriptions-item label="目的机构">{{ orgText(detail.endOrgName, detail.endOrgId) }}</el-descriptions-item>
            <el-descriptions-item label="计划发车">{{ formatTime(detail.planDepartureTime) }}</el-descriptions-item>
            <el-descriptions-item label="封签号">{{ detail.sealNo || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划件数/重量/体积" :span="2">
              {{ detail.plannedQuantity ?? 0 }} 件 ·
              {{ num(detail.plannedWeight) }} kg ·
              {{ num(detail.plannedVolume) }} m³
            </el-descriptions-item>
            <el-descriptions-item label="已装件数/重量/体积" :span="2">
              {{ detail.loadedQuantity ?? 0 }} 件 ·
              {{ num(detail.loadedWeight) }} kg ·
              {{ num(detail.loadedVolume) }} m³
            </el-descriptions-item>
            <el-descriptions-item label="载重利用率">{{ percent(detail.weightUtilization) }}</el-descriptions-item>
            <el-descriptions-item label="容积利用率">{{ percent(detail.volumeUtilization) }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.failReason" label="异常原因" :span="2">
              <el-tag type="danger">{{ detail.failReason }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.cancelReason" label="取消原因" :span="2">{{ detail.cancelReason }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.remark" label="备注" :span="2">{{ detail.remark }}</el-descriptions-item>
          </el-descriptions>

          <div class="lp-detail__block">
            <div class="lp-detail__block-title">装车清单（{{ detail.orders?.length ?? 0 }}）</div>
            <AppTable :data="sortedOrders" border size="small">
              <el-table-column prop="loadSeq" label="装车顺序" width="76" align="center" />
              <el-table-column prop="orderId" label="订单ID" min-width="112" show-overflow-tooltip align="center"/>
              <el-table-column prop="cargoName" label="货物" min-width="110" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.cargoName || "-" }}</template>
              </el-table-column>
              <!-- 抽屉 720px：计划/已装两列合并为上下两行，给操作列留出空间，避免人工豁免被挤出可视区 -->
              <el-table-column
                v-if="!isNarrow"
                label="计划 / 已装"
                width="176"
                align="center"
              >
                <template #default="{ row }">
                  <div class="lp-detail__cell-sub">
                    计划 {{ row.plannedQuantity ?? 0 }}件 · {{ num(row.plannedWeight) }}kg · {{ num(row.plannedVolume) }}m³
                  </div>
                  <div class="lp-detail__cell-sub">
                    已装 {{ row.loadedQuantity ?? 0 }}件 · {{ num(row.loadedWeight) }}kg · {{ num(row.loadedVolume) }}m³
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="装车状态" width="96" align="center">
                <template #default="{ row }">
                  <el-tag :type="loadOrderTagType(row.loadStatus)" size="small">
                    {{ loadOrderLabel(row.loadStatus) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column
                label="操作"
                width="90"
                align="center"
                class-name="lp-sticky-op"
                label-class-name="lp-sticky-op"
              >
                <template #default="{ row }">
                  <el-button
                    v-if="row.loadStatus === LoadOrderStatus.EXCEPTION && canExempt"
                    v-hasPerm="['loadplan:operate']"
                    type="primary"
                    link
                    size="small"
                    @click="handleExempt(row)"
                  >人工豁免</el-button>
                  <span v-else>-</span>
                </template>
              </el-table-column>
              <template #empty>
                <el-empty description="暂无装车清单" :image-size="48" />
              </template>
            </AppTable>
          </div>

          <!-- FTL-01 整车多点装卸：一趟车多个装/卸点，按序到达、完成、跳过 -->
          <div class="lp-detail__block">
            <div class="lp-detail__block-title">多点装卸（整车停靠顺序）</div>
            <div class="lp-stops__bar">
              <span class="lp-stops__summary">{{ stopsSummary }}</span>
              <el-button
                v-hasPerm="['loadplan:operate']"
                size="small"
                :loading="stopGenerating"
                :disabled="stopsLocked || stopsLoading"
                @click="handleStopGenerate"
              >{{ stopsEmpty ? "生成停靠序列" : "重建序列" }}</el-button>
            </div>
            <div class="lp-stops__hint">
              一趟车＝一条停靠序列：装货点必须在前、卸货点在后；现场按顺序到达/完成，已完成的点自动计入方案装载量。已产生打卡后不可重排。
            </div>
            <AppTable
              v-if="stopRows.length"
              v-loading="stopsLoading"
              :data="stopRows"
              row-key="id"
              border
              size="small"
              class="lp-stops__table"
            >
              <el-table-column type="expand">
                <template #default="{ row }">
                  <div class="lp-stops__expand">
                    <AppTable :data="(row as LoadPlanStop).items ?? []" size="small" border>
                      <el-table-column label="订单ID" min-width="120" show-overflow-tooltip align="center">
                        <template #default="{ row: item }">{{ item.orderId || "-" }}</template>
                      </el-table-column>
                      <el-table-column label="货物" min-width="120" show-overflow-tooltip align="center">
                        <template #default="{ row: item }">{{ item.cargoName || "-" }}</template>
                      </el-table-column>
                      <el-table-column label="动作" width="80" align="center">
                        <template #default="{ row: item }">{{ item.actionText || "-" }}</template>
                      </el-table-column>
                      <el-table-column label="件数" width="80" align="center">
                        <template #default="{ row: item }">{{ item.quantity ?? "-" }}</template>
                      </el-table-column>
                      <el-table-column label="重量(kg)" width="110" align="center">
                        <template #default="{ row: item }">{{ num(item.weight) }}</template>
                      </el-table-column>
                      <template #empty>
                        <el-empty description="该站没有装卸明细" :image-size="40" />
                      </template>
                    </AppTable>
                    <div class="lp-stops__cert">
                      <div class="lp-stops__cert-group">
                        <span class="lp-stops__cert-label">到达凭证</span>
                        <div v-if="stopCertUrls((row as LoadPlanStop).arrivePicture).length" class="lp-stops__cert-list">
                          <el-image
                            v-for="url in stopCertUrls((row as LoadPlanStop).arrivePicture)"
                            :key="url"
                            :src="url"
                            :preview-src-list="stopCertUrls((row as LoadPlanStop).arrivePicture)"
                            fit="cover"
                            class="lp-stops__cert-img"
                          />
                        </div>
                        <span v-else class="lp-stops__cell-sub">无</span>
                      </div>
                      <div class="lp-stops__cert-group">
                        <span class="lp-stops__cert-label">离点凭证</span>
                        <div v-if="stopCertUrls((row as LoadPlanStop).leavePicture).length" class="lp-stops__cert-list">
                          <el-image
                            v-for="url in stopCertUrls((row as LoadPlanStop).leavePicture)"
                            :key="url"
                            :src="url"
                            :preview-src-list="stopCertUrls((row as LoadPlanStop).leavePicture)"
                            fit="cover"
                            class="lp-stops__cert-img"
                          />
                        </div>
                        <span v-else class="lp-stops__cell-sub">无</span>
                      </div>
                    </div>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="顺序" width="62" align="center">
                <template #default="{ row }">
                  <span class="lp-stops__seq">{{ (row as LoadPlanStop).seq ?? "-" }}</span>
                  <el-tag v-if="stopIsCurrent(row as LoadPlanStop)" size="small" type="primary" class="lp-stops__current">当前</el-tag>
                </template>
              </el-table-column>
              <!-- 抽屉内宽度有限：类型 + 停靠机构 + 计划到达合为一列，避免操作列被挤出可视区 -->
              <el-table-column label="停靠点" min-width="196" align="left">
                <template #default="{ row }">
                  <div class="lp-stops__cell">
                    <div class="lp-stops__cell-main">
                      <el-tag :type="stopTypeTagType((row as LoadPlanStop).stopType)" size="small">
                        {{ stopTypeLabel((row as LoadPlanStop).stopType) }}
                      </el-tag>
                      <span class="lp-stops__cell-org">{{ orgText((row as LoadPlanStop).orgName, (row as LoadPlanStop).orgId) }}</span>
                    </div>
                    <div class="lp-stops__cell-sub">计划到达 {{ formatTime((row as LoadPlanStop).planArriveTime) }}</div>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="80" align="center">
                <template #default="{ row }">
                  <el-tooltip
                    :content="(row as LoadPlanStop).skipReason || ''"
                    :disabled="!(row as LoadPlanStop).skipReason"
                  >
                    <el-tag :type="stopStatusTagType((row as LoadPlanStop).status)" size="small">
                      {{ (row as LoadPlanStop).statusText || "-" }}
                    </el-tag>
                  </el-tooltip>
                </template>
              </el-table-column>
              <el-table-column
                v-if="!isNarrow"
                label="装卸量"
                width="104"
                align="center"
              >
                <template #default="{ row }">
                  <div v-for="line in stopMetricLines(row as LoadPlanStop)" :key="line" class="lp-stops__cell-sub">{{ line }}</div>
                  <div v-if="!stopMetricLines(row as LoadPlanStop).length" class="lp-stops__cell-sub">-</div>
                </template>
              </el-table-column>
              <el-table-column
                label="操作"
                width="140"
                align="center"
                class-name="lp-sticky-op"
                label-class-name="lp-sticky-op"
              >
                <template #default="{ row }">
                  <template v-if="stopPending(row as LoadPlanStop)">
                    <el-button
                      v-hasPerm="['loadplan:operate']"
                      link
                      type="primary"
                      size="small"
                      :loading="stopActing === String((row as LoadPlanStop).id)"
                      :disabled="Number((row as LoadPlanStop).status ?? 0) !== LoadPlanStopStatus.PENDING"
                      @click="handleStopArrive(row as LoadPlanStop)"
                    >到达</el-button>
                    <el-button
                      v-hasPerm="['loadplan:operate']"
                      link
                      type="success"
                      size="small"
                      :loading="stopActing === String((row as LoadPlanStop).id)"
                      @click="handleStopComplete(row as LoadPlanStop)"
                    >完成</el-button>
                    <el-button
                      v-hasPerm="['loadplan:operate']"
                      link
                      type="warning"
                      size="small"
                      :loading="stopActing === String((row as LoadPlanStop).id)"
                      @click="handleStopSkip(row as LoadPlanStop)"
                    >跳过</el-button>
                  </template>
                  <span v-else class="lp-stops__readonly">—</span>
                </template>
              </el-table-column>
              <template #empty>
                <el-empty description="尚未排停靠点" :image-size="48" />
              </template>
            </AppTable>
            <el-empty
              v-else
              :description="stopsLoading ? '正在加载停靠序列…' : '尚未排停靠点：点「生成停靠序列」按起止网点生成一装一卸，再按实际路线增点'"
              :image-size="48"
            />
            <div v-if="stopsView?.allFinished" class="lp-stops__done">
              全部停靠点已完成或已跳过，可进行到车/卸车核验。
            </div>
          </div>

          <!-- POD-07 零担拼车运费按比例拆分：整车运费按件/按重/按体积拆到各订单 -->
          <div class="lp-detail__block">
            <div class="lp-detail__block-title">运费分摊（零担拼车）</div>
            <div class="lp-freight__form">
              <el-input-number
                v-model="freightForm.totalFreight"
                class="lp-freight__amount"
                :min="0"
                :precision="2"
                :step="100"
                :controls="false"
                placeholder="整车运费总额（元）"
              />
              <el-select v-model="freightForm.strategy" class="lp-freight__strategy">
                <el-option
                  v-for="item in FREIGHT_STRATEGY_OPTIONS"
                  :key="item.value"
                  :value="item.value"
                  :label="item.label"
                />
              </el-select>
              <el-button :loading="freightPreviewing" @click="handleFreightPreview">试算</el-button>
              <el-button
                v-hasPerm="['loadplan:operate']"
                type="primary"
                :loading="freightSaving"
                :disabled="!freightReady"
                @click="handleFreightSave"
              >确认分摊</el-button>
            </div>
            <div class="lp-freight__hint">权重取「已装」优先、未装车回落「计划」；合计恒等于整车运费，尾差由最后一单吸收。</div>
            <el-alert
              v-if="freight?.degraded"
              class="lp-freight__alert"
              type="warning"
              :closable="false"
              show-icon
              :title="freight.degradeReason || '权重数据缺失，已降级均摊'"
            />
            <el-alert
              v-if="freightSkipped > 0"
              class="lp-freight__alert"
              type="info"
              :closable="false"
              show-icon
              :title="`有 ${freightSkipped} 行清单未关联订单号，未参与分摊`"
            />
            <AppTable v-if="freightItems.length" :data="freightItems" border size="small">
              <el-table-column prop="orderId" label="订单ID" min-width="120" show-overflow-tooltip align="center" />
              <el-table-column label="权重" width="110" align="center">
                <template #default="{ row }">{{ freightWeightText(row as LoadPlanFreightItem) }}</template>
              </el-table-column>
              <el-table-column label="比例" width="90" align="center">
                <template #default="{ row }">{{ freightRatioText(row.shareRatio) }}</template>
              </el-table-column>
              <el-table-column label="分摊运费" width="120" align="center">
                <template #default="{ row }">¥{{ money(row.shareAmount) }}</template>
              </el-table-column>
              <template #empty>
                <el-empty description="暂无分摊" :image-size="48" />
              </template>
            </AppTable>
            <el-empty v-else description="尚未分摊：录入整车运费后先试算再确认" :image-size="48" />
            <div v-if="freightItems.length" class="lp-freight__sum">
              合计 <b>¥{{ money(freightAllocated) }}</b> · 整车 <b>¥{{ money(freight?.totalFreight) }}</b>
              <span v-if="freight?.preview" class="lp-freight__badge">试算结果（未落库）</span>
              <span v-else-if="freight?.batchNo" class="lp-freight__batch">批次 {{ freight.batchNo }}</span>
            </div>
          </div>
        </template>
      </div>
    </el-drawer>

    <!-- 人工改派（《85》批 22）：换车/换人，原因码必填；WORK 侧强制改绑并写合规留痕 -->
    <el-dialog
      v-model="reassignVisible"
      title="人工改派"
      width="560px"
      append-to-body
      @closed="resetReassignForm"
    >
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="改派将改写车辆/司机绑定并生成新作业单；装车中方案会强制改绑并记录合规留痕，请确认原因属实。"
        class="lp-reassign__alert"
      />
      <div class="lp-reassign__current">
        当前绑定：{{ reassignCurrent }}
      </div>
      <el-form :model="reassignForm" label-width="96px" class="lp-reassign__form">
        <el-form-item label="目标车辆" required>
          <el-select
            v-model="reassignForm.truckId"
            filterable
            remote
            clearable
            reserve-keyword
            placeholder="输入车牌搜索并选择"
            :remote-method="searchReassignTrucks"
            :loading="reassignTruckLoading"
            class="lp-reassign__select"
          >
            <el-option
              v-for="truck in reassignTruckOptions"
              :key="truck.id"
              :label="truck.licensePlate || truck.id"
              :value="String(truck.id)"
            >
              <span>{{ truck.licensePlate || truck.id }}</span>
              <span class="lp-reassign__option-meta">{{ truck.fleet?.name || truck.truckType?.name || "" }}</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="目标司机">
          <el-select
            v-model="reassignForm.driverId"
            filterable
            remote
            clearable
            reserve-keyword
            placeholder="输入姓名搜索；留空＝保留原司机"
            :remote-method="searchReassignDrivers"
            :loading="reassignDriverLoading"
            class="lp-reassign__select"
          >
            <el-option
              v-for="driver in reassignDriverOptions"
              :key="driver.userId"
              :label="driver.name || driver.userId"
              :value="String(driver.userId)"
            >
              <span>{{ driver.name || driver.userId }}</span>
              <span class="lp-reassign__option-meta">{{ driver.fleet?.name || "" }}</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="改派原因" required>
          <el-select v-model="reassignForm.reasonEnum" placeholder="请选择原因码" class="lp-reassign__select">
            <el-option
              v-for="item in REASSIGN_REASON_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="补充说明">
          <el-input
            v-model="reassignForm.reason"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="补充说明（选填，随留痕记录）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reassignVisible = false">取消</el-button>
        <el-button type="primary" :loading="reassignSubmitting" @click="submitReassign">确认改派</el-button>
      </template>
    </el-dialog>

    <!-- FTL-01 停靠点凭证上传：到达/离点各一次，凭证可留空 -->
    <el-dialog
      v-model="stopCertVisible"
      :title="stopCertMode === 'arrive' ? '到达打卡' : '完成打卡'"
      width="480px"
      :close-on-click-modal="false"
      destroy-on-close
    >
      <div class="lp-cert">
        <p class="lp-cert__tip">
          第 {{ stopCertTarget?.seq ?? "-" }} 站（{{ stopCertTarget?.orgName || stopCertTarget?.orgId || "-" }}）
          的{{ stopCertMode === "arrive" ? "到达" : "离点" }}凭证，可上传多张现场照片（留空表示暂无凭证）。
        </p>
        <MultiImageUpload v-model="stopCertPictures" :limit="6" />
      </div>
      <template #footer>
        <el-button @click="stopCertVisible = false">取消</el-button>
        <el-button type="primary" :loading="stopCertSubmitting" @click="submitStopCert">
          {{ stopCertMode === "arrive" ? "确认到达" : "确认完成并离场" }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, onBeforeUnmount } from "vue";
import { overlayDict } from "@/utils/dict-overlay";
import { hasPerm } from "@/utils/auth";
import { ElMessage, ElMessageBox } from "element-plus";
import LoadPlanAPI, {
  LoadPlanStatus,
  LoadPlanSource,
  LoadingStatus,
  LoadOrderStatus,
  FreightShareStrategy,
  LoadPlanStopStatus,
  LoadPlanStopType,
  type LoadPlan,
  type LoadPlanQuery,
  type LoadPlanFreightItem,
  type LoadPlanFreightParams,
  type LoadPlanFreightView,
  type LoadPlanStop,
  type LoadPlanStopView,
} from "@/api/load-plan";
import TruckAPI, { type TruckRecord } from "@/api/truck";
import DriverAPI, { type DriverRecord } from "@/api/driver";
import MultiImageUpload from "@/components/Upload/MultiImageUpload.vue";

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 配载计划状态；中文名可被后台字典 load_plan_status 覆盖 */
const STATUS_OPTIONS_BASE: { value: LoadPlanStatus; label: string; type: TagType }[] = [
  { value: LoadPlanStatus.PENDING_MANUAL, label: "待人工", type: "warning" },
  { value: LoadPlanStatus.CONFIRMED, label: "已确认", type: "primary" },
  { value: LoadPlanStatus.LOADING, label: "装车中", type: "primary" },
  { value: LoadPlanStatus.SEALED, label: "已封签", type: "success" },
  { value: LoadPlanStatus.DEPARTED, label: "已发车", type: "primary" },
  { value: LoadPlanStatus.UNLOADED, label: "已卸车", type: "success" },
  { value: LoadPlanStatus.CANCELLED, label: "已取消", type: "info" },
];

const STATUS_OPTIONS = computed(() => overlayDict("load_plan_status", STATUS_OPTIONS_BASE));

const statusLabel = (status?: number) =>
  STATUS_OPTIONS.value.find((item) => item.value === status)?.label ?? "未知";
const statusTagType = (status?: number): TagType =>
  STATUS_OPTIONS.value.find((item) => item.value === status)?.type ?? "info";

const loadingLabel = (status?: number) =>
  ({ [LoadingStatus.EMPTY]: "空载", [LoadingStatus.HALF]: "半载", [LoadingStatus.FULL]: "满载" } as Record<number, string>)[
    status ?? -1
  ] ?? "-";
const loadingTagType = (status?: number): TagType =>
  status === LoadingStatus.FULL ? "success" : status === LoadingStatus.HALF ? "warning" : "info";

const loadOrderLabel = (status?: number) =>
  ({
    [LoadOrderStatus.WAITING]: "待装",
    [LoadOrderStatus.LOADED]: "已装",
    [LoadOrderStatus.EXCEPTION]: "异常",
    [LoadOrderStatus.MANUAL_EXEMPT]: "已豁免",
  } as Record<number, string>)[status ?? -1] ?? "-";
const loadOrderTagType = (status?: number): TagType => {
  if (status === LoadOrderStatus.LOADED || status === LoadOrderStatus.MANUAL_EXEMPT) return "success";
  if (status === LoadOrderStatus.EXCEPTION) return "danger";
  return "info";
};

const sourceLabel = (source?: number) => (source === LoadPlanSource.AUTO ? "自动调度" : source === LoadPlanSource.MANUAL ? "人工调度" : "-");

/** 未封签/未卸车均可取消；已封签必须先解封（WORK 侧门禁：DRAFT/CONFIRMED/LOADING 可取消） */
const canCancel = (row: LoadPlan) =>
  [LoadPlanStatus.PENDING_MANUAL, LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING].includes(
    row.status as LoadPlanStatus
  );
/** 已确认/装车中可封签；封签是发运门禁 */
const canSeal = (row: LoadPlan) =>
  [LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING].includes(row.status as LoadPlanStatus);

/**
 * 人工改派开放范围：待人工/已确认/装车中（与 WORK 侧门禁一致，已封签及之后不允许改）。
 * 区别于自动链路——人工入口显式担责，靠原因码＋合规留痕约束。
 */
const canReassign = (row: LoadPlan) =>
  [LoadPlanStatus.PENDING_MANUAL, LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING].includes(
    row.status as LoadPlanStatus
  );

/** 行内「更多」是否有可用动作（无权限时整列不渲染下拉，避免空按钮） */
const hasRowActions = (row: LoadPlan) =>
  hasPerm("loadplan:operate") &&
  (canSeal(row) ||
    canReassign(row) ||
    row.status === LoadPlanStatus.SEALED ||
    row.status === LoadPlanStatus.DEPARTED ||
    canCancel(row));

/** 操作列下拉统一分发；每个动作都复校验权限，等价于原按钮上的 v-hasPerm */
const handleRowCommand = (command: string, row: LoadPlan) => {
  if (!hasPerm("loadplan:operate")) return;
  switch (command) {
    case "seal":
      handleSeal(row);
      break;
    case "unseal":
      handleUnseal(row);
      break;
    case "departure":
      handleDeparture(row);
      break;
    case "arrival":
      handleArrival(row);
      break;
    case "reassign":
      openReassign(row);
      break;
    case "cancel":
      handleCancel(row);
      break;
  }
};

const query = ref<LoadPlanQuery>({ page: 1, pageSize: 10 });
const list = ref<LoadPlan[]>([]);
const total = ref(0);
const loading = ref(false);
const loadError = ref(false);

const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
const detail = ref<LoadPlan | null>(null);

/* ==================== FTL-01 多点装卸（整车停靠顺序） ==================== */

const STOP_TYPE_OPTIONS: { value: LoadPlanStopType; label: string }[] = [
  { value: LoadPlanStopType.PICKUP, label: "装货" },
  { value: LoadPlanStopType.DELIVERY, label: "卸货" },
  { value: LoadPlanStopType.BOTH, label: "装卸" },
];

const stopsView = ref<LoadPlanStopView | null>(null);
const stopsLoading = ref(false);
const stopGenerating = ref(false);
/** 正在打卡的停靠点 id：只锁当前行按钮，避免整块表格一起转圈 */
const stopActing = ref("");

/** 停靠点凭证弹窗：当前打卡目标、模式（arrive/leave）、已选图片、提交中 */
const stopCertVisible = ref(false);
const stopCertSubmitting = ref(false);
const stopCertMode = ref<"arrive" | "leave">("arrive");
const stopCertTarget = ref<LoadPlanStop | null>(null);
const stopCertPictures = ref<string[]>([]);

const stopRows = computed<LoadPlanStop[]>(() => stopsView.value?.stops ?? []);
const stopsEmpty = computed(() => stopRows.value.length === 0);
/** 已产生打卡记录（到达/完成/跳过）后后端禁止重排，前端提前禁用入口并说明原因 */
const stopsLocked = computed(() =>
  stopRows.value.some((row) => Number(row.status ?? 0) > LoadPlanStopStatus.PENDING)
);
const stopsSummary = computed(() => {
  const view = stopsView.value;
  if (!view || !view.totalStops) return "尚未排停靠点";
  const head = `共 ${view.totalStops} 站 · 已完成 ${view.doneCount ?? 0} · 待执行 ${view.pendingCount ?? 0}`;
  const skipped = Number(view.skippedCount ?? 0);
  const current = view.currentSeq ? ` · 当前第 ${view.currentSeq} 站` : "";
  return skipped > 0 ? `${head} · 已跳过 ${skipped}${current}` : `${head}${current}`;
});

const stopTypeLabel = (type?: number) =>
  STOP_TYPE_OPTIONS.find((item) => item.value === type)?.label ?? "未知";
const stopStatusTagType = (status?: number): TagType => {
  switch (Number(status ?? 0)) {
    case LoadPlanStopStatus.DONE:
      return "success";
    case LoadPlanStopStatus.ARRIVED:
      return "primary";
    case LoadPlanStopStatus.SKIPPED:
      return "info";
    default:
      return "warning";
  }
};
/** 未终态的点才可操作；全部完成/跳过的点只读 */
const stopPending = (row: LoadPlanStop) =>
  [LoadPlanStopStatus.PENDING, LoadPlanStopStatus.ARRIVED].includes(Number(row.status ?? 0) as LoadPlanStopStatus);
const stopIsCurrent = (row: LoadPlanStop) => row.seq != null && row.seq === stopsView.value?.currentSeq;

/** 装卸量按行拆开（抽屉内列宽窄，单行拼接会被截断） */
const stopMetricLines = (row: LoadPlanStop): string[] => {
  const lines: string[] = [];
  if (Number(row.loadQuantity ?? 0) > 0) lines.push(`装 ${row.loadQuantity}件`);
  if (Number(row.loadWeight ?? 0) > 0) lines.push(`${num(row.loadWeight)}kg`);
  if (Number(row.unloadQuantity ?? 0) > 0) lines.push(`卸 ${row.unloadQuantity}件`);
  return lines;
};

/** 停靠点类型配色：装货暖色、卸货主色、装卸通用色 */
const stopTypeTagType = (stopType?: number) => {
  if (Number(stopType) === LoadPlanStopType.PICKUP) return "warning";
  if (Number(stopType) === LoadPlanStopType.DELIVERY) return "primary";
  return "success";
};

/** 加载停靠序列；未排点时返回空数组，属正常态不提示错误 */
async function loadStops(planId: string) {
  stopsView.value = null;
  stopsLoading.value = true;
  try {
    stopsView.value = await LoadPlanAPI.stops(planId);
  } catch {
    // 停靠序列属展示型附加信息，加载失败不阻断详情主流程
  } finally {
    stopsLoading.value = false;
  }
}

async function handleStopGenerate() {
  const planId = detail.value?.id;
  if (!planId) return;
  const rebuild = !stopsEmpty.value;
  try {
    await ElMessageBox.confirm(
      rebuild
        ? "按起止网点重排停靠序列（一装一卸，全部订单挂点）？现有未打卡的停靠点会被覆盖。"
        : "按起止网点生成停靠序列（一装一卸，全部订单挂点）？生成后可按实际路线增点调整。",
      rebuild ? "重建停靠序列" : "生成停靠序列",
      { type: "warning", confirmButtonText: rebuild ? "覆盖重建" : "生成", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  stopGenerating.value = true;
  try {
    stopsView.value = await LoadPlanAPI.stopGenerate(planId, rebuild);
    ElMessage.success(rebuild ? "停靠序列已重建" : "停靠序列已生成");
  } catch {
    return; // 失败由拦截器统一提示（含已打卡不可重建的 400）
  } finally {
    stopGenerating.value = false;
  }
}

/**
 * 停靠点凭证：逗号分隔的图片 URL ↔ 字符串数组互转（后端存法与 POD-01 的 signPictures 一致）
 */
function stopCertUrls(picture?: string): string[] {
  if (!picture) return [];
  return picture
    .split(",")
    .map((item) => item.trim())
    .filter((item) => item.length > 0);
}

/** 打开凭证弹窗：mode=arrive 到达打卡，mode=leave 完成打卡 */
function openStopCert(row: LoadPlanStop, mode: "arrive" | "leave") {
  stopCertTarget.value = row;
  stopCertMode.value = mode;
  stopCertPictures.value = [];
  stopCertVisible.value = true;
}

/** 凭证弹窗确认：带上凭证提交打卡 */
async function submitStopCert() {
  const planId = detail.value?.id;
  const row = stopCertTarget.value;
  if (!planId || !row?.id) return;
  const picture = stopCertPictures.value.join(",");
  stopCertSubmitting.value = true;
  stopActing.value = String(row.id);
  try {
    if (stopCertMode.value === "arrive") {
      stopsView.value = await LoadPlanAPI.stopArrive(planId, String(row.id), picture);
      ElMessage.success(`已记录到达：第 ${row.seq} 站 ${row.orgName || ""}`.trim());
    } else {
      stopsView.value = await LoadPlanAPI.stopComplete(planId, String(row.id), picture);
      ElMessage.success(`第 ${row.seq} 站已完成`);
    }
    stopCertVisible.value = false;
  } catch {
    return;
  } finally {
    stopCertSubmitting.value = false;
    stopActing.value = "";
  }
}

function handleStopArrive(row: LoadPlanStop) {
  openStopCert(row, "arrive");
}

function handleStopComplete(row: LoadPlanStop) {
  openStopCert(row, "leave");
}

async function handleStopSkip(row: LoadPlanStop) {
  const planId = detail.value?.id;
  if (!planId || !row.id) return;
  const input = await ElMessageBox.prompt(
    `跳过第 ${row.seq} 站（${row.orgName || row.orgId || "-"}）？跳过的点不计入装卸汇总，须写明原因。`,
    "跳过停靠点",
    { inputPlaceholder: "如：客户临时取消、道路封闭无法送达", confirmButtonText: "跳过", cancelButtonText: "取消" }
  ).catch(() => null);
  const reason = (input?.value ?? "").trim();
  if (!reason) {
    if (input) ElMessage.warning("跳过原因不能为空");
    return;
  }
  stopActing.value = String(row.id);
  try {
    stopsView.value = await LoadPlanAPI.stopSkip(planId, String(row.id), reason);
    ElMessage.success(`第 ${row.seq} 站已跳过`);
  } catch {
    return;
  } finally {
    stopActing.value = "";
  }
}

/* ==================== POD-07 运费分摊（零担拼车） ==================== */

/** 拆分口径：默认按重量（零担计费主口径），件数/体积为替代口径 */
const FREIGHT_STRATEGY_OPTIONS: { value: FreightShareStrategy; label: string }[] = [
  { value: FreightShareStrategy.WEIGHT, label: "按重量" },
  { value: FreightShareStrategy.QUANTITY, label: "按件数" },
  { value: FreightShareStrategy.VOLUME, label: "按体积" },
  { value: FreightShareStrategy.EQUAL, label: "均摊" },
];

const freightForm = ref<LoadPlanFreightParams>({
  totalFreight: 0,
  strategy: FreightShareStrategy.WEIGHT,
});
const freight = ref<LoadPlanFreightView | null>(null);
const freightPreviewing = ref(false);
const freightSaving = ref(false);

const freightItems = computed<LoadPlanFreightItem[]>(() => freight.value?.items ?? []);
const freightAllocated = computed(() =>
  freightItems.value.reduce((sum, item) => sum + Number(item.shareAmount ?? 0), 0)
);
const freightSkipped = computed(() => Number(freight.value?.skipped ?? 0));
/** 权重单位随实际生效策略切换（降级均摊时没有权重值） */
const freightWeightUnit = computed(() => {
  switch (freight.value?.strategy) {
    case FreightShareStrategy.QUANTITY:
      return " 件";
    case FreightShareStrategy.WEIGHT:
      return " kg";
    case FreightShareStrategy.VOLUME:
      return " m³";
    default:
      return "";
  }
});
const freightWeightText = (row: LoadPlanFreightItem) =>
  row.basisValue == null ? "-" : `${num(row.basisValue)}${freightWeightUnit.value}`;
const freightRatioText = (ratio?: number) =>
  ratio == null || !Number.isFinite(Number(ratio)) ? "-" : `${(Number(ratio) * 100).toFixed(1)}%`;
/** 金额统一两位小数（与后端分口径一致），不复用 num() 的去尾零 */
const money = (value?: number | string | null) => (Number.isFinite(Number(value ?? 0)) ? Number(value ?? 0).toFixed(2) : "0.00");

/** 未试算或金额/口径已改动时不允许确认，避免把旧口径结果当作新输入落库 */
const freightReady = computed(() => {
  const current = freight.value;
  if (!current) return false;
  if (current.preview) return true;
  return (
    Number(current.totalFreight ?? -1) === Number(freightForm.value.totalFreight ?? -2) &&
    (current.requestedStrategy ?? FreightShareStrategy.WEIGHT) === freightForm.value.strategy
  );
});

/** 按方案回填已分摊状态；未分摊（items 为空）时保持"待录入"空态，不报错 */
async function loadFreight(planId: string) {
  freight.value = null;
  try {
    const res = await LoadPlanAPI.freightList(planId);
    const items = res?.items ?? [];
    if (!items.length) {
      return;
    }
    freight.value = res;
    freightForm.value = {
      totalFreight: Number(res?.totalFreight ?? 0),
      strategy: (res?.requestedStrategy as FreightShareStrategy) ?? FreightShareStrategy.WEIGHT,
    };
  } catch {
    // 分摊明细属展示型附加信息，加载失败不阻断详情主流程
  }
}

function freightPayload(): LoadPlanFreightParams | null {
  const totalFreight = Number(freightForm.value.totalFreight);
  if (!Number.isFinite(totalFreight) || totalFreight < 0) {
    ElMessage.warning("请先录入整车运费总额（不得为负）");
    return null;
  }
  return { totalFreight, strategy: freightForm.value.strategy ?? FreightShareStrategy.WEIGHT };
}

async function handleFreightPreview() {
  const planId = detail.value?.id;
  const payload = freightPayload();
  if (!planId || !payload) return;
  freightPreviewing.value = true;
  try {
    freight.value = await LoadPlanAPI.freightPreview(planId, payload);
  } catch {
    return; // 失败由拦截器统一提示
  } finally {
    freightPreviewing.value = false;
  }
}

async function handleFreightSave() {
  const planId = detail.value?.id;
  const payload = freightPayload();
  if (!planId || !payload) return;
  try {
    await ElMessageBox.confirm(
      `确认按「${FREIGHT_STRATEGY_OPTIONS.find((o) => o.value === payload.strategy)?.label ?? "按重量"}」把整车运费 ¥${money(payload.totalFreight)} 分摊到各订单？已有分摊结果将被覆盖。`,
      "运费分摊确认",
      { type: "warning", confirmButtonText: "确认分摊", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  freightSaving.value = true;
  try {
    const res = await LoadPlanAPI.freightAllocate(planId, payload);
    freight.value = res;
    ElMessage.success("运费分摊已保存");
  } catch {
    return; // 失败由拦截器统一提示
  } finally {
    freightSaving.value = false;
  }
}

const sortedOrders = computed(() =>
  [...(detail.value?.orders ?? [])].sort((a, b) => (a.loadSeq ?? 0) - (b.loadSeq ?? 0))
);
/** 仅已确认/装车中方案允许人工豁免（WORK 侧强校验） */
const canExempt = computed(() =>
  !!detail.value &&
  [LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING].includes(detail.value.status as LoadPlanStatus)
);

const num = (value?: number | string | null) => {
  const n = Number(value ?? 0);
  return Number.isFinite(n) ? n.toFixed(2).replace(/\.?0+$/, "") : "0";
};
const percent = (value?: number | string | null) => {
  const n = Number(value ?? 0);
  return `${Number.isFinite(n) ? n.toFixed(1) : "0.0"}%`;
};
const orgText = (name?: string, id?: string) => name || id || "-";
/** LocalDateTime 序列化形如 2026-11-27T10:00:00，展示去掉 T */
const formatTime = (value?: string) => (value ? value.replace("T", " ").slice(0, 19) : "-");

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await LoadPlanAPI.page(query.value);
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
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
  query.value = { page: 1, pageSize: query.value.pageSize };
  loadList();
}

async function openDetail(row: LoadPlan) {
  detailVisible.value = true;
  detailError.value = false;
  detailLoading.value = true;
  detail.value = null;
  // 换方案必须清掉上一份分摊结果与录入值，避免把 A 车运费误用到 B 车
  freight.value = null;
  freightForm.value = { totalFreight: 0, strategy: FreightShareStrategy.WEIGHT };
  // 停靠序列同理：先清空再按新方案加载，避免看到上一车的停靠点
  stopsView.value = null;
  stopActing.value = "";
  try {
    detail.value = await LoadPlanAPI.detail(row.id);
    void loadFreight(row.id);
    void loadStops(row.id);
  } catch {
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

function reloadDetail() {
  if (detail.value) {
    openDetail(detail.value);
  }
}

/** 封签：封签号是发运门禁凭证，允许留空由 WORK 生成 */
async function handleSeal(row: LoadPlan) {
  try {
    await ElMessageBox.confirm(`确认对方案 ${row.planNo || row.id} 封签？封签后方可发运。`, "封签确认", {
      type: "warning",
      confirmButtonText: "封签",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  const sealNo = await ElMessageBox.prompt("请输入封签号（留空由系统生成）", "封签", {
    inputValue: "",
    confirmButtonText: "封签",
    cancelButtonText: "取消",
  }).catch(() => null);
  if (!sealNo) {
    return;
  }
  try {
    await LoadPlanAPI.seal(row.id, { sealNo: sealNo.value || undefined });
  } catch {
    return; // 失败由拦截器统一提示，保持列表与抽屉状态供重试
  }
  ElMessage.success("封签成功");
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

async function handleUnseal(row: LoadPlan) {
  try {
    await ElMessageBox.confirm(`确认对方案 ${row.planNo || row.id} 解封？解封后可继续调整清单。`, "解封确认", {
      type: "warning",
      confirmButtonText: "解封",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  const remark = await ElMessageBox.prompt("请输入解封原因", "解封", {
    inputValue: "",
    confirmButtonText: "解封",
    cancelButtonText: "取消",
  }).catch(() => null);
  if (!remark) {
    return;
  }
  try {
    await LoadPlanAPI.unseal(row.id, remark.value || undefined);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("解封成功");
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

/** 发车：方案须已封签，WORK 会把运输任务推到 PROCESSING 并记录实际发车时间 */
async function handleDeparture(row: LoadPlan) {
  try {
    await ElMessageBox.confirm(
      `确认方案 ${row.planNo || row.id} 发车？发车后清单不可再调整，运输任务转入在途。`,
      "发车确认",
      { type: "warning", confirmButtonText: "发车", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await LoadPlanAPI.departure(row.id);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("发车成功，方案转已发车");
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

/** 到车：WORK 侧要求全部运单卸车核验完成，否则拒绝并提示未卸车运单号 */
async function handleArrival(row: LoadPlan) {
  try {
    await ElMessageBox.confirm(
      `确认方案 ${row.planNo || row.id} 到车？须先完成全部卸车核验，否则会被拒绝。`,
      "到车确认",
      { type: "warning", confirmButtonText: "到车", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await LoadPlanAPI.arrival(row.id);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("到车成功，方案转已卸车");
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

async function handleCancel(row: LoadPlan) {
  const reason = await ElMessageBox.prompt("请输入取消原因（将释放车辆与任务绑定）", "取消配载方案", {
    inputPlaceholder: "取消原因",
    confirmButtonText: "确认取消",
    cancelButtonText: "再想想",
    type: "warning",
  }).catch(() => null);
  if (!reason) {
    return;
  }
  try {
    await LoadPlanAPI.cancel(row.id, reason.value || undefined);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("方案已取消");
  await loadList();
}

// ===== 人工改派（《85》批 22）=====
/** 原因码白名单与 WORK 侧 LoadPlanReassignDTO.REASON_ENUMS 对齐 */
const REASSIGN_REASON_OPTIONS = [
  { value: "VEHICLE_FAULT", label: "车辆故障" },
  { value: "DRIVER_OFFLINE", label: "司机离岗" },
  { value: "CUSTOMER_REQUEST", label: "客户要求" },
  { value: "SCHEDULE_CONFLICT", label: "班次冲突" },
];

const reassignVisible = ref(false);
const reassignSubmitting = ref(false);
const reassignRow = ref<LoadPlan | null>(null);
const reassignForm = ref<{
  truckId: string;
  driverId: string;
  reasonEnum: string;
  reason: string;
}>({ truckId: "", driverId: "", reasonEnum: "", reason: "" });
const reassignTruckOptions = ref<TruckRecord[]>([]);
const reassignTruckLoading = ref(false);
const reassignDriverOptions = ref<DriverRecord[]>([]);
const reassignDriverLoading = ref(false);

const reassignCurrent = computed(() => {
  const row = reassignRow.value;
  if (!row) return "-";
  return `${row.licensePlate || row.truckId || "-"} / ${row.driverName || row.driverId || "-"}`;
});

function resetReassignForm() {
  reassignForm.value = { truckId: "", driverId: "", reasonEnum: "", reason: "" };
  reassignTruckOptions.value = [];
  reassignDriverOptions.value = [];
  reassignRow.value = null;
}

function openReassign(row: LoadPlan) {
  reassignRow.value = row;
  reassignForm.value = {
    truckId: row.truckId ? String(row.truckId) : "",
    driverId: row.driverId ? String(row.driverId) : "",
    reasonEnum: "",
    reason: "",
  };
  // 预置当前车/人为选项：远程搜索未触发时下拉不空白，且便于「只换司机」场景
  reassignTruckOptions.value = row.truckId
    ? [{ id: String(row.truckId), licensePlate: row.licensePlate } as unknown as TruckRecord]
    : [];
  reassignDriverOptions.value = row.driverId
    ? [{ userId: String(row.driverId), name: row.driverName } as unknown as DriverRecord]
    : [];
  reassignVisible.value = true;
}

async function searchReassignTrucks(keyword: string) {
  reassignTruckLoading.value = true;
  try {
    const res = await TruckAPI.page({
      page: 1,
      pageSize: 50,
      licensePlate: keyword?.trim() || undefined,
    });
    reassignTruckOptions.value = res?.items ?? [];
  } catch {
    // 失败由拦截器统一提示，清空避免残留上次结果
    reassignTruckOptions.value = [];
  } finally {
    reassignTruckLoading.value = false;
  }
}

async function searchReassignDrivers(keyword: string) {
  reassignDriverLoading.value = true;
  try {
    const res = await DriverAPI.page({
      page: 1,
      pageSize: 50,
      name: keyword?.trim() || undefined,
    });
    reassignDriverOptions.value = res?.items ?? [];
  } catch {
    reassignDriverOptions.value = [];
  } finally {
    reassignDriverLoading.value = false;
  }
}

/**
 * 提交人工改派。WORK 侧 success 只代表调用成功，outcome 可能为 SKIPPED_*（状态不可改/
 * 无任务/目标与原车相同），此时如实提示，不当成改派成功。
 */
async function submitReassign() {
  const row = reassignRow.value;
  if (!row) {
    return;
  }
  if (!reassignForm.value.truckId) {
    ElMessage.warning("请选择目标车辆");
    return;
  }
  if (!reassignForm.value.reasonEnum) {
    ElMessage.warning("请选择改派原因");
    return;
  }
  reassignSubmitting.value = true;
  let result: { outcome?: string; msg?: string } | undefined;
  try {
    result = (await LoadPlanAPI.reassign(row.id, {
      truckId: reassignForm.value.truckId,
      driverId: reassignForm.value.driverId || undefined,
      reasonEnum: reassignForm.value.reasonEnum,
      reason: reassignForm.value.reason || undefined,
    })) as { outcome?: string; msg?: string } | undefined;
  } catch {
    return; // 失败由拦截器统一提示，保留弹窗供改参重试
  } finally {
    reassignSubmitting.value = false;
  }
  if (result?.outcome && result.outcome !== "REASSIGNED") {
    ElMessage.warning(`未改绑：${result.msg || result.outcome}（可刷新后重试或改用其他目标车辆）`);
    return;
  }
  ElMessage.success("改派成功");
  reassignVisible.value = false;
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

/** 异常件人工豁免：WORK 仅允许已确认/装车中方案，入参为运单ID（清单行 transportOrderId） */
async function handleExempt(order: { transportOrderId?: string; loadStatus?: number }) {
  if (!detail.value) {
    return;
  }
  if (!order.transportOrderId) {
    ElMessage.warning("该清单行缺少运单ID，无法人工豁免");
    return;
  }
  const remark = await ElMessageBox.prompt("请输入豁免原因", "异常件人工豁免", {
    inputPlaceholder: "豁免原因",
    confirmButtonText: "确定豁免",
    cancelButtonText: "取消",
    type: "warning",
  }).catch(() => null);
  if (!remark) {
    return;
  }
  try {
    await LoadPlanAPI.manualConfirm(detail.value.id, {
      transportOrderId: order.transportOrderId,
      exceptionCode: "MANUAL_EXEMPT",
      exceptionRemark: remark.value || undefined,
    });
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("已人工豁免");
  await openDetail(detail.value);
  await loadList();
}

function handlePrint() {
  window.print();
}

/** 窄屏判定：详情抽屉在手机宽度下表格必然超宽，副信息列改为不渲染（隐藏单元格不能减列宽） */
const isNarrow = ref(false);
function syncNarrowLayout() {
  isNarrow.value = window.innerWidth <= 768;
}

onMounted(() => {
  syncNarrowLayout();
  window.addEventListener("resize", syncNarrowLayout);
  void loadList();
});

onBeforeUnmount(() => {
  window.removeEventListener("resize", syncNarrowLayout);
});
</script>

<style scoped lang="scss">
/* 仅使用 DESIGN.md token；区块间距走全局变量 */
.lp-detail {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.lp-detail__header {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  justify-content: space-between;
}

.lp-detail__title {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.lp-detail__block-title {
  margin-bottom: var(--space-2);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

/* 主表展开行：原 10 个宽列下沉到此，键值成对栅格 */
.lp-expand {
  padding: var(--space-2) var(--space-4);
}

.lp-expand__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(var(--field-w-220), 1fr));
  gap: var(--space-2) var(--space-4);
}

.lp-expand__item {
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.lp-expand__item b {
  margin-left: var(--space-1);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.lp-expand__fail {
  margin-top: var(--space-2);
  font-size: var(--font-aux);
  color: var(--el-color-danger);
}

/* 人工改派弹窗（《85》批 22）：只用 DESIGN.md token */
.lp-reassign__alert {
  margin-bottom: var(--space-3);
}

.lp-reassign__current {
  margin-bottom: var(--space-2);
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.lp-reassign__form {
  margin-top: var(--space-2);
}

.lp-reassign__select {
  width: 100%;
}

.lp-reassign__option-meta {
  float: right;
  margin-left: var(--space-3);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

/* POD-07 运费分摊：录入区一行可收缩，窄屏自动换行，不挤操作按钮 */
.lp-freight__form {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: center;
}

.lp-freight__amount {
  width: var(--field-w-220);
}

.lp-freight__strategy {
  width: var(--field-w-120);
}

.lp-freight__hint {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.lp-freight__alert {
  margin-top: var(--space-2);
}

.lp-freight__sum {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
  align-items: baseline;
  justify-content: flex-end;
  margin-top: var(--space-2);
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.lp-freight__sum b {
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.lp-freight__badge {
  margin-left: var(--space-2);
  color: var(--el-color-warning);
}

.lp-freight__batch {
  margin-left: var(--space-2);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

/* FTL-01 多点装卸：摘要与操作同一行，窄屏换行不挤按钮；表格操作列不给 fixed */
.lp-stops__bar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: center;
  justify-content: space-between;
}

.lp-stops__summary {
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.lp-stops__hint {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}

.lp-stops__table {
  margin-top: var(--space-2);
}

.lp-stops__expand {
  padding: var(--space-2) var(--space-3);
}

.lp-stops__seq {
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.lp-stops__current {
  margin-left: var(--space-1);
}

/* 装车清单：计划/已装合并成上下两行，窄列不截断数值 */
.lp-detail__cell-sub {  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
  line-height: 1.5;
  white-space: nowrap;
}

/* 停靠点单元格：类型标签 + 机构名一行，计划到达/装卸量小字分行，窄列不截断 */
.lp-stops__cell {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
}

.lp-stops__cell-main {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
  align-items: center;
  min-width: 0;
}

.lp-stops__cell-org {
  color: var(--text-title);
}

.lp-stops__cell-sub {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}

.lp-stops__readonly {
  color: var(--el-text-color-placeholder);
}

/* 停靠点凭证：到达/离点两组，缩略图横排 */
.lp-stops__cert {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
  margin-top: var(--space-2);
}

.lp-stops__cert-group {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  min-width: 0;
}

.lp-stops__cert-label {
  flex-shrink: 0;
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}

.lp-stops__cert-list {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.lp-stops__cert-img {
  width: var(--space-9);
  height: var(--space-9);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

/* 凭证上传弹窗 */
.lp-cert__tip {
  margin: 0 0 var(--space-3);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}

.lp-stops__done {
  margin-top: var(--space-2);
  font-size: var(--font-tip);
  color: var(--el-color-success);
}
</style>

<style lang="scss">
/*
 * 窄屏（≤768px）操作列吸边：抽屉内表格必然超宽，让操作列常驻右侧，
 * 避免横向滚动把"到达/完成/跳过""人工豁免"甩出可视区。
 * 类名落在 Element Plus 生成的 th/td 上，scoped 命中不到，故独立全局块；
 * 特异性要压过组件库自带的 .el-table td.el-table__cell{position:relative}。
 */
@media (max-width: 768px) {
  .el-table .lp-sticky-op.el-table__cell {
    position: sticky;
    right: 0;
    z-index: 3;
    background: var(--el-bg-color);
  }
}
</style>
