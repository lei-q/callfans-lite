package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 群控凭证中的单台云机成员。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudScreenMemberVO {

    /**
     * 设备主键 ID
     */
    private String deviceId;

    /**
     * 平台云机编号（phoneCode）
     */
    private String phoneCode;

    /**
     * 该云机的连接凭证
     */
    private CloudScreenTicketDetailVO ticket;
}
