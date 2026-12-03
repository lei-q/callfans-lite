package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 群控凭证中的从控分组。
 * <p>
 * 从控按信令地址分组，同一信令地址的云机用 SDK ControlGroupClient 建立纯 WebSocket 控制连接。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudScreenFollowerGroupVO {

    /**
     * 该分组的信令服务器地址
     */
    private String signalServerUrl;

    /**
     * 该分组内的从控成员
     */
    private List<CloudScreenMemberVO> members;
}
