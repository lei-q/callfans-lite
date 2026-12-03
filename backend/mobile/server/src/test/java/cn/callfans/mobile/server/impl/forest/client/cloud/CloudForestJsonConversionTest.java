package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudScroller;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import com.alibaba.fastjson2.TypeReference;
import com.dtflys.forest.converter.json.ForestFastjson2Converter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 云平台接口的 JSON 转换回归测试。
 * <p>
 * Forest 默认按 fastjson2 → fastjson → jackson → gson 的顺序挑 JSON 转换器，
 * 我们的 fastjson2 在 classpath 上，所以云平台接口的响应都是 fastjson2 反序列化的。
 * fastjson2 实例化不了 Jackson 的抽象 {@code JsonNode}，游标、任务结果这类
 * 「任意 JSON 结构」的字段如果用 {@code JsonNode} 声明，线上会直接报
 * {@code create instance error, class com.fasterxml.jackson.databind.JsonNode}。
 * 这里用 Map 承载这些字段，并锁住这个行为。
 *
 * @author everyBody
 */
class CloudForestJsonConversionTest {

    /**
     * Forest 实际使用的 JSON 转换器
     */
    private final ForestFastjson2Converter converter = new ForestFastjson2Converter();

    @Test
    @DisplayName("云机滚动查询响应：游标用 Map 承载，fastjson2 能正常反序列化")
    void shouldDeserializeScrollResult() {
        String json = "{\"code\":200000000,\"message\":\"success\",\"traceId\":\"t-1\","
                + "\"data\":{\"items\":[{\"phoneCode\":\"P-1\"}],"
                + "\"nextCursor\":{\"id\":\"7348591029384756\"},\"hasMore\":true,\"size\":200}}";
        Type type = new TypeReference<CloudApiResponse<CloudPhoneScrollResult>>() {
        }.getType();

        CloudApiResponse<CloudPhoneScrollResult> response =
                (CloudApiResponse<CloudPhoneScrollResult>) converter.convertToJavaObject(json, type);

        assertEquals(200000000, response.getCode());
        Map<String, Object> cursor = response.getData().getNextCursor();
        assertInstanceOf(Map.class, cursor);
        assertEquals("7348591029384756", cursor.get("id"));
        assertEquals(Boolean.TRUE, response.getData().getHasMore());
    }

    @Test
    @DisplayName("没有下一批时游标为空")
    void shouldDeserializeWithoutCursor() {
        String json = "{\"code\":200000000,\"message\":\"success\",\"traceId\":\"t-1\","
                + "\"data\":{\"items\":[],\"nextCursor\":null,\"hasMore\":false,\"size\":200}}";
        Type type = new TypeReference<CloudApiResponse<CloudPhoneScrollResult>>() {
        }.getType();

        CloudApiResponse<CloudPhoneScrollResult> response =
                (CloudApiResponse<CloudPhoneScrollResult>) converter.convertToJavaObject(json, type);

        assertNull(response.getData().getNextCursor());
        assertEquals(Boolean.FALSE, response.getData().getHasMore());
    }

    @Test
    @DisplayName("任务详情响应：result 用 Map 承载，fastjson2 能正常反序列化")
    void shouldDeserializeTaskResult() {
        String json = "{\"code\":200000000,\"message\":\"success\",\"traceId\":\"t-1\","
                + "\"data\":{\"id\":\"555\",\"status\":6,\"result\":{\"egressIp\":\"1.2.3.4\"}}}";
        Type type = new TypeReference<CloudApiResponse<CloudTaskInfoItem>>() {
        }.getType();

        CloudApiResponse<CloudTaskInfoItem> response =
                (CloudApiResponse<CloudTaskInfoItem>) converter.convertToJavaObject(json, type);

        assertEquals("555", response.getData().getId());
        assertInstanceOf(Map.class, response.getData().getResult());
        assertEquals("1.2.3.4", response.getData().getResult().get("egressIp"));
    }

    @Test
    @DisplayName("请求里的游标原样发给平台")
    void shouldSerializeCursor() {
        Map<String, Object> cursor = new LinkedHashMap<>();
        cursor.put("id", "7348591029384756");
        CloudScroller scroller = CloudScroller.builder().cursor(cursor).size(200).build();

        String json = com.alibaba.fastjson2.JSON.toJSONString(scroller);

        assertEquals("{\"cursor\":{\"id\":\"7348591029384756\"},\"size\":200}", json);
    }
}
