<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <el-form class="page-search" :model="query" inline @submit.prevent>
        <el-form-item label="编码" prop="code">
          <el-input v-model="query.code" placeholder="承运商编码" clearable class="field-w160" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="名称" prop="name">
          <el-input v-model="query.name" placeholder="承运商名称（模糊）" clearable class="field-w180" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-select v-model="query.status" placeholder="全部" clearable class="field-w120">
            <el-option v-for="(label, value) in CARRIER_STATUS_LABELS" :key="value" :value="value" :label="label" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="page-toolbar">
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'base:carrier:save'" type="primary" @click="openForm()">新增承运商</el-button>
          <el-button v-hasPerm="'base:carrier:capacity'" @click="capacityVisible = true">运力池查询</el-button>
          <el-button v-hasPerm="'base:carrier:bid'" @click="openBidDrawer">线路竞价</el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <!-- 名称+编码、联系人+电话各并一列，操作列去掉 fixed，1280 下不再横向滚动 -->
          <el-table-column label="承运商" min-width="132" show-overflow-tooltip align="center">
            <template #default="scope">
              <div>{{ scope.row.name }}</div>
              <div class="page-text-sub">{{ scope.row.code }}</div>
              <!-- 手机端精简列：联系人、结算方式、创建时间并入主列副标题；桌面端不渲染 -->
              <div v-if="isMobile" class="page-text-sub">{{ scope.row.contactName || "-" }}<template v-if="scope.row.contactPhone"> · {{ scope.row.contactPhone }}</template></div>
              <div v-if="isMobile" class="page-text-sub">{{ SETTLE_TYPE_LABELS[scope.row.settleType] ?? scope.row.settleType }} · {{ formatShortTime(scope.row.createTime) }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="联系人" min-width="110" align="center">
            <template #default="scope">
              <div>{{ scope.row.contactName || "-" }}</div>
              <div v-if="scope.row.contactPhone" class="page-text-sub">{{ scope.row.contactPhone }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="licenseNo" label="许可证号" min-width="108" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.licenseNo || "-" }}</template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="有效期至" width="104" align="center">
            <template #default="scope">
              <span
                class="page-cell-nowrap"
                :class="{ 'license-expiring': isExpiring(scope.row as CarrierRecord) }"
              >
                {{ scope.row.licenseExpiry ?? "-" }}
              </span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="合同到期日" width="100" align="center">
            <template #default="scope">
              <span
                class="page-cell-nowrap"
                :class="{ 'license-expiring': isExpiringDate(scope.row.contractExpiry) }"
              >
                {{ scope.row.contractExpiry ?? "-" }}
              </span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="结算方式" width="84" align="center">
            <template #default="scope">{{ SETTLE_TYPE_LABELS[scope.row.settleType] ?? scope.row.settleType }}</template>
          </el-table-column>
          <el-table-column label="状态" :width="isMobile ? 72 : 80" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ CARRIER_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="createTime" label="创建时间" width="152" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ formatMinute(scope.row.createTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" :width="isMobile ? 92 : 120" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button
                  v-hasPerm="'base:carrier:detail'"
                  link
                  type="primary"
                  @click="openDetail(scope.row as CarrierRecord)"
                >
                  详情
                </el-button>
                <el-dropdown trigger="click" @command="(cmd: number) => handleChangeStatus(scope.row as CarrierRecord, cmd)">
                  <el-button link type="primary">更多</el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item
                        v-hasPerm="'base:carrier:save'"
                        @click="openForm(scope.row as CarrierRecord)"
                      >
                        编辑
                      </el-dropdown-item>
                      <template v-if="scope.row.status === CarrierStatus.ACTIVE">
                        <el-dropdown-item
                          v-hasPerm="'base:carrier:disable'"
                          :command="CarrierStatus.SUSPENDED"
                          divided
                        >
                          暂停合作
                        </el-dropdown-item>
                        <el-dropdown-item
                          v-hasPerm="'base:carrier:disable'"
                          :command="CarrierStatus.BLACKLIST"
                        >
                          拉黑
                        </el-dropdown-item>
                      </template>
                      <el-dropdown-item
                        v-else
                        v-hasPerm="'base:carrier:disable'"
                        :command="CarrierStatus.ACTIVE"
                        divided
                      >
                        恢复合作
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
            <el-empty v-else description="暂无承运商" :image-size="60" />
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

    <!-- 新增/编辑承运商弹窗（写操作居中弹窗 + append-to-body） -->
    <el-dialog v-model="formVisible" :title="form.id ? '编辑承运商' : '新增承运商'" width="560px" append-to-body>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px" @submit.prevent>
        <el-form-item label="编码" prop="code">
          <el-input v-model="form.code" placeholder="租户内唯一，如 WL-001" :disabled="!!form.id" />
        </el-form-item>
        <el-form-item label="承运商名称" prop="name">
          <el-input v-model="form.name" placeholder="主体名称" />
        </el-form-item>
        <el-form-item label="运输许可证号" prop="licenseNo">
          <el-input v-model="form.licenseNo" placeholder="道路运输许可证号" />
        </el-form-item>
        <el-form-item label="许可证有效期" prop="licenseExpiry">
          <el-date-picker v-model="form.licenseExpiry" type="date" value-format="YYYY-MM-DD" class="w-full" />
        </el-form-item>
        <el-form-item label="合同编号" prop="contractNo">
          <el-input v-model="form.contractNo" placeholder="运输服务合同编号" maxlength="64" />
        </el-form-item>
        <el-form-item label="合同到期日" prop="contractExpiry">
          <el-date-picker v-model="form.contractExpiry" type="date" value-format="YYYY-MM-DD" class="w-full" />
        </el-form-item>
        <el-form-item label="联系人" prop="contactName">
          <el-input v-model="form.contactName" />
        </el-form-item>
        <el-form-item label="联系电话" prop="contactPhone">
          <el-input v-model="form.contactPhone" />
        </el-form-item>
        <el-form-item label="结算方式" prop="settleType">
          <el-select v-model="form.settleType" class="w-full">
            <el-option v-for="(label, value) in SETTLE_TYPE_LABELS" :key="value" :value="value" :label="label" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 详情抽屉（读操作居右，含挂靠车辆/司机管理） -->
    <el-drawer v-model="detailVisible" :title="`承运商详情 · ${detail?.carrier?.name ?? ''}`" size="720px" append-to-body>
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="编码">{{ detail.carrier.code }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="statusTagType(detail.carrier.status)" effect="plain">
              {{ CARRIER_STATUS_LABELS[detail.carrier.status] ?? detail.carrier.status }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="联系人">{{ detail.carrier.contactName || "-" }}</el-descriptions-item>
          <el-descriptions-item label="联系电话">{{ detail.carrier.contactPhone }}</el-descriptions-item>
          <el-descriptions-item label="运输许可证号">{{ detail.carrier.licenseNo || "-" }}</el-descriptions-item>
          <el-descriptions-item label="许可证有效期">
            <span :class="{ 'license-expiring': isExpiring(detail.carrier) }">{{ detail.carrier.licenseExpiry ?? "-" }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="合同编号">{{ detail.carrier.contractNo || "-" }}</el-descriptions-item>
          <el-descriptions-item label="合同到期日">
            <span :class="{ 'license-expiring': isExpiringDate(detail.carrier.contractExpiry) }">
              {{ detail.carrier.contractExpiry ?? "-" }}
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="结算方式">
            {{ SETTLE_TYPE_LABELS[detail.carrier.settleType] ?? detail.carrier.settleType }}
          </el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ detail.carrier.createTime ?? "-" }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ detail.carrier.remark || "-" }}</el-descriptions-item>
        </el-descriptions>

        <div>
          <el-button
            v-if="!certRevealed"
            v-hasPerm="'base:carrier:reveal'"
            link
            type="primary"
            @click="handleRevealCert"
          >
            查看证件明文
          </el-button>
          <span v-else class="page-text-sub">证件号已显示明文</span>
        </div>

        <el-tabs v-model="activeTab" class="detail-tabs" @tab-change="handleDetailTabChange">
          <el-tab-pane label="挂靠车辆" name="trucks">
            <div class="tab-toolbar">
              <el-button
                v-hasPerm="'base:carrier:save'"
                type="primary"
                size="small"
                :disabled="detail.carrier.status === CarrierStatus.BLACKLIST"
                @click="openTruckForm()"
              >
                新增挂靠车辆
              </el-button>
            </div>
            <AppTable :data="detail.trucks" border size="small" max-height="380">
              <el-table-column prop="licensePlate" label="车牌号" width="110" align="center"/>
              <el-table-column label="车型" min-width="100" align="center">
                <template #default="scope">{{ truckTypeName(scope.row.truckTypeId) }}</template>
              </el-table-column>
              <el-table-column prop="allowableLoad" label="准载(kg)" width="100" align="center" />
              <el-table-column prop="allowableVolume" label="准载(m³)" width="100" align="center" />
              <el-table-column label="状态" width="80" align="center">
                <template #default="scope">
                  <el-tag :type="memberStatusTagType(scope.row.status)" effect="plain">
                    {{ CARRIER_MEMBER_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="80" align="center">
                <template #default="scope">
                  <el-button v-hasPerm="'base:carrier:save'" link type="primary" @click="openTruckForm(scope.row as CarrierTruckRecord)">
                    编辑
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </el-tab-pane>
          <el-tab-pane label="挂靠司机" name="drivers">
            <div class="tab-toolbar">
              <el-button
                v-hasPerm="'base:carrier:save'"
                type="primary"
                size="small"
                :disabled="detail.carrier.status === CarrierStatus.BLACKLIST"
                @click="openDriverForm()"
              >
                新增挂靠司机
              </el-button>
            </div>
            <AppTable :data="detail.drivers" border size="small" max-height="380">
              <el-table-column prop="name" label="姓名" width="110" align="center"/>
              <el-table-column prop="phone" label="联系电话" width="130" align="center">
                <template #default="scope">{{ scope.row.phone }}</template>
              </el-table-column>
              <el-table-column prop="licenseNo" label="驾驶证号" min-width="160" show-overflow-tooltip align="center"/>
              <el-table-column label="状态" width="80" align="center">
                <template #default="scope">
                  <el-tag :type="memberStatusTagType(scope.row.status)" effect="plain">
                    {{ CARRIER_MEMBER_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="80" align="center">
                <template #default="scope">
                  <el-button v-hasPerm="'base:carrier:save'" link type="primary" @click="openDriverForm(scope.row as CarrierDriverRecord)">
                    编辑
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </el-tab-pane>
          <el-tab-pane v-if="canManageContract" label="合同台账" name="contracts">
            <div class="tab-toolbar">
              <el-button
                v-hasPerm="'base:carrier:contract'"
                type="primary"
                size="small"
                @click="openContractForm()"
              >
                新增合同
              </el-button>
              <span class="page-text-sub">履行中的合同按到期日展示；新增/终止后自动回写档案合同编号与到期日</span>
            </div>
            <AppTable v-loading="contractLoading" :data="contracts" border size="small" max-height="380">
              <template #empty>
                <el-empty v-if="contractLoadError" description="加载失败">
                  <el-button type="primary" size="small" @click="loadContracts">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无合同" />
              </template>
              <el-table-column prop="contractNo" label="合同编号" min-width="112" show-overflow-tooltip align="center"/>
              <el-table-column label="合同名称" min-width="110" show-overflow-tooltip align="center">
                <template #default="scope">{{ scope.row.contractName || "-" }}</template>
              </el-table-column>
              <el-table-column label="有效期" min-width="160" align="center">
                <template #default="scope">{{ scope.row.startDate }} ~ {{ scope.row.endDate }}</template>
              </el-table-column>
              <el-table-column label="金额(元)" width="92" align="center">
                <template #default="scope">{{ formatContractAmount(scope.row.amount) }}</template>
              </el-table-column>
              <el-table-column label="状态" width="76" align="center">
                <template #default="scope">
                  <el-tag :type="contractStatusTagType(scope.row.status)" effect="plain">
                    {{ CONTRACT_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="108" align="center">
                <template #default="scope">
                  <el-button
                    v-hasPerm="'base:carrier:contract'"
                    link
                    type="primary"
                    :disabled="scope.row.status !== ContractStatus.ACTIVE"
                    @click="openContractForm(scope.row as CarrierContractRecord)"
                  >
                    编辑
                  </el-button>
                  <el-button
                    v-hasPerm="'base:carrier:contract'"
                    link
                    type="danger"
                    :disabled="scope.row.status !== ContractStatus.ACTIVE"
                    @click="handleTerminateContract(scope.row as CarrierContractRecord)"
                  >
                    终止
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </el-tab-pane>
        </el-tabs>
      </template>
    </el-drawer>

    <!-- 挂靠车辆弹窗 -->
    <el-dialog v-model="truckFormVisible" :title="truckForm.id ? '编辑挂靠车辆' : '新增挂靠车辆'" width="480px" append-to-body>
      <el-form ref="truckFormRef" :model="truckForm" :rules="truckRules" label-width="100px" @submit.prevent>
        <el-form-item label="车牌号" prop="licensePlate">
          <el-input v-model="truckForm.licensePlate" placeholder="如 冀A12345" />
        </el-form-item>
        <el-form-item label="车型" prop="truckTypeId">
          <el-select v-model="truckForm.truckTypeId" placeholder="选填" clearable class="w-full">
            <el-option v-for="t in truckTypes" :key="t.id" :value="t.id" :label="t.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="准载重量(kg)" prop="allowableLoad">
          <el-input-number v-model="truckForm.allowableLoad" :min="0" :precision="2" controls-position="right" class="w-full" />
        </el-form-item>
        <el-form-item label="准载体积(m³)" prop="allowableVolume">
          <el-input-number v-model="truckForm.allowableVolume" :min="0" :precision="2" controls-position="right" class="w-full" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-select v-model="truckForm.status" class="w-full">
            <el-option v-for="(label, value) in CARRIER_MEMBER_STATUS_LABELS" :key="value" :value="value" :label="label" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="truckFormVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSaveTruck">保存</el-button>
      </template>
    </el-dialog>

    <!-- 挂靠司机弹窗 -->
    <el-dialog v-model="driverFormVisible" :title="driverForm.id ? '编辑挂靠司机' : '新增挂靠司机'" width="480px" append-to-body>
      <el-form ref="driverFormRef" :model="driverForm" :rules="driverRules" label-width="100px" @submit.prevent>
        <el-form-item label="姓名" prop="name">
          <el-input v-model="driverForm.name" />
        </el-form-item>
        <el-form-item label="联系电话" prop="phone">
          <el-input v-model="driverForm.phone" />
        </el-form-item>
        <el-form-item label="驾驶证号" prop="licenseNo">
          <el-input v-model="driverForm.licenseNo" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-select v-model="driverForm.status" class="w-full">
            <el-option v-for="(label, value) in CARRIER_MEMBER_STATUS_LABELS" :key="value" :value="value" :label="label" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="driverFormVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSaveDriver">保存</el-button>
      </template>
    </el-dialog>

    <!-- 运力池查询抽屉（读操作居右） -->
    <el-drawer v-model="capacityVisible" title="外协运力池查询" size="560px" append-to-body>
      <el-form inline @submit.prevent>
        <el-form-item label="关键词">
          <el-input v-model="capacityQuery.keyword" placeholder="车牌/承运商名/编码" clearable class="field-w180" @keyup.enter="loadCapacity" />
        </el-form-item>
        <el-form-item label="车型">
          <el-select v-model="capacityQuery.truckTypeId" placeholder="全部" clearable class="field-w130">
            <el-option v-for="t in truckTypes" :key="t.id" :value="t.id" :label="t.name" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="capacityLoading" @click="loadCapacity">查询</el-button>
        </el-form-item>
      </el-form>
      <AppTable v-loading="capacityLoading" :data="capacityList" border size="small">
        <el-table-column prop="licensePlate" label="车牌号" width="110" align="center"/>
        <el-table-column prop="carrierName" label="所属承运商" min-width="140" show-overflow-tooltip align="center"/>
        <el-table-column label="车型" min-width="90" align="center">
          <template #default="scope">{{ truckTypeName(scope.row.truckTypeId) }}</template>
        </el-table-column>
        <el-table-column prop="allowableLoad" label="准载(kg)" width="95" align="center" />
        <el-table-column prop="allowableVolume" label="准载(m³)" width="95" align="center" />
        <template #empty>
          <div class="carrier-capacity-empty">
            <template v-if="capacityError">
              <span>运力池加载失败，请检查网络后重试</span>
              <el-button link type="primary" @click="loadCapacity">重试</el-button>
            </template>
            <span v-else>暂无符合条件的运力数据</span>
          </div>
        </template>
      </AppTable>
    </el-drawer>

    <!-- 线路竞价抽屉（CAP-01 ④：报价台账 + 比价择优 + 中标） -->
    <el-drawer v-model="bidVisible" title="承运商线路竞价" size="960px" append-to-body>
      <el-form class="bid-search" :model="bidQuery" inline @submit.prevent>
        <el-form-item label="线路">
          <el-select v-model="bidQuery.lineId" placeholder="全部" clearable filterable class="field-w180">
            <el-option v-for="l in bidLineOptions" :key="l.id" :value="l.id" :label="l.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="承运商">
          <el-select v-model="bidQuery.carrierId" placeholder="全部" clearable filterable class="field-w160">
            <el-option v-for="c in bidCarrierOptions" :key="c.id" :value="c.id" :label="c.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="bidQuery.status" placeholder="全部" clearable class="field-w100">
            <el-option v-for="(label, value) in BID_STATUS_LABELS" :key="value" :value="value" :label="label" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleBidSearch">查询</el-button>
          <el-button @click="handleBidReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="page-toolbar">
        <div class="page-toolbar__right">
          <el-button type="primary" size="small" @click="openBidForm()">新增报价</el-button>
          <el-button size="small" :loading="bidCompareLoading" @click="handleBidCompare">比价择优</el-button>
        </div>
      </div>

      <!-- 比价结果：先选线路与计价单位，第 1 名为推荐 -->
      <div v-if="bidCompareVisible" class="bid-compare-panel">
        <div class="bid-compare-head">
          <span class="bid-compare-title">比价结果（报价升序 → 时效升序 → 近一月准时率降序）</span>
          <el-select v-model="bidCompareUnit" size="small" class="bid-compare-unit" @change="loadBidCompare">
            <el-option v-for="(label, value) in BID_PRICE_UNIT_LABELS" :key="value" :value="Number(value)" :label="label" />
          </el-select>
          <el-input-number
            v-model="bidCompareMaxHours"
            :min="1"
            :max="720"
            size="small"
            controls-position="right"
            class="bid-compare-hours"
            @change="loadBidCompare"
          />
          <span class="page-text-sub">时效上限(小时)，留空不限</span>
        </div>
        <div class="bid-compare-awarded">
          <template v-if="bidCompareAwarded">
            <span>当前中标：</span>
            <strong>{{ bidCompareAwarded.carrierName }}</strong>
            <span>{{ formatBidMoney(bidCompareAwarded.price) }} {{ bidCompareUnitName }}</span>
            <span class="page-text-sub">
              时效 {{ bidCompareAwarded.estimatedHours }} 小时，有效期至 {{ bidCompareAwarded.validTo || "不限" }}
            </span>
          </template>
          <span v-else class="page-text-sub">当前中标：暂无</span>
        </div>
        <AppTable v-loading="bidCompareLoading" :data="bidCompareList" border size="small" max-height="260">
          <el-table-column prop="rank" label="排名" width="56" align="center" />
          <el-table-column prop="carrierName" label="承运商" min-width="120" show-overflow-tooltip align="center" />
          <el-table-column :label="`报价(${bidCompareUnitName})`" width="118" align="center">
            <template #default="scope">{{ formatBidMoney(scope.row.price) }}</template>
          </el-table-column>
          <el-table-column label="时效(小时)" width="86" align="center">
            <template #default="scope">{{ scope.row.estimatedHours ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="近一月准时率" width="104" align="center">
            <template #default="scope">{{ formatBidRate(scope.row.onTimeRate) }}</template>
          </el-table-column>
          <el-table-column label="建议" width="86" align="center">
            <template #default="scope">
              <el-tag v-if="scope.row.recommended" type="success" effect="plain">推荐</el-tag>
              <el-tag v-else-if="scope.row.awarded === 1" type="warning" effect="plain">已中标</el-tag>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="76" align="center">
            <template #default="scope">
              <el-button
                v-if="scope.row.awarded !== 1"
                link
                type="primary"
                @click="handleBidAward({ id: scope.row.bidId, carrierName: scope.row.carrierName, priceUnit: scope.row.priceUnit, priceUnitName: scope.row.priceUnitName })"
              >
                中标
              </el-button>
              <span v-else class="page-text-sub">已中标</span>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty :description="bidCompareEmptyText" :image-size="50" />
          </template>
        </AppTable>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="bidLoading" :data="bidList" class="page-table" border size="small">
          <el-table-column prop="lineName" label="线路" min-width="120" show-overflow-tooltip align="center" />
          <el-table-column prop="carrierName" label="承运商" min-width="110" show-overflow-tooltip align="center" />
          <el-table-column label="报价" width="118" align="center">
            <template #default="scope">{{ formatBidPrice(scope.row as CarrierBidRecord) }}</template>
          </el-table-column>
          <el-table-column label="时效(小时)" width="86" align="center">
            <template #default="scope">{{ scope.row.estimatedHours ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="有效期" min-width="170" align="center">
            <template #default="scope">{{ formatBidValidity(scope.row as CarrierBidRecord) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="86" align="center">
            <template #default="scope">
              <el-tag v-if="scope.row.awarded === 1" type="success" effect="plain">已中标</el-tag>
              <el-tag v-else :type="scope.row.status === BidStatus.ENABLED ? 'primary' : 'info'" effect="plain">
                {{ BID_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button link type="primary" @click="openBidForm(scope.row as CarrierBidRecord)">编辑</el-button>
                <el-button
                  v-if="scope.row.status === BidStatus.ENABLED"
                  link
                  type="primary"
                  @click="handleBidStatus(scope.row as CarrierBidRecord, BidStatus.DISABLED)"
                >
                  停用
                </el-button>
                <el-button
                  v-else
                  link
                  type="primary"
                  @click="handleBidStatus(scope.row as CarrierBidRecord, BidStatus.ENABLED)"
                >
                  启用
                </el-button>
                <el-button
                  v-if="scope.row.awarded !== 1 && scope.row.status === BidStatus.ENABLED"
                  link
                  type="primary"
                  @click="handleBidAward(scope.row as CarrierBidRecord)"
                >
                  中标
                </el-button>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="bidLoadError" description="加载失败">
              <el-button type="primary" @click="loadBidList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无报价" :image-size="60" />
          </template>
        </AppTable>
      </div>

      <div class="page-pagination">
        <el-pagination
          v-model:current-page="bidQuery.page"
          v-model:page-size="bidQuery.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="bidTotal"
          background
          small
          layout="total, sizes, prev, pager, next"
          @size-change="handleBidSizeChange"
          @current-change="loadBidList"
        />
      </div>
    </el-drawer>

    <!-- 报价新增/编辑弹窗 -->
    <el-dialog v-model="bidFormVisible" :title="bidForm.id ? '编辑报价' : '新增报价'" width="520px" append-to-body>
      <el-form ref="bidFormRef" :model="bidForm" :rules="bidRules" label-width="110px" @submit.prevent>
        <el-form-item label="线路" prop="lineId">
          <el-select
            v-model="bidForm.lineId"
            placeholder="请选择线路"
            filterable
            class="w-full"
            :disabled="!!bidForm.id"
          >
            <el-option v-for="l in bidLineOptions" :key="l.id" :value="l.id" :label="l.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="承运商" prop="carrierId">
          <el-select
            v-model="bidForm.carrierId"
            placeholder="请选择承运商"
            filterable
            class="w-full"
            :disabled="!!bidForm.id"
          >
            <el-option v-for="c in bidCarrierOptions" :key="c.id" :value="c.id" :label="c.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="计价单位" prop="priceUnit">
          <el-select v-model="bidForm.priceUnit" class="w-full" :disabled="!!bidForm.id">
            <el-option v-for="(label, value) in BID_PRICE_UNIT_LABELS" :key="value" :value="Number(value)" :label="label" />
          </el-select>
        </el-form-item>
        <el-form-item :label="`报价(${bidFormPriceUnitName})`" prop="price">
          <el-input-number v-model="bidForm.price" :min="0.01" :precision="2" controls-position="right" class="w-full" />
        </el-form-item>
        <el-form-item label="时效(小时)" prop="estimatedHours">
          <el-input-number
            v-model="bidForm.estimatedHours"
            :min="0.1"
            :max="720"
            :precision="1"
            controls-position="right"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="生效日" prop="validFrom">
          <el-date-picker
            v-model="bidForm.validFrom"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="不填=不限"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="失效日" prop="validTo">
          <el-date-picker
            v-model="bidForm.validTo"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="不填=不限"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="bidForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bidFormVisible = false">取消</el-button>
        <el-button type="primary" :loading="bidSaving" @click="handleSaveBid">保存</el-button>
      </template>
    </el-dialog>

    <!-- 合同新增/编辑弹窗（CAP-01 合同台账） -->
    <el-dialog v-model="contractFormVisible" :title="contractForm.id ? '编辑合同' : '新增合同'" width="520px" append-to-body>
      <el-form ref="contractFormRef" :model="contractForm" :rules="contractRules" label-width="100px" @submit.prevent>
        <el-form-item label="合同编号" prop="contractNo">
          <el-input v-model="contractForm.contractNo" placeholder="如 HT-2027-001" maxlength="64" />
        </el-form-item>
        <el-form-item label="合同名称" prop="contractName">
          <el-input v-model="contractForm.contractName" placeholder="选填" maxlength="128" />
        </el-form-item>
        <el-form-item label="生效日" prop="startDate">
          <el-date-picker
            v-model="contractForm.startDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="请选择生效日"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="到期日" prop="endDate">
          <el-date-picker
            v-model="contractForm.endDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="请选择到期日"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="签订日期" prop="signDate">
          <el-date-picker
            v-model="contractForm.signDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选填"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="合同金额(元)" prop="amount">
          <el-input-number v-model="contractForm.amount" :min="0" :precision="2" controls-position="right" class="w-full" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="contractForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="contractFormVisible = false">取消</el-button>
        <el-button type="primary" :loading="contractSaving" @click="handleSaveContract">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { useIsMobile } from "@/layouts/composables/useLayoutDevice";
import { formatShortTime } from "@/utils/format";
import { hasPerm } from "@/utils/auth";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import CarrierAPI, {
  BID_PRICE_UNIT_LABELS,
  BID_STATUS_LABELS,
  BidPriceUnit,
  BidStatus,
  CARRIER_MEMBER_STATUS_LABELS,
  CARRIER_STATUS_LABELS,
  CONTRACT_STATUS_LABELS,
  CarrierMemberStatus,
  CarrierStatus,
  ContractStatus,
  SETTLE_TYPE_LABELS,
  SettleType,
  type CarrierBidCompareItem,
  type CarrierBidCompareResult,
  type CarrierBidRecord,
  type CarrierContractRecord,
  type CarrierDriverRecord,
  type CarrierRecord,
  type CarrierTruckRecord,
} from "@/api/carrier";
import TruckTypeAPI, { type TruckTypeRecord } from "@/api/truck-type";
import TransportLineAPI, { type TransportLineRecord } from "@/api/transport-line";

/** 许可证到期预警天数（默认 30 天，仅前端提示，不阻断） */
const LICENSE_EXPIRY_WARN_DAYS = 30;

const isMobile = useIsMobile();
const loading = ref(false);
const loadError = ref(false);
const saving = ref(false);
const list = ref<CarrierRecord[]>([]);
const total = ref(0);
const query = reactive({ page: 1, pageSize: 10, code: "", name: "", status: undefined as number | undefined });

const formVisible = ref(false);
const formRef = ref<FormInstance>();
const form = reactive<Partial<CarrierRecord>>({});

const detailVisible = ref(false);
const detail = ref<{ carrier: CarrierRecord; trucks: CarrierTruckRecord[]; drivers: CarrierDriverRecord[] } | null>(null);
/** 证件明文查看状态（仅本次会话内显示，重开详情即回落脱敏） */
const certRevealed = ref(false);

async function handleRevealCert() {
  if (!detail.value?.carrier.id) return;
  try {
    const res = await CarrierAPI.getDetailPlaintext(detail.value.carrier.id);
    if (res) {
      detail.value = res;
      certRevealed.value = true;
    }
  } catch {
    // 失败已由请求拦截器统一提示；保留脱敏详情，可重试
  }
}
const activeTab = ref("trucks");

const truckFormVisible = ref(false);
const truckFormRef = ref<FormInstance>();
const truckForm = reactive<Partial<CarrierTruckRecord>>({});

// ===== 合同台账（CAP-01） =====
const canManageContract = computed(() => hasPerm("base:carrier:contract"));
const contracts = ref<CarrierContractRecord[]>([]);
const contractLoading = ref(false);
const contractLoadError = ref(false);
const contractFormVisible = ref(false);
const contractSaving = ref(false);
const contractFormRef = ref<FormInstance>();
const contractForm = reactive<{
  id?: string;
  carrierId?: string;
  contractNo: string;
  contractName: string;
  signDate?: string;
  startDate: string;
  endDate: string;
  amount?: number;
  remark: string;
}>({
  contractNo: "",
  contractName: "",
  signDate: undefined,
  startDate: "",
  endDate: "",
  amount: undefined,
  remark: "",
});
const contractRules: FormRules = {
  contractNo: [{ required: true, message: "请输入合同编号", trigger: "blur" }],
  startDate: [{ required: true, message: "请选择生效日", trigger: "change" }],
  endDate: [{ required: true, message: "请选择到期日", trigger: "change" }],
};

const driverFormVisible = ref(false);
const driverFormRef = ref<FormInstance>();
const driverForm = reactive<Partial<CarrierDriverRecord>>({});

const capacityVisible = ref(false);
const capacityLoading = ref(false);
const capacityError = ref(false);
const capacityList = ref<Awaited<ReturnType<typeof CarrierAPI.capacity>>>([]);
const capacityQuery = reactive<{ keyword: string; truckTypeId: number | string | undefined }>({
  keyword: "",
  truckTypeId: undefined,
});

const truckTypes = ref<(TruckTypeRecord & { id: string })[]>([]);

// ===== 线路竞价（CAP-01 ④） =====
const bidVisible = ref(false);
const bidLoading = ref(false);
const bidLoadError = ref(false);
const bidSaving = ref(false);
const bidList = ref<CarrierBidRecord[]>([]);
const bidTotal = ref(0);
const bidQuery = reactive({
  page: 1,
  pageSize: 10,
  lineId: undefined as string | undefined,
  carrierId: undefined as string | undefined,
  status: undefined as number | undefined,
});
const bidLineOptions = ref<TransportLineRecord[]>([]);
const bidCarrierOptions = ref<CarrierRecord[]>([]);

const bidFormVisible = ref(false);
const bidFormRef = ref<FormInstance>();
const bidForm = reactive<Partial<CarrierBidRecord>>({});
const bidFormPriceUnitName = computed(
  () => BID_PRICE_UNIT_LABELS[bidForm.priceUnit ?? BidPriceUnit.TRIP] ?? "元/趟",
);
const bidRules: FormRules = {
  lineId: [{ required: true, message: "请选择线路", trigger: "change" }],
  carrierId: [{ required: true, message: "请选择承运商", trigger: "change" }],
  priceUnit: [{ required: true, message: "请选择计价单位", trigger: "change" }],
  price: [{ required: true, message: "请输入报价", trigger: "blur" }],
  estimatedHours: [{ required: true, message: "请输入承诺时效", trigger: "blur" }],
};

const bidCompareVisible = ref(false);
const bidCompareLoading = ref(false);
const bidCompareResult = ref<CarrierBidCompareResult | null>(null);
const bidCompareList = ref<CarrierBidCompareItem[]>([]);
const bidCompareUnit = ref<number>(BidPriceUnit.TRIP);
const bidCompareMaxHours = ref<number | undefined>(undefined);
const bidCompareEmptyText = ref("暂无符合条件的启用报价");
const bidCompareAwarded = computed(() => bidCompareResult.value?.awarded ?? null);
const bidCompareUnitName = computed(
  () =>
    bidCompareResult.value?.priceUnitName
    || BID_PRICE_UNIT_LABELS[bidCompareUnit.value]
    || "元/趟",
);

const rules: FormRules = {
  code: [{ required: true, message: "请输入承运商编码", trigger: "blur" }],
  name: [{ required: true, message: "请输入承运商名称", trigger: "blur" }],
  settleType: [{ required: true, message: "请选择结算方式", trigger: "change" }],
};
const truckRules: FormRules = {
  licensePlate: [{ required: true, message: "请输入车牌号", trigger: "blur" }],
};
const driverRules: FormRules = {
  name: [{ required: true, message: "请输入司机姓名", trigger: "blur" }],
};

function statusTagType(status: number): "success" | "warning" | "danger" {
  return status === CarrierStatus.ACTIVE ? "success" : status === CarrierStatus.SUSPENDED ? "warning" : "danger";
}

/** 外协车辆/司机状态标签类型（0 禁用 info / 1 正常 success / 2 在途 warning） */
function memberStatusTagType(status?: number): "success" | "warning" | "info" {
  if (status === CarrierMemberStatus.NORMAL) {
    return "success";
  }
  if (status === CarrierMemberStatus.IN_TRANSIT) {
    return "warning";
  }
  return "info";
}

/** 任意证照/合同到期日是否已进入预警窗口（不足 30 天，含已过期；仅提示不阻断） */
function isExpiringDate(date?: string | null): boolean {
  if (!date) return false;
  const expiry = new Date(date).getTime();
  if (Number.isNaN(expiry)) return false;
  return (expiry - Date.now()) / 86400000 < LICENSE_EXPIRY_WARN_DAYS;
}

function isExpiring(row: CarrierRecord): boolean {
  return isExpiringDate(row.licenseExpiry);
}

/** 列表创建时间只展示到分钟（秒对档案无意义），完整值在详情抽屉可见 */
function formatMinute(value?: string | null): string {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 16);
}

function truckTypeName(typeId: number | string | null | undefined): string {
  if (typeId == null) return "-";
  const hit = truckTypes.value.find((t) => String(t.id) === String(typeId));
  return hit?.name ?? String(typeId);
}

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await CarrierAPI.page({ ...query });
    list.value = res.records ?? [];
    total.value = res.total ?? 0;
  } catch {
    // 加载失败由拦截器统一提示；清空旧数据并置错误态
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  query.page = 1;
  loadList();
}

function handleReset() {
  query.code = "";
  query.name = "";
  query.status = undefined;
  handleSearch();
}

function openForm(row?: CarrierRecord) {
  Object.assign(form, row ?? {});
  form.settleType = row?.settleType ?? SettleType.CASH;
  formVisible.value = true;
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    await CarrierAPI.save({ ...form });
    ElMessage.success("保存成功");
    formVisible.value = false;
    loadList();
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    saving.value = false;
  }
}

function formatContractAmount(value?: number | string | null): string {
  if (value == null || value === "") return "-";
  return Number(value).toFixed(2);
}

function contractStatusTagType(status: number): "success" | "info" {
  return status === ContractStatus.ACTIVE ? "success" : "info";
}

async function openDetail(row: CarrierRecord) {
  let res: Awaited<ReturnType<typeof CarrierAPI.detail>>;
  try {
    res = await CarrierAPI.detail(row.id);
  } catch {
    // 失败由拦截器统一提示；不打开空抽屉
    detail.value = null;
    detailVisible.value = false;
    return;
  }
  detail.value = res ?? null;
  certRevealed.value = false;
  activeTab.value = "trucks";
  contracts.value = [];
  contractLoadError.value = false;
  detailVisible.value = true;
}

function handleDetailTabChange(name: string | number) {
  if (name === "contracts") {
    loadContracts();
  }
}

async function loadContracts() {
  const carrierId = detail.value?.carrier.id;
  if (!carrierId || !canManageContract.value) {
    contracts.value = [];
    return;
  }
  contractLoading.value = true;
  contractLoadError.value = false;
  try {
    const res = await CarrierAPI.contractList(carrierId);
    contracts.value = res ?? [];
  } catch {
    // 失败由拦截器统一提示；展示错误态供重试
    contractLoadError.value = true;
    contracts.value = [];
  } finally {
    contractLoading.value = false;
  }
}

function openContractForm(row?: CarrierContractRecord) {
  contractForm.id = row?.id;
  contractForm.carrierId = detail.value?.carrier.id;
  contractForm.contractNo = row?.contractNo ?? "";
  contractForm.contractName = row?.contractName ?? "";
  contractForm.signDate = row?.signDate ?? undefined;
  contractForm.startDate = row?.startDate ?? "";
  contractForm.endDate = row?.endDate ?? "";
  contractForm.amount = row?.amount == null || row.amount === "" ? undefined : Number(row.amount);
  contractForm.remark = row?.remark ?? "";
  contractFormVisible.value = true;
}

async function refreshAfterContractChange() {
  await loadContracts();
  if (!detail.value?.carrier.id) return;
  try {
    const res = await CarrierAPI.detail(detail.value.carrier.id);
    if (res) detail.value = res;
  } catch {
    // 回写刷新失败不阻断合同台账操作
  }
  loadList();
}

async function handleSaveContract() {
  const valid = await contractFormRef.value?.validate().catch(() => false);
  if (!valid || !detail.value?.carrier.id) return;
  contractSaving.value = true;
  try {
    await CarrierAPI.saveContract({ ...contractForm, carrierId: detail.value.carrier.id });
    ElMessage.success("保存成功");
    contractFormVisible.value = false;
    await refreshAfterContractChange();
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    contractSaving.value = false;
  }
}

async function handleTerminateContract(row: CarrierContractRecord) {
  let reason = "";
  try {
    const res = await ElMessageBox.prompt("请输入终止原因（必填）", `终止合同 ${row.contractNo}`, {
      inputPlaceholder: "如：双方协商提前解除",
      inputValidator: (value) => (value && value.trim() ? true : "终止原因不能为空"),
      type: "warning",
    });
    reason = (res.value ?? "").trim();
  } catch {
    return; // 用户取消
  }
  try {
    await CarrierAPI.terminateContract(row.id, reason);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("合同已终止");
  await refreshAfterContractChange();
}

async function handleChangeStatus(row: CarrierRecord, status: CarrierStatus) {
  const action = status === CarrierStatus.ACTIVE ? "恢复合作" : status === CarrierStatus.SUSPENDED ? "暂停合作" : "拉黑";
  try {
    await ElMessageBox.confirm(`确认对承运商「${row.name}」执行「${action}」？`, "状态变更", { type: "warning" });
  } catch {
    return; // 用户取消
  }
  try {
    await CarrierAPI.changeStatus(row.id, status);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success(`${action}成功`);
  loadList();
  if (detail.value?.carrier.id === row.id) {
    detail.value.carrier.status = status;
  }
}

function openTruckForm(row?: CarrierTruckRecord) {
  Object.assign(truckForm, row ?? { carrierId: detail.value?.carrier.id, status: 1 });
  truckFormVisible.value = true;
}

async function handleSaveTruck() {
  const valid = await truckFormRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    await CarrierAPI.saveTruck({ ...truckForm, carrierId: detail.value?.carrier.id });
    ElMessage.success("保存成功");
    truckFormVisible.value = false;
    if (detail.value) {
      const res = await CarrierAPI.detail(detail.value.carrier.id);
      detail.value = res ?? detail.value;
    }
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    saving.value = false;
  }
}

function openDriverForm(row?: CarrierDriverRecord) {
  Object.assign(driverForm, row ?? { carrierId: detail.value?.carrier.id, status: 1 });
  driverFormVisible.value = true;
}

async function handleSaveDriver() {
  const valid = await driverFormRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    await CarrierAPI.saveDriver({ ...driverForm, carrierId: detail.value?.carrier.id });
    ElMessage.success("保存成功");
    driverFormVisible.value = false;
    if (detail.value) {
      const res = await CarrierAPI.detail(detail.value.carrier.id);
      detail.value = res ?? detail.value;
    }
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    saving.value = false;
  }
}

async function loadCapacity() {
  capacityLoading.value = true;
  capacityError.value = false;
  try {
    const res = await CarrierAPI.capacity({
      keyword: capacityQuery.keyword || undefined,
      truckTypeId: capacityQuery.truckTypeId,
    });
    capacityList.value = res ?? [];
  } catch {
    // 失败由拦截器统一提示；清空旧数据避免残留，并置错误态给出重试入口
    capacityList.value = [];
    capacityError.value = true;
  } finally {
    capacityLoading.value = false;
  }
}

async function loadTruckTypes() {
  try {
    const res = await TruckTypeAPI.page({ page: 1, pageSize: 100 });
    truckTypes.value = (res.items ?? []).filter((t): t is TruckTypeRecord & { id: string } => t.id != null);
  } catch {
    truckTypes.value = [];
  }
}

function formatBidMoney(value?: number | string | null): string {
  if (value == null) return "-";
  return Number(value).toFixed(2);
}

function formatBidPrice(row: CarrierBidRecord): string {
  const unit = row.priceUnitName || BID_PRICE_UNIT_LABELS[row.priceUnit] || "";
  return `${formatBidMoney(row.price)} ${unit}`.trim();
}

function formatBidRate(value?: number | null): string {
  if (value == null) return "-";
  return `${Number(value).toFixed(1)}%`;
}

function formatBidValidity(row: CarrierBidRecord): string {
  if (!row.validFrom && !row.validTo) return "长期有效";
  return `${row.validFrom ?? "不限"} ~ ${row.validTo ?? "不限"}`;
}

async function openBidDrawer() {
  bidVisible.value = true;
  bidQuery.page = 1;
  bidCompareVisible.value = false;
  bidCompareResult.value = null;
  bidCompareList.value = [];
  bidCompareUnit.value = BidPriceUnit.TRIP;
  bidCompareMaxHours.value = undefined;
  await Promise.all([loadBidOptions(), loadBidList()]);
}

async function loadBidOptions() {
  if (!bidLineOptions.value.length) {
    try {
      const res = await TransportLineAPI.page({ page: 1, pageSize: 200 });
      bidLineOptions.value = res?.items ?? [];
    } catch {
      // 失败由拦截器统一提示；线路下拉留空，不影响报价列表
      bidLineOptions.value = [];
    }
  }
  if (!bidCarrierOptions.value.length) {
    try {
      const res = await CarrierAPI.page({ page: 1, pageSize: 100 });
      bidCarrierOptions.value = res?.records ?? [];
    } catch {
      bidCarrierOptions.value = [];
    }
  }
}

async function loadBidList() {
  bidLoading.value = true;
  bidLoadError.value = false;
  try {
    const res = await CarrierAPI.bidPage({
      page: bidQuery.page,
      pageSize: bidQuery.pageSize,
      lineId: bidQuery.lineId || undefined,
      carrierId: bidQuery.carrierId || undefined,
      status: bidQuery.status,
    });
    bidList.value = res?.records ?? [];
    bidTotal.value = res?.total ?? 0;
  } catch {
    bidLoadError.value = true;
    bidList.value = [];
    bidTotal.value = 0;
  } finally {
    bidLoading.value = false;
  }
}

function handleBidSearch() {
  bidQuery.page = 1;
  loadBidList();
}

function handleBidReset() {
  bidQuery.lineId = undefined;
  bidQuery.carrierId = undefined;
  bidQuery.status = undefined;
  handleBidSearch();
}

function handleBidSizeChange() {
  bidQuery.page = 1;
  loadBidList();
}

function resetBidForm() {
  bidForm.id = undefined;
  bidForm.lineId = undefined;
  bidForm.carrierId = undefined;
  bidForm.priceUnit = BidPriceUnit.TRIP;
  bidForm.price = undefined;
  bidForm.estimatedHours = undefined;
  bidForm.validFrom = null;
  bidForm.validTo = null;
  bidForm.remark = "";
}

function openBidForm(row?: CarrierBidRecord) {
  resetBidForm();
  if (row) {
    Object.assign(bidForm, row);
  } else {
    bidForm.lineId = bidQuery.lineId;
    bidForm.carrierId = bidQuery.carrierId;
  }
  bidFormVisible.value = true;
}

async function handleSaveBid() {
  const valid = await bidFormRef.value?.validate().catch(() => false);
  if (!valid) return;
  bidSaving.value = true;
  try {
    await CarrierAPI.saveBid({ ...bidForm });
    ElMessage.success("保存成功");
    bidFormVisible.value = false;
    loadBidList();
    if (bidCompareVisible.value) loadBidCompare();
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    bidSaving.value = false;
  }
}

async function handleBidStatus(row: CarrierBidRecord, status: BidStatus) {
  const action = status === BidStatus.ENABLED ? "启用" : "停用";
  const tip = status === BidStatus.DISABLED && row.awarded === 1
    ? "该报价当前已中标，停用将同时取消中标标记。"
    : "";
  try {
    await ElMessageBox.confirm(
      `确认${action}「${row.carrierName ?? ""}」在线路「${row.lineName ?? ""}」的报价？${tip}`,
      `${action}报价`,
      { type: "warning" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await CarrierAPI.changeBidStatus(row.id, status);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success(`${action}成功`);
  loadBidList();
  if (bidCompareVisible.value) loadBidCompare();
}

async function handleBidCompare() {
  if (!bidQuery.lineId) {
    ElMessage.warning("请先选择线路再比价");
    return;
  }
  bidCompareVisible.value = true;
  await loadBidCompare();
}

async function loadBidCompare() {
  if (!bidQuery.lineId) return;
  bidCompareLoading.value = true;
  try {
    const res = await CarrierAPI.compareBids({
      lineId: bidQuery.lineId,
      priceUnit: bidCompareUnit.value,
      maxHours: bidCompareMaxHours.value ?? undefined,
    });
    bidCompareResult.value = res ?? null;
    bidCompareList.value = res?.candidates ?? [];
    bidCompareEmptyText.value = bidCompareList.value.length
      ? ""
      : "暂无符合条件的启用报价（只统计有效期内、合作中且许可证已登记未过期的承运商）";
  } catch {
    bidCompareResult.value = null;
    bidCompareList.value = [];
    bidCompareEmptyText.value = "比价失败，请稍后重试";
  } finally {
    bidCompareLoading.value = false;
  }
}

async function handleBidAward(row: {
  id: string;
  carrierName?: string | null;
  priceUnit?: number;
  priceUnitName?: string | null;
}) {
  const unit = row.priceUnitName || BID_PRICE_UNIT_LABELS[row.priceUnit ?? BidPriceUnit.TRIP] || "";
  const unitText = unit ? `（${unit}）` : "";
  try {
    await ElMessageBox.confirm(
      `确认将承运商「${row.carrierName ?? ""}」的报价${unitText}设为该线路中标？同线路同计价单位原中标报价将自动取消。`,
      "中标确认",
      { type: "warning" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await CarrierAPI.awardBid(row.id);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("中标成功");
  loadBidList();
  if (bidCompareVisible.value) loadBidCompare();
}

onMounted(() => {
  loadList();
  loadTruckTypes();
});
</script>

<style scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

.status-dropdown {
  margin-left: var(--space-3);
  vertical-align: middle;
}
.license-expiring {
  color: var(--el-color-danger);
}
.detail-tabs {
  margin-top: var(--space-4);
}
.tab-toolbar {
  margin-bottom: var(--space-2);
}

/* 运力池抽屉空/错态：失败与真空分开表述，失败给重试 */
.carrier-capacity-empty {
  display: flex;
  flex-direction: column;
  gap: var(--page-gap);
  align-items: center;
  padding: var(--page-gap) 0;
  font-size: var(--el-font-size-base);
  color: var(--el-text-color-secondary);
}

/* 线路竞价抽屉：查询区、比价结果块 */
.bid-search {
  margin-bottom: var(--space-2);
}
.bid-compare-panel {
  padding: var(--space-3);
  margin-bottom: var(--space-4);
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-md);
}
.bid-compare-head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: center;
  margin-bottom: var(--space-2);
}
.bid-compare-title {
  font-size: var(--el-font-size-base);
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.bid-compare-hours {
  width: 110px;
}
.bid-compare-unit {
  width: 100px;
}
.bid-compare-awarded {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: center;
  margin-bottom: var(--space-2);
  font-size: var(--el-font-size-base);
  color: var(--el-text-color-primary);
}
</style>

