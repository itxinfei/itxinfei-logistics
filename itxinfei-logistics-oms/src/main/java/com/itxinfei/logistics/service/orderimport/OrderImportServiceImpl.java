/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单批量导入服务实现
 */
package com.itxinfei.logistics.service.orderimport;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderImportErrorItemDTO;
import com.itxinfei.logistics.DTO.OrderImportJobDTO;
import com.itxinfei.logistics.DTO.OrderImportRequestDTO;
import com.itxinfei.logistics.DTO.OrderImportResultDTO;
import com.itxinfei.logistics.DTO.OrderImportRowDTO;
import com.itxinfei.logistics.DTO.OrderImportSubmitResultDTO;
import com.itxinfei.logistics.common.utils.IdWorker;
import com.itxinfei.logistics.converter.OrderConverter;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.OrderImportError;
import com.itxinfei.logistics.entity.OrderImportJob;
import com.itxinfei.logistics.mapper.OrderImportErrorMapper;
import com.itxinfei.logistics.mapper.OrderImportJobMapper;
import com.itxinfei.logistics.service.IOrderService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 批量导入下单实现（FEAT-002）。
 *
 * <p>预检：只做「字段校验 + 运费试算」，不落库——试算走 {@code calculateAmount}，
 * 与实际下单同一口径，操作者看到的价格就是入库价格。</p>
 *
 * <p>提交：先落批次（oms_order_import_job），再逐行建单。每行经
 * {@link OrderImportRowWriter} 以独立事务执行，某行抛异常只回滚该行，
 * 前面成功的行保留（验收：50 行导 49 成功 1 失败）。失败行按字段写
 * oms_order_import_error，随结果一并返回行号 + 字段 + 原因。</p>
 *
 * <p>幂等：externalNo 非空时先查同租户既有订单，命中即标记 duplicated 并跳过建单；
 * 并发抢跑由唯一键 uk_tenant_external_no 与 placeOrder 内的回读兜底。</p>
 */
@Slf4j
@Service
public class OrderImportServiceImpl implements IOrderImportService {

    /** 批次号雪花（与主键同一套算法，独立实例避免与 MyBatis-Plus 主键生成互相影响） */
    private static final IdWorker JOB_ID_WORKER = new IdWorker();

    @Autowired
    private IOrderService orderService;
    @Autowired
    private OrderConverter orderConverter;
    @Autowired
    private OrderImportValidator validator;
    @Autowired
    private OrderImportRowWriter rowWriter;
    @Autowired
    private OrderImportJobMapper jobMapper;
    @Autowired
    private OrderImportErrorMapper errorMapper;

    @Override
    public List<OrderImportResultDTO> preview(OrderImportRequestDTO request) {
        List<OrderImportResultDTO> results = new ArrayList<>();
        if (request.getRows() == null) {
            return results;
        }
        for (OrderImportRowDTO row : request.getRows()) {
            results.add(previewRow(row));
        }
        return results;
    }

    @Override
    public OrderImportSubmitResultDTO submit(OrderImportRequestDTO request) {
        OrderImportJob job = new OrderImportJob();
        job.setJobNo(OrderImportJob.JOB_NO_PREFIX + JOB_ID_WORKER.nextId());
        job.setFilename(request.getFilename());
        job.setOperatorId(request.getOperatorId());
        job.setTotalRows(request.getRows() == null ? 0 : request.getRows().size());
        job.setSuccessRows(0);
        job.setDuplicateRows(0);
        job.setFailRows(0);
        job.setCreateTime(LocalDateTime.now());
        jobMapper.insert(job);

        int success = 0;
        int duplicate = 0;
        int fail = 0;
        List<OrderImportResultDTO> rows = new ArrayList<>();
        if (request.getRows() != null) {
            for (OrderImportRowDTO row : request.getRows()) {
                OrderImportResultDTO result = submitRow(job.getId(), row);
                rows.add(result);
                if (result.isDuplicated()) {
                    duplicate++;
                } else if (result.isSuccess()) {
                    success++;
                } else {
                    fail++;
                }
            }
        }

        job.setSuccessRows(success);
        job.setDuplicateRows(duplicate);
        job.setFailRows(fail);
        jobMapper.updateById(job);
        log.info("[订单导入] 批次 {} 完成: 总 {} 成功 {} 重复 {} 失败 {}",
                job.getJobNo(), job.getTotalRows(), success, duplicate, fail);

        OrderImportSubmitResultDTO out = new OrderImportSubmitResultDTO();
        out.setJob(toJobDTO(job));
        out.setRows(rows);
        return out;
    }

