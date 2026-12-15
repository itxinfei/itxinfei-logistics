package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.UserCreateDto;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.feign.UserFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 用户 Feign 熔断降级
 */
@Slf4j
@Component
public class UserFeignFallback implements UserFeign {

    @Override
    public UserDTO get(Long id) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: UserFeign.get({}), 返回null", id);
        return null;
    }

    @Override
    public List<UserDTO> list(List<Long> ids, Long stationId, String name, Long orgId) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: UserFeign.list, 返回空列表");
        return Collections.emptyList();
    }

    @Override
    public PageResponse<UserDTO> page(long page, long size, Long orgId, Long stationId,
                                      String name, String account, String mobile) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: UserFeign.page, 返回空分页");
        return PageResponse.<UserDTO>builder()
                .counts(0L)
                .pagesize(0)
                .pages(0L)
                .page(0)
                .items(Collections.emptyList())
                .build();
    }

    /**
     * 按角色查账号：降级返回空列表，调用方据此跳过本次分发（不能因此中断后台任务）
     */
    @Override
    public List<Long> idsByRole(Long roleId) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: UserFeign.idsByRole({}), 返回空列表", roleId);
        return Collections.emptyList();
    }

    /**
     * 建号是写操作：熔断降级时不允许静默“成功”，直接抛错让上游提示失败
     */
    @Override
    public Long create(UserCreateDto dto) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: UserFeign.create({}), 拒绝伪装成功", dto);
        throw new XfException("账号服务不可用，新建司机失败，请稍后重试");
    }

    /**
     * 删号是写操作：降级时同样抛错，避免出现“界面删了、账号还在”的假成功
     */
    @Override
    public void delete(String ids) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: UserFeign.delete({}), 拒绝伪装成功", ids);
        throw new XfException("账号服务不可用，删除司机失败，请稍后重试");
    }
}
