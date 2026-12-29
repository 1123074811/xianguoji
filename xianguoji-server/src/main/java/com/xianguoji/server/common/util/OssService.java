package com.xianguoji.server.common.util;

import com.aliyun.oss.OSS;
import com.aliyun.oss.model.ObjectMetadata;
import com.xianguoji.server.common.config.OssProperties;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.common.service.SecurityEventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OssService {

    private final ObjectProvider<OSS> ossProvider;

    @Value("${xianguoji.upload.local:false}")
    private boolean localStorage;

    @Value("${xianguoji.upload.base-dir}")
    private String uploadBaseDir;

    @Value("${xianguoji.upload.domain}")
    private String uploadDomain;

    private final OssProperties props;
    private final SecurityEventService securityEventService;

    // S-10: 允许的文件扩展名白名单
    private static final Set<String> ALLOWED_EXT = Set.of("jpg", "jpeg", "png", "webp", "gif");

    // S-10: 允许的 MIME 类型白名单
    private static final Set<String> ALLOWED_MIME = Set.of(
            "image/jpeg", "image/png", "image/webp", "image/gif"
    );

    // S-10: magic number 前缀映射（十六进制）
    private static final Map<String, String> MAGIC_NUMBERS = Map.of(
            "jpg",  "FFD8FF",
            "jpeg", "FFD8FF",
            "png",  "89504E47",
            "gif",  "47494638",
            "webp", "52494646"
    );

    @Value("${xianguoji.upload.max-size-mb:10}")
    private int maxSizeMb;

    public void validateImage(MultipartFile file, String ext, String contentType) {
        // S-10: 扩展名白名单校验
        if (ext == null || !ALLOWED_EXT.contains(ext.toLowerCase())) {
            log.warn("[S-10] 不支持的文件扩展名: ext={}", ext);
            throw new BizException(ResultCode.PARAM_ERROR, "不支持的文件类型");
        }

        // S-10: MIME 类型校验
        if (contentType != null && !ALLOWED_MIME.contains(contentType.toLowerCase())) {
            log.warn("[S-10] 不支持的MIME类型: contentType={}", contentType);
            throw new BizException(ResultCode.PARAM_ERROR, "不支持的文件类型");
        }

        String expectedType = "image/" + ("jpg".equalsIgnoreCase(ext) ? "jpeg" : ext.toLowerCase(java.util.Locale.ROOT));
        if (contentType==null || !expectedType.equalsIgnoreCase(contentType))
            throw new BizException(ResultCode.PARAM_ERROR,"文件格式与扩展名不匹配");

        // S-10: 文件大小校验
        long maxBytes = (long) maxSizeMb * 1024 * 1024;
        if (file.getSize() > maxBytes) {
            throw new BizException(ResultCode.PARAM_ERROR, "文件大小超出限制（最大" + maxSizeMb + "MB）");
        }

        // S-10: magic number 校验（真实文件类型）
        try (InputStream in = file.getInputStream()) {
            byte[] header = new byte[12];
            int read = in.readNBytes(header,0,header.length);
            if (read < header.length) {
                throw new BizException(ResultCode.PARAM_ERROR, "文件内容异常");
            }
            String hexHeader = bytesToHex(header).toUpperCase();
            String expectedMagic = MAGIC_NUMBERS.get(ext.toLowerCase());
            if (expectedMagic != null && !hexHeader.startsWith(expectedMagic)) {
                log.warn("[S-10] 文件magic number不匹配: ext={}, header={}", ext, hexHeader.substring(0, Math.min(16, hexHeader.length())));
                securityEventService.log("UPLOAD_MISMATCH", "", "ext=" + ext + " header=" + hexHeader.substring(0, 16));
                throw new BizException(ResultCode.PARAM_ERROR, "文件内容与扩展名不匹配");
            }
            if ("webp".equalsIgnoreCase(ext) && !hexHeader.substring(16, Math.min(24, hexHeader.length())).equals("57454250")) {
                log.warn("[S-10] WebP文件格式不匹配: header={}", hexHeader.substring(0, Math.min(24, hexHeader.length())));
                securityEventService.log("UPLOAD_MISMATCH", "", "ext=" + ext + " header=" + hexHeader.substring(0, 16));
                throw new BizException(ResultCode.PARAM_ERROR, "文件内容与扩展名不匹配");
            }
        } catch (IOException e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "文件校验失败");
        }
    }

    public String upload(MultipartFile file, String dir, String ext, String contentType) {
        validateImage(file,ext,contentType);

        // S-10: 文件名一律用 UUID，绝不使用用户传入名（防路径穿越和 XSS）
        String datePath = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String fileName = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        String key = (dir == null || dir.isBlank() ? "upload" : dir.replaceAll("^/+|/+$", ""))
                + "/" + datePath + "/" + fileName;

        if (localStorage) {
            Path base = Path.of(uploadBaseDir).toAbsolutePath().normalize();
            Path target = base.resolve(key).normalize();
            if (!target.startsWith(base)) throw new BizException(ResultCode.PARAM_ERROR, "无效上传路径");
            try (InputStream in = file.getInputStream()) {
                Files.createDirectories(target.getParent());
                Files.copy(in, target);
                return uploadDomain.replaceAll("/+$", "") + "/" + key;
            } catch (IOException e) {
                log.error("本地上传失败", e);
                throw new BizException(ResultCode.INTERNAL_ERROR, "文件上传失败");
            }
        }

        OSS ossClient = ossProvider.getIfAvailable();
        if (ossClient == null) throw new BizException(ResultCode.INTERNAL_ERROR, "未配置文件存储服务");
        ObjectMetadata meta = new ObjectMetadata();
        meta.setContentLength(file.getSize());
        if (contentType != null) meta.setContentType(contentType);

        try (InputStream in = file.getInputStream()) {
            ossClient.putObject(props.getBucket(), key, in, meta);
        } catch (IOException e) {
            log.error("OSS上传失败", e);
            throw new BizException(ResultCode.INTERNAL_ERROR, "文件上传失败");
        }
        return buildUrl(key);
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }

    public String deliveryProof(String url) {
        if (url == null || url.isBlank()) return null;
        String base = localStorage ? uploadDomain.replaceAll("/+$", "") + "/" : buildUrl("");
        String key = url.startsWith(base) ? url.substring(base.length()) :
                localStorage && url.startsWith("/static/") ? url.substring("/static/".length()) : "";
        if (url.length()>500 || !key.matches("admin/[0-9]{4}/[0-9]{2}/[0-9]{2}/[a-f0-9]{32}[.](jpg|jpeg|png|webp|gif)"))
            throw new BizException(ResultCode.PARAM_ERROR, "请使用本站上传的交付凭证");
        return localStorage ? "/static/" + key : url;
    }

    private String buildUrl(String key) {
        if (props.getDomain() != null && !props.getDomain().isBlank()) {
            return props.getDomain().replaceAll("/+$", "") + "/" + key;
        }
        return "https://" + props.getBucket() + "." + props.getEndpoint() + "/" + key;
    }
}
