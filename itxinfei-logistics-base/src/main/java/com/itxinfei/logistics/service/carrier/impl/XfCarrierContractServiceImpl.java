package com.itxinfei.logistics.service.carrier.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.entity.carrier.XfCarrierContract;
import com.itxinfei.logistics.mapper.carrier.XfCarrierContractMapper;
import com.itxinfei.logistics.service.carrier.IPdCarrierContractService;
import com.itxinfei.logistics.service.carrier.IPdCarrierService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 承运商合同台账服务实现（CAP-01）。
 *
 * <p>口径：
 * <ul>
 *   <li>合同编号租户内唯一；起止日必填且 startDate ≤ endDate；金额填了必须 ≥ 0；</li>
 *   <li>同一承运商「履行中」合同的有效期不得重叠（区间相交即拒）；</li>
 *   <li>已终止合同不可再编辑、不可重复终止；终止原因必填；</li>
 *   <li>新增/编辑/终止后回写主表摘要：取「履行中 + 到期日 ≥ 今天」里开始最早的一份，
 *       回写 {@code base_carrier.contract_no / contract_expiry}；没有则清空。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
public class XfCarrierContractServiceImpl extends ServiceImpl<XfCarrierContractMapper, XfCarrierContract>
        implements IPdCarrierContractService {

    @Autowired
    private IPdCarrierService carrierService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public XfCarrierContract saveContract(XfCarrierContract contract, Long operator) {
        validateContract(contract);
        boolean create = contract.getId() == null;
        XfCarrierContract exists = null;
        Long carrierId;
        if (create) {
            carrierId = contract.getCarrierId();
            XfCarrier carrier = carrierService.getById(carrierId);
            if (carrier == null) {
                throw new IllegalArgumentException("承运商不存在：" + carrierId);
            }
        } else {
            exists = getById(contract.getId());
            if (exists == null) {
                throw new IllegalArgumentException("合同不存在：" + contract.getId());
            }
            if (exists.getStatus() != null
                    && exists.getStatus() == XfCarrierContract.STATUS_TERMINATED) {
                throw new IllegalArgumentException("已终止的合同不允许修改");
            }
            if (contract.getCarrierId() != null
                    && !Objects.equals(contract.getCarrierId(), exists.getCarrierId())) {
                throw new IllegalArgumentException("合同所属承运商不允许修改");
            }
            carrierId = exists.getCarrierId();
            contract.setCarrierId(carrierId);
        }
        String contractNo = contract.getContractNo().trim();
        contract.setContractNo(contractNo);
        Long dup = lambdaQuery()
                .eq(XfCarrierContract::getContractNo, contractNo)
                .ne(contract.getId() != null, XfCarrierContract::getId, contract.getId())
                .count();
        if (dup != null && dup > 0) {
            throw new IllegalArgumentException("合同编号已存在：" + contractNo);
        }
        checkOverlap(carrierId, contract.getStartDate(), contract.getEndDate(),
                contract.getId(), contract.getContractNo());
        LocalDateTime now = LocalDateTime.now();
        if (create) {
            contract.setStatus(XfCarrierContract.STATUS_ACTIVE);
            contract.setTerminateReason(null);
            contract.setTerminateTime(null);
            contract.setCreateBy(operator);
            contract.setCreateTime(now);
            try {
                save(contract);
            } catch (DuplicateKeyException e) {
                log.info("合同并发新增触发唯一键: contractNo={}", contractNo);
                throw new IllegalArgumentException("合同编号已存在：" + contractNo);
            }
        } else {
            // 状态与终止信息只允许由终止接口改
            contract.setStatus(exists.getStatus());
            contract.setTerminateReason(exists.getTerminateReason());
            contract.setTerminateTime(exists.getTerminateTime());
            contract.setCreateBy(exists.getCreateBy());
            contract.setCreateTime(exists.getCreateTime());
            contract.setUpdateBy(operator);
            contract.setUpdateTime(now);
            try {
                updateById(contract);
            } catch (DuplicateKeyException e) {
                log.info("合同编辑触发唯一键: id={}, contractNo={}", contract.getId(), contractNo);
                throw new IllegalArgumentException("合同编号已存在：" + contractNo);
            }
        }
        syncCarrierContractSummary(carrierId);
        return getById(contract.getId());
    }

    @Override
    public List<XfCarrierContract> listByCarrier(Long carrierId) {
        if (carrierId == null) {
            throw new IllegalArgumentException("请选择承运商");
        }
        return lambdaQuery()
                .eq(XfCarrierContract::getCarrierId, carrierId)
                .orderByDesc(XfCarrierContract::getStatus)
                .orderByAsc(XfCarrierContract::getEndDate)
                .orderByDesc(XfCarrierContract::getId)
                .list();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean terminate(Long id, String reason, Long operator) {
        if (StringUtils.isBlank(reason)) {
            throw new IllegalArgumentException("终止原因不能为空");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > XfCarrierContract.MAX_REASON_LENGTH) {
            throw new IllegalArgumentException(
                    "终止原因不能超过 " + XfCarrierContract.MAX_REASON_LENGTH + " 个字");
        }
        XfCarrierContract contract = getById(id);
        if (contract == null) {
            throw new IllegalArgumentException("合同不存在：" + id);
        }
        if (contract.getStatus() == null || contract.getStatus() != XfCarrierContract.STATUS_ACTIVE) {
            throw new IllegalArgumentException("合同已终止，不能重复终止");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean ok = lambdaUpdate()
                .eq(XfCarrierContract::getId, id)
                .eq(XfCarrierContract::getStatus, XfCarrierContract.STATUS_ACTIVE)
                .set(XfCarrierContract::getStatus, XfCarrierContract.STATUS_TERMINATED)
                .set(XfCarrierContract::getTerminateReason, trimmed)
                .set(XfCarrierContract::getTerminateTime, now)
                .set(XfCarrierContract::getUpdateBy, operator)
                .set(XfCarrierContract::getUpdateTime, now)
                .update();
        if (ok) {
            syncCarrierContractSummary(contract.getCarrierId());
        }
        return ok;
    }

    @Override
    public void syncCarrierContractSummary(Long carrierId) {
        if (carrierId == null) {
            return;
        }
        LocalDate today = LocalDate.now();
        XfCarrierContract current = lambdaQuery()
                .eq(XfCarrierContract::getCarrierId, carrierId)
                .eq(XfCarrierContract::getStatus, XfCarrierContract.STATUS_ACTIVE)
                .ge(XfCarrierContract::getEndDate, today)
                .orderByAsc(XfCarrierContract::getStartDate)
                .orderByAsc(XfCarrierContract::getEndDate)
                .orderByDesc(XfCarrierContract::getId)
                .last("LIMIT 1")
                .one();
        carrierService.lambdaUpdate()
                .eq(XfCarrier::getId, carrierId)
                .set(XfCarrier::getContractNo, current == null ? null : current.getContractNo())
                .set(XfCarrier::getContractExpiry, current == null ? null : current.getEndDate())
                .update();
    }

    /**
     * 同承运商「履行中」合同有效期重叠校验（区间相交即拒，空端点不出现因起止日必填）。
     */
    private void checkOverlap(Long carrierId, LocalDate startDate, LocalDate endDate,
                              Long excludeId, String contractNo) {
        List<XfCarrierContract> actives = lambdaQuery()
                .eq(XfCarrierContract::getCarrierId, carrierId)
                .eq(XfCarrierContract::getStatus, XfCarrierContract.STATUS_ACTIVE)
                .ne(excludeId != null, XfCarrierContract::getId, excludeId)
                .list();
        for (XfCarrierContract o : actives) {
            if (rangesOverlap(o.getStartDate(), o.getEndDate(), startDate, endDate)) {
                throw new IllegalArgumentException(
                        "该承运商已有履行中的合同「" + o.getContractNo() + "」（"
                                + o.getStartDate() + " 至 " + o.getEndDate()
                                + "）与合同「" + contractNo + "」有效期重叠，请调整有效期或先终止原合同");
            }
        }
    }

    /**
     * 两个闭区间是否相交（起止日均含当日）。
     */
    static boolean rangesOverlap(LocalDate start1, LocalDate end1, LocalDate start2, LocalDate end2) {
        return !end1.isBefore(start2) && !end2.isBefore(start1);
    }

    /**
     * 合同基础校验（纯函数，便于单测）。
     */
    static void validateContract(XfCarrierContract contract) {
        if (contract == null) {
            throw new IllegalArgumentException("合同信息不能为空");
        }
        if (contract.getId() == null && contract.getCarrierId() == null) {
            throw new IllegalArgumentException("请选择承运商");
        }
        if (StringUtils.isBlank(contract.getContractNo())) {
            throw new IllegalArgumentException("合同编号不能为空");
        }
        if (contract.getContractNo().trim().length() > XfCarrierContract.MAX_NO_LENGTH) {
            throw new IllegalArgumentException("合同编号不能超过 " + XfCarrierContract.MAX_NO_LENGTH + " 个字");
        }
        if (StringUtils.isNotBlank(contract.getContractName())
                && contract.getContractName().trim().length() > XfCarrierContract.MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("合同名称不能超过 " + XfCarrierContract.MAX_NAME_LENGTH + " 个字");
        }
        if (contract.getStartDate() == null || contract.getEndDate() == null) {
            throw new IllegalArgumentException("合同生效日与到期日不能为空");
        }
        if (contract.getEndDate().isBefore(contract.getStartDate())) {
            throw new IllegalArgumentException("合同到期日不能早于生效日");
        }
        if (contract.getAmount() != null && contract.getAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("合同金额不能为负数");
        }
    }
}
