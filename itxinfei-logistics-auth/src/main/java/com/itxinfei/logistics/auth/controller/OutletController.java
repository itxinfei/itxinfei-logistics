package com.itxinfei.logistics.auth.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.auth.common.R;
import com.itxinfei.logistics.auth.dto.OutletAlertVO;
import com.itxinfei.logistics.auth.dto.OutletCapacityVO;
import com.itxinfei.logistics.auth.dto.OutletNearbyVO;
import com.itxinfei.logistics.auth.dto.OutletRelocateDTO;
import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.service.OutletService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/**
 * 村级三级网点查询（K1，《107》§SPEC-4.2）。经网关访问路径 /api/auth/outlet/**。
 *
 * <p>只读接口：三级树、直属下级、容量、县级树、爆仓预警、附近网点。
 * 读接口不设权限码（登录即可读，对齐 OrgController 纪律）；数据可见范围由
 * {@link OutletService} 按当前用户「主机构 + 全部下级」收窄，租户隔离由插件兜底。</p>
 *
 * <p>库存增减走系统内部端点 {@code /internal/outlet/stock}（不在本控制器）；
 * 搬迁 POST /{id}/relocate 为写操作，受权限码 {@code sys:outlet:relocate} 保护。</p>
 */
@RestController
@RequestMapping("/outlet")
@RequiredArgsConstructor
public class OutletController {

    private final OutletService outletService;

    /** 三级网点树；parentId 可空（从根开始） */
    @GetMapping("/tree")
    public R<List<CoreOrg>> tree(@RequestParam(required = false) Long parentId) {
        return R.success(outletService.tree(parentId));
    }

    /** 某网点直属下级 */
    @GetMapping("/{id}/children")
    public R<List<CoreOrg>> children(@PathVariable Long id) {
        return R.success(outletService.children(id));
    }

    /** 网点容量与预警状态 */
    @GetMapping("/{id}/capacity")
    public R<OutletCapacityVO> capacity(@PathVariable Long id) {
        return R.success(outletService.capacity(id));
    }

    /** 某县完整网点树（countyId = dict_area.id） */
    @GetMapping("/county/{countyId}/tree")
    public R<List<CoreOrg>> countyTree(@PathVariable Long countyId) {
        return R.success(outletService.countyTree(countyId));
    }

    /** 爆仓预警列表 */
    @GetMapping("/alert")
    public R<List<OutletAlertVO>> alert() {
        return R.success(outletService.alert());
    }

    /** 附近网点（半径 km，缺省 5，最多 20 条） */
    @GetMapping("/nearby")
    public R<List<OutletNearbyVO>> nearby(@RequestParam BigDecimal latitude,
                                         @RequestParam BigDecimal longitude,
                                         @RequestParam(required = false) BigDecimal radiusKm) {
        return R.success(outletService.nearby(latitude, longitude, radiusKm));
    }

    /** 网点搬家：调整 parent_id（《107》§SPEC-4.2） */
    @PostMapping("/{id}/relocate")
    @SaCheckPermission("sys:outlet:relocate")
    public R<Void> relocate(@PathVariable Long id, @RequestBody OutletRelocateDTO dto) {
        outletService.relocate(id, dto.getParentId());
        return R.success();
    }
}
