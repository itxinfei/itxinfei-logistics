package com.itxinfei.logistics.util;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.RoleDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.common.utils.Constant;
import com.itxinfei.logistics.constant.StaticStation;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.RoleFeign;
import com.itxinfei.logistics.vo.*;
import org.springframework.beans.BeanUtils;

import java.util.*;

public class DriverBeanUtil {
    public static SysUserVo parseUser2Vo(UserDTO user, RoleFeign roleFeign, OrgFeign orgFeign) {
        SysUserVo vo = new SysUserVo();
        //填充基本信息
        vo.setUserId(String.valueOf(user.getId()));
        vo.setAvatar(user.getAvatar());
        vo.setEmail(user.getEmail());
        vo.setMobile(user.getMobile());
        vo.setUsername(user.getAccount());
        vo.setName(user.getName());
        // 员工编号自动生成：EMP + 用户ID（左补零至至少8位，保留完整ID，唯一）
        vo.setWorkNumber(generateWorkNumber(user));
        //处理角色信息
        if (roleFeign != null) {
            List<RoleDTO> result = roleFeign.list(user.getId());
            List<RoleVo> roles = new ArrayList<>();
            if (result != null) {
                result.forEach(role -> roles.add(parseRole2Vo(role)));
            }
            vo.setRoles(roles);
        }
        //处理所属机构信息
        if (orgFeign != null && user.getOrgId() != null && user.getOrgId() != 0) {
            OrgDTO result = orgFeign.get(user.getOrgId());
            if (result != null) {
                vo.setAgency(parseOrg2SimpleVo(result));
            }
        }
        //处理岗位信息
        if (user.getStationId() != null && user.getStationId() != 0) {
            if (StaticStation.COURIER_ID.equals(user.getStationId())) {
                vo.setStation(Constant.UserStation.COURIER.getStation());
                vo.setStationName(Constant.UserStation.COURIER.getName());
            } else if (StaticStation.DRIVER_ID.equals(user.getStationId())) {
                vo.setStation(Constant.UserStation.DRIVER.getStation());
                vo.setStationName(Constant.UserStation.DRIVER.getName());
            } else {
                vo.setStation(Constant.UserStation.PERSONNEL.getStation());
                vo.setStationName(Constant.UserStation.PERSONNEL.getName());
            }
        }
        return vo;
    }

    /**
     * 角色数据模型转换
     *
     * @param role
     * @return
     */
    public static RoleVo parseRole2Vo(RoleDTO role) {
        RoleVo vo = new RoleVo();
        vo.setId(String.valueOf(role.getId()));
        vo.setName(role.getName());
        return vo;
    }


    public static AgencySimpleVo parseOrg2SimpleVo(OrgDTO org) {
        AgencySimpleVo vo = new AgencySimpleVo();
        vo.setId(String.valueOf(org.getId()));
        vo.setName(org.getName());
        return vo;
    }

    public static DriverAreaSimpleVo parseArea2Vo(AreaDTO area) {
        DriverAreaSimpleVo vo = new DriverAreaSimpleVo();
        if (area != null && area.getId() != null) {
            BeanUtils.copyProperties(area, vo);
            vo.setId(String.valueOf(area.getId()));
        }
        return vo;
    }

    /**
     * 员工编号自动生成：EMP + 用户ID（左补零至至少8位，保留完整ID，保证唯一）
     *
     * @param user 用户
     * @return 员工编号
     */
    private static String generateWorkNumber(UserDTO user) {
        if (user == null || user.getId() == null) {
            return "";
        }
        // 全ID左补零到至少8位，保留完整ID，保证不同用户ID不会映射为相同员工编号
        String idStr = String.valueOf(user.getId());
        return "EMP" + String.format("%8s", idStr).replace(' ', '0');
    }
}
