package cn.callfans.social.api.config.api.comfyui.client.runninghub.req;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;

import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月20日 13:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class HubTaskParam extends BaseDO {

    /**
     * running Hub api key
     */
    private String apiKey;

    /**
     * 工作流编号
     */
    private String workflowId;

    /**
     * 节点参数修改列表，用于在执行前替换默认参数
     */
    private List<NodeInfo> nodeInfoList;

    @EqualsAndHashCode(callSuper = true)
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class NodeInfo extends BaseDO {
        /**
         * 节点的唯一编号，来源于工作流 JSON 文件
         */
        private String nodeId;
        /**
         * 要修改的字段名，例如 text、seed、steps
         */
        private String fieldName;
        /**
         * 替换后的新值，需与原字段类型一致
         */
        private String fieldValue;
    }

}
