package cn.callfans.admin.mobile.controller.arm.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 10:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GetNodeIpRespVo extends BaseEntity {

    /**
     * arm下节点信息
     */
    private List<NodeInfo> nodeInfos;

    @Data
    @Builder
    public static class NodeInfo extends BaseEntity {

        private String nodeIp;

        private String nodeId;

        private String nodeCode;
    }
}
