package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机投屏连接凭证（单控 / 群控统一结构）。
 * <p>
 * 单控就是「主控 + 0 个从控」：{@code followerGroups} 为空数组，前端一套代码即可处理，
 * 主控走一路 WebRTC，从控按信令地址分组走纯 WebSocket 控制连接。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudScreenTicketVO {

    /**
     * 主控云机及其连接凭证
     */
    private CloudScreenMemberVO main;

    /**
     * 从控分组，单控时为空数组
     */
    private List<CloudScreenFollowerGroupVO> followerGroups;
}
