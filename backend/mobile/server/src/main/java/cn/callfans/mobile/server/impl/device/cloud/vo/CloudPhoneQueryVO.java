package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 云机查询结果。
 * <p>
 * 结构与云平台的 {@code POST /open-api/phone/query} 一致（items / nextCursor / hasMore / size），
 * 区别是每一项在平台数据之外还补上了本地的设备编号、设备名与 ADB 连接地址。
 * <p>
 * 平台是键集分页：{@code nextCursor} 原样回传到下一次请求的 {@code scroller.cursor} 里，
 * 筛选条件要保持不变。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneQueryVO {

    /**
     * 本批云机列表
     */
    private List<CloudPhoneItemVO> items;

    /**
     * 下一批的排他游标；{@code hasMore} 为 false 时为 null。
     * <p>
     * 原样透传平台返回的游标对象，调用方下次请求时放进 {@code scroller.cursor} 即可。
     */
    private Map<String, Object> nextCursor;

    /**
     * 是否还有下一批
     */
    private Boolean hasMore;

    /**
     * 本次请求使用的滚动窗口大小，范围 1～2000
     */
    private Integer size;
}
