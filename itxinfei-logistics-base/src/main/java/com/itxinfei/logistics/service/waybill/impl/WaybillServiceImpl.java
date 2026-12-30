package com.itxinfei.logistics.service.waybill.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.config.WaybillProperties;
import com.itxinfei.logistics.entity.waybill.WaybillCargoView;
import com.itxinfei.logistics.entity.waybill.WaybillOrderView;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;
import com.itxinfei.logistics.entity.waybill.WaybillSignView;
import com.itxinfei.logistics.entity.waybill.WaybillTemplate;
import com.itxinfei.logistics.mapper.waybill.WaybillOrderReadMapper;
import com.itxinfei.logistics.mapper.waybill.WaybillRecordMapper;
import com.itxinfei.logistics.mapper.waybill.WaybillTemplateMapper;
import com.itxinfei.logistics.service.courier.CourierUsageService;
import com.itxinfei.logistics.service.waybill.IWaybillService;
import com.itxinfei.logistics.support.courier.CourierProvider;
import com.itxinfei.logistics.support.courier.CourierProviderRegistry;
import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;
import com.itxinfei.logistics.support.waybill.WaybillHtmlRenderer;
import com.itxinfei.logistics.support.waybill.WaybillPdfPublisher;
import com.itxinfei.logistics.support.waybill.WaybillQrCodeGenerator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 电子面单服务实现（A-5 /《104》§4.1、§4.4）。
 *
 * <p>渲染模型一律使用脱敏值（PI-01）：姓名隐≥1字、电话隐≥6位、地址隐户室号；
 * 明文只在 {@link WaybillOrderReadMapper} 的查询结果里存在，落库/出 PDF/给前端全部走脱敏串。
 * 二维码只编码 orderNo。</p>
 */
@Slf4j
@Service
public class WaybillServiceImpl implements IWaybillService {

    private static final DateTimeFormatter SIGN_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter PRINT_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WaybillRecordMapper recordMapper;
    private final WaybillTemplateMapper templateMapper;
    private final WaybillOrderReadMapper orderReadMapper;
    private final WaybillHtmlRenderer htmlRenderer;
    private final WaybillPdfPublisher pdfPublisher;
    private final WaybillQrCodeGenerator qrCodeGenerator;
    private final WaybillProperties properties;
    private final CourierProviderRegistry providerRegistry;
    private final CourierUsageService usageService;

