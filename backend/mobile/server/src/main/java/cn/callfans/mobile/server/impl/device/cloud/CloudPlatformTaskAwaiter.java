package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoRequest;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * 云平台异步任务等待器。
 * <p>
 * 云 IaaS 开放平台的安装、卸载都是异步任务：接口先返回任务编号，
 * 再用 {@code POST /open-api/task/info} 查任务状态，直到进入终态才知道结果。
 * 这里把这套轮询逻辑抽出来，安装与卸载共用。
 *
 * @author everyBody
 */
@Slf4j
public final class CloudPlatformTaskAwaiter {

    /**
     * 任务状态：执行成功
     */
    public static final int TASK_STATUS_SUCCESS = 6;

    /**
     * 任务终态：执行失败、执行前取消、执行超时
     */
    public static final List<Integer> TASK_FINAL_STATUS = List.of(-1, -2, -3);

    private CloudPlatformTaskAwaiter() {
    }

    /**
     * 轮询任务状态直到任务进入终态。
     *
     * @param client         平台接口客户端
     * @param cloudApiService 平台响应拆包服务
     * @param taskId         任务编号
     * @param timeoutMs      最长等待时长（毫秒）
     * @param pollIntervalMs 轮询间隔（毫秒）
     * @return 终态的任务信息；超时或任务编号为空时返回 null
     */
    public static CloudTaskInfoItem awaitTask(CloudOpenApiClient client,
                                               CloudOpenApiService cloudApiService,
                                               String taskId,
                                               long timeoutMs,
                                               long pollIntervalMs) {
        if (StrUtil.isBlank(taskId)) {
            return null;
        }
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            CloudTaskInfoItem info = taskStatus(client, cloudApiService, taskId);
            Integer status = info == null ? null : info.getStatus();
            if (status != null && (status == TASK_STATUS_SUCCESS || TASK_FINAL_STATUS.contains(status))) {
                return info;
            }
            if (System.currentTimeMillis() >= deadline) {
                return null;
            }
            sleep(pollIntervalMs);
        }
    }

    /**
     * 查询任务状态。
     *
     * @param client          平台接口客户端
     * @param cloudApiService 平台响应拆包服务
     * @param taskId          任务编号
     * @return 任务信息，查不到时返回 null
     */
    public static CloudTaskInfoItem taskStatus(CloudOpenApiClient client,
                                                CloudOpenApiService cloudApiService,
                                                String taskId) {
        try {
            return cloudApiService.unwrap(client.getTaskInfo(
                    CloudTaskInfoRequest.builder().taskId(taskId).build()));
        } catch (BusinessException e) {
            log.warn("查询云平台任务[{}]状态失败：{}", taskId, e.getMessage());
            return null;
        }
    }

    /**
     * 任务是否执行成功。
     *
     * @param info 任务信息
     * @return 成功返回 true
     */
    public static boolean isSuccess(CloudTaskInfoItem info) {
        return info != null && info.getStatus() != null && info.getStatus() == TASK_STATUS_SUCCESS;
    }

    /**
     * 休眠指定时长。
     *
     * @param millis 时长（毫秒）
     */
    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
