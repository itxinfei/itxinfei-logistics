package com.itxinfei.logistics.controller;


import com.itxinfei.logistics.feign.CustomerAttachmentClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;

/**
 * <p>
 * 运单表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-03-19
 */
@Slf4j
@Tag(name = "文件上传")
@Controller
@RequestMapping("attachment")
public class CustomerAttachmentController {

    private final CustomerAttachmentClient attachmentClient;


    public CustomerAttachmentController(CustomerAttachmentClient attachmentClient) {
        this.attachmentClient = attachmentClient;
    }

    @Operation(summary = "文件上传")
    @ResponseBody
    @PostMapping("upload")
    public Object upload(@RequestParam(value = "file") MultipartFile file) {
        log.info("上传附件");
        return attachmentClient.upload(file, false, null, null, "customer");
    }
}
