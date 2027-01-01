package com.itxinfei.logistics.controller;


import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.DriverAttachmentClient;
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
public class DriverAttachmentController {

    private final DriverAttachmentClient attachmentClient;


    public DriverAttachmentController(DriverAttachmentClient attachmentClient) {
        this.attachmentClient = attachmentClient;
    }

    @Operation(summary = "文件上传")
    @ResponseBody
    @PostMapping("upload")
    public Object upload(@RequestParam(value = "file") MultipartFile file) {
        log.info("上传附件");
        // file-server 经 Feign/解包后通常直接给可访问 URL 字符串；这里统一包成 {code:0,data:url}，
        // 与前端 uni.uploadFile 期望的 Result 契约对齐（裸文本会让前端 JSON.parse 失败，
        // 出现“文件其实上传成功、页面却提示失败、无法提交”的假失败）。
        Object raw = attachmentClient.upload(file, false, null, null, "driver");
        String url = null;
        if (raw instanceof String s) {
            url = s.trim();
        } else if (raw instanceof java.util.Map<?, ?> m) {
            Object d = m.get("data");
            if (d instanceof String ds) {
                url = ds;
            } else if (m.get("url") instanceof String us) {
                url = us;
            }
        }
        if (url == null || url.isBlank() || url.startsWith("{")) {
            log.error("附件上传返回无法识别: {}", raw);
            return Result.error("附件上传失败：未获取到访问地址");
        }
        Result ok = Result.ok();
        ok.put("data", url);
        return ok;
    }
}