    /**
     * 预检一行：字段校验 → 幂等预判 → 运费试算，全程不落库。
     */
    private OrderImportResultDTO previewRow(OrderImportRowDTO row) {
        OrderImportResultDTO result = new OrderImportResultDTO();
        result.setRowNo(row.getRowNo());
        OrderDTO order = normalize(row.getOrder());

        List<OrderImportErrorItemDTO> errors = validator.validate(row);
        if (!errors.isEmpty()) {
            result.setErrors(errors);
            return result;
        }

        OrderDTO existing = findExisting(order);
        if (existing != null) {
            fillFromExisting(result, existing);
            return result;
        }

        try {
            Map map = orderService.calculateAmount(order);
            if (map == null || map.get("orderDto") == null) {
                result.getErrors().add(new OrderImportErrorItemDTO("整行",
                        "运费试算失败：地址不完整或未匹配到计费规则"));
                return result;
            }
            OrderDTO priced = (OrderDTO) map.get("orderDto");
            String sentinelError = sentinelError(priced);
            if (sentinelError != null) {
                result.getErrors().add(new OrderImportErrorItemDTO("整行", sentinelError));
                return result;
            }
            if (!map.containsKey("amount")) {
                result.getErrors().add(new OrderImportErrorItemDTO("整行",
                        "运费试算失败：未返回金额"));
                return result;
            }
            result.setSuccess(true);
            result.setAmount(toAmount(map.get("amount")));
            return result;
        } catch (Exception e) {
            log.warn("[订单导入] 行 {} 预检异常: {}", row.getRowNo(), e.getMessage(), e);
            result.getErrors().add(new OrderImportErrorItemDTO("整行",
                    "运费试算异常：" + safeMessage(e)));
            return result;
        }
    }

    /**
     * 提交一行：字段校验 → 幂等预判 → 独立事务建单。
     */
    private OrderImportResultDTO submitRow(Long jobId, OrderImportRowDTO row) {
        OrderImportResultDTO result = new OrderImportResultDTO();
        result.setRowNo(row.getRowNo());
        OrderDTO order = normalize(row.getOrder());

        List<OrderImportErrorItemDTO> errors = validator.validate(row);
        if (!errors.isEmpty()) {
            persistErrors(jobId, row, order, errors);
            result.setErrors(errors);
            return result;
        }

        OrderDTO existing = findExisting(order);
        if (existing != null) {
            fillFromExisting(result, existing);
            return result;
        }

        try {
            OrderDTO saved = rowWriter.placeOne(order);
            if (saved == null) {
                String reason = "建单失败：地址无法解析或运费计算失败";
                addError(jobId, row, order, "整行", reason);
                result.getErrors().add(new OrderImportErrorItemDTO("整行", reason));
                return result;
            }
            String sentinelError = sentinelError(saved);
            if (sentinelError != null) {
                addError(jobId, row, order, "整行", sentinelError);
                result.getErrors().add(new OrderImportErrorItemDTO("整行", sentinelError));
                return result;
            }
            result.setSuccess(true);
            result.setOrderId(saved.getId());
            // OrderDTO 暂无独立订单号字段，与看板口径一致：订单号缺省回退为订单id
            result.setOrderNo(saved.getId());
            result.setAmount(saved.getAmount());
            return result;
        } catch (Exception e) {
            log.warn("[订单导入] 行 {} 建单失败: {}", row.getRowNo(), e.getMessage(), e);
            String reason = safeMessage(e);
            addError(jobId, row, order, "整行", reason);
            result.getErrors().add(new OrderImportErrorItemDTO("整行", reason));
            return result;
        }
    }

