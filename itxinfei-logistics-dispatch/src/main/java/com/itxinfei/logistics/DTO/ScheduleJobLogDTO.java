/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics
 */

package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.entity.ScheduleJobLogEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 定时任务日志
 *
 * @author itxinfei（心飞为你飞）
 * @since 1.0.0
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "定时任务日志")
public class ScheduleJobLogDTO extends ScheduleJobLogEntity {

    List<OrderClassifyLogDTO> orderClassifyLogDTOS;
}
