package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.enums.MobileOperationEnum;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneResetRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRestartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneStartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneStopRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 云机开关机/重启/重置服务。
 * <p>
 * 云机跑在云平台的容器里，本地那套「SSH 登节点 + 操作容器」的路子对云机不适用，
 * 开关机、重启、重置统一走云 IaaS 开放平台的任务接口：
 * <ul>
 *     <li>开机：{@code POST /open-api/phone/start}</li>
 *     <li>关机：{@code POST /open-api/phone/stop}</li>
 *     <li>重启：{@code POST /open-api/phone/restart}</li>
 *     <li>重置：{@code POST /open-api/phone/reset}</li>
 * </ul>
 * 平台侧是异步任务，接口同步返回受理结果：{@code acceptedTasks} 是已受理的任务（含任务号），
 * {@code rejectedTasks} 是未受理的任务及原因。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneOperationService {

    /**
     * 平台单次请求最多受理的云机数量
     */
    private static final int MAX_PHONE_CODES_PER_REQUEST = 100;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    /**
     * 执行云机开关机/重启。
     * <p>
     * 平台单次最多受理 100 台，超出时自动分批；分批结果合并返回。
     *
     * @param operation  操作类型（开机 / 关机 / 重启）
     * @param phoneCodes 云机编号集合
     * @return 平台受理结果（已受理任务 + 未受理任务）
     */
    public CloudPhoneTaskData execute(MobileOperationEnum operation, List<String> phoneCodes) {
        if (operation == null) {
            throw new BusinessException("操作类型不可为空");
        }
        if (CollUtil.isEmpty(phoneCodes)) {
            throw new BusinessException("云机编号不可为空");
        }
        return submit(phoneCodes, batch -> switch (operation) {
            case POWER_ON -> cloudClient.startPhones(CloudPhoneStartRequest.builder().phoneCodes(batch).build());
            case SHUTDOWN -> cloudClient.stopPhones(CloudPhoneStopRequest.builder().phoneCodes(batch).build());
            case RESTART -> cloudClient.restartPhones(CloudPhoneRestartRequest.builder().phoneCodes(batch).build());
            default -> throw new BusinessException("云机不支持该操作：" + operation.getValue());
        });
    }

    /**
     * 重置云机（恢复出厂：清空数据与已装应用）。
     * <p>
     * 对应平台 {@code POST /open-api/phone/reset}，单次最多受理 100 台，超出自动分批。
     * 与开关机一致，平台只返回受理结果，真正执行完成以平台任务状态 / 云机查询刷新为准。
     *
     * @param phoneCodes 云机编号集合
     * @return 平台受理结果（已受理任务 + 未受理任务及原因）
     */
    public CloudPhoneTaskData reset(List<String> phoneCodes) {
        if (CollUtil.isEmpty(phoneCodes)) {
            throw new BusinessException("云机编号不可为空");
        }
        return submit(phoneCodes, batch -> cloudClient.resetPhones(
                CloudPhoneResetRequest.builder().phoneCodes(batch).build()));
    }

    /**
     * 按平台单次上限分批提交同一个平台接口，合并受理结果。
     *
     * @param phoneCodes 云机编号集合
     * @param call       单个批次的平台调用
     * @return 平台受理结果（已受理任务 + 未受理任务）
     */
    private CloudPhoneTaskData submit(List<String> phoneCodes,
                                      Function<List<String>, CloudApiResponse<CloudPhoneTaskData>> call) {
        List<CloudPhoneAcceptedTask> accepted = new ArrayList<>();
        List<CloudPhoneRejectedTask> rejected = new ArrayList<>();
        for (List<String> batch : partition(phoneCodes, MAX_PHONE_CODES_PER_REQUEST)) {
            CloudPhoneTaskData taskData;
            try {
                taskData = cloudApiService.unwrap(call.apply(batch));
            } catch (BusinessException e) {
                throw errorTranslator.translate(e);
            }
            if (taskData == null) {
                continue;
            }
            if (CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
                accepted.addAll(taskData.getAcceptedTasks());
            }
            if (CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
                rejected.addAll(taskData.getRejectedTasks());
            }
        }
        return CloudPhoneTaskData.builder()
                .acceptedTasks(accepted)
                .rejectedTasks(rejected)
                .build();
    }

    /**
     * 按平台单次上限分批。
     *
     * @param phoneCodes 云机编号集合
     * @param batchSize  单批大小
     * @param <T>        元素类型
     * @return 分批结果
     */
    private List<List<String>> partition(List<String> phoneCodes, int batchSize) {
        List<List<String>> batches = new ArrayList<>();
        List<String> batch = new ArrayList<>();
        for (String phoneCode : phoneCodes) {
            if (StrUtil.isBlank(phoneCode)) {
                continue;
            }
            batch.add(phoneCode);
            if (batch.size() >= batchSize) {
                batches.add(batch);
                batch = new ArrayList<>();
            }
        }
        if (!batch.isEmpty()) {
            batches.add(batch);
        }
        return batches;
    }
}
