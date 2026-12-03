package cn.callfans.social.api.config.server.utils;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 素材数量统计口径测试。
 * <p>
 * images_nums 下发给 RPA 的值必须等于「本次要发的素材条数」，
 * 正常派发路径（createRunJobBody）与手动执行/重跑路径（processTask）都依赖这里。
 */
class MaterialCountUtilsTest {

    private static Map<String, Object> material(String fileUrl) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("fileUrl", fileUrl);
        item.put("fileName", "a.jpg");
        return item;
    }

    @Test
    @DisplayName("file 为集合时返回素材条数")
    void countFromCollection() {
        List<Map<String, Object>> file = List.of(material("a.jpg"), material("b.jpg"), material("c.jpg"));
        assertEquals(3, MaterialCountUtils.countMaterials(file));
    }

    @Test
    @DisplayName("file 为 JSON 数组字符串时返回素材条数")
    void countFromJsonString() {
        String file = "[{\"fileUrl\":\"a.jpg\"},{\"fileUrl\":\"b.jpg\"}]";
        assertEquals(2, MaterialCountUtils.countMaterials(file));
    }

    @Test
    @DisplayName("file 为 JSON 数组对象时返回素材条数")
    void countFromJsonArray() {
        JSONArray file = JSONUtil.parseArray("[{\"fileUrl\":\"a.jpg\"},{\"fileUrl\":\"b.jpg\"},{\"fileUrl\":\"c.jpg\"}]");
        assertEquals(3, MaterialCountUtils.countMaterials(file));
    }

    @Test
    @DisplayName("空集合返回 0（素材存在但为空，不是缺素材）")
    void countFromEmptyCollection() {
        assertEquals(0, MaterialCountUtils.countMaterials(List.of()));
    }

    @Test
    @DisplayName("file 为空时返回 null，调用方回退到表单里的旧值")
    void countFromNull() {
        assertNull(MaterialCountUtils.countMaterials(null));
    }

    @Test
    @DisplayName("file 非法 JSON 时返回 null，不抛异常")
    void countFromIllegalJson() {
        assertNull(MaterialCountUtils.countMaterials("not-a-json"));
    }

    @Test
    @DisplayName("file 是 JSON 对象（不是数组）时返回 null")
    void countFromJsonObject() {
        assertNull(MaterialCountUtils.countMaterials("{\"fileUrl\":\"a.jpg\"}"));
    }
}
