package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 未受理的板卡任务及原因（OpenAPI schema: BoardRejectedTask）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudBoardRejectedTask {

    /**
     * 板卡编号
     */
    private String boardCode;

    /**
     * 拒绝原因业务码
     */
    private Integer reasonCode;

    /**
     * 拒绝原因说明
     */
    private String reasonMessage;
}
