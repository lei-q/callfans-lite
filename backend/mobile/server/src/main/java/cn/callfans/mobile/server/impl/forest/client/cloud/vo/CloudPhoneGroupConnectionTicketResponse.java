package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 群控连接凭证响应（OpenAPI schema: PhoneGroupConnectionTicketResponse）。
 * <p>
 * main 用于一路 WebRTC，followerGroups 按信令地址分组；任一签发失败则不返回整组凭证。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneGroupConnectionTicketResponse {

    /**
     * 主控云机及其连接票据
     */
    private CloudPhoneGroupConnectionTicketMember main;

    /**
     * 从控分组列表，1～99 组
     */
    private List<CloudPhoneGroupConnectionTicketFollowers> followerGroups;
}
