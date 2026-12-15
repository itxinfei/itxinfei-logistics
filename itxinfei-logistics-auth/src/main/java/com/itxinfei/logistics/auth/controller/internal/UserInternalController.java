package com.itxinfei.logistics.auth.controller.internal;

import com.itxinfei.logistics.auth.common.v1.UserForm;
import com.itxinfei.logistics.auth.service.internal.UserQueryService;
import com.itxinfei.logistics.auth.service.v1.UserService;
import com.itxinfei.logistics.DTO.UserCreateDto;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/**
 * 用户内部端点：路径与 UserFeign 对齐。
 */
@RestController
@RequestMapping("/internal/user")
@RequiredArgsConstructor
public class UserInternalController {

    private final UserQueryService userQueryService;
    private final UserService userService;

    @GetMapping("/{id}")
    public UserDTO get(@PathVariable("id") Long id) {
        return userQueryService.get(id);
    }

    @GetMapping("/list")
    public List<UserDTO> list(@RequestParam(value = "ids", required = false) List<Long> ids,
                              @RequestParam(value = "stationId", required = false) Long stationId,
                              @RequestParam(value = "name", required = false) String name,
                              @RequestParam(value = "orgId", required = false) Long orgId) {
        return userQueryService.list(ids, stationId, name, orgId);
    }

    @GetMapping("/page")
    public PageResponse<UserDTO> page(@RequestParam("page") long page,
                                      @RequestParam("size") long size,
                                      @RequestParam(value = "orgId", required = false) Long orgId,
                                      @RequestParam(value = "stationId", required = false) Long stationId,
                                      @RequestParam(value = "name", required = false) String name,
                                      @RequestParam(value = "account", required = false) String account,
                                      @RequestParam(value = "mobile", required = false) String mobile) {
        return userQueryService.page(page, size, orgId, stationId, name, account, mobile);
    }

    /**
     * 按角色查启用账号 ID（《79》卡 B ②：理赔超期升级提醒按角色分发）。
     *
     * <p>只返回启用账号；调用方（后台任务）须先绑定目标租户，否则多租户插件下查不到数据。</p>
     */
    @GetMapping("/ids-by-role")
    public List<Long> idsByRole(@RequestParam("roleId") Long roleId) {
        return userQueryService.idsByRole(roleId);
    }

    /**
     * 新建账号（供司机/快递员档案页一键建号）。
     *
     * <p>仅内网 Feign 可达（/internal/** 不注册网关路由、Sa-Token 已放行）；
     * 初始密码由 {@link UserService} 统一默认，角色仅接受存在且启用的。</p>
     */
    @PostMapping
    public Long create(@RequestBody UserCreateDto dto) {
        UserForm form = new UserForm();
        form.setUsername(dto.getAccount());
        form.setNickname(dto.getName());
        form.setMobile(dto.getMobile());
        form.setDeptId(dto.getOrgId() == null ? null : String.valueOf(dto.getOrgId()));
        form.setStationId(dto.getStationId() == null ? null : String.valueOf(dto.getStationId()));
        form.setRoleIds(dto.getRoleIds());
        // 内部链路无 token-session，租户由调用方（BFF）按当前登录态带下来
        form.setTenantId(dto.getTenantId() == null ? null : String.valueOf(dto.getTenantId()));
        return userService.create(form);
    }

    /**
     * 批量软删账号（同时清理角色绑定；内置超管拒绝删除）。
     */
    @DeleteMapping("/{ids}")
    public void delete(@PathVariable("ids") String ids) {
        List<Long> idList = Arrays.stream(ids.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(Long::valueOf).toList();
        userService.deleteByIds(idList);
    }
}
