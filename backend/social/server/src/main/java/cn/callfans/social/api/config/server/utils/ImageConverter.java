package cn.callfans.social.api.config.server.utils;

import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.util.HashMap;
import java.util.Map;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年09月22日 19:06
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class ImageConverter{

    // 常见图片类型的魔数签名
    private static final Map<String, String> MAGIC_NUMBERS = new HashMap<>();
    static {
        MAGIC_NUMBERS.put("FFD8FF", "image/jpeg"); // JPEG
        MAGIC_NUMBERS.put("89504E47", "image/png"); // PNG
        MAGIC_NUMBERS.put("47494638", "image/gif"); // GIF
        MAGIC_NUMBERS.put("52494646", "image/webp"); // WEBP (RIFF)
        MAGIC_NUMBERS.put("3C3F786D", "image/svg+xml"); // SVG
        MAGIC_NUMBERS.put("424D", "image/bmp"); // BMP
    }

    /**
     * 将网络图片转换为 MultipartFile（无Content-Type处理）
     */
    public static MultipartFile convertToMultipartFile(String imageUrl, String fileName) throws IOException {
        // 验证URL格式
        if (!isValidUrl(imageUrl)) {
            throw new IllegalArgumentException("Invalid image URL format");
        }

        // 打开网络连接
        URL url = new URL(imageUrl);
        URLConnection connection = url.openConnection();
        connection.setRequestProperty("User-Agent", "Mozilla/5.0");

        try (InputStream inputStream = connection.getInputStream()) {
            // 读取图片数据到字节数组
            byte[] bytes = inputStream.readAllBytes();

            // 检测内容类型
            String contentType = detectContentType(bytes);

            // 处理文件名
            String finalFileName = determineFileName(fileName, imageUrl, contentType);

            // 创建 MultipartFile 对象
            return new MockMultipartFile(
                    "file",           // 表单字段名
                    finalFileName,    // 文件名
                    contentType,      // 内容类型
                    bytes             // 文件内容
            );
        }
    }

    /**
     * 检测图片内容类型
     */
    private static String detectContentType(byte[] bytes) {
        // 1. 尝试通过魔数检测
        String magicType = detectByMagicNumber(bytes);
        if (magicType != null) {
            return magicType;
        }

        // 2. 尝试通过文件扩展名检测
        String extType = detectByExtension(bytes);
        if (extType != null) {
            return extType;
        }

        // 3. 默认类型
        return "application/octet-stream";
    }

    /**
     * 通过魔数检测文件类型
     */
    private static String detectByMagicNumber(byte[] bytes) {
        if (bytes.length < 8) return null;

        // 构建十六进制字符串
        StringBuilder hexBuilder = new StringBuilder();
        for (int i = 0; i < Math.min(8, bytes.length); i++) {
            hexBuilder.append(String.format("%02X", bytes[i] & 0xFF));
        }
        String hexSignature = hexBuilder.toString();

        // 检查已知的魔数
        for (Map.Entry<String, String> entry : MAGIC_NUMBERS.entrySet()) {
            if (hexSignature.startsWith(entry.getKey())) {
                return entry.getValue();
            }
        }

        return null;
    }

    /**
     * 通过文件扩展名检测类型（备选方案）
     */
    private static String detectByExtension(byte[] bytes) {
        // 这里实际上无法仅通过字节确定扩展名
        // 此方法作为备选，实际应用中应结合其他信息
        return null;
    }

    /**
     * 确定最终文件名
     */
    private static String determineFileName(String fileName, String imageUrl, String contentType) {
        // 优先使用传入的文件名
        if (fileName != null && !fileName.isEmpty()) {
            return fileName;
        }

        // 从URL提取文件名
        String urlFileName = extractFileNameFromUrl(imageUrl);

        // 如果没有扩展名，尝试添加扩展名
        if (!urlFileName.contains(".")) {
            String extension = getExtensionFromContentType(contentType);
            if (extension != null) {
                urlFileName += "." + extension;
            }
        }

        return urlFileName;
    }

    /**
     * 从内容类型获取扩展名
     */
    private static String getExtensionFromContentType(String contentType) {
        if (contentType == null) return null;

        switch (contentType) {
            case "image/jpeg": return "jpg";
            case "image/png": return "png";
            case "image/gif": return "gif";
            case "image/webp": return "webp";
            case "image/svg+xml": return "svg";
            case "image/bmp": return "bmp";
            default: return "bin";
        }
    }

    // 辅助方法保持不变...
    private static boolean isValidUrl(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    private static String extractFileNameFromUrl(String imageUrl) {
        String path = imageUrl.substring(imageUrl.lastIndexOf('/') + 1);
        int queryIndex = path.indexOf('?');
        return (queryIndex > 0) ? path.substring(0, queryIndex) : path;
    }
}

