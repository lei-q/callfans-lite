package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import java.util.List;
import java.util.Map;

/**
 * 滚动查询结果分页。
 * <p>
 * 平台所有滚动查询接口的响应分页结构一致：本批数据 + 排他游标 + 是否还有下一批。
 * 游标是不定类型（any），实际形如 {@code {"id":"7348591029384756"}}，
 * 这里用 {@link Map} 原样透传，回传时不要重新编码。
 * <p>
 * 用 Map 而不是 Jackson 的 {@code JsonNode}：Forest 的 JSON 转换器默认挑 fastjson2
 * （优先级 fastjson2 → fastjson → jackson → gson），fastjson2 实例化不了 Jackson 的
 * 抽象 {@code JsonNode}，会报「create instance error」。
 *
 * @param <T> 本批结果项类型
 * @author everyBody
 */
public interface CloudScrollPage<T> {

    /**
     * 本批结果项
     *
     * @return 结果项列表
     */
    List<T> getItems();

    /**
     * 下一批的排他游标；hasMore 为 false 时为 null
     *
     * @return 游标
     */
    Map<String, Object> getNextCursor();

    /**
     * 是否还有下一批
     *
     * @return true 表示还有下一批
     */
    Boolean getHasMore();
}
