package cn.callfans.social.api.config.server.service.screenshot;

import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ProjectScreenshotExportService#toUploadTaskDocuments} 单测。
 * <p>
 * 背景：线上 exportScreenshot 抛
 * "java.lang.ClassCastException: LinkedHashMap cannot be cast to UploadTaskDocument"
 * 根因是 MyBatis-Plus 3.5.5 JacksonTypeHandler 在 {@code List<X>} 字段上丢泛型，
 * 反序列化结果是 {@code List<LinkedHashMap>}。本测试覆盖兜底转换在各种输入下的行为。
 */
class ProjectScreenshotExportServiceConvertTest {

    private ProjectScreenshotExportService service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        service = new ProjectScreenshotExportService();
        ReflectionTestUtils.setField(service, "objectMapper", objectMapper);
    }

    @Test
    @DisplayName("null 输入 → 返回 null（不抛 NPE）")
    void nullInputReturnsNull() throws Exception {
        List<UploadDevicePicBO.UploadTaskDocument> result = invoke(null);
        assertNull(result);
    }

    @Test
    @DisplayName("LinkedHashMap 输入 → 按 schema 转换每条")
    void linkedHashMapInputConverted() throws Exception {
        Map<String, Object> raw1 = new LinkedHashMap<>();
        raw1.put("file", "minio/path/1.jpg");
        raw1.put("fileName", "1.jpg");
        raw1.put("fileOriginalName", "RPA_AI_PHOTO_1.jpg");

        Map<String, Object> raw2 = new LinkedHashMap<>();
        raw2.put("file", "minio/path/2.jpg");
        raw2.put("fileName", "2.jpg");
        raw2.put("fileOriginalName", "RPA_AI_PHOTO_2.jpg");

        List<UploadDevicePicBO.UploadTaskDocument> result = invoke(Arrays.asList(raw1, raw2));

        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals("minio/path/1.jpg", result.get(0).getFile());
        assertEquals("1.jpg", result.get(0).getFileName());
        assertEquals("RPA_AI_PHOTO_1.jpg", result.get(0).getFileOriginalName());
        assertEquals("minio/path/2.jpg", result.get(1).getFile());
    }

    @Test
    @DisplayName("已是强类型 UploadTaskDocument → no-op 直接返回")
    void typedInputPassThrough() throws Exception {
        UploadDevicePicBO.UploadTaskDocument doc = UploadDevicePicBO.UploadTaskDocument.builder()
                .file("minio/x.jpg")
                .fileName("x.jpg")
                .fileOriginalName("RPA_x.jpg")
                .build();

        List<UploadDevicePicBO.UploadTaskDocument> result = invoke(Arrays.asList(doc));

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("minio/x.jpg", result.get(0).getFile());
    }

    @Test
    @DisplayName("空 List 输入 → 返回空 List")
    void emptyInputReturnsEmpty() throws Exception {
        List<UploadDevicePicBO.UploadTaskDocument> result = invoke(new ArrayList<>());
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("List 中含 null 元素 → 跳过 null 不抛 NPE")
    void nullElementsSkipped() throws Exception {
        Map<String, Object> raw1 = new LinkedHashMap<>();
        raw1.put("file", "minio/y.jpg");
        raw1.put("fileName", "y.jpg");
        raw1.put("fileOriginalName", "RPA_y.jpg");

        List<?> mixed = Arrays.asList(raw1, null, raw1);
        List<UploadDevicePicBO.UploadTaskDocument> result = invoke(mixed);

        assertNotNull(result);
        // null 跳过，剩 2 条
        assertEquals(2, result.size());
    }

    @Test
    @DisplayName("不抛 ClassCastException（这是关键回归保护）")
    void noClassCastException() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("file", "minio/z.jpg");
        raw.put("fileName", "z.jpg");
        raw.put("fileOriginalName", "RPA_z.jpg");
        // 模拟"raw 是 List<LinkedHashMap>"的旧 MP 行为
        List<?> rawList = Arrays.asList(raw);

        // 旧代码：for (UploadTaskDocument doc : rawList) — ClassCastException
        // 新代码：service.toUploadTaskDocuments(rawList) — 走兜底转换
        assertDoesNotThrow(() -> {
            try {
                invoke(rawList);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private List<UploadDevicePicBO.UploadTaskDocument> invoke(List<?> raw) throws Exception {
        Method m = ProjectScreenshotExportService.class.getDeclaredMethod("toUploadTaskDocuments", List.class);
        m.setAccessible(true);
        return (List<UploadDevicePicBO.UploadTaskDocument>) m.invoke(service, raw);
    }
}
