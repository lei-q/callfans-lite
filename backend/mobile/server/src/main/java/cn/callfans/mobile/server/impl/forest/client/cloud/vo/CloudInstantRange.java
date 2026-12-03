package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.Data;

/**
 * 时间点闭合区间，包含 from 和 to；相等端点允许，from 不得晚于 to。
 * <p>
 * 可选端点省略或为 null 表示不限制该侧，空字符串非法。
 *
 * @author everyBody
 */
@Data
public class CloudInstantRange {

    /**
     * 包含下界，RFC 3339 带 offset
     */
    private String from;

    /**
     * 包含上界，RFC 3339 带 offset
     */
    private String to;
}
