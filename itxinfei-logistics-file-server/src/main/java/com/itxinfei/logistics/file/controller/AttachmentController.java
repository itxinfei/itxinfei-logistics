package com.itxinfei.logistics.file.controller;

import com.itxinfei.logistics.config.MinioConfig;
import com.itxinfei.logistics.file.entity.Attachment;
import com.itxinfei.logistics.file.service.AttachmentService;
import com.itxinfei.logistics.file.service.MinioAttachmentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 附件上传/查看/删除。
 *
 * <p>双存储后端：MinIO / rustfs（默认）或本地磁盘（fallback）。
 * 通过 {@code xinfei.file.storage-type} 切换：{@code minio}（默认）/ {@code local}。
 * 所有安全校验（扩展名白名单、文件头魔数、路径遍历防御）在存储分支之前统一执行，
 * 保证不论走哪个后端，安全收口一致。</p>
 *
 * <p>上传契约对齐三端 BFF 的 AttachmentClient（isSingle/id/bizId 为历史兼容位、不落维度）；
 * 查看 URL 经网关匿名路由 /api/file/view/**，token 无法附加到 img src，故 uuid 文件名即访问凭证。</p>
 */
@Slf4j
@RestController
public class AttachmentController {

    private static final Set<String> ALLOWED_EXT = Set.of("jpg", "jpeg", "png", "gif", "webp", "bmp", "pdf");
    private static final Pattern BIZ_TYPE = Pattern.compile("^[a-z0-9-]{1,32}$");
    private static final DateTimeFormatter YYYYMM = DateTimeFormatter.ofPattern("yyyyMM");

    /**
     * 网关注入的操作人 ID 请求头（ForwardSameTokenFilter#USER_ID_HEADER）。
     * 服务间 Feign 由 SameTokenRequestInterceptor 透传同一头，故 BFF 代传与浏览器直连两条链路口径一致。
     */
    private static final String USER_ID_HEADER = "userid";

    /** 存储后端：minio（默认）或 local（本地磁盘 fallback） */
    private final String storageType;
    private final Path uploadRoot;
    private final String localPublicBaseUrl;
    private final String minioPublicBaseUrl;

    /** MinIO 后端（storage-type=minio 时注入） */
    private final MinioAttachmentService minioService;
    private final AttachmentService attachmentService;

    public AttachmentController(
            @Value("${xinfei.file.storage-type:minio}") String storageType,
            @Value("${xinfei.file.upload-root:/data/attachments}") String uploadRoot,
            @Value("${xinfei.file.public-base-url:http://localhost:8760/api/file/view}") String localPublicBaseUrl,
            MinioConfig minioConfig,
            MinioAttachmentService minioService,
            AttachmentService attachmentService) {
        this.storageType = storageType;
        this.uploadRoot = Path.of(uploadRoot).toAbsolutePath().normalize();
        this.localPublicBaseUrl = trimSlash(localPublicBaseUrl);
        this.minioPublicBaseUrl = trimSlash(minioConfig.getPublicBaseUrl());
        this.minioService = minioService;
        this.attachmentService = attachmentService;
    }

    // ==================== 上传 ====================

