package cn.callfans.mobile.api.service.app.util;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;

/**
 * 安装包对象名工具。
 * <p>
 * 安装包上传到对象存储时，原始文件名会撞车（不同应用都叫 {@code app.apk}），
 * 这里给对象名加上时间戳与随机串，保证每个安装包在存储里都是独立对象；
 * 后缀保持不变，安装脚本按 {@code .apk}/{@code .xapk} 后缀分流。
 *
 * @author everyBody
 */
public class ApkObjectNameUtil {

    /**
     * 随机串长度
     */
    private static final int RANDOM_LENGTH = 5;

    private ApkObjectNameUtil() {
    }

    /**
     * 生成唯一的安装包对象名。
     *
     * @param originalFilename 原始文件名（如 {@code wechat.apk}）
     * @return 唯一对象名（如 {@code 1712345678901_a1b2c_wechat.apk}）
     */
    public static String uniqueObjectName(String originalFilename) {
        String filename = StrUtil.blankToDefault(originalFilename, "app.apk");
        return System.currentTimeMillis() + "_" + RandomUtil.randomString(RANDOM_LENGTH) + "_" + filename;
    }

    /**
     * 给对象名拼上对象前缀。
     * <p>
     * 对象存储里安装包可能放在某个目录下（形如 {@code direct-app/xxx.apk}），
     * 这里把前缀规范化（去掉首尾斜杠）后再拼接，前缀为空时原样返回。
     *
     * @param prefix    对象前缀，可为空
     * @param fileName  文件名
     * @return 带前缀的对象名
     */
    public static String objectName(String prefix, String fileName) {
        String name = StrUtil.blankToDefault(fileName, "app.apk");
        if (StrUtil.isBlank(prefix)) {
            return name;
        }
        String normalized = prefix.trim();
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (StrUtil.isBlank(normalized)) {
            return name;
        }
        return normalized + "/" + name;
    }
}
