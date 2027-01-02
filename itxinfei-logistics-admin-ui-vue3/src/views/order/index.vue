<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <el-form class="page-search" :model="query" inline @submit.prevent>
        <el-form-item v-if="drillDate" label="下单日期">
          <el-tag closable type="primary" effect="plain" @close="clearDrillDate">
            {{ drillDate }}（来自仪表盘下钻）
          </el-tag>
        </el-form-item>
        <el-form-item label="订单号" prop="id">
          <el-input v-model="query.id" placeholder="请输入订单号" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="订单状态" prop="status">
          <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w150">
            <el-option
              v-for="item in ORDER_STATUS_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="订单类型" prop="orderType">
          <el-select v-model="query.orderType" placeholder="全部类型" clearable class="field-w150">
            <el-option
              v-for="item in ORDER_TYPE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="收件人" prop="receiverName">
          <el-input v-model="query.receiverName" placeholder="收件人姓名" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="收件电话" prop="receiverPhone">
          <el-input v-model="query.receiverPhone" placeholder="收件人电话" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="付款方式" prop="paymentMethod">
          <el-select v-model="query.paymentMethod" placeholder="全部方式" clearable class="field-w150">
            <el-option
              v-for="item in PAYMENT_METHOD_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <!-- 村级快递：按发件/收件地区筛选，选到区县即可，乡镇/村可选（复用创建区五级懒加载） -->
        <el-form-item label="发件地区">
          <el-cascader
            v-model="senderQueryAreaPath"
            :props="areaCascaderProps"
            :show-all-levels="false"
            placeholder="省 / 市 / 区县 / 乡镇 / 村"
            clearable
          />
        </el-form-item>
        <el-form-item label="收件地区">
          <el-cascader
            v-model="receiverQueryAreaPath"
            :props="areaCascaderProps"
            :show-all-levels="false"
            placeholder="省 / 市 / 区县 / 乡镇 / 村"
            clearable
          />
        </el-form-item>
        <el-form-item>
          <el-button :loading="loading" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
          <el-button v-hasPerm="'order:create'" type="primary" @click="openCreate">新建订单</el-button>
          <el-button v-hasPerm="'order:import'" plain @click="openImport">批量导入</el-button>
        </el-form-item>
      </el-form>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <!-- 订单号+类型、收件信息（人+电话+地址）、金额+付款方式各并一列，1280 下不再横向滚动 -->
          <el-table-column label="订单号" :min-width="isMobile ? 132 : 165" show-overflow-tooltip align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.id }}</div>
              <div class="page-text-sub" :class="{ 'is-incity': scope.row.orderType === OrderType.INCITY }">
                {{ orderTypeLabel(scope.row.orderType) }}
                <span v-if="isDemoOrder(scope.row)" class="order-demo-tag">演示</span>
              </div>
              <!-- 手机端精简列：收件人/金额/时间并入主列副标题，避免宽表横滑；桌面端不渲染 -->
              <div v-if="isMobile" class="page-text-sub">
                {{ scope.row.receiverName || "-" }}<template v-if="scope.row.receiverPhone"> · {{ displayPhone(scope.row.receiverPhone) }}</template>
              </div>
              <div v-if="isMobile" class="page-text-sub">
                {{ formatAmount(scope.row.amount) }} 元 · {{ formatShortTime(scope.row.createTime) }}
              </div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="收件信息" min-width="190" align="center">
            <template #default="scope">
              <div>
                {{ scope.row.receiverName || "-" }}
                <template v-if="scope.row.receiverPhone"> · {{ displayPhone(scope.row.receiverPhone) }}</template>
              </div>
              <div class="page-text-sub order-address">{{ receiverFullAddress(scope.row) }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="发件人" min-width="110" align="center">
            <template #default="scope">
              <div class="order-sender" :title="scope.row.senderName">{{ scope.row.senderName || "-" }}</div>
              <div v-if="scope.row.senderPhone" class="page-text-sub">{{ displayPhone(scope.row.senderPhone) }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="金额(元)" width="105" align="center">
            <template #default="scope">
              <div>{{ formatAmount(scope.row.amount) }}</div>
              <div class="page-text-sub">{{ paymentMethodLabel(scope.row.paymentMethod) }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="status" :label="isMobile ? '状态' : '订单状态'" :width="isMobile ? 70 : 95" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)">{{ statusLabel(scope.row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="下单时间" width="175" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.createTime || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" :width="isMobile ? 92 : 150" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button type="primary" link size="small" @click="openDetail(scope.row as OrderRecord)">详情</el-button>
                <el-button v-if="!isMobile" type="info" link size="small" @click="goCargo(scope.row as OrderRecord)">货物</el-button>
                <el-dropdown
                  v-if="hasRowMoreActions(scope.row as OrderRecord) || isMobile"
                  trigger="click"
                  @command="(cmd: string) => handleRowCommand(cmd, scope.row as OrderRecord)"
                >
                  <el-button type="info" link size="small">更多</el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item v-if="isMobile" command="cargo">货物</el-dropdown-item>
                      <el-dropdown-item
                        v-if="canShare(scope.row as OrderRecord)"
                        command="share"
                        v-hasPerm="'share:link:create'"
                      >
                        分享链接
                      </el-dropdown-item>
                      <el-dropdown-item
                        v-if="canPay(scope.row as OrderRecord)"
                        command="pay"
                        :disabled="payingId === scope.row.id"
                      >
                        支付
                      </el-dropdown-item>
                      <el-dropdown-item
                        v-if="canRefund(scope.row as OrderRecord)"
                        command="refund"
                        v-hasPerm="'order:refund'"
                      >
                        发起退款申请
                      </el-dropdown-item>
                      <el-dropdown-item v-if="canReprice(scope.row.status)" command="reprice">改价</el-dropdown-item>
                      <el-dropdown-item
                        v-if="canCancel(scope.row.status)"
                        command="cancel"
                        divided
                        :disabled="cancellingId === scope.row.id"
                      >
                        取消订单
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无订单" :image-size="60" />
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

    <!-- 运单分享链接（《79》卡 H-5）：客户来电问进度时生成只读链接发给对方 -->
    <ShareLinkDialog v-model="shareVisible" :order-id="shareOrderId" />

    <!-- 订单详情 -->
    <el-drawer v-model="detailVisible" title="订单详情" size="min(980px, 94%)">
      <div v-loading="detailLoading" class="order-detail">
        <el-result v-if="detailError" icon="error" title="详情加载失败" sub-title="请检查网络后重试">
          <template #extra>
            <el-button type="primary" @click="reloadDetail">重新加载</el-button>
          </template>
        </el-result>
        <template v-else-if="detail">
          <!-- 订单进度：12 级状态机时间轴（T-044） -->
          <div class="order-detail__block">
            <div class="order-detail__title">订单进度</div>
            <el-timeline class="order-timeline">
              <el-timeline-item
                v-for="node in statusTimeline"
                :key="node.code"
                :type="node.type"
                :hollow="node.hollow"
                :timestamp="node.time"
                placement="top"
              >
                {{ node.label }}
              </el-timeline-item>
            </el-timeline>
          </div>

          <!-- 全链路轨迹：业务节点 + 停留点 + GPS（《112》§3.2 管理端 full；数据源见 OrderTrackPanel） -->
          <div class="order-detail__block">
            <div class="order-detail__title">全链路轨迹</div>
            <OrderTrackPanel v-if="detail.id" :order-id="detail.id" />
          </div>

          <el-descriptions title="基本信息" :column="2" border>
            <el-descriptions-item label="订单号" :span="2">
              {{ detail.id }}
              <CopyButton :text="detail.id" class="order-detail__copy" />
            </el-descriptions-item>
            <el-descriptions-item label="订单类型">{{ orderTypeLabel(detail.orderType) }}</el-descriptions-item>
            <el-descriptions-item label="取件类型">{{ pickupTypeLabel(detail.pickupType) }}</el-descriptions-item>
            <el-descriptions-item label="订单状态">
              <el-tag :type="statusTagType(detail.status)">{{ statusLabel(detail.status) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="下单时间">{{ detail.createTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="付款方式">{{ paymentMethodLabel(detail.paymentMethod) }}</el-descriptions-item>
            <el-descriptions-item label="投递方式">{{ deliveryModeLabel(detail.deliveryMode) }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.deliveryMode === OrderDeliveryMode.PICKUP_POINT_SELF_PICK" label="自提点">{{ detail.pickupOrgId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="付款状态">{{ paymentStatusLabel(detail.paymentStatus) }}</el-descriptions-item>
            <el-descriptions-item label="金额(元)">{{ formatAmount(detail.amount) }}</el-descriptions-item>
            <el-descriptions-item label="距离(公里)">{{ formatNumber(detail.distance) }}</el-descriptions-item>
            <!-- FEAT-024：超区单在详情显式标记，复核入口在下方附加费明细面板（撤销超区费） -->
            <el-descriptions-item v-if="detail.outArea === 1" label="服务范围">
              <el-tag type="warning" size="small" effect="plain">超出服务范围</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="预计到达">{{ detail.estimatedArrivalTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="客户ID">
              <template v-if="detail.memberId">
                {{ detail.memberId }}
                <CopyButton :text="detail.memberId" class="order-detail__copy" />
              </template>
              <template v-else>-</template>
            </el-descriptions-item>
            <template v-if="detail.status === OrderStatus.CANCELLED">
              <el-descriptions-item label="取消时间" :span="2">{{ detail.cancelTime || "-" }}</el-descriptions-item>
              <el-descriptions-item label="取消原因" :span="2">{{ detail.cancelReason || "-" }}</el-descriptions-item>
            </template>
          </el-descriptions>

          <div class="order-detail__block">
            <div class="order-detail__title">货物信息</div>
            <CargoPanel
              v-if="detail.id"
              :order-id="detail.id"
              :editable="cargoEditable"
              @change="reloadDetail"
            />
          </div>

          <div class="order-detail__block">
            <OrderFeePanel :order-id="detail.id" />
          </div>

          <div class="order-detail__block">
            <OrderFreightSharePanel :order-id="detail.id" />
          </div>

          <el-descriptions title="收件信息" :column="2" border class="order-detail__block">
            <el-descriptions-item label="收件人">{{ detail.receiverName || "-" }}</el-descriptions-item>
            <el-descriptions-item label="电话">{{ displayPhone(detail.receiverPhone) }}</el-descriptions-item>
            <el-descriptions-item label="所在地区" :span="2">{{ receiverArea }}</el-descriptions-item>
            <el-descriptions-item label="详细地址" :span="2">{{ (detail.receiverAddress || "-") }}</el-descriptions-item>
          </el-descriptions>

          <el-descriptions title="发件信息" :column="2" border class="order-detail__block">
            <el-descriptions-item label="发件人">{{ detail.senderName || "-" }}</el-descriptions-item>
            <el-descriptions-item label="电话">{{ displayPhone(detail.senderPhone) }}</el-descriptions-item>
            <el-descriptions-item label="所在地区" :span="2">{{ senderArea }}</el-descriptions-item>
            <el-descriptions-item label="详细地址" :span="2">{{ (detail.senderAddress || "-") }}</el-descriptions-item>
          </el-descriptions>

          <!-- 收寄验视留痕（PI-05，《118》P0）：揽收环节由快递员开箱验视写入，管理端只读回显 -->
          <el-descriptions title="收寄验视" :column="2" border class="order-detail__block">
            <template v-if="detail.inspected === 1">
              <el-descriptions-item label="验视结论">
                <el-tag :type="inspectResultTagType(detail.inspectResult)">
                  {{ inspectResultLabel(detail.inspectResult) }}
                </el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="验视时间">{{ detail.inspectTime || "-" }}</el-descriptions-item>
              <el-descriptions-item label="验视人">{{ detail.inspectByName || detail.inspectBy || "-" }}</el-descriptions-item>
              <el-descriptions-item label="验视实重">
                {{ detail.actualWeight != null ? `${formatNumber(detail.actualWeight)} kg` : "-" }}
              </el-descriptions-item>
              <el-descriptions-item label="内件品名" :span="2">
                <span class="order-detail__longtext">{{ detail.innerGoods || "-" }}</span>
              </el-descriptions-item>
            </template>
            <el-descriptions-item v-else label="验视状态" :span="2">
              <span class="order-detail__muted">未验视（历史订单或揽收时未做开箱验视）</span>
            </el-descriptions-item>
          </el-descriptions>

          <div class="order-detail__block">
            <div class="order-detail__title">取派件任务</div>
            <template v-if="pickupDispatchBlocks.length">
              <div v-for="item in pickupDispatchBlocks" :key="item.title" class="order-detail__task-block">
                <div class="order-detail__subtitle">{{ item.title }}</div>
                <el-descriptions :column="2" border>
                  <el-descriptions-item label="任务编号">
                    {{ item.task.id }}
                    <CopyButton :text="item.task.id" class="order-detail__copy" />
                  </el-descriptions-item>
                  <el-descriptions-item label="任务状态">{{ taskStatusLabel(item.task.status) }}</el-descriptions-item>
                  <el-descriptions-item label="所属网点">{{ item.task.agency?.name || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="快递员">{{ item.task.courier?.name || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="快递员电话">{{ displayPhone(item.task.courier?.mobile) }}</el-descriptions-item>
                  <el-descriptions-item label="分配状态">{{ assignedStatusLabel(item.task.assignedStatus) }}</el-descriptions-item>
                  <el-descriptions-item label="预计开始">{{ item.task.estimatedStartTime || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="实际开始">{{ item.task.actualStartTime || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="预计完成">{{ item.task.estimatedEndTime || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="实际完成">{{ item.task.actualEndTime || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="备注" :span="2">{{ item.task.mark || "-" }}</el-descriptions-item>
                  <!-- 签收凭证（B2，仅派件任务且已签收/拒收后展示，避免整排空占位） -->
                  <template v-if="item.task.taskType === 2 && (item.task.signStatus === 1 || item.task.signStatus === 2 || item.task.signStatus === 3 || item.task.signStatus === 4)">
                    <el-descriptions-item label="签收情况">{{ signStatusLabel(item.task.signStatus) }}</el-descriptions-item>
                    <el-descriptions-item label="签收时间">{{ item.task.confirmTime || "-" }}</el-descriptions-item>
                    <el-descriptions-item label="签收备注" :span="2">{{ item.task.signRemark || "-" }}</el-descriptions-item>
                    <el-descriptions-item label="现场照片" :span="2">
                      <template v-if="item.task.signPictures?.length">
                        <el-image
                          v-for="(url, i) in item.task.signPictures"
                          :key="i"
                          :src="url"
                          fit="cover"
                          :preview-src-list="item.task.signPictures"
                          :initial-index="i"
                          preview-teleported
                          class="pod-thumb"
                        />
                      </template>
                      <span v-else>-</span>
                    </el-descriptions-item>
                    <el-descriptions-item label="客户签名" :span="2">
                      <el-image
                        v-if="item.task.signSignature"
                        :src="item.task.signSignature"
                        fit="contain"
                        :preview-src-list="[item.task.signSignature]"
                        preview-teleported
                        class="pod-sign"
                      />
                      <span v-else>-</span>
                    </el-descriptions-item>
                  </template>
                </el-descriptions>
              </div>
            </template>
            <el-empty v-else description="暂无取派件任务" :image-size="56" />
          </div>

          <el-descriptions
            v-if="detail.transportOrder"
            title="运单信息"
            :column="2"
            border
            class="order-detail__block"
          >
            <el-descriptions-item label="运单号" :span="2">
              {{ detail.transportOrder.id }}
              <CopyButton :text="detail.transportOrder.id" class="order-detail__copy" />
            </el-descriptions-item>
            <el-descriptions-item label="运单状态">{{ transportStatusLabel(detail.transportOrder.status) }}</el-descriptions-item>
            <el-descriptions-item label="调度状态">{{ schedulingStatusLabel(detail.transportOrder.schedulingStatus) }}</el-descriptions-item>
            <el-descriptions-item label="创建时间" :span="2">{{ detail.transportOrder.createTime || "-" }}</el-descriptions-item>
          </el-descriptions>
          <el-empty v-else description="暂无运单信息" :image-size="56" class="order-detail__block" />
        </template>
      </div>
      <template #footer>
        <div class="dialog-footer">
          <el-button
            v-if="detail && canPay(detail)"
            v-hasPerm="['order:pay']"
            type="success"
            :loading="payingId === detail.id"
            @click="handlePay(detail)"
          >
            支付确认
          </el-button>
          <el-button
            v-if="detail && canRefund(detail)"
            v-hasPerm="'order:refund'"
            type="danger"
            @click="openRefund(detail)"
          >
            发起退款申请
          </el-button>
          <el-button
            v-if="detail && canReprice(detail.status)"
            v-hasPerm="['order:reprice']"
            type="warning"
            @click="openReprice(detail)"
          >
            改价
          </el-button>
          <el-button
            v-if="detail && canCancel(detail.status)"
            v-hasPerm="'order:cancel'"
            type="danger"
            :loading="cancellingId === detail.id"
            @click="handleCancel(detail)"
          >
            取消订单
          </el-button>
          <el-button @click="detailVisible = false">关闭</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 改价（服务端重算运费 + FR-75 决策留痕） -->
    <el-dialog v-model="repriceVisible" title="订单改价" width="480px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        title="按订单地址与货物明细由服务端重算运费（百度测距 + Drools 计价），金额以重算结果为准"
        class="mb-4"
      />
      <el-form :model="repriceForm" label-width="90px" @submit.prevent>
        <el-form-item label="订单号">
          <el-input :model-value="repriceTarget?.id" disabled />
        </el-form-item>
        <el-form-item label="当前金额">
          <el-input :model-value="repriceTarget?.amount != null ? `¥${repriceTarget.amount}` : '-'" disabled />
        </el-form-item>
        <el-form-item label="改价理由" required>
          <el-select v-model="repriceForm.reasonEnum" placeholder="请选择改价理由" class="w-full">
            <el-option label="成本修正" value="COST_CORRECTION" />
            <el-option label="报价错误" value="QUOTATION_ERROR" />
            <el-option label="客户优惠" value="CUSTOMER_DISCOUNT" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="repriceVisible = false">取消</el-button>
        <el-button type="primary" :loading="repricing" @click="handleReprice">确认重算</el-button>
      </template>
    </el-dialog>

    <!-- 新建订单（B 端录单，复用客户端 Drools 试算契约） -->
    <el-dialog v-model="createVisible" title="新建订单" width="720px" :close-on-click-modal="false" @closed="resetCreateForm">
      <div class="order-create__scan">
        <span class="order-create__scan-label">扫码带出</span>
        <el-input
          ref="scanCodeInputRef"
          v-model="scanCodeInput"
          data-scan-input="true"
          placeholder="扫面单条码，或输入订单号 / 手机号后回车"
          clearable
          class="order-create__scan-input"
          @keyup.enter="handleScanInputSubmit"
        />
        <el-button :loading="scanLookupLoading" @click="handleScanInputSubmit">带出</el-button>
        <el-button :loading="ocrLoading" @click="openOcrFilePicker">拍照识别面单</el-button>
        <input
          ref="ocrFileInputRef"
          type="file"
          accept="image/*"
          class="order-create__ocr-file"
          @change="handleOcrFileChange"
        />
      </div>
      <div v-if="ocrResult" class="order-create__ocr-result">
        <el-alert
          type="info"
          show-icon
          :closable="false"
          :title="`OCR 识别完成（命中 ${ocrResult.matchedFields} 项），已预填表单，请核对后提交`"
        >
          <template #default>
            <div class="order-create__ocr-detail">识别原文：{{ ocrResult.rawText || "（无）" }}</div>
          </template>
        </el-alert>
      </div>
      <div v-if="scanCandidateOptions.length > 0" class="order-create__scan-candidates">
        <span class="order-create__scan-tip">找到 {{ scanCandidateOptions.length }} 条历史地址，请选择带出：</span>
        <el-select
          v-model="selectedScanCandidateKey"
          placeholder="选择历史地址"
          filterable
          class="order-create__candidate-select"
          @change="applyScanCandidate"
        >
          <el-option
            v-for="item in scanCandidateOptions"
            :key="item.key"
            :label="item.label"
            :value="item.key"
          />
        </el-select>
      </div>
      <el-form ref="createFormRef" :model="createForm" label-width="90px" @submit.prevent>
        <div class="order-detail__title order-create__section-title">
          <span>发件人</span>
          <el-select
            v-model="selectedSenderAddressKey"
            placeholder="常用发件地址"
            clearable
            filterable
            class="order-create__address-select"
            @change="applySenderAddress"
          >
            <el-option
              v-for="item in senderAddressOptions"
              :key="item.key"
              :label="item.label"
              :value="item.key"
            />
          </el-select>
        </div>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="发件人" required>
              <el-input v-model="createForm.senderName" placeholder="姓名" maxlength="20" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="电话" required>
              <el-input v-model="createForm.senderPhone" placeholder="手机号" maxlength="20" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="所在地区" required>
              <el-cascader
                v-model="senderAreaPath"
                :props="areaCascaderProps"
                placeholder="省 / 市 / 区县 / 乡镇 / 村"
                class="w-full"
              />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="详细地址" required>
              <el-input v-model="createForm.senderAddress" placeholder="街道门牌（用于地图算距与计费，请填真实地址）" />
            </el-form-item>
          </el-col>
        </el-row>

        <div class="order-detail__title order-create__section-title">
          <span>收件人</span>
          <el-select
            v-model="selectedReceiverAddressKey"
            placeholder="常用收件地址"
            clearable
            filterable
            class="order-create__address-select"
            @change="applyReceiverAddress"
          >
            <el-option
              v-for="item in receiverAddressOptions"
              :key="item.key"
              :label="item.label"
              :value="item.key"
            />
          </el-select>
        </div>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="收件人" required>
              <el-input v-model="createForm.receiverName" placeholder="姓名" maxlength="20" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="电话" required>
              <el-input v-model="createForm.receiverPhone" placeholder="手机号" maxlength="20" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="所在地区" required>
              <el-cascader
                v-model="receiverAreaPath"
                :props="areaCascaderProps"
                placeholder="省 / 市 / 区县 / 乡镇 / 村"
                class="w-full"
              />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="详细地址" required>
              <el-input v-model="createForm.receiverAddress" placeholder="街道门牌（用于地图算距与计费，请填真实地址）" />
            </el-form-item>
          </el-col>
        </el-row>

        <div class="order-detail__title">货物信息</div>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="货物类型" required>
              <el-select v-model="createForm.orderCargoDto.goodsTypeId" placeholder="请选择" class="w-full">
                <el-option
                  v-for="g in goodsTypeOptions"
                  :key="g.id"
                  :value="g.id"
                  :label="g.name"
                />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="货物名称">
              <el-input v-model="createForm.orderCargoDto.name" placeholder="选填" maxlength="50" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="件数" required>
              <el-input-number v-model="createForm.orderCargoDto.quantity" :min="1" :max="9999" class="w-full" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="单件重量" required>
              <el-input-number
                v-model="createForm.orderCargoDto.weight"
                :min="0.01"
                :precision="2"
                :step="1"
                class="w-full"
                @change="recalcTotalWeight"
              />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="单件体积">
              <el-input-number v-model="createForm.orderCargoDto.volume" :min="0" :precision="2" :step="0.1" class="w-full" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="取件方式" required>
              <el-radio-group v-model="createForm.pickupType">
                <el-radio :value="2">上门取件</el-radio>
                <el-radio :value="1">网点自寄</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="付款方式" required>
              <el-radio-group v-model="createForm.paymentMethod">
                <el-radio :value="1">预结</el-radio>
                <el-radio :value="2">到付</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
        </el-row>

        <!-- 村级末端（VLG-01）：投递方式默认送上门；选自提点自取需先在基础数据建自提点档案（VLG-02） -->
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="投递方式" required>
              <el-radio-group v-model="createForm.deliveryMode">
                <el-radio
                  v-for="item in DELIVERY_MODE_OPTIONS"
                  :key="item.value"
                  :value="item.value"
                >
                  {{ item.label }}
                </el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item v-if="createForm.deliveryMode === OrderDeliveryMode.PICKUP_POINT_SELF_PICK" label="自提点" required>
              <el-select
                v-model="createForm.pickupOrgId"
                filterable
                clearable
                placeholder="请选择收件村下的自提点"
                class="w-full"
              >
                <el-option
                  v-for="o in pickupPointOptions"
                  :key="o.id"
                  :value="String(o.id)"
                  :label="o.name"
                />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <!-- 承运商：决定电子面单走哪个快递渠道；留空用默认渠道，填了需与服务端 routing 配置的键一致 -->
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="承运商">
              <el-select
                v-model="createForm.carrierCode"
                filterable
                allow-create
                default-first-option
                clearable
                placeholder="留空=默认渠道；如 SF / YTO"
                class="w-full"
              >
                <el-option
                  v-for="c in CARRIER_OPTIONS"
                  :key="c.value"
                  :value="c.value"
                  :label="c.label"
                />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-alert v-if="createPriceHint" :title="createPriceHint" :type="createPriceType" show-icon :closable="false" class="order-create__price" />
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <span v-if="createAmount" class="order-create__amount">运费：¥{{ createAmount }}</span>
          <el-button :loading="estimating" @click="handleEstimate">试算运费</el-button>
          <el-button type="primary" :loading="creating" @click="handleCreateSubmit">提交订单</el-button>
        </div>
      </template>
    </el-dialog>

    <OrderImportDialog v-model="importVisible" @import-success="handleSearch" />

    <!-- 发起退款申请（PAY-03 两级审批登记态，提交走 /api/manager/pay-refund/submit） -->
    <RefundSubmitDialog v-model="refundVisible" :order="refundOrder" @submitted="handleRefundSubmitted" />
  </div>
</template>

<script setup lang="ts">
import { ref, computed, nextTick, onBeforeUnmount, onMounted, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import type { CascaderProps } from "element-plus";
import OrderAPI from "@/api/order";
import {
  OrderStatus,
  type OrderRecord,
  type OrderDetail,
  type OrderPageQuery,
  type PickupDispatchTask,
  type OrderCreateParams,
  type OrderCargo,
  type AreaSimple,
} from "@/api/order";
import AreaAPI, { type Area } from "@/api/area";
import OrgAPI, { type OrgNode } from "@/api/org";
import CommonSimpleAPI, { type GoodsTypeSimple } from "@/api/common-simple";
import CargoPanel from "./components/CargoPanel.vue";
import OrderTrackPanel from "./components/OrderTrackPanel.vue";
import OrderFeePanel from "./components/OrderFeePanel.vue";
import OrderFreightSharePanel from "./components/OrderFreightSharePanel.vue";
import ShareLinkDialog from "./components/ShareLinkDialog.vue";
import OrderImportDialog from "./components/OrderImportDialog.vue";
import RefundSubmitDialog from "./components/RefundSubmitDialog.vue";
import { useIsMobile } from "@/layouts/composables/useLayoutDevice";
import { TransportOrderStatus, SchedulingStatus } from "@/api/transport-order";
import {
  OrderType,
  ORDER_TYPE_LABELS,
  OrderPaymentMethod,
  ORDER_PAYMENT_METHOD_LABELS,
  OrderPaymentStatus,
  ORDER_PAYMENT_STATUS_LABELS,
  OrderPickupType,
  ORDER_PICKUP_TYPE_LABELS,
  OrderDeliveryMode,
  ORDER_DELIVERY_MODE_LABELS,
} from "@/enums";
import { formatNumber, formatAmount, formatShortTime } from "@/utils/format";
import { overlayDict } from "@/utils/dict-overlay";
import { ScanGunMonitor, normalizeScanCode } from "@/utils/scan-gun";
import { registerScanHandler } from "@/utils/scan-bus";
import { recognizeWaybill, disposeOcrWorker, type WaybillOcrResult } from "@/utils/waybill-ocr";
import { displayPhone } from "@/utils/phone-display";

/** 查询筛选项：订单类型 / 付款方式（文案与表格标签共用枚举出口，禁止另写） */
const ORDER_TYPE_OPTIONS = [
  { value: OrderType.INCITY, label: ORDER_TYPE_LABELS[OrderType.INCITY] },
  { value: OrderType.OUTCITY, label: ORDER_TYPE_LABELS[OrderType.OUTCITY] },
];
const PAYMENT_METHOD_OPTIONS = [
  { value: OrderPaymentMethod.PRE_PAY, label: ORDER_PAYMENT_METHOD_LABELS[OrderPaymentMethod.PRE_PAY] },
  { value: OrderPaymentMethod.END_PAY, label: ORDER_PAYMENT_METHOD_LABELS[OrderPaymentMethod.END_PAY] },
];
/** 投递方式选项（《07》§2.5；下单可选，默认送上门） */
const DELIVERY_MODE_OPTIONS = [
  { value: OrderDeliveryMode.DOOR_DELIVERY, label: ORDER_DELIVERY_MODE_LABELS[OrderDeliveryMode.DOOR_DELIVERY] },
  { value: OrderDeliveryMode.PICKUP_POINT_SELF_PICK, label: ORDER_DELIVERY_MODE_LABELS[OrderDeliveryMode.PICKUP_POINT_SELF_PICK] },
];

/** 自提点候选（VLG-03）：组织树中 org_type=5，按收件村过滤；树只在首屏拉一次 */
const orgTree = ref<OrgNode[]>([]);
const pickupPointOptions = computed(() => {
  const villageId = receiverAreaPath.value[4];
  if (villageId == null) return [];
  return orgTree.value.filter(
    (o) => o.orgType === 5 && o.villageId != null && String(o.villageId) === String(villageId)
  );
});

async function loadOrgTree() {
  if (orgTree.value.length > 0) return;
  try {
    orgTree.value = (await OrgAPI.getTree()) ?? [];
  } catch {
    orgTree.value = [];
  }
}

/** 订单状态选项（搜索下拉 + 标签）；中文名可被后台字典 order_status 覆盖 */
const ORDER_STATUS_OPTIONS_BASE: { value: OrderStatus; label: string; type: TagType }[] = [
  { value: OrderStatus.PENDING_PICKUP, label: "待取件", type: "warning" },
  { value: OrderStatus.PICKED_UP, label: "已取件", type: "primary" },
  { value: OrderStatus.SELF_SHIPPED, label: "网点自寄", type: "primary" },
  { value: OrderStatus.INBOUND, label: "网点入库", type: "primary" },
  { value: OrderStatus.PENDING_LOADING, label: "待装车", type: "warning" },
  { value: OrderStatus.TRANSPORTING, label: "运输中", type: "primary" },
  { value: OrderStatus.OUTBOUND, label: "网点出库", type: "primary" },
  { value: OrderStatus.PENDING_DELIVERY, label: "待派送", type: "warning" },
  { value: OrderStatus.DELIVERING, label: "派送中", type: "primary" },
  { value: OrderStatus.SIGNED, label: "已签收", type: "success" },
  { value: OrderStatus.REJECTED, label: "拒收", type: "danger" },
  { value: OrderStatus.CANCELLED, label: "已取消", type: "info" },
];

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 字典 order_status 覆盖中文名与配色，未配置时用本地默认 */
const ORDER_STATUS_OPTIONS = computed(() => overlayDict("order_status", ORDER_STATUS_OPTIONS_BASE));

const statusLabel = (status?: number) =>
  ORDER_STATUS_OPTIONS.value.find((item) => item.value === status)?.label ?? "未知";
const statusTagType = (status?: number): TagType =>
  ORDER_STATUS_OPTIONS.value.find((item) => item.value === status)?.type ?? "info";

/** 收寄验视结论（PI-05）：1=通过 2=拒收 3=需开箱复核，中文名可被后台字典 inspect_result 覆盖 */
const INSPECT_RESULT_OPTIONS_BASE: { value: number; label: string; type: TagType }[] = [
  { value: 1, label: "通过", type: "success" },
  { value: 2, label: "拒收", type: "danger" },
  { value: 3, label: "需开箱复核", type: "warning" },
];
const INSPECT_RESULT_OPTIONS = computed(() => overlayDict("inspect_result", INSPECT_RESULT_OPTIONS_BASE));
const inspectResultLabel = (result?: number) =>
  INSPECT_RESULT_OPTIONS.value.find((item) => item.value === result)?.label ?? "-";
const inspectResultTagType = (result?: number): TagType =>
  INSPECT_RESULT_OPTIONS.value.find((item) => item.value === result)?.type ?? "info";

const orderTypeLabel = (type?: number) => (type != null ? ORDER_TYPE_LABELS[type as OrderType] : undefined) ?? "-";

/** 演示数据判定：XXL-Job 造数任务写入的订单，单号统一带 DEMO 前缀，前台据此打标，便于与真实订单区分 */
const isDemoOrder = (row: Record<string, any>) => String(row?.orderNo ?? "").startsWith("DEMO");
const pickupTypeLabel = (type?: number) =>
  (type != null ? ORDER_PICKUP_TYPE_LABELS[type as OrderPickupType] : undefined) ?? "-";
const paymentMethodLabel = (type?: number) =>
  (type != null ? ORDER_PAYMENT_METHOD_LABELS[type as OrderPaymentMethod] : undefined) ?? "-";
const deliveryModeLabel = (type?: number) =>
  (type != null ? ORDER_DELIVERY_MODE_LABELS[type as OrderDeliveryMode] : undefined) ?? "送上门";
const paymentStatusLabel = (type?: number) =>
  (type != null ? ORDER_PAYMENT_STATUS_LABELS[type as OrderPaymentStatus] : undefined) ?? "-";
const transportStatusLabel = (type?: number) =>
  (
    {
      [TransportOrderStatus.CREATED]: "新建",
      [TransportOrderStatus.LOADED]: "已装车",
      [TransportOrderStatus.ARRIVED]: "到达",
      [TransportOrderStatus.AT_TERMINAL]: "到达终端网点",
      [TransportOrderStatus.RECEIVED]: "已签收",
      [TransportOrderStatus.REJECTED]: "拒收",
    } as Record<number, string>
  )[type ?? -1] ?? "-";
const schedulingStatusLabel = (type?: number) =>
  (
    {
      [SchedulingStatus.PENDING]: "待调度",
      [SchedulingStatus.NO_LINE]: "未匹配到线路",
      [SchedulingStatus.SCHEDULED]: "已调度",
    } as Record<number, string>
  )[type ?? -1] ?? "-";

/** 查询与列表状态 */
const loading = ref(false);
const loadError = ref(false);
const list = ref<OrderRecord[]>([]);
const total = ref(0);
const query = ref<OrderPageQuery>({ page: 1, pageSize: 10 });

/** 查询区发件/收件地区级联路径（下标 3=乡镇、4=村；与创建区的 path 分开存） */
const senderQueryAreaPath = ref<number[]>([]);
const receiverQueryAreaPath = ref<number[]>([]);

/** 仪表盘日期下钻：/order?date=2026-10-12，自动转为当天 00:00:00 ~ 23:59:59 时间范围 */
const route = useRoute();
const isMobile = useIsMobile();
const drillDate = ref<string>("");
if (typeof route.query.date === "string" && route.query.date) {
  const day = route.query.date.trim();
  if (/^\d{4}-\d{2}-\d{2}$/.test(day)) {
    drillDate.value = day;
    query.value.startTime = `${day} 00:00:00`;
    query.value.endTime = `${day} 23:59:59`;
  }
}

/** 移除日期下钻条件并刷新 */
function clearDrillDate() {
  drillDate.value = "";
  delete query.value.startTime;
  delete query.value.endTime;
  handleSearch();
}

/** 组装请求体：剔除空字符串/空值，仅提交有效过滤条件 */
function buildPayload(): OrderPageQuery {
  const { page, pageSize, ...filters } = query.value;
  const payload: OrderPageQuery = { page, pageSize };
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== "" && value !== null && value !== undefined) {
      (payload as unknown as Record<string, unknown>)[key] = value;
    }
  });
  return payload;
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await OrderAPI.page(buildPayload());
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
  } catch {
    // 加载失败由拦截器统一提示；清空旧数据并置错误态
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

/** 查询区地区级联路径 → 查询 id（第 4/5 级为乡镇/村；未选到则不限） */
function applyQueryAreaPath() {
  const sender = senderQueryAreaPath.value;
  const receiver = receiverQueryAreaPath.value;
  query.value.senderTownId = sender[3] != null ? String(sender[3]) : undefined;
  query.value.senderVillageId = sender[4] != null ? String(sender[4]) : undefined;
  query.value.receiverTownId = receiver[3] != null ? String(receiver[3]) : undefined;
  query.value.receiverVillageId = receiver[4] != null ? String(receiver[4]) : undefined;
}

function handleSearch() {
  applyQueryAreaPath();
  query.value.page = 1;
  loadList();
}

/** 切换每页条数后必须回第 1 页，否则高页码会请求空页 */
function handleSizeChange() {
  query.value.page = 1;
  loadList();
}

function handleReset() {
  senderQueryAreaPath.value = [];
  receiverQueryAreaPath.value = [];
  query.value = { page: 1, pageSize: 10 };
  loadList();
}

/** 非终态订单（1~9）可取消；10已签收/11拒收/12已取消 不显示取消入口 */
const canCancel = (status?: number) => typeof status === "number" && status >= 1 && status <= 9;

/** 取消订单：必填原因（≤200字）；在途单（6~9）提示运单/干线需人工处理；后端 warnings 非空时弹窗列示 */
async function handleCancel(row: OrderRecord) {
  const inTransit = typeof row.status === "number" && row.status >= 6 && row.status <= 9;
  let reason: string;
  try {
    const { value } = await ElMessageBox.prompt(
      inTransit
        ? "该订单处于在途环节，取消后关联运单及干线运输任务不会自动联动，需人工核实处理。请填写取消原因："
        : "取消后未完成的取件/派件任务将一并取消。请填写取消原因：",
      `取消订单 ${row.id}`,
      {
        confirmButtonText: "确认取消",
        cancelButtonText: "再想想",
        type: inTransit ? "warning" : undefined,
        inputType: "textarea",
        inputPlaceholder: "请输入取消原因（必填，不超过200字）",
        inputValidator: (val: string) => {
          const text = (val ?? "").trim();
          if (!text) return "取消原因不能为空";
          if (text.length > 200) return "取消原因不能超过200字";
          return true;
        },
      }
    );
    reason = value.trim();
  } catch {
    // 用户点「再想想」或关闭弹窗，放弃取消
    return;
  }

  // 行级防重复提交；后端校验失败（状态不合法/重复取消等）由请求拦截器统一弹错
  cancellingId.value = row.id;
  try {
    const res = await OrderAPI.cancel(row.id, reason);
    loadList();
    // 若详情抽屉正展示该单，同步刷新取消时间/原因
    if (detailVisible.value && detail.value?.id === row.id) {
      openDetail(row);
    }

    const warnings = res?.warnings ?? [];
    if (warnings.length > 0) {
      // 用户关闭提示弹窗时 Element Plus 会 reject，吞掉避免未处理的 Promise rejection
      void ElMessageBox.alert(warnings.map((item) => `· ${item}`).join("\n"), "订单已取消，以下事项需人工处理", {
        type: "warning",
        confirmButtonText: "知道了",
        customStyle: { whiteSpace: "pre-line" },
      }).catch(() => {});
    } else {
      ElMessage.success("订单已取消");
    }
  } catch {
    // 失败已由拦截器统一提示，不刷新列表（按钮 loading 由 finally 解除）
  } finally {
    cancellingId.value = undefined;
  }
}

/** 取消中订单 id：列表行与抽屉底部按钮共用防重 */
const cancellingId = ref<string>();

// ===== 支付确认 / 退款 / 改价 =====
/** 未付（paymentStatus=1）且非终态（1~9）可发起支付确认 */
const canPay = (row: OrderRecord) => row.paymentStatus === 1 && canCancel(row.status);
/** 已付（paymentStatus=2）且未取消（12）可退款；能否退成功由后端按支付单状态判定 */
const canRefund = (row: OrderRecord) => row.paymentStatus === 2 && row.status !== 12;
/** 非终态订单（1~9）可改价 */
const canReprice = (status?: number) => canCancel(status);
/** 除已取消（12）外都可生成只读分享链接：已签收的运单客户也要能给收货人看时效 */
const canShare = (status?: number) => status !== 12;

/** 列表行是否还有收进「更多」的操作：都没有时不渲染下拉，免得出现空菜单 */
const hasRowMoreActions = (row: OrderRecord) =>
  canShare(row.status) || canPay(row) || canRefund(row) || canReprice(row.status) || canCancel(row.status);

/** 「更多」下拉分发：保持与原来按钮一致的调用路径 */
async function handleRowCommand(command: string, row: OrderRecord) {
  if (command === "cargo") goCargo(row);
  else if (command === "share") openShare(row);
  else if (command === "pay") await handlePay(row);
  else if (command === "refund") openRefund(row);
  else if (command === "reprice") openReprice(row);
  else if (command === "cancel") await handleCancel(row);
}

/** 分享链接弹窗状态（《79》卡 H-5） */
const shareVisible = ref(false);
const shareOrderId = ref<string>();

function openShare(row: OrderRecord) {
  shareOrderId.value = row.id;
  shareVisible.value = true;
}

const payingId = ref<string>();

/** 支付确认：状态流转+支付时间落库 */
async function handlePay(row: OrderRecord) {
  try {
    await ElMessageBox.confirm(
      `确认订单 ${row.id} 已收到款项 ¥${row.amount ?? "-"}？确认后订单状态与支付时间将落库。`,
      "支付确认",
      { confirmButtonText: "确认已收款", cancelButtonText: "取消", type: "warning" }
    );
  } catch {
    return;
  }
  payingId.value = row.id;
  try {
    await OrderAPI.pay(row.id);
    ElMessage.success("支付确认成功");
    loadList();
    if (detailVisible.value && detail.value?.id === row.id) {
      openDetail(row);
    }
  } catch {
    // 失败已由拦截器统一提示
  } finally {
    payingId.value = undefined;
  }
}

const refundVisible = ref(false);
const refundOrder = ref<OrderRecord>();

/**
 * 发起退款申请（PAY-03）：登记态两级审批，真实支付通道挂起期不直接退款。
 * 只对已付且未取消的单显示；金额上限、在途校验、冲正前置均由后端判定。
 */
function openRefund(row: OrderRecord) {
  refundOrder.value = row;
  refundVisible.value = true;
}

/** 提交成功后刷新列表与详情，保证支付状态/退款台账一致 */
async function handleRefundSubmitted() {
  await loadList();
  const current = detail.value;
  if (detailVisible.value && current && refundOrder.value && current.id === refundOrder.value.id) {
    await openDetail(current);
  }
}

const repriceVisible = ref(false);
const repricing = ref(false);
const repriceTarget = ref<OrderRecord>();
const repriceForm = ref<{ reasonEnum?: string }>({});

function openReprice(row: OrderRecord) {
  repriceTarget.value = row;
  repriceForm.value = {};
  repriceVisible.value = true;
}

/** 改价提交：服务端按地址+货物重算，返回新金额并留痕 */
async function handleReprice() {
  if (!repriceForm.value.reasonEnum) {
    ElMessage.warning("请选择改价理由");
    return;
  }
  repricing.value = true;
  try {
    const res = await OrderAPI.reprice(repriceTarget.value!.id, repriceForm.value.reasonEnum);
    repriceVisible.value = false;
    loadList();
    if (detailVisible.value && detail.value?.id === repriceTarget.value?.id) {
      openDetail(repriceTarget.value!);
    }
    ElMessage.success(`改价成功，重算后金额 ¥${res?.amount ?? "?"}`);
  } catch {
    // 失败已由拦截器统一提示（含决策理由校验/运费重算失败）
  } finally {
    repricing.value = false;
  }
}

// ===== 批量导入（FEAT-002） =====
const importVisible = ref(false);

function openImport() {
  importVisible.value = true;
}

// ===== 新建订单（B 端录单） =====
const createVisible = ref(false);
const creating = ref(false);
const estimating = ref(false);
const createAmount = ref("");
const createPriceHint = ref("");
const createPriceType = ref<"info" | "warning" | "success">("info");
const goodsTypeOptions = ref<GoodsTypeSimple[]>([]);
const senderAreaPath = ref<number[]>([]);
const receiverAreaPath = ref<number[]>([]);

const emptyCargo = (): OrderCargo => ({
  goodsTypeId: "",
  quantity: 1,
  weight: 1,
  totalWeight: 1,
});

const createForm = ref<OrderCreateParams>({
  pickupType: 2,
  paymentMethod: 1,
  deliveryMode: OrderDeliveryMode.DOOR_DELIVERY,
  pickupOrgId: "",
  carrierCode: "",
  senderName: "",
  senderPhone: "",
  senderAddress: "",
  receiverName: "",
  receiverPhone: "",
  receiverAddress: "",
  orderCargoDto: emptyCargo(),
});

/** 常见快递承运商编码（只做输入提示，实际路由以服务端 xinfei.courier.routing 为准；不在表里可直接输入） */
const CARRIER_OPTIONS = [
  { value: "SF", label: "SF 顺丰速运" },
  { value: "YTO", label: "YTO 圆通速递" },
  { value: "ZTO", label: "ZTO 中通快递" },
  { value: "STO", label: "STO 申通快递" },
  { value: "YD", label: "YD 韵达速递" },
  { value: "JTSD", label: "JTSD 极兔速递" },
];

/** 省/市/县三级懒加载（国标区划，全局共享） */
const areaCascaderProps: CascaderProps = {
  lazy: true,
  lazyLoad: async (node, resolve) => {
    try {
      const children: Area[] = await AreaAPI.children(node.level === 0 ? undefined : Number(node.value));
      // 末级到第 5 层（4=乡村）；只选到区县时允许直接确认，乡镇/村为可选项
      resolve(children.map((a) => ({ value: a.id, label: a.name, leaf: node.level >= 4 })));
    } catch {
      resolve([]);
    }
  },
};

/** 切换投递方式时清掉已选自提点，避免送上门带脏值 */
watch(
  () => createForm.value.deliveryMode,
  (mode) => {
    if (mode !== OrderDeliveryMode.PICKUP_POINT_SELF_PICK) {
      createForm.value.pickupOrgId = "";
    }
  }
);

// ===== 扫码枪带出历史客户 / 常用地址（一期，零新增后端接口） =====
type AddressSide = "sender" | "receiver";

interface AddressCandidate {
  key: string;
  label: string;
  side: AddressSide;
  name: string;
  phone: string;
  areaPath: number[];
  address: string;
}

const scanCodeInputRef = ref<{ focus?: () => void; input?: HTMLInputElement } | null>(null);
const scanCodeInput = ref("");
const scanLookupLoading = ref(false);
const scanCandidateOptions = ref<AddressCandidate[]>([]);
const selectedScanCandidateKey = ref("");
const senderAddressOptions = ref<AddressCandidate[]>([]);
const receiverAddressOptions = ref<AddressCandidate[]>([]);
const selectedSenderAddressKey = ref("");
const selectedReceiverAddressKey = ref("");

function scanInputElement(): HTMLElement | null {
  return scanCodeInputRef.value?.input ?? null;
}

/** 从订单记录组装五级地区路径（省 / 市 / 区县 / 乡镇 / 村） */
function areaPathOf(record: OrderRecord, side: AddressSide): number[] {
  const items: (AreaSimple | undefined)[] =
    side === "sender"
      ? [
          record.senderProvince,
          record.senderCity,
          record.senderCounty,
          record.senderTown,
          record.senderVillage,
        ]
      : [
          record.receiverProvince,
          record.receiverCity,
          record.receiverCounty,
          record.receiverTown,
          record.receiverVillage,
        ];
  return items
    .filter((item): item is AreaSimple => !!item && item.id != null && item.id !== "")
    .map((item) => Number(item.id));
}

function candidateOf(record: OrderRecord, side: AddressSide): AddressCandidate | null {
  const name = side === "sender" ? record.senderName : record.receiverName;
  const phone = side === "sender" ? record.senderPhone : record.receiverPhone;
  const address = side === "sender" ? record.senderAddress : record.receiverAddress;
  const areaPath = areaPathOf(record, side);
  if (!name || !phone || !address || areaPath.length < 3) return null;
  const key = `${side}|${name}|${phone}|${areaPath.join("/")}|${address}`;
  return {
    key,
    label: `${name} · ${phone} · ${address}`,
    side,
    name,
    phone,
    areaPath,
    address,
  };
}

function collectCandidates(records: OrderRecord[], side: AddressSide): AddressCandidate[] {
  const map = new Map<string, AddressCandidate>();
  for (const record of records) {
    const candidate = candidateOf(record, side);
    if (candidate && !map.has(candidate.key)) map.set(candidate.key, candidate);
  }
  return Array.from(map.values());
}

/** 最近历史订单填充发件 / 收件常用地址下拉 */
async function loadRecentAddressOptions() {
  try {
    const page = await OrderAPI.page({ page: 1, pageSize: 20 });
    const records = page?.items ?? [];
    senderAddressOptions.value = collectCandidates(records, "sender");
    receiverAddressOptions.value = collectCandidates(records, "receiver");
  } catch {
    senderAddressOptions.value = [];
    receiverAddressOptions.value = [];
  }
}

/** 已有值冲突先弹确认，绝不静默覆盖 */
async function confirmOverwrite(existingValues: string[], sourceLabel: string): Promise<boolean> {
  if (existingValues.length === 0) return true;
  try {
    await ElMessageBox.confirm(
      `当前已填写：${Array.from(new Set(existingValues)).join("、")}，是否用${sourceLabel}覆盖？`,
      "确认带出信息",
      { type: "warning" }
    );
    return true;
  } catch {
    return false;
  }
}

/** 应用带出：已有值冲突先弹确认，绝不静默覆盖；带出后清空旧运费试算 */
async function applyAddressCandidates(candidates: (AddressCandidate | null)[]) {
  const valid = candidates.filter((item): item is AddressCandidate => !!item);
  if (valid.length === 0) {
    ElMessage.warning("历史订单信息不完整，请手动录入");
    return;
  }
  const existingValues: string[] = [];
  for (const item of valid) {
    if (item.side === "sender") {
      if (createForm.value.senderName) existingValues.push("发件人");
      if (createForm.value.senderPhone) existingValues.push("发件人电话");
      if (senderAreaPath.value.length > 0) existingValues.push("发件地区");
      if (createForm.value.senderAddress) existingValues.push("发件详细地址");
    } else {
      if (createForm.value.receiverName) existingValues.push("收件人");
      if (createForm.value.receiverPhone) existingValues.push("收件人电话");
      if (receiverAreaPath.value.length > 0) existingValues.push("收件地区");
      if (createForm.value.receiverAddress) existingValues.push("收件详细地址");
    }
  }
  if (!(await confirmOverwrite(existingValues, "历史信息"))) return;
  for (const item of valid) {
    if (item.side === "sender") {
      createForm.value.senderName = item.name;
      createForm.value.senderPhone = item.phone;
      createForm.value.senderAddress = item.address;
      senderAreaPath.value = [...item.areaPath];
    } else {
      createForm.value.receiverName = item.name;
      createForm.value.receiverPhone = item.phone;
      createForm.value.receiverAddress = item.address;
      receiverAreaPath.value = [...item.areaPath];
    }
  }
  createAmount.value = "";
  createPriceHint.value = "";
  ElMessage.success("已带出历史客户信息");
}

/** 扫码 / 输订单号或手机号 → 复用 OrderAPI.page 查历史订单 */
async function resolveScanCode(raw: string) {
  const code = normalizeScanCode(raw);
  if (!code) {
    ElMessage.warning("请输入订单号或手机号");
    return;
  }
  if (scanLookupLoading.value) {
    ElMessage.info("正在带出上一票，请稍候");
    return;
  }
  scanLookupLoading.value = true;
  scanCandidateOptions.value = [];
  selectedScanCandidateKey.value = "";
  try {
    let records: OrderRecord[] = [];
    let side: AddressSide | null = null;
    if (/^1\d{10}$/.test(code)) {
      const byReceiver = await OrderAPI.page({ receiverPhone: code, page: 1, pageSize: 20 });
      records = byReceiver?.items ?? [];
      side = "receiver";
      if (records.length === 0) {
        const bySender = await OrderAPI.page({ senderPhone: code, page: 1, pageSize: 20 });
        records = bySender?.items ?? [];
        side = "sender";
      }
    } else {
      const byId = await OrderAPI.page({ id: code, page: 1, pageSize: 1 });
      records = byId?.items ?? [];
    }
    if (records.length === 0) {
      ElMessage.warning("未找到历史订单，请手动录入");
      return;
    }
    if (side) {
      const candidates = collectCandidates(records, side);
      if (candidates.length === 0) {
        ElMessage.warning("历史订单信息不完整，请手动录入");
        return;
      }
      if (candidates.length === 1) {
        await applyAddressCandidates(candidates);
      } else {
        scanCandidateOptions.value = candidates;
        ElMessage.info(`找到 ${candidates.length} 条历史地址，请选择要带出的一条`);
      }
      return;
    }
    // 订单号精确命中：一次带出该单的发件人与收件人
    const sender = candidateOf(records[0], "sender");
    const receiver = candidateOf(records[0], "receiver");
    await applyAddressCandidates([sender, receiver]);
  } catch {
    // 请求失败已由拦截器统一提示
  } finally {
    scanLookupLoading.value = false;
  }
}

// 仅复用 submit() 做归一化与重复抑制；键盘监听统一由 App.vue 全局实例承担，避免双触发（S7）
const scanGun = new ScanGunMonitor({
  getScanInput: scanInputElement,
  onScan: (code) => {
    scanCodeInput.value = code;
    void resolveScanCode(code);
    scanCodeInput.value = "";
  },
  onDuplicate: () => ElMessage.warning("已扫过，不重复录入"),
  onInvalid: () => ElMessage.warning("无法识别的条码内容，请扫面单主条码或输入订单号 / 手机号"),
});

// 建单弹窗打开时接管全局扫码，返回 true 表示已处理，不再走订单定位默认行为
const unregisterScanHandler = registerScanHandler((code) => {
  if (!createVisible.value) return false;
  scanGun.submit(code);
  return true;
});

function handleScanInputSubmit() {
  if (!normalizeScanCode(scanCodeInput.value)) return;
  scanGun.submit(scanCodeInput.value);
  scanCodeInput.value = "";
  scanCodeInputRef.value?.focus?.();
}

function applyScanCandidate(key: string) {
  const candidate = scanCandidateOptions.value.find((item) => item.key === key);
  if (candidate) void applyAddressCandidates([candidate]);
  scanCandidateOptions.value = [];
  selectedScanCandidateKey.value = "";
}

function applySenderAddress(key: string) {
  const candidate = senderAddressOptions.value.find((item) => item.key === key);
  if (candidate) void applyAddressCandidates([candidate]);
}

function applyReceiverAddress(key: string) {
  const candidate = receiverAddressOptions.value.find((item) => item.key === key);
  if (candidate) void applyAddressCandidates([candidate]);
}

// ===== 面单拍照识别（本地 OCR，结果仅预填，人工核对后提交） =====
const ocrLoading = ref(false);
const ocrResult = ref<WaybillOcrResult | null>(null);
const ocrFileInputRef = ref<HTMLInputElement | null>(null);

function openOcrFilePicker() {
  ocrFileInputRef.value?.click();
}

async function handleOcrFileChange(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;
  if (!file.type.startsWith("image/")) {
    ElMessage.warning("请选择面单图片文件");
    return;
  }
  ocrLoading.value = true;
  try {
    const result = await recognizeWaybill(file);
    ocrResult.value = result;
    const existingValues: string[] = [];
    if (result.senderName && createForm.value.senderName) existingValues.push("发件人");
    if (result.senderPhone && createForm.value.senderPhone) existingValues.push("发件人电话");
    if (result.senderAddress && createForm.value.senderAddress) existingValues.push("发件详细地址");
    if (result.receiverName && createForm.value.receiverName) existingValues.push("收件人");
    if (result.receiverPhone && createForm.value.receiverPhone) existingValues.push("收件人电话");
    if (result.receiverAddress && createForm.value.receiverAddress) existingValues.push("收件详细地址");
    if (!(await confirmOverwrite(existingValues, "OCR 识别结果"))) return;
    if (result.senderName) createForm.value.senderName = result.senderName;
    if (result.senderPhone) createForm.value.senderPhone = result.senderPhone;
    if (result.senderAddress) createForm.value.senderAddress = result.senderAddress;
    if (result.receiverName) createForm.value.receiverName = result.receiverName;
    if (result.receiverPhone) createForm.value.receiverPhone = result.receiverPhone;
    if (result.receiverAddress) createForm.value.receiverAddress = result.receiverAddress;
    if (result.orderNo) scanCodeInput.value = result.orderNo;
    createAmount.value = "";
    createPriceHint.value = "";
    if (result.matchedFields > 0) {
      ElMessage.success(`OCR 命中 ${result.matchedFields} 项，请核对后提交；所在地区需手动选择`);
    } else {
      ElMessage.warning("未识别出有效字段，请手动录入或核对图片质量");
    }
  } catch {
    ElMessage.error("面单识别失败，请检查本地 OCR 资源后重试，或手动录入");
  } finally {
    ocrLoading.value = false;
  }
}
// ===== 面单拍照识别 end =====

watch(createVisible, async (visible) => {
  if (!visible) return;
  await nextTick();
  scanCodeInputRef.value?.focus?.();
});
// ===== 扫码枪带出 end =====

function openCreate() {
  createVisible.value = true;
  createPriceHint.value = "";
  createAmount.value = "";
  scanCodeInput.value = "";
  scanCandidateOptions.value = [];
  selectedScanCandidateKey.value = "";
  ocrResult.value = null;
  void loadRecentAddressOptions();
  void loadOrgTree();
  if (goodsTypeOptions.value.length === 0) {
    CommonSimpleAPI.goodsTypeOptions()
      .then((list) => {
        goodsTypeOptions.value = list ?? [];
      })
      .catch(() => {
        // 静默降级为空选项；错误由请求拦截器统一提示，避免同一失败弹两条消息
        goodsTypeOptions.value = [];
      });
  }
}

function resetCreateForm() {
  createForm.value = {
    pickupType: 2,
    paymentMethod: 1,
    deliveryMode: OrderDeliveryMode.DOOR_DELIVERY,
    pickupOrgId: "",
    carrierCode: "",
    senderName: "",
    senderPhone: "",
    senderAddress: "",
    receiverName: "",
    receiverPhone: "",
    receiverAddress: "",
    orderCargoDto: emptyCargo(),
  };
  senderAreaPath.value = [];
  receiverAreaPath.value = [];
  createAmount.value = "";
  createPriceHint.value = "";
  scanCodeInput.value = "";
  scanCandidateOptions.value = [];
  selectedScanCandidateKey.value = "";
  selectedSenderAddressKey.value = "";
  selectedReceiverAddressKey.value = "";
  ocrResult.value = null;
}

function recalcTotalWeight() {
  const q = createForm.value.orderCargoDto.quantity ?? 0;
  const w = createForm.value.orderCargoDto.weight ?? 0;
  createForm.value.orderCargoDto.totalWeight = Number((q * w).toFixed(2));
}

/** 组装请求体（区划 id 从级联取，金额/状态由服务端回填） */
function buildCreatePayload(): OrderCreateParams | null {
  recalcTotalWeight();
  const f = createForm.value;
  const missing: string[] = [];
  if (!f.senderName) missing.push("发件人");
  if (!f.senderPhone) missing.push("发件人电话");
  if (senderAreaPath.value.length < 3) missing.push("发件地区");
  if (!f.senderAddress) missing.push("发件详细地址");
  if (!f.receiverName) missing.push("收件人");
  if (!f.receiverPhone) missing.push("收件人电话");
  if (receiverAreaPath.value.length < 3) missing.push("收件地区");
  if (!f.receiverAddress) missing.push("收件详细地址");
  if (!f.orderCargoDto.goodsTypeId) missing.push("货物类型");
  if (!f.orderCargoDto.totalWeight || f.orderCargoDto.totalWeight <= 0) missing.push("货物重量");
  const selfPick = (f.deliveryMode ?? OrderDeliveryMode.DOOR_DELIVERY) === OrderDeliveryMode.PICKUP_POINT_SELF_PICK;
  if (selfPick && !f.pickupOrgId) missing.push("自提点");
  if (missing.length > 0) {
    ElMessage.warning(`请填写：${missing.join("、")}`);
    return null;
  }
  return {
    pickupType: f.pickupType,
    paymentMethod: f.paymentMethod,
    deliveryMode: f.deliveryMode ?? OrderDeliveryMode.DOOR_DELIVERY,
    // 自提点仅自取方式下传，送上门不下传（避免脏值）
    pickupOrgId: selfPick ? f.pickupOrgId : undefined,
    senderProvinceId: String(senderAreaPath.value[0]),
    senderCityId: String(senderAreaPath.value[1]),
    senderCountyId: String(senderAreaPath.value[2]),
    // 乡镇 / 村可空：只选到区县时不下传，避免把 undefined 写进订单
    senderTownId: senderAreaPath.value[3] != null ? String(senderAreaPath.value[3]) : undefined,
    senderVillageId: senderAreaPath.value[4] != null ? String(senderAreaPath.value[4]) : undefined,
    senderAddress: f.senderAddress,
    senderName: f.senderName,
    senderPhone: f.senderPhone,
    receiverProvinceId: String(receiverAreaPath.value[0]),
    receiverCityId: String(receiverAreaPath.value[1]),
    receiverCountyId: String(receiverAreaPath.value[2]),
    // 乡镇 / 村可空：只选到区县时不下传
    receiverTownId: receiverAreaPath.value[3] != null ? String(receiverAreaPath.value[3]) : undefined,
    receiverVillageId: receiverAreaPath.value[4] != null ? String(receiverAreaPath.value[4]) : undefined,
    receiverAddress: f.receiverAddress,
    receiverName: f.receiverName,
    receiverPhone: f.receiverPhone,
    // 承运商：留空走默认渠道；填了要与 xinfei.courier.routing 的键一致才会路由到对应快递
    carrierCode: f.carrierCode ? f.carrierCode : undefined,
    orderCargoDto: { ...f.orderCargoDto },
  };
}

async function handleEstimate() {
  const payload = buildCreatePayload();
  if (!payload) return;
  estimating.value = true;
  try {
    const msg = await OrderAPI.estimate(payload);
    // itxinfei-logistics-oms 契约：参数不全返回 null（响应空）、货物缺失返回空 Map、地址解析失败 amount="0"+errorMsg
    if (msg == null || typeof msg !== "object" || Object.keys(msg).length === 0) {
      createAmount.value = "";
      createPriceHint.value = "运费试算失败：请确认货物类型与重量已填写完整";
      createPriceType.value = "warning";
      return;
    }
    if (msg.errorMsg || msg.amount === "0") {
      createAmount.value = "";
      createPriceHint.value = msg.errorMsg || "无法计算运费：请检查地址是否真实有效";
      createPriceType.value = "warning";
      return;
    }
    if (msg.amount) {
      createAmount.value = msg.amount;
      createPriceHint.value = "";
      createPriceType.value = "success";
    }
  } catch {
    createAmount.value = "";
    createPriceHint.value = "运费试算请求失败，请稍后重试";
    createPriceType.value = "warning";
  } finally {
    estimating.value = false;
  }
}

async function handleCreateSubmit() {
  const payload = buildCreatePayload();
  if (!payload) return;
  creating.value = true;
  try {
    const created = await OrderAPI.create(payload);
    if (!created || !created.id) {
      ElMessage.error("订单创建失败：请核对必填信息后重试（货物明细与地址必填）");
      return;
    }
    ElMessage.success(`订单创建成功：${created.id}`);
    createVisible.value = false;
    handleSearch();
  } catch {
    // 失败（含后端业务错误）已由请求拦截器统一提示，此处不重复弹错
  } finally {
    creating.value = false;
  }
}
// ===== 新建订单 end =====

/** 详情 */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
const detail = ref<OrderDetail>();
/** 当前查看的行：详情失败时供"重新加载"复用 */
const detailRow = ref<OrderRecord>();

async function openDetail(row: OrderRecord) {
  detailRow.value = row;
  detailVisible.value = true;
  detailLoading.value = true;
  detail.value = undefined;
  detailError.value = false;
  try {
    detail.value = await OrderAPI.getDetail(row.id);
  } catch {
    // 抽屉内展示错误态与重试入口，错误 toast 由拦截器统一处理
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

function reloadDetail() {
  if (detailRow.value) {
    openDetail(detailRow.value);
  }
}

/** 跳转货物维护页（列表操作列；详情抽屉内已内联货物面板，无需跳转） */
const router = useRouter();
function goCargo(row: OrderRecord) {
  router.push({ path: "/order/cargoEdit", query: { orderId: row.id, orderNo: row.id } });
}

/** 终态订单（已签收/已拒收/已取消）货物明细只读，避免改单影响已结算运单 */
const ORDER_FINAL_STATUS: number[] = [OrderStatus.SIGNED, OrderStatus.REJECTED, OrderStatus.CANCELLED];
const cargoEditable = computed(() => {
  const status = detail.value?.status;
  return status !== undefined && !ORDER_FINAL_STATUS.includes(status);
});

const joinArea = (...areas: ({ name?: string } | undefined)[]) =>
  areas.map((area) => area?.name).filter(Boolean).join(" / ") || "-";

/** 完整收件地址 = 省市区县镇村 + 详细地址（与客户端口径一致，历史单缺村镇时为空串拼接） */
const receiverFullAddress = (row: OrderRecord) => {
  const areaText = [
    row.receiverProvince?.name,
    row.receiverCity?.name,
    row.receiverCounty?.name,
    row.receiverTown?.name,
    row.receiverVillage?.name,
  ]
    .filter(Boolean)
    .join("");
  // 省市区逐级拼接后补详细地址；内部后台按业务需要展示完整地址
  return areaText + (row.receiverAddress ?? "");
};
const receiverArea = computed(() =>
  joinArea(
    detail.value?.receiverProvince,
    detail.value?.receiverCity,
    detail.value?.receiverCounty,
    detail.value?.receiverTown,
    detail.value?.receiverVillage
  )
);
const senderArea = computed(() =>
  joinArea(
    detail.value?.senderProvince,
    detail.value?.senderCity,
    detail.value?.senderCounty,
    detail.value?.senderTown,
    detail.value?.senderVillage
  )
);

/** 取派件任务状态/分配状态文案 */
const taskStatusLabel = (status?: number) =>
  ({ 1: "待执行", 2: "进行中", 3: "待确认", 4: "已完成", 5: "已取消" } as Record<number, string>)[status ?? -1] ?? "-";
const assignedStatusLabel = (status?: number) =>
  ({ 1: "待分配", 2: "已分配", 3: "待人工分配" } as Record<number, string>)[status ?? -1] ?? "-";

/** 订单进度时间轴（T-044）：正常链路 1~10 顺序推进；11 拒收 / 12 已取消为终态分支 */
type TimelineNode = { code: OrderStatus; label: string; time: string; type: "success" | "primary" | "danger" | "info"; hollow: boolean };

const STATUS_FLOW: { code: OrderStatus; label: string }[] = [
  { code: OrderStatus.PENDING_PICKUP, label: "待取件" },
  { code: OrderStatus.PICKED_UP, label: "已取件" },
  { code: OrderStatus.SELF_SHIPPED, label: "网点自寄" },
  { code: OrderStatus.INBOUND, label: "网点入库" },
  { code: OrderStatus.PENDING_LOADING, label: "待装车" },
  { code: OrderStatus.TRANSPORTING, label: "运输中" },
  { code: OrderStatus.OUTBOUND, label: "网点出库" },
  { code: OrderStatus.PENDING_DELIVERY, label: "待派送" },
  { code: OrderStatus.DELIVERING, label: "派送中" },
  { code: OrderStatus.SIGNED, label: "已签收" },
];

/** 从订单/取派件任务/运单既有时间字段推断各节点时间（无状态流水表，尽力展示） */
const statusTimeMap = computed<Partial<Record<number, string>>>(() => {
  const d = detail.value;
  if (!d) return {};
  const map: Partial<Record<number, string>> = {};
  if (d.createTime) map[OrderStatus.PENDING_PICKUP] = d.createTime;
  if (d.taskPickup?.actualStartTime) map[OrderStatus.PICKED_UP] = d.taskPickup.actualStartTime;
  // 运单创建发生在出库发运环节，早于实际运输开始；无运输起始时间字段，暂借其锚定运输中节点（尽力推断）
  if (d.transportOrder?.createTime) map[OrderStatus.TRANSPORTING] = d.transportOrder.createTime;
  if (d.taskDispatch?.actualStartTime) map[OrderStatus.DELIVERING] = d.taskDispatch.actualStartTime;
  if (d.taskDispatch?.actualEndTime) map[OrderStatus.SIGNED] = d.taskDispatch.actualEndTime;
  return map;
});

const statusTimeline = computed<TimelineNode[]>(() => {
  const d = detail.value;
  if (!d) return [];
  const cur = d.status;
  const terminal = cur === OrderStatus.REJECTED || cur === OrderStatus.CANCELLED;

  // 2 已取件（上门取件链）与 3 网点自寄（自寄链）是互斥入口，按取件方式只保留实际链路，避免两节点同时点亮
  const flow = STATUS_FLOW.filter(({ code }) => {
    if (code === OrderStatus.PICKED_UP) return d.pickupType !== OrderPickupType.NO_PICKUP;
    if (code === OrderStatus.SELF_SHIPPED) return d.pickupType !== OrderPickupType.PICKUP;
    return true;
  });
  const timeMap = statusTimeMap.value;

  // 链路中断位置：非终态 = 当前状态节点；终态(11/12)不在正常链内，
  // 以最后一个有真实时间戳的锚点为界——无状态流水表，不能按状态码大小比较，
  // 否则待取件阶段就取消的单会把"已签收"也标绿
  let breakIndex = -1;
  if (!terminal) {
    breakIndex = flow.findIndex(({ code }) => code === cur);
  } else {
    flow.forEach(({ code }, index) => {
      if (timeMap[code]) breakIndex = index;
    });
  }

  const nodes: TimelineNode[] = flow.map(({ code, label }, index) => {
    const time = timeMap[code] ?? "";
    if (index < breakIndex) {
      // 已越过节点：即使无时间字段，链路顺序也保证其已发生
      return { code, label, time, type: "success", hollow: false };
    }
    if (index === breakIndex) {
      // 非终态：当前节点主色进行中；终态：最后真实发生的节点绿色收尾
      return { code, label, time, type: terminal ? "success" : "primary", hollow: false };
    }
    // 中断点之后：未发生，全部置灰空心
    return { code, label, time, type: "info", hollow: true };
  });

  if (terminal && typeof cur === "number") {
    nodes.push({
      code: cur,
      label: ORDER_STATUS_OPTIONS.value.find((item) => item.value === cur)?.label ?? "未知",
      // 取消节点时间取服务端落库的 cancelTime；拒收暂无对应时间字段
      time: cur === OrderStatus.CANCELLED ? (d.cancelTime ?? "") : "",
      type: "danger",
      hollow: false,
    });
  }
  return nodes;
});

/** 签收状态（work 口径）：1已签收 2拒收 3已入自提点 4部分签收 */
function signStatusLabel(s?: number) {
  if (s === 1) return "已签收";
  if (s === 2) return "拒收";
  if (s === 3) return "已入自提点";
  if (s === 4) return "部分签收";
  return "-";
}

/** 详情中的取件/派件任务块 */
const pickupDispatchBlocks = computed(() => {
  const blocks: { title: string; task: PickupDispatchTask }[] = [];
  if (detail.value?.taskPickup) {
    blocks.push({ title: "取件任务", task: detail.value.taskPickup });
  }
  if (detail.value?.taskDispatch) {
    blocks.push({ title: "派件任务", task: detail.value.taskDispatch });
  }
  return blocks;
});

onMounted(() => {
  loadList();
});

onBeforeUnmount(() => {
  unregisterScanHandler();
  void disposeOcrWorker();
});
</script>

<style lang="scss" scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* 订单类型：同城是主业务量，用主色文字点出；城际保持常规文字色，避免整列彩色标签堆叠 */
.is-incity {
  color: var(--el-color-primary);
}

/* 演示数据标记：XXL-Job 造数订单与真实订单在列表里可区分 */
.order-demo-tag {
  padding: 0 var(--space-1);
  margin-left: var(--space-1);
  font-size: var(--el-font-size-extra-small);
  color: var(--el-color-warning);
  border: 1px solid var(--el-color-warning-light-5);
  border-radius: var(--el-border-radius-small);
}

/* 收件地址占一行，超出省略，避免撑高行高 */
.order-address {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 发件人公司名长短不一，单行省略，避免把行高撑到三行 */
.order-sender {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 订单详情抽屉：容器作为 loading 遮罩的定位上下文；各描述区块之间留白；自定义区块标题与 el-descriptions 默认标题视觉对齐 */
.order-detail {
  position: relative;
  min-height: 100%;
}

.order-detail__block {
  margin-top: var(--space-4);
}

/* 收寄验视内件品名可能较长：允许换行，不把描述表格撑出抽屉 */
.order-detail__longtext {
  display: inline-block;
  max-width: 100%;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}

.order-detail__muted {
  color: var(--el-text-color-secondary);
}

.order-detail__title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

/* 签收凭证缩略图 */
.pod-thumb {
  width: 56px;
  height: 56px;
  margin: 0 var(--space-2) var(--space-2) 0;
  cursor: pointer;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-xs);
}
.pod-sign {
  width: 160px;
  height: 80px;
  cursor: pointer;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-xs);
}

/* 复制按钮贴在编号/ID 文本之后，去除按钮自身的高度与左右内边距 */
.order-detail__copy {
  height: auto;
  padding: 0;
  margin-left: var(--space-1);
}

/* 取件 / 派件两个任务子块 */
.order-detail__task-block {
  margin-top: var(--space-3);

  &:first-child {
    margin-top: 0;
  }
}

.order-detail__subtitle {
  margin: 0 0 var(--space-2);
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

/* 订单进度时间轴：收紧节点纵向间距，与描述区块视觉密度一致 */
.order-timeline {
  padding-left: var(--space-1);

  :deep(.el-timeline-item) {
    padding-bottom: var(--space-2);
  }

  :deep(.el-timeline-item__content) {
    font-size: var(--font-body);
  }
}

/* 新建订单弹窗：运费金额强调展示，与 footer 按钮同行 */
.order-create__amount {
  margin-right: auto;
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}

.order-create__price {
  margin-bottom: var(--space-3);
}

/* 新建订单：扫码枪带出区与常用地址下拉 */
.order-create__scan {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  margin-bottom: var(--space-3);
}

.order-create__scan-label {
  flex: none;
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.order-create__scan-input {
  flex: 1 1 0;
  min-width: 0;
}

.order-create__scan-candidates {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  margin-bottom: var(--space-3);
}

.order-create__scan-tip {
  flex: none;
  font-size: var(--font-aux);
  color: var(--text-caption);
}

.order-create__candidate-select {
  flex: 1 1 0;
  min-width: 0;
}

.order-create__section-title {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  justify-content: space-between;
}

.order-create__address-select {
  width: 260px;
  max-width: 50%;
}

.order-create__ocr-file {
  display: none;
}

.order-create__ocr-result {
  margin-bottom: var(--space-3);
}

.order-create__ocr-detail {
  font-size: var(--font-aux);
  color: var(--text-caption);
  word-break: break-all;
}
</style>

