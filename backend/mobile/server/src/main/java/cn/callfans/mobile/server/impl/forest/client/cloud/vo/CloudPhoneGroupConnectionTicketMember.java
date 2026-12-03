package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 群控凭证中的单台云机成员（OpenAPI schema: PhoneGroupConnectionTicketMember）。
 * <p>
 * 每台云机对应一张逐台签发的一次性连接票据。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneGroupConnectionTicketMember {

    /**
     * 云机编号
     */
    private String phoneCode;

    /**
     * 该云机的连接票据，含信令地址、房间标识、一次性 Token、TURN 地址与截止时间
     */
    private CloudPhoneConnectionTicketResponse ticket;
}
