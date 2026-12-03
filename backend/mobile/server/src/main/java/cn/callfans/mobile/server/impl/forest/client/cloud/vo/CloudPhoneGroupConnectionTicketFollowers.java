package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 群控凭证中的从控分组（OpenAPI schema: PhoneGroupConnectionTicketFollowers）。
 * <p>
 * 从控按信令地址分组，同一信令地址的云机通过 SDK ControlGroupClient 建立纯 WebSocket 控制连接。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneGroupConnectionTicketFollowers {

    /**
     * 该分组的信令服务器地址
     */
    private String signalServerUrl;

    /**
     * 该分组内的从控成员列表，1～99 台
     */
    private List<CloudPhoneGroupConnectionTicketMember> members;
}
