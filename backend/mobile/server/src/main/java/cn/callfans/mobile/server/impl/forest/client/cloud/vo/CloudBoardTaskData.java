package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 板卡任务批量受理结果（OpenAPI schema: BoardTaskData）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudBoardTaskData {

    /**
     * 已受理任务列表
     */
    private List<CloudBoardAcceptedTask> acceptedTasks;

    /**
     * 未受理任务列表
     */
    private List<CloudBoardRejectedTask> rejectedTasks;
}
