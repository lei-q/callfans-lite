package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 修改后板卡的当前云机规格（OpenAPI schema: BoardChangePhoneSpecResult）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudBoardChangePhoneSpecResult {

    /**
     * 当前 AK 租户拥有的板卡编号
     */
    private String boardCode;

    /**
     * 启用且属于目标板卡型号的云机规格编码
     */
    private String phoneSpecCode;
}