    /**
     * 幂等预判：外部单号非空且同租户已存在 → 视为重复，不重复建单。
     */
    private OrderDTO findExisting(OrderDTO order) {
        if (order == null || StringUtils.isBlank(order.getExternalNo())) {
            return null;
        }
        Order existing = orderService.getByExternalNo(order.getExternalNo());
        return existing == null ? null : orderConverter.toDto(existing);
    }

    private void fillFromExisting(OrderImportResultDTO result, OrderDTO existing) {
        result.setSuccess(true);
        result.setDuplicated(true);
        result.setOrderId(existing.getId());
        // 同上：订单号缺省回退为订单id
        result.setOrderNo(existing.getId());
        result.setAmount(existing.getAmount());
    }

    /**
     * 地址哨兵：getDistance 无法解析地址时会把地址改写成固定串，需转成可展示的失败原因。
     */
    private String sentinelError(OrderDTO orderDTO) {
        if ("sender error msg".equals(orderDTO.getSenderAddress())) {
            return "寄件详细地址无法解析，请填写真实有效的地址";
        }
        if ("receiver error msg".equals(orderDTO.getReceiverAddress())) {
            return "收件详细地址无法解析，请填写真实有效的地址";
        }
        return null;
    }

    /**
     * 统一预检/提交的数据口径：去掉关键文本首尾空格，避免同一单号因空格差异漏判幂等。
     */
    private OrderDTO normalize(OrderDTO order) {
        if (order == null) {
            return null;
        }
        order.setExternalNo(StringUtils.trimToNull(order.getExternalNo()));
        order.setMemberId(StringUtils.trimToNull(order.getMemberId()));
        order.setSenderName(StringUtils.trimToNull(order.getSenderName()));
        order.setSenderPhone(StringUtils.trimToNull(order.getSenderPhone()));
        order.setSenderAddress(StringUtils.trimToNull(order.getSenderAddress()));
        order.setReceiverName(StringUtils.trimToNull(order.getReceiverName()));
        order.setReceiverPhone(StringUtils.trimToNull(order.getReceiverPhone()));
        order.setReceiverAddress(StringUtils.trimToNull(order.getReceiverAddress()));
        if (order.getOrderCargoDto() != null && order.getOrderCargoDto().getName() != null) {
            order.getOrderCargoDto().setName(order.getOrderCargoDto().getName().trim());
        }
        return order;
    }

    private void persistErrors(Long jobId, OrderImportRowDTO row, OrderDTO order,
                               List<OrderImportErrorItemDTO> errors) {
        for (OrderImportErrorItemDTO item : errors) {
            addError(jobId, row, order, item.getField(), item.getReason());
        }
    }

    private void addError(Long jobId, OrderImportRowDTO row, OrderDTO order, String field, String reason) {
        OrderImportError entity = new OrderImportError();
        entity.setJobId(jobId);
        entity.setRowNo(row.getRowNo());
        entity.setExternalNo(order == null ? null : order.getExternalNo());
        entity.setField(field);
        entity.setReason(reason);
        entity.setCreateTime(LocalDateTime.now());
        errorMapper.insert(entity);
    }

    private OrderImportJobDTO toJobDTO(OrderImportJob job) {
        OrderImportJobDTO dto = new OrderImportJobDTO();
        dto.setJobId(job.getId() == null ? null : String.valueOf(job.getId()));
        dto.setJobNo(job.getJobNo());
        dto.setFilename(job.getFilename());
        dto.setTotalRows(job.getTotalRows());
        dto.setSuccessRows(job.getSuccessRows());
        dto.setDuplicateRows(job.getDuplicateRows());
        dto.setFailRows(job.getFailRows());
        return dto;
    }

    private BigDecimal toAmount(Object amount) {
        if (amount == null) {
            return null;
        }
        return new BigDecimal(amount.toString());
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        return StringUtils.isBlank(message) ? e.getClass().getSimpleName() : message;
    }
}
