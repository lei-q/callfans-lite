package cn.callfans.social.api.config.server.service.screenshot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link ProjectScreenshotExportService#toObjectName} 单测 —— 视图路径前缀剥离。
 * <p>
 * 背景：线上 exportScreenshot 拉取的图片全部显示"[截图获取失败]"。根因是
 * {@code aiPhotos.file} 存的是写入侧拼的视图路径
 * {@code "social/oss/view/RPA_AI_PHOTO_xxx.png"}，但
 * {@link com.gy.oss.OssUtil#getObject(String, String)} 把 fileKey 当 MinIO
 * 真实对象名查找 —— 真实对象名是 {@code "RPA_AI_PHOTO_xxx.png"}（无前缀），
 * 所以 MinIO NoSuchKey → fetchImage 返回 null → 单元填"[截图获取失败]"。
 * <p>
 * 修复：在 fetchImage 内部把视图路径剥成 objectName 再调 MinIO。本测试覆盖
 * toObjectName 在各种输入下的剥离行为。
 */
class ProjectScreenshotExportServicePathTest {

    @Test
    @DisplayName("带视图路径前缀 → 剥掉前缀返回真实对象名")
    void stripsViewPathPrefix() {
        assertEquals("RPA_AI_PHOTO_1786155318905_recovery_0.png",
                ProjectScreenshotExportService.toObjectName(
                        "social/oss/view/RPA_AI_PHOTO_1786155318905_recovery_0.png"));
    }

    @Test
    @DisplayName("已是不带前缀的对象名 → 原样返回（兼容未来写入侧不再拼前缀）")
    void noPrefixReturnsAsIs() {
        assertEquals("RPA_AI_PHOTO_xxx.png",
                ProjectScreenshotExportService.toObjectName("RPA_AI_PHOTO_xxx.png"));
    }

    @Test
    @DisplayName("null 输入 → 返回 null（不抛 NPE）")
    void nullInputReturnsNull() {
        assertNull(ProjectScreenshotExportService.toObjectName(null));
    }

    @Test
    @DisplayName("空字符串 → 返回空字符串（fetchImage 上层 StrUtil.isBlank 兜底成 null）")
    void emptyInputReturnsEmpty() {
        assertEquals("", ProjectScreenshotExportService.toObjectName(""));
    }

    @Test
    @DisplayName("类似但不同的前缀 → 不误剥（仅严格匹配 OSS_VIEW_PATH_PREFIX）")
    void similarButDifferentPrefixUntouched() {
        // 仅前缀完全等于 "social/oss/view/" 才剥；"social/oss/view2/" 等不动
        assertEquals("social/oss/view2/RPA_AI_PHOTO_xxx.png",
                ProjectScreenshotExportService.toObjectName(
                        "social/oss/view2/RPA_AI_PHOTO_xxx.png"));
    }

    @Test
    @DisplayName("OSS_VIEW_PATH_PREFIX 常量值固定（防止以后误改触发线上拉取失败）")
    void ossViewPathPrefixStable() {
        assertEquals("social/oss/view/", ProjectScreenshotExportService.OSS_VIEW_PATH_PREFIX);
    }

    @Test
    @DisplayName("ZIP 失败汇总文件名固定（前端可能按这个名字解析，需稳定）")
    void manifestEntryNameStable() {
        assertEquals("_MANIFEST.txt", ProjectScreenshotExportService.MANIFEST_ENTRY_NAME);
    }
}