    public WaybillServiceImpl(WaybillRecordMapper recordMapper,
                              WaybillTemplateMapper templateMapper,
                              WaybillOrderReadMapper orderReadMapper,
                              WaybillHtmlRenderer htmlRenderer,
                              WaybillPdfPublisher pdfPublisher,
                              WaybillQrCodeGenerator qrCodeGenerator,
                              WaybillProperties properties,
                              CourierProviderRegistry providerRegistry,
                              CourierUsageService usageService) {
        this.recordMapper = recordMapper;
        this.templateMapper = templateMapper;
        this.orderReadMapper = orderReadMapper;
        this.htmlRenderer = htmlRenderer;
        this.pdfPublisher = pdfPublisher;
        this.qrCodeGenerator = qrCodeGenerator;
        this.properties = properties;
        this.providerRegistry = providerRegistry;
        this.usageService = usageService;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WaybillRecord generateOnDispatch(Long orderId, String transportOrderNo, Long dispatchTaskId, Long operatorId) {
        return generateOnDispatch(orderId, transportOrderNo, dispatchTaskId, operatorId, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WaybillRecord generateOnDispatch(Long orderId, String transportOrderNo, Long dispatchTaskId,
                                            Long operatorId, String carrierCode) {
        Long tenantId = TenantContextHolder.getTenantId();
        WaybillOrderView order = orderReadMapper.selectOrder(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在或已删除: orderId=" + orderId);
        }
        // 租户校验：上下文租户与订单租户不一致时拒绝生成（越权/串租户直接失败，不静默改租户）
        if (tenantId != null && !tenantId.equals(order.getTenantId())) {
            throw new IllegalStateException("租户不匹配，拒绝生成面单: context=" + tenantId + ", order=" + order.getTenantId());
        }
        // 幂等：同租户同订单已有记录则直接返回，重复签收事件不产生第二条面单
        WaybillRecord existing = findLatestByOrderNo(order.getOrderNo(), order.getTenantId());
        if (existing != null) {
            log.info("[面单] 订单[{}]已存在面单记录，幂等返回 recordId={}", order.getOrderNo(), existing.getId());
            return existing;
        }

        WaybillTemplate template = selectTemplate(order.getTenantId());
        List<WaybillCargoView> cargos = orderReadMapper.selectCargos(orderId);
        // 签收信息：优先用事件带来的派件任务ID（避免同单多任务取错），缺失时按订单兜底
        WaybillSignView sign = null;
        if (dispatchTaskId != null) {
            sign = orderReadMapper.selectSignByTask(dispatchTaskId);
        }
        if (sign == null) {
            sign = orderReadMapper.selectSign(orderId);
        }

        // 111 §SPEC-2：按承运商解析渠道取号（本地渲染渠道走本地单号；真实渠道拿号即用），
        // 取号失败只降级不阻断——面单是签收后置动作，不能因为渠道不可用把签收结果挂掉
        String waybillNo = resolveWaybillNo(order, cargos, transportOrderNo, carrierCode);

        Map<String, Object> model = buildModel(order, cargos, sign, waybillNo);
        String html = htmlRenderer.render(template.getHtmlContent(), model);

        WaybillRecord record = new WaybillRecord();
        record.setTenantId(order.getTenantId());
        record.setOrderId(orderId);
        record.setOrderNo(order.getOrderNo());
        record.setTransportOrderNo(StringUtils.hasText(transportOrderNo) ? transportOrderNo : null);
        // 运单号：渠道拿号成功即落渠道号；渠道失败/未配置则回落本地单号，保证面单「运单号」不缺值（111 §SPEC-2.3）
        record.setWaybillNo(waybillNo);
        record.setDispatchTaskId(dispatchTaskId);
        record.setTemplateId(template.getId());
        record.setStatus(WaybillRecord.STATUS_UNPRINTED);
        record.setHtmlContent(html);
        record.setPrintCount(0);
        record.setSignImageUrl(sign == null ? null : sign.getSignSignature());
        record.setCreatedAt(LocalDateTime.now());
        record.setUpdatedAt(LocalDateTime.now());
        recordMapper.insert(record);
        log.info("[面单] 签收生成面单记录: recordId={}, orderNo={}, tenantId={}, templateId={}",
                record.getId(), record.getOrderNo(), record.getTenantId(), template.getId());

        // PDF 异步出，绝不阻塞签收主流程
        publishPdf(record);
        return record;
    }

    /**
     * 异步发布 PDF 任务；异步关闭（联调开关）时同步兜底，仍失败不影响已落库的签收结果。
     *
     * <p><b>必须等事务提交后再发</b>（2026-12-30 修）：异步线程是另一个连接、另一个事务，
     * 看不到本事务未提交的 waybill_record，提前发布会打「记录不存在，跳过 PDF 生成」——
     * 面单生成了但 PDF 永远不出来，只能等补偿任务捞。同步分支同样挪到提交后（语义一致）。</p>
     */
    private void publishPdf(WaybillRecord record) {
        Runnable publish = () -> {
            try {
                if (properties.isPdfAsync()) {
                    pdfPublisher.publishAsync(record.getId(), record.getTenantId());
                } else {
                    // 联调开关：同步出 PDF，便于一条命令看到结果（性能换可观测性）
                    pdfPublisher.renderAndUpload(record.getId());
                }
            } catch (Exception e) {
                // 线程池满/未装配等：不抛给签收链路，留补偿任务兜底
                log.error("[面单] 提交 PDF 任务失败，留待补偿: recordId={}, reason={}", record.getId(), e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish.run();
                }
            });
        } else {
            // 无事务上下文（单测/内部直调）：直接执行，行为与旧版一致
            publish.run();
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WaybillRecord print(Long recordId, Long operatorId) {
        WaybillRecord record = requireRecord(recordId);
        Long tenantId = record.getTenantId();
        int updated = recordMapper.update(null,
                new LambdaUpdateWrapper<WaybillRecord>()
                        .eq(WaybillRecord::getId, recordId)
                        .eq(WaybillRecord::getTenantId, tenantId)
                        .set(WaybillRecord::getStatus, WaybillRecord.STATUS_PRINTED)
                        .set(WaybillRecord::getLastPrintAt, LocalDateTime.now())
                        .set(WaybillRecord::getLastPrintBy, operatorId)
                        .setSql("print_count = print_count + 1"));
        if (updated <= 0) {
            throw new IllegalStateException("面单打印状态更新失败: recordId=" + recordId);
        }
        log.info("[面单] 打印面单: recordId={}, orderNo={}, operatorId={}, 累计打印{}次",
                recordId, record.getOrderNo(), operatorId, record.getPrintCount() == null ? 1 : record.getPrintCount() + 1);
        WaybillRecord latest = requireRecord(recordId);
        // 打印即可拿 PDF：历史异步失败的先补生成
        if (!StringUtils.hasText(latest.getPdfUrl())) {
            try {
                pdfPublisher.renderAndUpload(recordId);
            } catch (Exception e) {
                log.warn("[面单] 打印前补生成 PDF 失败（打印不阻断）: recordId={}, reason={}", recordId, e.getMessage());
            }
        }
        return requireRecord(recordId);
    }

    @Override
    public WaybillRecord getById(Long id) {
        return requireRecord(id);
    }

    @Override
    public WaybillRecord getLatestByOrderNo(String orderNo) {
        if (!StringUtils.hasText(orderNo)) {
            return null;
        }
        Long tenantId = TenantContextHolder.getTenantId();
        return findLatestByOrderNo(orderNo, tenantId);
    }

    @Override
    public WaybillRecord getLatestByOrderId(Long orderId) {
        if (orderId == null) {
            return null;
        }
        WaybillRecord record = recordMapper.selectOne(new LambdaQueryWrapper<WaybillRecord>()
                .eq(WaybillRecord::getTenantId, TenantContextHolder.getTenantId())
                .eq(WaybillRecord::getOrderId, orderId)
                .orderByDesc(WaybillRecord::getId)
                .last("LIMIT 1"));
        // 只在此处补 courierId：司机端打印要拿它做本人校验，其余端点不需要，避免每条记录多查一次
        if (record != null) {
            WaybillSignView sign = record.getDispatchTaskId() == null ? null
                    : orderReadMapper.selectSignByTask(record.getDispatchTaskId());
            if (sign == null) {
                sign = orderReadMapper.selectSign(orderId);
            }
            if (sign != null && sign.getCourierId() != null) {
                record.setCourierId(sign.getCourierId());
            }
        }
        return record;
    }

    @Override
    public IPage<WaybillRecord> page(int page, int pageSize, String orderNo, Integer status) {
        Long tenantId = TenantContextHolder.getTenantId();
        Page<WaybillRecord> pageReq = new Page<>(Math.max(1, page), Math.max(1, pageSize));
        LambdaQueryWrapper<WaybillRecord> wrapper = new LambdaQueryWrapper<WaybillRecord>()
                .eq(WaybillRecord::getTenantId, tenantId)
                .like(StringUtils.hasText(orderNo), WaybillRecord::getOrderNo, orderNo)
                .eq(status != null, WaybillRecord::getStatus, status)
                .orderByDesc(WaybillRecord::getCreatedAt);
        return recordMapper.selectPage(pageReq, wrapper);
    }

    @Override
    public byte[] loadPdf(Long recordId) {
        return pdfPublisher.loadPdf(recordId);
    }

    // ==================== 内部方法 ====================

    private WaybillRecord requireRecord(Long id) {
        WaybillRecord record = recordMapper.selectById(id);
        if (record == null) {
            throw new IllegalArgumentException("面单记录不存在: id=" + id);
        }
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId != null && !tenantId.equals(record.getTenantId())) {
            // 越权：有租户上下文但不匹配，明确失败（不是返回空让调用方误判"没有面单"）
            throw new IllegalStateException("无权访问该面单记录");
        }
        return record;
    }

    private WaybillRecord findLatestByOrderNo(String orderNo, Long tenantId) {
        return recordMapper.selectOne(new LambdaQueryWrapper<WaybillRecord>()
                .eq(WaybillRecord::getTenantId, tenantId)
                .eq(WaybillRecord::getOrderNo, orderNo)
                .orderByDesc(WaybillRecord::getId)
                .last("LIMIT 1"));
    }

    /** 模板：本租户默认模板优先；缺默认模板回落本租户最早一条；再缺直接报错（不出无模板面单） */
    private WaybillTemplate selectTemplate(Long tenantId) {
        WaybillTemplate template = templateMapper.selectOne(new LambdaQueryWrapper<WaybillTemplate>()
                .eq(WaybillTemplate::getTenantId, tenantId)
                .eq(WaybillTemplate::getIsDefault, 1)
                .orderByAsc(WaybillTemplate::getId)
                .last("LIMIT 1"));
        if (template != null) {
            return template;
        }
        template = templateMapper.selectOne(new LambdaQueryWrapper<WaybillTemplate>()
                .eq(WaybillTemplate::getTenantId, tenantId)
                .orderByAsc(WaybillTemplate::getId)
                .last("LIMIT 1"));
        if (template == null) {
            throw new IllegalStateException("租户[" + tenantId + "]未配置面单模板，请先在管理端维护默认模板");
        }
        log.warn("[面单] 租户[{}]未设默认模板，回落使用模板id={}", tenantId, template.getId());
        return template;
    }

    /**
     * 组装渲染模型（全部脱敏）。key 与 waybill_template.html_content 占位符一一对应。
     */
    /**
     * 解析运单号（111 §SPEC-2.3）：渠道拿号 → 渠道号；渠道失败/未配 → 本地单号（运输单号优先，其次订单号）。
     *
     * <p>无论渠道成败都计量一次（失败也占了对方额度，不计量会让配额少算、晚停）；
     * 本地渲染渠道 quota=0 不会被计量。</p>
     *
     * <p>请求体带两套人：脱敏值（{@code receiverName/Phone/Address}）只给本地渲染与日志；
     * 明文（{@code *Plain}）只用于向快递公司下单——第三方必须拿真实现收寄件人，脱敏号会印错面单或被拒。
     * 明文仅存在于请求对象内，不进日志、不进模板、不落库。</p>
     */
    private String resolveWaybillNo(WaybillOrderView order, List<WaybillCargoView> cargos,
                                    String transportOrderNo, String carrierCode) {
        String fallback = StringUtils.hasText(transportOrderNo) ? transportOrderNo : order.getOrderNo();
        // 承运商来源：调用方显式传入优先，否则取订单上的 carrier_code（111 §SPEC-2.3，2026-12-30 用户拍板落订单）
        String effectiveCarrier = StringUtils.hasText(carrierCode) ? carrierCode : order.getCarrierCode();
        CourierProvider provider;
        try {
            provider = providerRegistry.resolve(effectiveCarrier);
        } catch (Exception e) {
            log.error("[面单] 解析快递渠道失败，回落本地单号 {}: orderNo={}", fallback, order.getOrderNo(), e);
            return fallback;
        }
        try {
            WaybillCreateRequest request = new WaybillCreateRequest();
            request.setOrderId(order.getOrderId());
            request.setOrderNo(order.getOrderNo());
            request.setTransportOrderNo(transportOrderNo);
            request.setCarrierCode(effectiveCarrier);
            request.setReceiverName(SensitiveMasker.maskName(order.getReceiverName()));
            request.setReceiverPhone(SensitiveMasker.maskPhone(order.getReceiverPhone()));
            request.setReceiverAddress(SensitiveMasker.maskAddress(order.getReceiverAddress()));
            // 明文只进请求体：真实取号必须给快递公司真实现收寄件人（Courier100Adapter 日志不含这些字段）
            request.setReceiverNamePlain(order.getReceiverName());
            request.setReceiverPhonePlain(order.getReceiverPhone());
            request.setReceiverAddressPlain(order.getReceiverAddress());
            request.setSenderNamePlain(order.getSenderName());
            request.setSenderPhonePlain(order.getSenderPhone());
            request.setSenderAddressPlain(order.getSenderAddress());
            request.setCargoName(cargoNameOf(cargos));
            request.setCount(cargoCountOf(cargos));
            request.setWeight(totalWeightOf(cargos));
            WaybillCreateResult result = provider.createWaybill(request);
            usageService.recordUsage(provider.code());
            if (result != null && result.isSuccess() && StringUtils.hasText(result.getWaybillNo())) {
                log.info("[面单] 渠道[{}]取号成功: orderNo={}, waybillNo={}",
                        provider.code(), order.getOrderNo(), result.getWaybillNo());
                return result.getWaybillNo();
            }
            log.warn("[面单] 渠道[{}]未取到号，回落本地单号 {}: orderNo={}, reason={}",
                    provider.code(), fallback, order.getOrderNo(), result == null ? "无响应" : result.getReason());
        } catch (Exception e) {
            log.error("[面单] 渠道[{}]取号异常，回落本地单号 {}: orderNo={}",
                    provider.code(), fallback, order.getOrderNo(), e);
        }
        return fallback;
    }

    private Map<String, Object> buildModel(WaybillOrderView order, List<WaybillCargoView> cargos,
                                           WaybillSignView sign, String waybillNo) {
        Map<String, Object> model = new HashMap<>(16);
        model.put("orderNo", safe(order.getOrderNo()));
        model.put("waybillNo", safe(waybillNo));
        model.put("senderName", SensitiveMasker.maskName(order.getSenderName()));
        model.put("senderPhone", SensitiveMasker.maskPhone(order.getSenderPhone()));
        model.put("senderAddress", SensitiveMasker.maskAddress(order.getSenderAddress()));
        model.put("receiverName", SensitiveMasker.maskName(order.getReceiverName()));
        model.put("receiverPhone", SensitiveMasker.maskPhone(order.getReceiverPhone()));
        model.put("receiverAddress", SensitiveMasker.maskAddress(order.getReceiverAddress()));
        model.put("cargoDesc", buildCargoDesc(cargos));
        model.put("freight", order.getFreight() == null ? "" : order.getFreight().toPlainString());
        model.put("driverName", sign == null ? "" : safe(sign.getCourierName()));
        model.put("signTime", formatSignTime(sign));
        model.put("printTime", LocalDateTime.now().format(PRINT_TIME_FORMAT));
        // 二维码只放 orderNo（红线：禁止编码手机号等个人信息）
        model.put("qrCode", qrCodeGenerator.dataUri(order.getOrderNo()));
        model.put("signImage", sign == null ? "" : safe(sign.getSignSignature()));
        return model;
    }

    /** 货物摘要：名称×数量单位，多件用「；」连接；整单总重/总体积追加在末尾 */
    private String buildCargoDesc(List<WaybillCargoView> cargos) {
        if (cargos == null || cargos.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        BigDecimal totalWeight = BigDecimal.ZERO;
        BigDecimal totalVolume = BigDecimal.ZERO;
        for (WaybillCargoView cargo : cargos) {
            if (!StringUtils.hasText(cargo.getName())) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('；');
            }
            sb.append(cargo.getName());
            if (cargo.getQuantity() != null && cargo.getQuantity() > 1) {
                sb.append('×').append(cargo.getQuantity());
            }
            if (StringUtils.hasText(cargo.getUnit())) {
                sb.append(cargo.getUnit());
            }
            if (cargo.getWeight() != null) {
                totalWeight = totalWeight.add(cargo.getWeight().multiply(BigDecimal.valueOf(
                        cargo.getQuantity() == null ? 1 : cargo.getQuantity())));
            }
            if (cargo.getTotalVolume() != null) {
                totalVolume = totalVolume.add(cargo.getTotalVolume());
            }
        }
        if (totalWeight.signum() > 0) {
            sb.append("；总重").append(totalWeight.stripTrailingZeros().toPlainString()).append("kg");
        }
        if (totalVolume.signum() > 0) {
            sb.append("；总体积").append(totalVolume.stripTrailingZeros().toPlainString()).append("m³");
        }
        return sb.toString();
    }

    /** 面单「内件品名」：取首个货物名，多品种用「等」收口（面单该栏有长度限制，不铺全文） */
    private String cargoNameOf(List<WaybillCargoView> cargos) {
        if (cargos == null || cargos.isEmpty()) {
            return null;
        }
        int named = 0;
        String first = null;
        for (WaybillCargoView cargo : cargos) {
            if (StringUtils.hasText(cargo.getName())) {
                named++;
                if (first == null) {
                    first = cargo.getName().trim();
                }
            }
        }
        if (first == null) {
            return null;
        }
        return named > 1 ? first + "等" : first;
    }

    /**
     * 包裹件数：按货物行数算（不是数量求和）。
     *
     * <p>口径说明：{@code oms_order_cargo.quantity} 是每行数量、单位各行不同（箱/件/kg 混用），
     * 直接求和的物理意义不成立；面单 count 指「几个包裹」，行数是最保守可解释的口径。
     * 后续若订单补「包裹数」字段，改这里读订单值即可。</p>
     */
    private Integer cargoCountOf(List<WaybillCargoView> cargos) {
        return cargos == null || cargos.isEmpty() ? 1 : cargos.size();
    }

    /** 总重量(kg)：货物行 单件重×数量 求和；全是空则返回 null，交给渠道按自身规则处理 */
    private BigDecimal totalWeightOf(List<WaybillCargoView> cargos) {
        if (cargos == null || cargos.isEmpty()) {
            return null;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (WaybillCargoView cargo : cargos) {
            if (cargo.getWeight() != null) {
                total = total.add(cargo.getWeight().multiply(BigDecimal.valueOf(
                        cargo.getQuantity() == null ? 1 : cargo.getQuantity())));
            }
        }
        return total.signum() > 0 ? total : null;
    }

    private String formatSignTime(WaybillSignView sign) {
        if (sign == null) {
            return "";
        }
        LocalDateTime time = sign.getSignTime() != null ? sign.getSignTime() : sign.getConfirmTime();
        return time == null ? "" : time.format(SIGN_TIME_FORMAT);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
