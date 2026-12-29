package com.itxinfei.logistics.mapper;

import com.itxinfei.logistics.DTO.DensityDrilldownDTO;
import com.itxinfei.logistics.DTO.DensityDrilldownQueryDTO;
import com.itxinfei.logistics.DTO.DensityQueryDTO;
import com.itxinfei.logistics.DTO.HeatPointDTO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 热力图聚合查询（《92》§SPEC-3 / §4.2）。
 *
 * <p>SQL 见 src/main/resources/mapper/DensityMapper.xml。入参统一 {@code @Param("params")}，
 * 条件必须带 params. 前缀；bbox 分量为空表示不限，禁止用 0 兜底（会把点位过滤到中国南部海面）。</p>
 *
 * <p>STOP 维度不在本 Mapper：依赖 M7 的 iot_track_stay_point，表不存在时服务层返回空数组。</p>
 */
@Mapper
public interface DensityMapper {

    /** TRUCK：每辆车取最新一条定位（MAX(id)），按网格分桶 */
    List<HeatPointDTO> heatmapTruck(@Param("params") DensityQueryDTO dto);

    /** ORDER：寄件地址簿坐标（oms_order 无经纬度列） */
    List<HeatPointDTO> heatmapOrder(@Param("params") DensityQueryDTO dto);

    /** ALARM：告警记录坐标 */
    List<HeatPointDTO> heatmapAlarm(@Param("params") DensityQueryDTO dto);

    /** TERMINAL：sys_org level=3 自提点直接打点 + 爆仓率（不按网格） */
    List<HeatPointDTO> heatmapTerminal(@Param("params") DensityQueryDTO dto);

    List<DensityDrilldownDTO> drilldownTruck(@Param("params") DensityDrilldownQueryDTO dto);

    List<DensityDrilldownDTO> drilldownOrder(@Param("params") DensityDrilldownQueryDTO dto);

    List<DensityDrilldownDTO> drilldownAlarm(@Param("params") DensityDrilldownQueryDTO dto);

    List<DensityDrilldownDTO> drilldownTerminal(@Param("params") DensityDrilldownQueryDTO dto);
}
