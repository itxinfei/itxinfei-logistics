package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.pay.PayGate;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.CustomerCreditLimit;
import com.itxinfei.logistics.mapper.CustomerCreditLimitMapper;
import com.itxinfei.logistics.service.ICustomerCreditLimitService;
import com.itxinfei.logistics.service.ICustomerCreditLimitService.CustomerCreditLimitSummary;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户授信额度实现。
 *
 * <p>已用额度实时汇总 oms_freight_bill（未核销、未作废），不做本地缓存：
 * 额度判定直接决定能否调度，宁可与账单库多一次聚合，也不要用陈旧快照放行超额单。</p>
 *
 * <p>未显式配置额度的月结客户按 N2 默认「5 万 / 30 天」参与判定（口径见
 * {@link PayGate#CREDIT_DEFAULT_AMOUNT_KEY}）；只有本服务不可用时调用方才 fail-open 放行。</p>
 */
@Slf4j
@Service
public class CustomerCreditLimitServiceImpl
        extends ServiceImpl<CustomerCreditLimitMapper, CustomerCreditLimit>
        implements ICustomerCreditLimitService {

    /**
     * 动态参数服务（sys_config 热读取）。单测/无上下文场景允许缺失，
     * 缺失时按 N2 常量默认值执行，不改变额度判定链路可用性。
     */
    @Autowired(required = false)
    private DynamicConfigService dynamicConfigService;

    @Override
    public CustomerCreditLimitSummary summarize(String clientId) {
        Map<String, CustomerCreditLimitSummary> map = summarize(List.of(clientId));
        return map.getOrDefault(clientId, new CustomerCreditLimitSummary(clientId,
                PayGate.defaultCreditAmount(dynamicConfigService), BigDecimal.ZERO, false));
    }

    @Override
    public Map<String, CustomerCreditLimitSummary> summarize(Collection<String> clientIds) {
        Map<String, CustomerCreditLimitSummary> result = new LinkedHashMap<>();
        if (clientIds == null || clientIds.isEmpty()) {
            return result;
        }
        List<String> ids = clientIds.stream()
                .filter(StringUtils::isNotBlank)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return result;
        }

        Map<String, BigDecimal> usedMap = new LinkedHashMap<>();
        for (Map<String, Object> row : baseMapper.sumUsedGroupByClients(ids)) {
            Object cid = row.get("clientId");
            Object used = row.get("usedAmount");
            if (cid != null) {
                usedMap.put(String.valueOf(cid), toAmount(used));
            }
        }

        List<CustomerCreditLimit> limits = list(new LambdaQueryWrapper<CustomerCreditLimit>()
                .in(CustomerCreditLimit::getClientId, ids));
        Map<String, CustomerCreditLimit> limitMap = new LinkedHashMap<>();
        for (CustomerCreditLimit limit : limits) {
            // 唯一键 uk_tenant_client 保证同租户同客户一行；仍做一次防御，避免脏数据放大成多条占用
            limitMap.putIfAbsent(limit.getClientId(), limit);
        }

        BigDecimal defaultCredit = PayGate.defaultCreditAmount(dynamicConfigService);
        for (String clientId : ids) {
            CustomerCreditLimit limit = limitMap.get(clientId);
            BigDecimal used = usedMap.getOrDefault(clientId, BigDecimal.ZERO);
            if (limit == null) {
                // N2：未配置额度的月结客户按默认 5 万执行，不是不限额
                result.put(clientId, new CustomerCreditLimitSummary(clientId, defaultCredit, used, false));
                continue;
            }
            BigDecimal creditAmount = limit.getCreditAmount() == null ? defaultCredit : limit.getCreditAmount();
            result.put(clientId, new CustomerCreditLimitSummary(clientId, creditAmount, used, true));
        }
        return result;
    }

    @Override
    public IPage<CustomerCreditLimit> page(Integer page, Integer pageSize, String clientId) {
        // 统一走 PageQuery 归一（页码上限 10 万、每页上限 500），避免 pageSize 被刷大拖库（R-oms-svc-006）
        Page<CustomerCreditLimit> p = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        return page(p, new LambdaQueryWrapper<CustomerCreditLimit>()
                .eq(StringUtils.isNotBlank(clientId), CustomerCreditLimit::getClientId, clientId)
                .orderByDesc(CustomerCreditLimit::getUpdateTime)
                .orderByDesc(CustomerCreditLimit::getId));
    }

    @Override
    public CustomerCreditLimit getByClientId(String clientId) {
        if (StringUtils.isBlank(clientId)) {
            return null;
        }
        // 直接走 mapper 而非 ServiceImpl#getOne：后者在本项目 MP 版本下会退化为 selectList 语义，
        // 单测里既不好断言也不保证只取一条
        return baseMapper.selectOne(new LambdaQueryWrapper<CustomerCreditLimit>()
                .eq(CustomerCreditLimit::getClientId, clientId)
                .last("LIMIT 1"));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean save(CustomerCreditLimit limit, Long operatorId) {
        requireValid(limit);
        if (getByClientId(limit.getClientId()) != null) {
            throw new XfException("该客户已有授信额度配置，请直接修改");
        }
        limit.setId(null);
        limit.setTermDays(limit.getTermDays() == null
                ? PayGate.defaultTermDays(dynamicConfigService) : limit.getTermDays());
        limit.setStatus(limit.getStatus() == null ? CustomerCreditLimit.STATUS_ENABLED : limit.getStatus());
        limit.setCreateBy(operatorId);
        limit.setCreateTime(LocalDateTime.now());
        limit.setUpdateBy(operatorId);
        limit.setUpdateTime(LocalDateTime.now());
        try {
            return save(limit);
        } catch (DuplicateKeyException e) {
            // 并发新建撞唯一键（uk_tenant_client）：按业务提示返回，不抛 500
            throw new XfException("该客户已有授信额度配置，请直接修改");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean update(CustomerCreditLimit limit, Long operatorId) {
        if (limit == null || limit.getId() == null) {
            throw new XfException("缺少额度配置id");
        }
        CustomerCreditLimit exist = getById(limit.getId());
        if (exist == null) {
            throw new XfException("额度配置不存在");
        }
        if (limit.getClientId() != null && !limit.getClientId().equals(exist.getClientId())) {
            if (getByClientId(limit.getClientId()) != null) {
                throw new XfException("目标客户已有授信额度配置");
            }
        }
        CustomerCreditLimit upd = new CustomerCreditLimit();
        upd.setId(exist.getId());
        upd.setClientId(limit.getClientId() == null ? exist.getClientId() : limit.getClientId());
        upd.setCreditAmount(limit.getCreditAmount());
        upd.setTermDays(limit.getTermDays() == null ? exist.getTermDays() : limit.getTermDays());
        upd.setRemark(limit.getRemark());
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(LocalDateTime.now());
        try {
            return updateById(upd);
        } catch (DuplicateKeyException e) {
            // 并发改客户撞唯一键（uk_tenant_client）：目标客户已被其他配置占用
            throw new XfException("目标客户已有授信额度配置");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean changeStatus(Long id, Integer status, Long operatorId) {
        if (id == null || status == null) {
            throw new XfException("缺少id或状态");
        }
        if (status != CustomerCreditLimit.STATUS_ENABLED && status != CustomerCreditLimit.STATUS_FROZEN) {
            throw new XfException("状态取值非法");
        }
        CustomerCreditLimit upd = new CustomerCreditLimit();
        upd.setId(id);
        upd.setStatus(status);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(LocalDateTime.now());
        return updateById(upd);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean remove(Long id, Long operatorId) {
        if (id == null) {
            throw new XfException("缺少id");
        }
        return removeById(id);
    }

    private void requireValid(CustomerCreditLimit limit) {
        if (limit == null || StringUtils.isBlank(limit.getClientId())) {
            throw new XfException("客户不能为空");
        }
        if (limit.getCreditAmount() == null || limit.getCreditAmount().signum() < 0) {
            throw new XfException("授信额度必须大于等于 0");
        }
        if (limit.getTermDays() != null && limit.getTermDays() <= 0) {
            throw new XfException("账期必须大于 0 天");
        }
    }

    private BigDecimal toAmount(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        return new BigDecimal(String.valueOf(value));
    }
}
