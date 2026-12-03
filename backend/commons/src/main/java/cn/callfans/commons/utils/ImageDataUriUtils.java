package cn.callfans.commons.utils;

import java.util.Base64;

/**
 * 图片 data URI 归一化工具。
 * <p>
 * 历史数据里存在两类会导致前端图标裂图的值：
 * 1. 只存了裸 base64（缺少 {@code data:image/xxx;base64,} 前缀）；
 * 2. MIME 声明与实际字节不符（例如声明 png，实际是 webp/jpeg）。
 * <p>
 * 本工具按文件头魔数识别真实图片格式，统一输出合法的 data URI。
 */
public final class ImageDataUriUtils {

    private static final String DATA_PREFIX = "data:";

    /**
     * 嗅探文件头需要的 base64 字符数（按 4 的整数倍截取，保证可独立解码）
     */
    private static final int SNIFF_CHARS = 24;

    private ImageDataUriUtils() {
    }

    /**
     * 把任意来源的图标值归一化成合法的 data URI。
     * <p>
     * 支持三种输入：http(s)/相对路径链接、已带 data URI 前缀的值、裸 base64。
     * 链接原样返回；data URI 前缀与实际格式不符时按真实格式重写；裸 base64 无法识别时返回 {@code null}。
     */
    public static String toDataUri(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        // 已经是链接的，原样返回，交给前端加载
        if (value.startsWith("http://") || value.startsWith("https://")
                || value.startsWith("//") || value.startsWith("/")) {
            return value;
        }

        if (value.startsWith(DATA_PREFIX)) {
            int comma = value.indexOf(',');
            if (comma < 0 || comma == value.length() - 1) {
                return value;
            }
            String meta = value.substring(0, comma).toLowerCase();
            String payload = value.substring(comma + 1).replaceAll("\\s", "");
            String mime = sniffMime(decodePrefix(payload));
            if (mime == null) {
                // 无法识别（如 svg / 非 base64 编码的 data URI），保持原值交给前端
                return value;
            }
            if (meta.contains(mime)) {
                // MIME 与实际字节一致，原样返回，避免无谓的重新编码
                return value;
            }
            return DATA_PREFIX + mime + ";base64," + payload;
        }

        // 裸 base64：识别真实格式后补全前缀
        String payload = value.replaceAll("\\s", "");
        String mime = sniffMime(decodePrefix(payload));
        if (mime == null) {
            return null;
        }
        return DATA_PREFIX + mime + ";base64," + payload;
    }

    /**
     * 把图片字节转成 data URI；不是可识别的位图时返回 {@code null}。
     */
    public static String fromBytes(byte[] data) {
        String mime = sniffMime(data);
        if (mime == null) {
            return null;
        }
        return DATA_PREFIX + mime + ";base64," + Base64.getEncoder().encodeToString(data);
    }

    /**
     * 判断字节是否为可识别的位图。
     */
    public static boolean isBitmap(byte[] data) {
        return sniffMime(data) != null;
    }

    /**
     * 只解码 base64 的前若干个字符用于识别文件头，避免为校验 MIME 把整张图解码一遍。
     */
    private static byte[] decodePrefix(String base64) {
        int len = Math.min(base64.length(), SNIFF_CHARS);
        len -= len % 4;
        if (len <= 0) {
            return new byte[0];
        }
        try {
            return Base64.getDecoder().decode(base64.substring(0, len));
        } catch (IllegalArgumentException e) {
            return new byte[0];
        }
    }

    private static String sniffMime(byte[] data) {
        if (data == null || data.length < 4) {
            return null;
        }
        if ((data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') {
            return "image/png";
        }
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8') {
            return "image/gif";
        }
        if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return "image/webp";
        }
        if (data[0] == 'B' && data[1] == 'M') {
            return "image/bmp";
        }
        if ((data[0] & 0xFF) == 0x00 && (data[1] & 0xFF) == 0x00 && data[3] == 0x00
                && ((data[2] & 0xFF) == 0x01 || (data[2] & 0xFF) == 0x02)) {
            return "image/x-icon";
        }
        return null;
    }
}
