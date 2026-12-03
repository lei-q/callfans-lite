package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScriptResultVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScriptRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoRequest;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 云机脚本执行服务。
 * <p>
 * 对应云 IaaS 开放平台的 {@code POST /open-api/phone/script}：给运行中的云机
 * 创建异步 Shell 脚本任务。平台的规则是：
 * <ul>
 *     <li>{@code phoneCodes} 一次 1～100 台，去空白后不能重复；</li>
 *     <li>{@code script} 是非空 UTF-8 文本，最大 65536 字节，不能含 NUL；</li>
 *     <li>{@code timeoutMs} 必填，1～600000 毫秒，由节点从脚本启动时计时，
 *     到达时限会强制终止脚本进程组并返回 137；</li>
 *     <li>任务终态的 {@code result} 里固定有 {@code exitCode}（0～255）与
 *     {@code output}（标准输出与标准错误合并）两个字段，只有 {@code exitCode=0} 才算成功。</li>
 * </ul>
 * 平台只认云机编号（{@code phoneCode}），对外统一用我们自己的设备编号
 * （{@code mobile_device.id}），这里负责把设备编号换成云机编号，
 * 受理之后再轮询 {@code POST /open-api/task/info} 拿脚本的退出码和输出。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneScriptService {

    /**
     * 平台单次请求最多受理的云机数量
     */
    private static final int MAX_PHONE_CODES_PER_REQUEST = 100;

    /**
     * 任务状态：执行成功
     */
    private static final int TASK_STATUS_SUCCESS = 6;

    /**
     * 任务终态：执行失败、执行前取消、执行超时
     */
    private static final List<Integer> TASK_FINAL_STATUS = List.of(-1, -2, -3);

    /**
     * 脚本内容的最大字节数
     */
    private static final int MAX_SCRIPT_BYTES = 65536;

    /**
     * 脚本执行时长上限（毫秒）
     */
    private static final int MAX_TIMEOUT_MS = 600000;

    /**
     * 脚本执行时长的缺省值（毫秒）
     */
    private static final int DEFAULT_TIMEOUT_MS = 60000;

    /**
     * 退出码 137：脚本进程组被强制终止（平台超时杀进程）
     */
    private static final int EXIT_CODE_KILLED = 137;

    /**
     * 等待脚本任务进入终态的最长时间（毫秒）
     */
    @Value("${callfans.cloud.script.task-wait-ms:120000}")
    private long taskWaitMs;

    /**
     * 轮询任务状态的间隔（毫秒）
     */
    @Value("${callfans.cloud.script.poll-interval-ms:3000}")
    private long pollIntervalMs;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    /**
     * 给云机执行脚本，等任务跑完返回退出码与输出。
     *
     * @param deviceIds 我们平台的设备编号集合
     * @param script    脚本内容
     * @param timeoutMs 脚本执行时长上限（毫秒），为空取 60000
     * @return 每台云机的执行结果
     */
    public List<CloudScriptResultVO> execute(List<String> deviceIds, String script, Integer timeoutMs) {
        String content = validateScript(script);
        int timeout = validateTimeout(timeoutMs);
        // 设备编号 → 云机编号
        Map<String, String> phoneCodeByDeviceId = resolvePhoneCodes(deviceIds);
        List<String> phoneCodes = new ArrayList<>(phoneCodeByDeviceId.values());
        // 反查用：云机编号 → 设备编号
        Map<String, String> deviceIdByPhoneCode = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : phoneCodeByDeviceId.entrySet()) {
            deviceIdByPhoneCode.put(entry.getValue(), entry.getKey());
        }

        List<CloudScriptResultVO> results = new ArrayList<>();
        for (List<String> batch : partition(phoneCodes, MAX_PHONE_CODES_PER_REQUEST)) {
            CloudPhoneTaskData taskData = submitScript(batch, content, timeout);
            if (taskData == null) {
                continue;
            }
            if (CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
                for (CloudPhoneRejectedTask rejected : taskData.getRejectedTasks()) {
                    results.add(rejectedResult(deviceIdByPhoneCode.get(rejected.getPhoneCode()),
                            rejected.getPhoneCode(), rejected.getReasonMessage()));
                }
            }
            if (CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
                for (CloudPhoneAcceptedTask accepted : taskData.getAcceptedTasks()) {
                    results.add(awaitResult(deviceIdByPhoneCode.get(accepted.getPhoneCode()),
                            accepted.getPhoneCode(), accepted.getTaskId()));
                }
            }
        }
        return results;
    }

    /**
     * 提交脚本执行任务。
     *
     * @param phoneCodes 本批云机编号
     * @param script     脚本内容
     * @param timeoutMs  脚本执行时长上限（毫秒）
     * @return 平台受理结果
     */
    private CloudPhoneTaskData submitScript(List<String> phoneCodes, String script, int timeoutMs) {
        try {
            return cloudApiService.unwrap(cloudClient.executeScript(CloudPhoneScriptRequest.builder()
                    .phoneCodes(phoneCodes)
                    .script(script)
                    .timeoutMs(timeoutMs)
                    .build()));
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 查询脚本任务的执行结果（脚本还没跑完时用这个接口再查）。
     *
     * @param taskId 任务编号
     * @return 执行结果
     */
    public CloudScriptResultVO queryTask(String taskId) {
        if (StrUtil.isBlank(taskId)) {
            throw new BusinessException("任务编号不可为空");
        }
        CloudTaskInfoItem info = taskInfo(taskId);
        if (info == null) {
            throw new BusinessException("云平台没有返回任务[" + taskId + "]的信息");
        }
        return buildResult(null, info.getPhoneCode(), taskId, info);
    }

    /**
     * 等待任务进入终态，并整理成执行结果。
     *
     * @param deviceId  我们平台的设备编号
     * @param phoneCode 平台云机编号
     * @param taskId    任务编号
     * @return 执行结果
     */
    private CloudScriptResultVO awaitResult(String deviceId, String phoneCode, String taskId) {
        CloudTaskInfoItem info = awaitTask(taskId);
        if (info == null) {
            log.warn("云机[{}]脚本任务[{}]在 {}ms 内没有结束", phoneCode, taskId, taskWaitMs);
            return CloudScriptResultVO.builder()
                    .deviceId(deviceId)
                    .phoneCode(phoneCode)
                    .taskId(taskId)
                    .success(false)
                    .remark("脚本任务还没有结束（任务编号：" + taskId + "），可以稍后再查")
                    .build();
        }
        return buildResult(deviceId, phoneCode, taskId, info);
    }

    /**
     * 按任务信息拼出执行结果。
     *
     * @param deviceId  我们平台的设备编号，查任务时可能拿不到
     * @param phoneCode 平台云机编号
     * @param taskId    任务编号
     * @param info      任务信息
     * @return 执行结果
     */
    private CloudScriptResultVO buildResult(String deviceId, String phoneCode, String taskId, CloudTaskInfoItem info) {
        Integer status = info.getStatus();
        Map<String, Object> result = info.getResult();
        Integer exitCode = readExitCode(result);
        String output = readOutput(result);
        boolean success = status != null && status == TASK_STATUS_SUCCESS
                && exitCode != null && exitCode == 0;
        return CloudScriptResultVO.builder()
                .deviceId(deviceId)
                .phoneCode(phoneCode)
                .taskId(taskId)
                .status(status)
                .statusLabel(info.getStatusLabel())
                .message(info.getMessage())
                .exitCode(exitCode)
                .output(output)
                .createdAt(info.getCreatedAt())
                .startedAt(info.getStartedAt())
                .finishedAt(info.getFinishedAt())
                .success(success)
                .remark(success ? "执行成功" : failMessage(status, exitCode, info))
                .build();
    }

    /**
     * 平台未受理时的结果。
     *
     * @param deviceId  我们平台的设备编号
     * @param phoneCode 平台云机编号
     * @param reason    平台给出的未受理原因
     * @return 执行结果
     */
    private CloudScriptResultVO rejectedResult(String deviceId, String phoneCode, String reason) {
        return CloudScriptResultVO.builder()
                .deviceId(deviceId)
                .phoneCode(phoneCode)
                .success(false)
                .remark(StrUtil.isBlank(reason) ? "云平台未受理该云机的脚本任务" : reason)
                .build();
    }

    /**
     * 失败时的说明。
     *
     * @param status   任务状态
     * @param exitCode 脚本退出码
     * @param info     任务信息
     * @return 失败说明
     */
    private String failMessage(Integer status, Integer exitCode, CloudTaskInfoItem info) {
        if (exitCode != null && exitCode == EXIT_CODE_KILLED) {
            return "脚本被强制终止（退出码 137），一般是超过了脚本执行时长上限";
        }
        if (exitCode != null && exitCode != 0) {
            return "脚本执行失败，退出码 " + exitCode;
        }
        if (status != null && status == -2) {
            return "脚本任务在执行前被取消";
        }
        if (status != null && status == -3) {
            return "脚本任务执行超时";
        }
        if (status != null && status == -1) {
            return "脚本执行失败" + (StrUtil.isBlank(info.getMessage()) ? "" : "：" + info.getMessage());
        }
        if (exitCode == null) {
            return "云平台没有返回脚本执行结果";
        }
        return "脚本执行失败";
    }

    /**
     * 轮询任务状态直到任务进入终态。
     *
     * @param taskId 任务编号
     * @return 终态的任务信息；超时返回 null
     */
    private CloudTaskInfoItem awaitTask(String taskId) {
        if (StrUtil.isBlank(taskId)) {
            return null;
        }
        long deadline = System.currentTimeMillis() + taskWaitMs;
        while (true) {
            CloudTaskInfoItem info = taskInfo(taskId);
            if (info != null && info.getStatus() != null
                    && (info.getStatus() == TASK_STATUS_SUCCESS || TASK_FINAL_STATUS.contains(info.getStatus()))) {
                return info;
            }
            if (System.currentTimeMillis() >= deadline) {
                return null;
            }
            sleep(pollIntervalMs);
        }
    }

    /**
     * 查询任务信息。
     *
     * @param taskId 任务编号
     * @return 任务信息；查询失败返回 null
     */
    private CloudTaskInfoItem taskInfo(String taskId) {
        try {
            return cloudApiService.unwrap(cloudClient.getTaskInfo(
                    CloudTaskInfoRequest.builder().taskId(taskId).build()));
        } catch (BusinessException e) {
            log.warn("查询云平台任务[{}]失败：{}", taskId, e.getMessage());
            return null;
        }
    }

    /**
     * 从任务结果里取脚本退出码。
     *
     * @param result 任务结果
     * @return 退出码，取不到返回 null
     */
    private static Integer readExitCode(Map<String, Object> result) {
        if (result == null) {
            return null;
        }
        Object value = result.get("exitCode");
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.valueOf(((String) value).trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /**
     * 从任务结果里取脚本输出。
     *
     * @param result 任务结果
     * @return 输出内容，取不到返回 null
     */
    private static String readOutput(Map<String, Object> result) {
        if (result == null) {
            return null;
        }
        Object value = result.get("output");
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 校验脚本内容。
     *
     * @param script 脚本内容
     * @return 去掉首尾空白后的脚本内容
     */
    private static String validateScript(String script) {
        if (StrUtil.isBlank(script)) {
            throw new BusinessException("脚本内容不可为空");
        }
        String content = script.trim();
        if (content.indexOf('\0') >= 0) {
            throw new BusinessException("脚本内容不能包含 NUL 字符");
        }
        int length = content.getBytes(StandardCharsets.UTF_8).length;
        if (length > MAX_SCRIPT_BYTES) {
            throw new BusinessException(StrUtil.format("脚本内容过长（{} 字节），不能超过 {} 字节",
                    length, MAX_SCRIPT_BYTES));
        }
        return content;
    }

    /**
     * 校验脚本执行时长。
     *
     * @param timeoutMs 入参时长，为空取缺省值
     * @return 脚本执行时长（毫秒）
     */
    private static int validateTimeout(Integer timeoutMs) {
        int timeout = timeoutMs == null ? DEFAULT_TIMEOUT_MS : timeoutMs;
        if (timeout < 1 || timeout > MAX_TIMEOUT_MS) {
            throw new BusinessException(StrUtil.format("脚本执行时长必须在 1~{} 毫秒之间", MAX_TIMEOUT_MS));
        }
        return timeout;
    }

    /**
     * 把设备编号换成云机编号。
     * <p>
     * 换算规则在 {@link CloudPhoneCodeResolver} 里，脚本执行与文件推送共用一份。
     *
     * @param deviceIds 我们平台的设备编号集合
     * @return 设备编号 → 云机编号，保持入参顺序
     */
    private Map<String, String> resolvePhoneCodes(List<String> deviceIds) {
        return CloudPhoneCodeResolver.resolve(mobileDeviceMapper, deviceIds, "执行脚本");
    }

    /**
     * 把集合按固定大小分批。
     *
     * @param values 集合
     * @param size   每批大小
     * @return 分批结果
     */
    private static List<List<String>> partition(List<String> values, int size) {
        List<List<String>> batches = new ArrayList<>();
        for (int i = 0; i < values.size(); i += size) {
            batches.add(values.subList(i, Math.min(values.size(), i + size)));
        }
        return batches;
    }

    /**
     * 等待一段时间。
     *
     * @param millis 等待毫秒数
     */
    private static void sleep(long millis) {
        try {
            Thread.sleep(Math.max(0, millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
