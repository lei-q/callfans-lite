package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudUninstallOutcome;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppUninstallRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 云机应用卸载服务。
 * <p>
 * 云机（{@code mobile_arm_server.chip_code = CLOUD_PHONE}）跑在云平台容器里，
 * 本地那套「adb uninstall」的路子对云机不适用，云机卸载统一走云 IaaS 开放平台：
 * <ol>
 *     <li>{@code POST /open-api/phone/app/uninstall}：按包名给云机批量卸载，
 *     平台单次最多受理 100 台，超出自动分批；</li>
 *     <li>{@code POST /open-api/task/info}：轮询卸载任务状态，得出每台云机的最终结果。</li>
 * </ol>
 * 平台只卸载主租户应用，拒绝系统应用；应用不存在时幂等返回 {@code removed=false}，也算成功。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneAppUninstallService {

    /**
     * 平台单次请求最多受理的云机数量
     */
    private static final int MAX_PHONE_CODES_PER_REQUEST = 100;

    /**
     * 等待卸载任务完成的时长（毫秒）
     */
    @Value("${callfans.cloud.app-uninstall.task-wait-ms:300000}")
    private long taskWaitMs;

    /**
     * 轮询任务状态的间隔（毫秒）
     */
    @Value("${callfans.cloud.app-uninstall.poll-interval-ms:3000}")
    private long pollIntervalMs;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    /**
     * 给云机卸载应用。
     *
     * @param phoneCodes   云机编号集合
     * @param packageName  Android 应用包名
     * @return 云机编号 → 卸载结果
     */
    public Map<String, CloudUninstallOutcome> uninstall(List<String> phoneCodes, String packageName) {
        Map<String, CloudUninstallOutcome> outcomes = new HashMap<>();
        if (CollUtil.isEmpty(phoneCodes) || StrUtil.isBlank(packageName)) {
            return outcomes;
        }
        // 平台不接受重复的云机编号，先去重
        List<String> targets = new ArrayList<>(new LinkedHashSet<>(phoneCodes));
        List<CloudPhoneAcceptedTask> acceptedTasks = new ArrayList<>();
        for (List<String> batch : partition(targets, MAX_PHONE_CODES_PER_REQUEST)) {
            CloudPhoneTaskData taskData = submitUninstall(batch, packageName);
            if (taskData == null) {
                continue;
            }
            if (CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
                for (CloudPhoneRejectedTask rejected : taskData.getRejectedTasks()) {
                    outcomes.put(rejected.getPhoneCode(), CloudUninstallOutcome.fail(rejectReason(rejected)));
                }
            }
            if (CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
                acceptedTasks.addAll(taskData.getAcceptedTasks());
            }
        }
        // 已受理的任务要等到终态才知道成功还是失败
        for (CloudPhoneAcceptedTask task : acceptedTasks) {
            outcomes.put(task.getPhoneCode(), awaitUninstallOutcome(task));
        }
        return outcomes;
    }

    /**
     * 提交卸载任务。
     *
     * @param phoneCodes  本批云机编号
     * @param packageName 应用包名
     * @return 平台受理结果
     */
    private CloudPhoneTaskData submitUninstall(List<String> phoneCodes, String packageName) {
        try {
            return cloudApiService.unwrap(cloudClient.uninstallApp(CloudPhoneAppUninstallRequest.builder()
                    .phoneCodes(phoneCodes)
                    .packageName(packageName)
                    .build()));
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 等待卸载任务进入终态。
     *
     * @param task 已受理的卸载任务
     * @return 卸载结果
     */
    private CloudUninstallOutcome awaitUninstallOutcome(CloudPhoneAcceptedTask task) {
        CloudTaskInfoItem info = CloudPlatformTaskAwaiter.awaitTask(cloudClient, cloudApiService,
                task.getTaskId(), taskWaitMs, pollIntervalMs);
        if (info == null) {
            log.warn("云机[{}]卸载任务[{}]在 {}ms 内未完成", task.getPhoneCode(), task.getTaskId(), taskWaitMs);
            return CloudUninstallOutcome.fail("云平台卸载任务超时，任务编号：" + task.getTaskId());
        }
        if (CloudPlatformTaskAwaiter.isSuccess(info)) {
            log.info("云机[{}]卸载任务[{}]执行成功", task.getPhoneCode(), task.getTaskId());
            return CloudUninstallOutcome.success(successMessage(info));
        }
        log.warn("云机[{}]卸载任务[{}]执行失败，任务状态：{}", task.getPhoneCode(), task.getTaskId(), info.getStatus());
        return CloudUninstallOutcome.fail("云平台卸载任务执行失败，任务状态：" + info.getStatus());
    }

    /**
     * 成功时的结果说明。
     * <p>
     * 平台在应用本来就没装时幂等返回 {@code removed=false}，这种情况也算成功，
     * 说明里带上，免得运维以为真卸掉了。
     *
     * @param info 任务信息
     * @return 结果说明
     */
    private String successMessage(CloudTaskInfoItem info) {
        Object removed = info.getResult() == null ? null : info.getResult().get("removed");
        if (Boolean.FALSE.equals(removed)) {
            return "卸载成功（该应用原本未安装在云机上）";
        }
        return "卸载成功";
    }

    /**
     * 取平台给出的未受理原因。
     *
     * @param rejected 未受理的任务
     * @return 拒绝原因
     */
    private String rejectReason(CloudPhoneRejectedTask rejected) {
        if (rejected == null) {
            return "云平台未受理该云机的卸载任务";
        }
        return StrUtil.isBlank(rejected.getReasonMessage())
                ? "云平台未受理该云机的卸载任务" : rejected.getReasonMessage();
    }

    /**
     * 按平台单次上限分批。
     *
     * @param items    元素集合
     * @param batchSize 单批大小
     * @param <T>      元素类型
     * @return 分批结果
     */
    private <T> List<List<T>> partition(List<T> items, int batchSize) {
        List<List<T>> batches = new ArrayList<>();
        for (int i = 0; i < items.size(); i += batchSize) {
            batches.add(items.subList(i, Math.min(i + batchSize, items.size())));
        }
        return batches;
    }
}
