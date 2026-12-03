package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机任务批量受理结果（OpenAPI schema: PhoneTaskData）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneTaskData {

    /**
     * 已受理任务列表
     */
    private List<CloudPhoneAcceptedTask> acceptedTasks;

    /**
     * 未受理任务列表
     */
    private List<CloudPhoneRejectedTask> rejectedTasks;
}
