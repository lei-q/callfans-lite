package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 板卡云机类型修改结果（OpenAPI schema: BoardChangePhoneTypeResult）。
 * <p>
 * 按板卡逐个给出受理结果：受理成功进入 accepted，拒绝原因进入 rejected。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudBoardChangePhoneTypeResult {

    /**
     * 受理成功的板卡列表
     */
    private List<Accepted> accepted;

    /**
     * 未受理的板卡列表
     */
    private List<Rejected> rejected;

    /**
     * 受理成功的板卡明细。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Accepted {

        /**
         * 平台内全局唯一且稳定的板卡编码
         */
        private String boardCode;

        /**
         * 该板卡已购买支持的云机类型：1 标准云机，2 高端真机
         */
        private List<Integer> phoneTypes;

        /**
         * 修改后的云机类型；null 表示未设置。1=标准云机，2=高端真机
         */
        private Integer phoneType;
    }

    /**
     * 未受理的板卡明细。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Rejected {

        /**
         * 平台内全局唯一且稳定的板卡编码
         */
        private String boardCode;

        /**
         * 拒绝原因码
         */
        private Integer code;

        /**
         * 拒绝原因描述
         */
        private String message;
    }
}
