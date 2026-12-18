/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入请求 DTO
 */
package com.itxinfei.logistics.DTO;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 批量导入请求（FEAT-002）：预检与提交共用同一入参。
 *
 * <p>两段式：先 preview（不落库、只校验+试算），确认后再 submit（落批次+逐行建单）。
 * operatorId 由 BFF 从登录态解析后传入，oms 不读认证上下文。</p>
 */
@Data
public class OrderImportRequestDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 导入文件名（原样记录，仅留痕）
     */
    private String filename;

    /**
     * 操作人id（sys_user.id）
     */
    private Long operatorId;

    /**
     * 数据行（一行一单一货）
     */
    @NotEmpty(message = "导入数据不能为空")
    private List<@NotNull OrderImportRowDTO> rows;
}
