package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 滚动查询窗口（AssetScroller / TaskScroller / FileScroller 结构一致）。
 * <p>
 * 按 ID 降序读取：首次查询传 null 游标，之后原样回传上次响应的 {@code nextCursor}。
 * 游标是不定类型（any），实际形如 {@code {"id":"7348591029384756"}}，
 * 这里用 {@link Map} 原样透传，避免二次编码失真。
 * <p>
 * 用 Map 而不是 Jackson 的 {@code JsonNode}：Forest 的 JSON 转换器默认挑 fastjson2
 * （优先级 fastjson2 → fastjson → jackson → gson），fastjson2 实例化不了 Jackson 的
 * 抽象 {@code JsonNode}，会报「create instance error」。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudScroller {

    /**
     * 排他滚动游标，首次查询传 null
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private Map<String, Object> cursor;

    /**
     * 单次返回的最大记录数，范围 1～2000，缺省 20
     */
    private Integer size;
}
