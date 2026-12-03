package cn.callfans.mobile.server.config.job;

import cn.callfans.commons.constants.KeyValue;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * @描述：检查节点状态JOB
 * @創建人： Harman/Kardon
 * @創建時間：2024年09月02日 16:32
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class NodeServerStatusJob {

    @Resource
    private IArmNodesService nodesService;

//    @XxlJob("nodeServerStatusJob")
    public String execute()  {
        KeyValue<Integer, Integer> keyValue = nodesService.expireNodeStateJob();
        return StrUtil.format("失效节点 {} 个, 正常节点 {} 个", keyValue.getKey(), keyValue.getValue());
    }
}
