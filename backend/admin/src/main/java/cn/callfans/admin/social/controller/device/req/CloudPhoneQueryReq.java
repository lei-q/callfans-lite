package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.Map;

/**
 * 云机查询-入参。
 * <p>
 * 请求体结构与云 IaaS 开放平台的 {@code POST /open-api/phone/query} 完全一致：
 * <pre>
 * {
 *   "scroller": {
 *     "cursor": { "id": "7348591029384756" },
 *     "size": 200
 *   },
 *   "status": 2,
 *   "online": true,
 *   "boardCode": "B6AUNQXQYQMI"
 * }
 * </pre>
 * 平台是键集分页：首次查询 {@code scroller.cursor} 传 null，
 * 之后把响应里的 {@code nextCursor} 原样放进 {@code scroller.cursor} 继续拉下一批，
 * 筛选条件（status / online / boardCode）必须保持不变。
 *
 * @author everyBody
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class CloudPhoneQueryReq extends BaseEntity {

    /**
     * 滚动窗口。首次查询时 {@code cursor} 传 null，{@code size} 缺省 200。
     */
    private Scroller scroller;

    /**
     * 云机运行状态筛选；不筛选。0=未知，1=启动中，2=运行中，3=已停机，4=异常
     */
    private Integer status;

    /**
     * 云机类型筛选；不筛选。1=标准云机，2=高端真机
     */
    private Integer phoneType;

    /**
     * 云机在线状态筛选；不筛选
     */
    private Boolean online;

    /**
     * 所属板卡的全局唯一编码筛选；不筛选
     */
    private String boardCode;

    /**
     * 滚动窗口（对应平台的 AssetScroller）。
     */
    @Data
    public static class Scroller {

        /**
         * 排他滚动游标，首次查询传 null；之后原样回传响应里的 nextCursor
         */
        private Map<String, Object> cursor;

        /**
         * 单次返回的最大记录数，范围 1～2000，缺省 200
         */
        private Integer size;
    }
}