    @PostMapping("/attachment/upload")
    public Map<String, Object> upload(
            jakarta.servlet.http.HttpServletRequest request,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "isSingle", required = false) Boolean isSingle,
            @RequestParam(value = "id", required = false) Long id,
            @RequestParam(value = "bizId", required = false) String bizId,
            @RequestParam(value = "bizType", required = false, defaultValue = "common") String bizType) throws IOException {

        // ==== 统一安全校验（存储分支无关）====
        if (file.isEmpty()) {
            return body(1, "文件为空", null);
        }
        if (!BIZ_TYPE.matcher(bizType).matches()) {
            return body(1, "非法业务标识", null);
        }
        String original = UriUtils.decode(
                file.getOriginalFilename() == null ? "" : Path.of(file.getOriginalFilename()).getFileName().toString(),
                StandardCharsets.UTF_8);
        String ext = extensionOf(original);
        if (ext == null || !ALLOWED_EXT.contains(ext)) {
            return body(1, "不支持的文件类型，仅允许：" + ALLOWED_EXT, null);
        }
        // A14 纵深防御：内容魔数与扩展名一致性校验，防 HTML/脚本伪装图片扩展名上传（存储型 XSS/Polyglot）
        try (InputStream head = file.getInputStream()) {
            if (!magicMatches(ext, head)) {
                return body(1, "文件内容与扩展名不符", null);
            }
        }

        // ==== 按存储后端分支 ====
        Long uploadBy = currentUserId(request);
        if ("local".equalsIgnoreCase(storageType)) {
            return uploadLocal(file, original, ext, bizType);
        }
        // 默认 MinIO
        return uploadMinio(file, original, bizType, bizId, uploadBy);
    }

    /** MinIO 上传分支 */
    private Map<String, Object> uploadMinio(MultipartFile file, String original, String bizType, String bizId, Long uploadBy) {
        try (InputStream is = file.getInputStream()) {
            String url = attachmentService.upload(
                    original, is, file.getSize(), file.getContentType(),
                    bizType, bizId, uploadBy
            );
            return body(0, "success", url);
        } catch (Exception e) {
            return body(1, "上传失败，请稍后再试", null);
        }
    }

    /** 本地磁盘上传分支（与原实现一致） */
    private Map<String, Object> uploadLocal(MultipartFile file, String original, String ext, String bizType) throws IOException {
        String month = LocalDate.now().format(YYYYMM);
        String filename = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path dir = uploadRoot.resolve(bizType).resolve(month);
        Files.createDirectories(dir);
        // 先落临时文件再原子移动，避免半写文件被 view 读到
        Path tmp = Files.createTempFile(dir, "upload-", ".tmp");
        try (var in = file.getInputStream()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, dir.resolve(filename), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return body(0, "success", localPublicBaseUrl + "/" + bizType + "/" + month + "/" + filename);
    }

    // ==================== 查看 ====================

    /**
     * 匿名查看（路径参数）。经网关路由 /api/file/view/** StripPrefix=2 → 本服务 /view/**；
     * 同时保留 /attachment/view/** 旧形（容器间直连/历史 URL 兼容）。
     */
    @GetMapping({"/view/**", "/attachment/view/**"})
    public ResponseEntity<?> view(jakarta.servlet.http.HttpServletRequest request) {
        String uri = request.getRequestURI();
        String relative = null;
        for (String prefix : new String[]{"/attachment/view/", "/view/"}) {
            int idx = uri.indexOf(prefix);
            if (idx >= 0) {
                relative = uri.substring(idx + prefix.length());
                break;
            }
        }
        if (relative == null || relative.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        if ("local".equalsIgnoreCase(storageType)) {
            return viewLocal(relative);
        }
        // 默认 MinIO：relative 即 objectKey（如 pod/202612/uuid.jpg）
        return viewMinio(relative);
    }

    /** 按附件主键查看（MinIO 后端用；新接口） */
    @GetMapping("/attachment/{id}")
    public ResponseEntity<?> viewById(@PathVariable Long id) {
        if ("local".equalsIgnoreCase(storageType)) {
            return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(body(1, "local 模式不支持按 ID 查看，用路径参数访问", null));
        }
        try {
            Attachment att = attachmentService.getById(id);
            if (att == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body(1, "附件记录不存在", null));
            }
            InputStream is = attachmentService.getObjectById(id);
            MediaType mediaType = guessMedia(extensionOf(att.getOriginalName()));
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header("Cache-Control", "public, max-age=86400")
                    .body(new InputStreamResource(is));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body(1, e.getMessage(), null));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body(1, "查看失败，请稍后再试", null));
        }
    }

    /** MinIO 查看分支（路径参数 → objectKey） */
    private ResponseEntity<?> viewMinio(String objectKey) {
        try {
            InputStream is = minioService.getObject(objectKey);
            String filename = objectKey.contains("/")
                    ? objectKey.substring(objectKey.lastIndexOf('/') + 1)
                    : objectKey;
            MediaType mediaType = guessMedia(extensionOf(filename));
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header("Cache-Control", "public, max-age=86400")
                    .body(new InputStreamResource(is));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body(1, "附件不存在或已被删除", null));
        }
    }

    /** 本地磁盘查看分支（与原实现一致） */
    private ResponseEntity<FileSystemResource> viewLocal(String relative) {
        Path target = uploadRoot.resolve(relative).normalize();
        // 路径遍历防御：target 必须在 uploadRoot 下
        if (!target.startsWith(uploadRoot) || !Files.isRegularFile(target)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        String filename = target.getFileName() == null ? "" : target.getFileName().toString();
        MediaType mediaType = guessMedia(extensionOf(filename));
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header("Cache-Control", "public, max-age=86400")
                .body(new FileSystemResource(target));
    }

    // ==================== 删除 ====================

    /**
     * 删除附件。
     * <p>MinIO 后端按主键删（attachment/{id}），local 后端仍禁用（见 P0 安全收口说明）。</p>
     */
    @DeleteMapping("/attachment/{id}")
    public Map<String, Object> delete(jakarta.servlet.http.HttpServletRequest request,
                                      @PathVariable Long id) {
        if ("local".equalsIgnoreCase(storageType)) {
            return body(1, "local 模式下删除能力已停用，请走 MinIO 模式或手动清理磁盘", null);
        }
        Attachment att = attachmentService.getById(id);
        if (att == null) {
            return body(1, "附件记录不存在", null);
        }
        String denied = ownerDeniedReason(att, currentUserId(request));
        if (denied != null) {
            log.warn("[Attachment] 拒绝删除: id={}, owner={}, requester={}, reason={}",
                    id, att.getUploadBy(), currentUserId(request), denied);
            return body(1, denied, null);
        }
        try {
            attachmentService.delete(id);
            return body(0, "success", null);
        } catch (Exception e) {
            return body(1, "删除失败，请稍后再试", null);
        }
    }

    /**
     * 按 URL 删除（兼容旧 filePath 参数；解析出 objectKey 后查 attachment 表删）。
     */
    @DeleteMapping("/attachment")
    public Map<String, Object> deleteByUrl(jakarta.servlet.http.HttpServletRequest request,
                                           @RequestParam("filePath") String filePath) {
        if ("local".equalsIgnoreCase(storageType)) {
            return body(1, "local 模式下删除能力已停用，请走 MinIO 模式或手动清理磁盘", null);
        }
        Attachment att = attachmentService.getByUploadUrl(filePath);
        if (att == null) {
            return body(1, "未找到对应附件记录", null);
        }
        String denied = ownerDeniedReason(att, currentUserId(request));
        if (denied != null) {
            log.warn("[Attachment] 拒绝按URL删除: objectKey={}, owner={}, requester={}, reason={}",
                    att.getObjectKey(), att.getUploadBy(), currentUserId(request), denied);
            return body(1, denied, null);
        }
        try {
            attachmentService.delete(att.getId());
            return body(0, "success", null);
        } catch (Exception e) {
            return body(1, "删除失败，请稍后再试", null);
        }
    }

    /**
     * 归属校验：只有上传人本人可删。
     *
     * <p>存量数据 upload_by 为 null（本功能上线前的历史附件）没有可校验的归属，一律拒绝在线删除——
     * fail-close，避免「任意登录用户拿到 URL 即可删他人附件」。管理端目前没有可用的角色信号通道，
     * 因此不做「管理端代删」放行，历史残留只能走数据库/对象存储治理。</p>
     *
     * @return 允许删除返回 null；否则返回拒绝原因
     */
    private static String ownerDeniedReason(Attachment att, Long requesterId) {
        if (requesterId == null) {
            return "未获取到操作人身份，无法删除附件";
        }
        if (att.getUploadBy() == null) {
            return "该附件为历史数据、无上传人记录，不支持在线删除";
        }
        if (!requesterId.equals(att.getUploadBy())) {
            return "无权删除他人附件";
        }
        return null;
    }

    /** 读取网关注入的操作人 ID（userid 头）；缺失或格式非法返回 null */
    private static Long currentUserId(jakarta.servlet.http.HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String raw = request.getHeader(USER_ID_HEADER);
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("[Attachment] userid 头格式非法，按未识别处理: {}", raw);
            return null;
        }
    }

    // ==================== 工具方法 ====================

    private static String extensionOf(String filename) {
        if (filename == null) {
            return null;
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return null;
        }
        String ext = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
        return ext.matches("[a-z0-9]{1,8}") ? ext : null;
    }

    /**
     * 文件头魔数校验：真实内容与扩展名一致才放行（A14 纵深防御）。
     * 各格式头部均由格式规范强制：jpg=FF D8 FF、png=89 50 4E 47、gif=GIF87a/89a、
     * webp=RIFF....WEBP、bmp=BM、pdf=%PDF-（规范允许头部前有少量字节，扫描前 1KB）。
     */
    private static boolean magicMatches(String ext, InputStream in) throws IOException {
        byte[] head = in.readNBytes(1024);
        return switch (ext) {
            case "jpg", "jpeg" -> head.length >= 3
                    && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF;
            case "png" -> head.length >= 8
                    && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G';
            case "gif" -> head.length >= 6 && head[0] == 'G' && head[1] == 'I' && head[2] == 'F'
                    && head[3] == '8' && (head[4] == '7' || head[4] == '9') && head[5] == 'a';
            case "webp" -> head.length >= 12
                    && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                    && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P';
            case "bmp" -> head.length >= 2 && head[0] == 'B' && head[1] == 'M';
            case "pdf" -> indexOf(head, "%PDF-".getBytes(StandardCharsets.US_ASCII)) >= 0;
            default -> false;
        };
    }

    /** 子序列查找（head 中定位 pattern 首次出现位置，无则 -1） */
    private static int indexOf(byte[] data, byte[] pattern) {
        if (data.length < pattern.length) {
            return -1;
        }
        outer:
        for (int i = 0; i <= data.length - pattern.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static MediaType guessMedia(String ext) {
        if (ext == null) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        return switch (ext) {
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG;
            case "png" -> MediaType.IMAGE_PNG;
            case "gif" -> MediaType.IMAGE_GIF;
            case "webp" -> MediaType.parseMediaType("image/webp");
            case "bmp" -> MediaType.parseMediaType("image/bmp");
            case "pdf" -> MediaType.APPLICATION_PDF;
            default -> MediaType.APPLICATION_OCTET_STREAM;
        };
    }

    private static String trimSlash(String url) {
        return (url != null && url.endsWith("/")) ? url.substring(0, url.length() - 1) : url;
    }

    private static Map<String, Object> body(int code, String msg, String data) {
        return Map.of("code", code, "msg", msg, "data", data == null ? "" : data);
    }
}
