package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.MemberFeign;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 管理端会员管理（USR-01）：薄转发至 itxinfei-logistics-user，网关前缀 /api/manager。
 * 会员档案不做 VO 二次转换，直接透传共享契约 MemberDTO。
 */
@RestController
@RequestMapping("user-center/member")
@Tag(name = "会员管理")
public class ManagerMemberController {

    @Autowired
    private MemberFeign memberFeign;

    @Operation(summary = "会员分页查询")
    @GetMapping("/page")
    @SaCheckPermission("member:list")
    public PageResponse<MemberDTO> page(@RequestParam(name = "page") Integer page,
                                        @RequestParam(name = "pageSize") Integer pageSize,
                                        @RequestParam(name = "phone", required = false) String phone,
                                        @RequestParam(name = "status", required = false) Integer status) {
        PageResponse<MemberDTO> resp = memberFeign.page(page, pageSize, phone, status);
        // CMP-01③：身份证号展示脱敏；明文经 /{id}/plaintext 授权获取
        // R6-4：手机号为个人信息，列表同样脱敏（原先仅证件号脱敏，手机号漏口）
        if (resp != null && resp.getItems() != null) {
            resp.getItems().forEach(m -> {
                m.setIdCardNo(SensitiveMasker.maskCertNo(m.getIdCardNo()));
                m.setPhone(SensitiveMasker.maskPhone(m.getPhone()));
            });
        }
        return resp;
    }

    @Operation(summary = "会员详情")
    @GetMapping("/detail/{id}")
    @SaCheckPermission("member:detail")
    public MemberDTO detail(@PathVariable(name = "id") String id) {
        MemberDTO dto = memberFeign.detail(id);
        if (dto != null) {
            dto.setIdCardNo(SensitiveMasker.maskCertNo(dto.getIdCardNo()));
            dto.setPhone(SensitiveMasker.maskPhone(dto.getPhone()));
        }
        return dto;
    }

    @Operation(summary = "查看身份证号明文（敏感操作，独立权限+审计）")
    @GetMapping("/{id}/plaintext")
    @SaCheckPermission("member:reveal")
    public MemberDTO plaintext(@PathVariable(name = "id") String id) {
        return memberFeign.detail(id);
    }

    @Operation(summary = "新增会员")
    @PostMapping("")
    @SaCheckPermission("member:create")
    public Result save(@RequestBody MemberDTO entity) {
        return memberFeign.save(entity);
    }

    @Operation(summary = "修改会员")
    @PutMapping("/{id}")
    @SaCheckPermission("member:update")
    public Result update(@PathVariable(name = "id") String id, @RequestBody MemberDTO entity) {
        // 编辑页证件号/手机号若仍为脱敏形态（未查看明文直接保存）→ 用库中现值回填，避免把打码串写回
        if (SensitiveMasker.isMasked(entity.getIdCardNo()) || SensitiveMasker.isMaskedPhone(entity.getPhone())) {
            MemberDTO db = memberFeign.detail(id);
            if (db != null) {
                if (SensitiveMasker.isMasked(entity.getIdCardNo())) {
                    entity.setIdCardNo(db.getIdCardNo());
                }
                if (SensitiveMasker.isMaskedPhone(entity.getPhone())) {
                    entity.setPhone(db.getPhone());
                }
            }
        }
        return memberFeign.update(id, entity);
    }

    @Operation(summary = "删除会员（逻辑删除）")
    @DeleteMapping("/{id}")
    @SaCheckPermission("member:delete")
    public Result del(@PathVariable(name = "id") String id) {
        return memberFeign.del(id);
    }

    @Operation(summary = "禁用会员")
    @PutMapping("/{id}/disable")
    @SaCheckPermission("member:update")
    public Result disable(@PathVariable(name = "id") String id) {
        return memberFeign.disable(id);
    }

    @Operation(summary = "启用会员")
    @PutMapping("/{id}/enable")
    @SaCheckPermission("member:update")
    public Result enable(@PathVariable(name = "id") String id) {
        return memberFeign.enable(id);
    }
}
