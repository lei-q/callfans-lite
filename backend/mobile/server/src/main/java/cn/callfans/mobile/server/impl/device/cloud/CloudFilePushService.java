package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudFileDeleteResultVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudFilePushResultVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFileDeleteRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFilePushPathRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFilePushRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFilePushUrlRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoRequest;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 云机文件推送服务。
 * <p>
 * 把文件送进云机，走的是云 IaaS 开放平台的两步：
 * <ol>
 *     <li>文件先落到平台的租户网盘（对象存储），拿到租户文件编号 {@code fileTid}；</li>
 *     <li>{@code POST /open-api/phone/file/push}：平台从对象存储取文件、校验
 *     SHA-256 与大小后，原子替换到云机 {@code /sdcard/} 下的目标路径。</li>
 * </ol>
 * 第一步由 {@link CloudTenantFileUploader} 完成（申请 STS → 直传 → 探测校验），
 * 第二步是异步任务，受理之后轮询 {@code POST /open-api/task/info} 才知道成没成。
 * <p>
 * 平台只认云机编号（{@code phoneCode}），对外统一用我们自己的设备编号
 * （{@code mobile_device.id}），换算见 {@link CloudPhoneCodeResolver}。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudFilePushService {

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
     * 平台单次请求最多删除的文件数量
     */
    private static final int MAX_DESTINATIONS_PER_REQUEST = 100;

    /**
     * 云机里文件的目标路径前缀，平台只认这个前缀下的路径
     */
    private static final String DESTINATION_PREFIX = "/sdcard/";

    /**
     * 目标路径的长度上限（平台限制）
     */
    private static final int MAX_DESTINATION_LENGTH = 512;

    /**
     * 租户网盘里文件的默认目录前缀
     */
    @Value("${callfans.cloud.file.tenant-path-prefix:/upload}")
    private String tenantPathPrefix;

    /**
     * 等平台把上传件校验成「可用」的最长时长（毫秒）
     */
    @Value("${callfans.cloud.file.upload-wait-ms:900000}")
    private long uploadWaitMs;

    /**
     * 等推送任务进入终态的最长时长（毫秒）
     */
    @Value("${callfans.cloud.file.task-wait-ms:300000}")
    private long taskWaitMs;

    /**
     * 轮询任务状态的间隔（毫秒）
     */
    @Value("${callfans.cloud.file.poll-interval-ms:3000}")
    private long pollIntervalMs;

    /**
     * 单个文件的大小上限（字节）
     */
    @Value("${callfans.cloud.file.max-upload-bytes:524288000}")
    private long maxUploadBytes;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    @Resource
    private CloudTenantFileUploader tenantFileUploader;

    /**
     * 上传文件并推送到云机。
     * <p>
     * 完整闭环：文件先传进平台的租户网盘（命中秒传时不用再传），
     * 再由平台推进云机，最后返回每台云机的推送结果。
     *
     * @param deviceIds  我们平台的设备编号集合
     * @param file       待上传的文件
     * @param destination 云机里的目标路径，为空时取 {@code /sdcard/文件名}
     * @param tenantPath 租户网盘里的存放路径，为空时自动生成
     * @return 每台云机的推送结果
     */
    public List<CloudFilePushResultVO> uploadAndPush(List<String> deviceIds, MultipartFile file,
                                                     String destination, String tenantPath) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("上传文件不可为空");
        }
        long size = file.getSize();
        if (size <= 0) {
            throw new BusinessException("上传文件为空");
        }
        if (size > maxUploadBytes) {
            throw new BusinessException(StrUtil.format("上传文件过大（{} 字节），不能超过 {} 字节",
                    size, maxUploadBytes));
        }
        // 设备编号 → 云机编号（先校验设备，再去读文件）
        Map<String, String> phoneCodeByDeviceId = CloudPhoneCodeResolver.resolve(mobileDeviceMapper, deviceIds, "推送文件");
        List<String> phoneCodes = new ArrayList<>(phoneCodeByDeviceId.values());
        Map<String, String> deviceIdByPhoneCode = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : phoneCodeByDeviceId.entrySet()) {
            deviceIdByPhoneCode.put(entry.getValue(), entry.getKey());
        }

        String fileName = safeFileName(file.getOriginalFilename());
        String sha256 = sha256(file);
        String path = StrUtil.isBlank(tenantPath) ? defaultTenantPath(sha256, fileName) : validateTenantPath(tenantPath);
        String category = fileCategoryOf(fileName);
        String mimeType = StrUtil.blankToDefault(file.getContentType(), "application/octet-stream");
        // 目标路径：结尾带斜杠的是目录写法，自动把文件名补上
        String target = resolveTarget(destination, fileName);

        // 先变成平台可用的租户文件
        String fileTid = tenantFileUploader.ensureTenantFile(() -> file.getInputStream(),
                size, sha256, category, mimeType, path, uploadWaitMs);

        List<CloudFilePushResultVO> results = new ArrayList<>();
        for (List<String> batch : partition(phoneCodes, MAX_PHONE_CODES_PER_REQUEST)) {
            PushSubmission submission = submitPush(batch, fileTid, null, null, target, fileName);
            if (submission.taskData == null) {
                continue;
            }
            collectResults(results, submission.taskData, deviceIdByPhoneCode, fileTid, path,
                    submission.destination, fileName, size, sha256);
        }
        return results;
    }

    /**
     * 算出云机里的目标文件路径。
     * <p>
     * 平台的推送接口要的是<b>完整文件路径</b>（目录 + 原始文件名 + 后缀），
     * 目标如果只是云机里的目录就会失败（平台报 {@code file destination is a directory}）。
     * 这里把两种目录写法都认下来，自动把原始文件名（含后缀）拼在路径后面：
     * <ul>
     *     <li>路径以斜杠结尾：{@code /sdcard/Pictures/} → {@code /sdcard/Pictures/原文件名.mp4}</li>
     *     <li>最后一段没有扩展名：{@code /sdcard/Pictures} → {@code /sdcard/Pictures/原文件名.mp4}</li>
     * </ul>
     * 给了完整文件路径（最后一段带扩展名）就原样使用。
     *
     * @param destination 目标路径，为空时取 {@code /sdcard/文件名}
     * @param fileName    文件名
     * @return 完整的目标文件路径
     */
    private String resolveTarget(String destination, String fileName) {
        if (StrUtil.isBlank(destination)) {
            return validateDestination(DESTINATION_PREFIX + fileName);
        }
        String path = destination.trim();
        if (path.endsWith("/")) {
            while (path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            return validateDestination(path + "/" + fileName);
        }
        // 最后一段没有扩展名，按目录处理
        if (!hasExtension(lastSegment(path))) {
            return validateDestination(path + "/" + fileName);
        }
        return validateDestination(path);
    }

    /**
     * 取路径的最后一段。
     *
     * @param path 路径
     * @return 最后一段路径
     */
    private static String lastSegment(String path) {
        int index = path.lastIndexOf('/');
        return index < 0 ? path : path.substring(index + 1);
    }

    /**
     * 判断一段路径是不是带扩展名的文件名。
     * <p>
     * 扩展名指最后一个点之后的部分，点不在开头（{@code .git} 这种是隐藏目录）、
     * 后面还得有内容才算扩展名。
     *
     * @param segment 路径的一段
     * @return 带扩展名返回 true
     */
    private static boolean hasExtension(String segment) {
        int index = segment.lastIndexOf('.');
        return index > 0 && index < segment.length() - 1;
    }

    /**
     * 把平台上已有的文件推送到云机（不重复上传）。
     * <p>
     * 三个来源三选一：租户文件编号、租户网盘路径、公网可下载地址。
     *
     * @param deviceIds   我们平台的设备编号集合
     * @param fileTid     租户文件编号
     * @param tenantPath  租户网盘路径
     * @param url         公网可下载地址
     * @param destination 云机里的目标路径
     * @return 每台云机的推送结果
     */
    public List<CloudFilePushResultVO> pushExisting(List<String> deviceIds, String fileTid, String tenantPath,
                                                    String url, String destination) {
        int sources = (StrUtil.isNotBlank(fileTid) ? 1 : 0)
                + (StrUtil.isNotBlank(tenantPath) ? 1 : 0)
                + (StrUtil.isNotBlank(url) ? 1 : 0);
        if (sources == 0) {
            throw new BusinessException("文件来源不可为空（租户文件编号、租户路径、下载地址三选一）");
        }
        if (sources > 1) {
            throw new BusinessException("文件来源只能选一个（租户文件编号、租户路径、下载地址三选一）");
        }
        String target = validateDestination(destination);

        Map<String, String> phoneCodeByDeviceId = CloudPhoneCodeResolver.resolve(mobileDeviceMapper, deviceIds, "推送文件");
        List<String> phoneCodes = new ArrayList<>(phoneCodeByDeviceId.values());
        Map<String, String> deviceIdByPhoneCode = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : phoneCodeByDeviceId.entrySet()) {
            deviceIdByPhoneCode.put(entry.getValue(), entry.getKey());
        }

        List<CloudFilePushResultVO> results = new ArrayList<>();
        for (List<String> batch : partition(phoneCodes, MAX_PHONE_CODES_PER_REQUEST)) {
            PushSubmission submission = submitPush(batch, fileTid, tenantPath, url, target, null);
            if (submission.taskData == null) {
                continue;
            }
            collectResults(results, submission.taskData, deviceIdByPhoneCode,
                    StrUtil.isNotBlank(fileTid) ? fileTid : null, tenantPath, submission.destination,
                    null, null, null);
        }
        return results;
    }

    /**
     * 删除云机里的文件。
     * <p>
     * 走平台的 {@code /open-api/phone/file/delete}：每台云机一个删除任务，
     * 删完还会核验文件确实不存在。只删普通文件，目录与符号链接会被平台拒绝。
     *
     * @param deviceIds   我们平台的设备编号集合
     * @param destinations 要删除的文件路径集合（云机里的完整文件路径）
     * @return 每台云机的删除结果
     */
    public List<CloudFileDeleteResultVO> deleteFiles(List<String> deviceIds, List<String> destinations) {
        if (CollUtil.isEmpty(destinations)) {
            throw new BusinessException("要删除的文件路径不可为空");
        }
        List<String> targets = new ArrayList<>();
        for (String destination : destinations) {
            String path = validateDeleteDestination(destination);
            if (!targets.contains(path)) {
                targets.add(path);
            }
        }
        if (targets.size() > MAX_DESTINATIONS_PER_REQUEST) {
            throw new BusinessException(StrUtil.format("一次最多删除 {} 个文件", MAX_DESTINATIONS_PER_REQUEST));
        }
        Map<String, String> phoneCodeByDeviceId = CloudPhoneCodeResolver.resolve(mobileDeviceMapper, deviceIds, "删除文件");
        List<String> phoneCodes = new ArrayList<>(phoneCodeByDeviceId.values());
        Map<String, String> deviceIdByPhoneCode = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : phoneCodeByDeviceId.entrySet()) {
            deviceIdByPhoneCode.put(entry.getValue(), entry.getKey());
        }

        List<CloudFileDeleteResultVO> results = new ArrayList<>();
        for (List<String> batch : partition(phoneCodes, MAX_PHONE_CODES_PER_REQUEST)) {
            CloudPhoneTaskData taskData = submitDelete(batch, targets);
            if (taskData == null) {
                continue;
            }
            collectDeleteResults(results, taskData, deviceIdByPhoneCode, targets);
        }
        return results;
    }

    /**
     * 提交删除任务。
     *
     * @param phoneCodes   本批云机编号
     * @param destinations 要删除的文件路径
     * @return 平台受理结果
     */
    private CloudPhoneTaskData submitDelete(List<String> phoneCodes, List<String> destinations) {
        try {
            return cloudApiService.unwrap(cloudClient.deleteFiles(CloudPhoneFileDeleteRequest.builder()
                    .phoneCodes(phoneCodes)
                    .destinations(destinations)
                    .build()));
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 收集一批云机的删除结果：未受理的直接记一条，受理的等任务终态。
     *
     * @param results             结果集合
     * @param taskData            平台受理结果
     * @param deviceIdByPhoneCode 云机编号 → 设备编号
     * @param destinations        要删除的文件路径
     */
    private void collectDeleteResults(List<CloudFileDeleteResultVO> results, CloudPhoneTaskData taskData,
                                      Map<String, String> deviceIdByPhoneCode, List<String> destinations) {
        if (CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
            for (CloudPhoneRejectedTask rejected : taskData.getRejectedTasks()) {
                String reason = StrUtil.isBlank(rejected.getReasonMessage())
                        ? "云平台未受理该云机的删除任务" : rejected.getReasonMessage();
                results.add(CloudFileDeleteResultVO.builder()
                        .deviceId(deviceIdByPhoneCode.get(rejected.getPhoneCode()))
                        .phoneCode(rejected.getPhoneCode())
                        .destinations(destinations)
                        .success(false)
                        .remark(reason)
                        .build());
            }
        }
        if (CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
            for (CloudPhoneAcceptedTask accepted : taskData.getAcceptedTasks()) {
                results.add(awaitDeleteResult(deviceIdByPhoneCode.get(accepted.getPhoneCode()),
                        accepted.getPhoneCode(), accepted.getTaskId(), destinations));
            }
        }
    }

    /**
     * 等待删除任务进入终态，并整理成结果。
     *
     * @param deviceId     我们平台的设备编号
     * @param phoneCode    平台云机编号
     * @param taskId       任务编号
     * @param destinations 要删除的文件路径
     * @return 删除结果
     */
    private CloudFileDeleteResultVO awaitDeleteResult(String deviceId, String phoneCode, String taskId,
                                                      List<String> destinations) {
        CloudTaskInfoItem info = awaitTask(taskId);
        if (info == null) {
            log.warn("云机[{}]删除文件任务[{}]在 {}ms 内没有结束", phoneCode, taskId, taskWaitMs);
            return CloudFileDeleteResultVO.builder()
                    .deviceId(deviceId)
                    .phoneCode(phoneCode)
                    .destinations(destinations)
                    .taskId(taskId)
                    .success(false)
                    .remark("删除任务还没有结束（任务编号：" + taskId + "），可以稍后再查")
                    .build();
        }
        boolean success = info.getStatus() != null && info.getStatus() == TASK_STATUS_SUCCESS;
        return CloudFileDeleteResultVO.builder()
                .deviceId(deviceId)
                .phoneCode(phoneCode)
                .destinations(destinations)
                .taskId(taskId)
                .status(info.getStatus())
                .statusLabel(info.getStatusLabel())
                .message(info.getMessage())
                .success(success)
                .remark(success ? "删除成功" : failDeleteMessage(info))
                .build();
    }

    /**
     * 删除失败时的说明。
     *
     * @param info 任务信息
     * @return 失败说明
     */
    private String failDeleteMessage(CloudTaskInfoItem info) {
        Integer status = info.getStatus();
        if (status != null && status == -2) {
            return "删除任务在执行前被取消";
        }
        if (status != null && status == -3) {
            return "删除任务执行超时";
        }
        if (status != null && status == -1) {
            return "删除失败" + (StrUtil.isBlank(info.getMessage()) ? "" : "：" + info.getMessage());
        }
        return "删除失败";
    }

    /**
     * 提交推送任务。
     * <p>
     * 平台在受理请求的当下就发现目标路径是目录（{@code file destination is a directory}）
     * 时，会带着这个信息直接报错、连任务都不建，这时把文件名补到路径后面重试一次。
     *
     * @param phoneCodes  本批云机编号
     * @param fileTid     租户文件编号
     * @param tenantPath  租户网盘路径
     * @param url         公网可下载地址
     * @param destination 目标路径
     * @param fileName    文件名，为空时不重试
     * @return 平台受理结果
     */
    private PushSubmission submitPush(List<String> phoneCodes, String fileTid, String tenantPath,
                                      String url, String destination, String fileName) {
        try {
            return new PushSubmission(doSubmitPush(phoneCodes, fileTid, tenantPath, url, destination), destination);
        } catch (BusinessException e) {
            if (StrUtil.isNotBlank(fileName) && isDirectoryFailure(e.getMessage())) {
                String target = appendFileName(destination, fileName);
                if (target.equals(destination)) {
                    throw errorTranslator.translate(e);
                }
                log.info("平台提示目标路径[{}]是目录，改用[{}]重新推送", destination, target);
                return new PushSubmission(doSubmitPush(phoneCodes, fileTid, tenantPath, url, target), target);
            }
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 给目标路径补上原始文件名。
     * <p>
     * 路径里已经有这个文件名了就原样返回，避免重复拼成
     * {@code /sdcard/Movies/xxx.mp4/xxx.mp4}。
     *
     * @param destination 目标路径
     * @param fileName    文件名
     * @return 补上文件名后的目标路径
     */
    private static String appendFileName(String destination, String fileName) {
        if (StrUtil.isBlank(fileName)) {
            return destination;
        }
        String suffix = "/" + fileName;
        if (destination.endsWith(suffix)) {
            return destination;
        }
        return destination + suffix;
    }

    /**
     * 一次推送的提交结果：平台受理结果 + 实际用的目标路径。
     * <p>
     * 目标路径是目录时会被自动改成「目录 + 文件名」重推，这里要记下真正用的那个路径，
     * 返回给调用方的结果里才不会显示成目录。
     */
    private static final class PushSubmission {

        /**
         * 平台受理结果
         */
        private final CloudPhoneTaskData taskData;

        /**
         * 实际提交给平台的目标路径
         */
        private final String destination;

        private PushSubmission(CloudPhoneTaskData taskData, String destination) {
            this.taskData = taskData;
            this.destination = destination;
        }
    }

    /**
     * 调用平台的推送接口。
     *
     * @param phoneCodes  本批云机编号
     * @param fileTid     租户文件编号
     * @param tenantPath  租户网盘路径
     * @param url         公网可下载地址
     * @param destination 目标路径
     * @return 平台受理结果
     */
    private CloudPhoneTaskData doSubmitPush(List<String> phoneCodes, String fileTid, String tenantPath,
                                            String url, String destination) {
        if (StrUtil.isNotBlank(fileTid)) {
            return cloudApiService.unwrap(cloudClient.pushFile(CloudPhoneFilePushRequest.builder()
                    .phoneCodes(phoneCodes)
                    .fileTid(fileTid)
                    .destination(destination)
                    .build()));
        }
        if (StrUtil.isNotBlank(tenantPath)) {
            return cloudApiService.unwrap(cloudClient.pushFileByPath(CloudPhoneFilePushPathRequest.builder()
                    .phoneCodes(phoneCodes)
                    .tenantPath(tenantPath)
                    .destination(destination)
                    .build()));
        }
        return cloudApiService.unwrap(cloudClient.pushFileByUrl(CloudPhoneFilePushUrlRequest.builder()
                .phoneCodes(phoneCodes)
                .url(url)
                .destination(destination)
                .build()));
    }

    /**
     * 收集一批云机的推送结果：未受理的直接记一条，受理的等任务终态。
     * <p>
     * 平台报「目标路径已经是目录」（{@code file destination is a directory}）时，
     * 说明调用方给的是目录而不是完整文件路径，这时把文件名补到路径后面重推一次。
     *
     * @param results              结果集合
     * @param taskData             平台受理结果
     * @param deviceIdByPhoneCode  云机编号 → 设备编号
     * @param fileTid              租户文件编号
     * @param tenantPath           租户网盘路径
     * @param destination          目标路径
     * @param fileName             文件名，为空表示不重试
     * @param size                 文件字节数
     * @param sha256               文件摘要
     */
    private void collectResults(List<CloudFilePushResultVO> results, CloudPhoneTaskData taskData,
                                Map<String, String> deviceIdByPhoneCode, String fileTid, String tenantPath,
                                String destination, String fileName, Long size, String sha256) {
        if (CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
            for (CloudPhoneRejectedTask rejected : taskData.getRejectedTasks()) {
                String reason = StrUtil.isBlank(rejected.getReasonMessage())
                        ? "云平台未受理该云机的文件推送任务" : rejected.getReasonMessage();
                String deviceId = deviceIdByPhoneCode.get(rejected.getPhoneCode());
                if (StrUtil.isNotBlank(fileName) && isDirectoryFailure(reason)) {
                    results.add(retryAsDirectory(deviceId, rejected.getPhoneCode(), fileTid, tenantPath,
                            destination, fileName, size, sha256, reason));
                    continue;
                }
                results.add(CloudFilePushResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(rejected.getPhoneCode())
                        .fileTid(fileTid)
                        .tenantPath(tenantPath)
                        .destination(destination)
                        .fileName(fileName)
                        .fileSize(size)
                        .sha256(sha256)
                        .success(false)
                        .remark(reason)
                        .build());
            }
        }
        if (CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
            for (CloudPhoneAcceptedTask accepted : taskData.getAcceptedTasks()) {
                String deviceId = deviceIdByPhoneCode.get(accepted.getPhoneCode());
                CloudFilePushResultVO result = awaitResult(deviceId, accepted.getPhoneCode(),
                        accepted.getTaskId(), fileTid, tenantPath, destination, fileName, size, sha256);
                if (StrUtil.isNotBlank(fileName) && !Boolean.TRUE.equals(result.getSuccess())
                        && isDirectoryFailure(StrUtil.blankToDefault(result.getMessage(), result.getRemark()))) {
                    result = retryAsDirectory(deviceId, accepted.getPhoneCode(), fileTid, tenantPath,
                            destination, fileName, size, sha256, result.getRemark());
                }
                results.add(result);
            }
        }
    }

    /**
     * 目标路径在云机里已经是目录时，把文件名补到路径后面重推一次。
     *
     * @param deviceId    我们平台的设备编号
     * @param phoneCode   平台云机编号
     * @param fileTid     租户文件编号
     * @param tenantPath  租户网盘路径
     * @param destination 原目标路径
     * @param fileName    文件名
     * @param size        文件字节数
     * @param sha256      文件摘要
     * @param reason      第一次失败的原因
     * @return 推送结果
     */
    private CloudFilePushResultVO retryAsDirectory(String deviceId, String phoneCode, String fileTid,
                                                   String tenantPath, String destination, String fileName,
                                                   Long size, String sha256, String reason) {
        String target = appendFileName(destination, fileName);
        log.info("云机[{}]目标路径[{}]已经是目录，改用[{}]重新推送", phoneCode, destination, target);
        CloudPhoneTaskData taskData = submitPush(List.of(phoneCode), fileTid, null, null, target, null).taskData;
        if (taskData != null) {
            for (CloudPhoneAcceptedTask accepted : taskData.getAcceptedTasks()) {
                return awaitResult(deviceId, phoneCode, accepted.getTaskId(), fileTid, tenantPath, target,
                        fileName, size, sha256);
            }
            for (CloudPhoneRejectedTask rejected : taskData.getRejectedTasks()) {
                return CloudFilePushResultVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(phoneCode)
                        .fileTid(fileTid)
                        .tenantPath(tenantPath)
                        .destination(target)
                        .fileName(fileName)
                        .fileSize(size)
                        .sha256(sha256)
                        .success(false)
                        .remark(StrUtil.isBlank(rejected.getReasonMessage()) ? reason : rejected.getReasonMessage())
                        .build();
            }
        }
        return CloudFilePushResultVO.builder()
                .deviceId(deviceId)
                .phoneCode(phoneCode)
                .fileTid(fileTid)
                .tenantPath(tenantPath)
                .destination(target)
                .fileName(fileName)
                .fileSize(size)
                .sha256(sha256)
                .success(false)
                .remark(reason + "（改成 " + target + " 之后仍然失败）")
                .build();
    }

    /**
     * 判断平台的失败原因是不是「目标路径已经是目录」。
     *
     * @param text 平台的失败信息
     * @return 是目录则返回 true
     */
    private static boolean isDirectoryFailure(String text) {
        if (StrUtil.isBlank(text)) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("is a directory") || lower.contains("is directory");
    }

    /**
     * 等待推送任务进入终态，并整理成结果。
     *
     * @param deviceId    我们平台的设备编号
     * @param phoneCode   平台云机编号
     * @param taskId      任务编号
     * @param fileTid     租户文件编号
     * @param tenantPath  租户网盘路径
     * @param destination 目标路径
     * @param fileName    文件名
     * @param size        文件字节数
     * @param sha256      文件摘要
     * @return 推送结果
     */
    private CloudFilePushResultVO awaitResult(String deviceId, String phoneCode, String taskId, String fileTid,
                                               String tenantPath, String destination, String fileName,
                                               Long size, String sha256) {
        CloudTaskInfoItem info = awaitTask(taskId);
        if (info == null) {
            log.warn("云机[{}]文件推送任务[{}]在 {}ms 内没有结束", phoneCode, taskId, taskWaitMs);
            return CloudFilePushResultVO.builder()
                    .deviceId(deviceId)
                    .phoneCode(phoneCode)
                    .fileTid(fileTid)
                    .tenantPath(tenantPath)
                    .destination(destination)
                    .fileName(fileName)
                    .fileSize(size)
                    .sha256(sha256)
                    .taskId(taskId)
                    .success(false)
                    .remark("文件推送任务还没有结束（任务编号：" + taskId + "），可以稍后再查")
                    .build();
        }
        boolean success = info.getStatus() != null && info.getStatus() == TASK_STATUS_SUCCESS;
        return CloudFilePushResultVO.builder()
                .deviceId(deviceId)
                .phoneCode(phoneCode)
                .fileTid(fileTid)
                .tenantPath(tenantPath)
                .destination(destination)
                .fileName(fileName)
                .fileSize(size)
                .sha256(sha256)
                .taskId(taskId)
                .status(info.getStatus())
                .statusLabel(info.getStatusLabel())
                .message(info.getMessage())
                .success(success)
                .remark(success ? "推送成功" : failMessage(info))
                .build();
    }

    /**
     * 失败时的说明。
     *
     * @param info 任务信息
     * @return 失败说明
     */
    private String failMessage(CloudTaskInfoItem info) {
        Integer status = info.getStatus();
        if (isDirectoryFailure(info.getMessage())) {
            return "目标路径在云机里已经是目录，请指定完整文件路径（例如 /sdcard/Pictures/文件名.mp4）";
        }
        if (status != null && status == -2) {
            return "文件推送任务在执行前被取消";
        }
        if (status != null && status == -3) {
            return "文件推送任务执行超时";
        }
        if (status != null && status == -1) {
            return "文件推送失败" + (StrUtil.isBlank(info.getMessage()) ? "" : "：" + info.getMessage());
        }
        return "文件推送失败";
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
     * 计算文件 SHA-256 摘要。
     *
     * @param file 文件
     * @return 小写十六进制摘要
     */
    private String sha256(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return CloudTenantFileUploader.sha256(in);
        } catch (Exception e) {
            throw new BusinessException("计算文件摘要失败：" + e.getMessage());
        }
    }

    /**
     * 租户网盘里的默认存放路径：按日期分目录，文件名带上摘要前几位便于排查。
     *
     * @param sha256   文件摘要
     * @param fileName 文件名
     * @return 租户网盘路径
     */
    private String defaultTenantPath(String sha256, String fileName) {
        String prefix = StrUtil.isBlank(tenantPathPrefix) ? "/upload" : tenantPathPrefix.trim();
        if (!prefix.startsWith("/")) {
            prefix = "/" + prefix;
        }
        while (prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        String day = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        return prefix + "/" + day + "/" + sha256.substring(0, 8) + "-" + fileName;
    }

    /**
     * 校验租户网盘路径。
     *
     * @param tenantPath 租户网盘路径
     * @return 校验后的路径
     */
    private String validateTenantPath(String tenantPath) {
        String path = tenantPath.trim();
        if (!path.startsWith("/")) {
            throw new BusinessException("租户网盘路径必须以 / 开头");
        }
        if (path.length() > 2048) {
            throw new BusinessException("租户网盘路径过长");
        }
        checkPathSegments(path, "租户网盘路径");
        return path;
    }

    /**
     * 校验云机里的目标路径。
     * <p>
     * 平台要求：必须以 {@code /sdcard/} 开头，不能有空路径段、点路径段、
     * 控制字符，也不能以斜杠结尾。推送的目标路径还不允许出现通配符
     * （{@code *}、{@code ?}），否则平台那边会把路径当成通配符处理，
     * 结果就是在根目录里多出一个名字带 {@code **} 的怪文件。
     *
     * @param destination 目标路径
     * @return 校验后的路径
     */
    private String validateDestination(String destination) {
        return validateCloudPath(destination, "云机里的目标路径", false);
    }

    /**
     * 校验要删除的云机内文件路径。
     * <p>
     * 规则与目标路径一致，但允许通配符：平台的删除接口把 {@code *}、{@code ?}
     * 当普通字符处理，所以带 {@code **} 的残留文件（失败推送留下的）也能按原名删掉。
     *
     * @param destination 要删除的文件路径
     * @return 校验后的路径
     */
    private String validateDeleteDestination(String destination) {
        return validateCloudPath(destination, "要删除的文件路径", true);
    }

    /**
     * 校验云机里的路径。
     *
     * @param destination    路径
     * @param name          路径的名称，用于报错文案
     * @param allowWildcard 是否允许通配符
     * @return 校验后的路径
     */
    private String validateCloudPath(String destination, String name, boolean allowWildcard) {
        if (StrUtil.isBlank(destination)) {
            throw new BusinessException(name + "不可为空");
        }
        String path = destination.trim();
        if (!path.startsWith(DESTINATION_PREFIX)) {
            throw new BusinessException(name + "必须以 " + DESTINATION_PREFIX + " 开头");
        }
        if (path.length() > MAX_DESTINATION_LENGTH) {
            throw new BusinessException(StrUtil.format(name + "过长，不能超过 {} 个字符",
                    MAX_DESTINATION_LENGTH));
        }
        if (path.endsWith("/")) {
            throw new BusinessException(name + "不能以斜杠结尾（要推进目录请写完整的文件路径）");
        }
        if (!allowWildcard && (path.indexOf('*') >= 0 || path.indexOf('?') >= 0)) {
            throw new BusinessException(name + "不能包含 * 或 ? 这些通配符（要推进目录请写完整的文件路径）");
        }
        checkPathSegments(path, name);
        return path;
    }

    /**
     * 检查路径里的路径段：不能有空段、点段，也不能有控制字符。
     *
     * @param path 路径
     * @param name 路径的名称，用于报错文案
     */
    private void checkPathSegments(String path, String name) {
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                throw new BusinessException(name + "不能包含控制字符");
            }
        }
        String[] segments = path.split("/");
        // 绝对路径的第一段是空的（开头那个斜杠），不算路径段
        int from = path.startsWith("/") ? 1 : 0;
        for (int i = from; i < segments.length; i++) {
            String segment = segments[i];
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new BusinessException(name + "不能包含空路径段或点路径段");
            }
        }
    }

    /**
     * 文件名清洗：去掉路径分隔符与控制字符，避免拼出非法路径。
     *
     * @param originalName 原始文件名
     * @return 清洗后的文件名
     */
    private String safeFileName(String originalName) {
        String name = StrUtil.isBlank(originalName) ? "file" : originalName.trim();
        name = name.replace('\\', '_').replace('/', '_');
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                continue;
            }
            sb.append(c);
        }
        name = sb.toString();
        while (name.startsWith(".")) {
            name = name.substring(1);
        }
        if (StrUtil.isBlank(name)) {
            throw new BusinessException("上传文件名不可为空");
        }
        return name;
    }

    /**
     * 按文件扩展名推断平台的文件分类。
     *
     * @param fileName 文件名
     * @return 文件分类（APK / IMAGE / VIDEO / AUDIO / OTHER）
     */
    private String fileCategoryOf(String fileName) {
        int index = fileName.lastIndexOf('.');
        String suffix = index < 0 ? "" : fileName.substring(index + 1).toLowerCase(Locale.ROOT);
        switch (suffix) {
            case "apk":
            case "xapk":
            case "apks":
                return "APK";
            case "jpg":
            case "jpeg":
            case "png":
            case "webp":
            case "gif":
            case "bmp":
                return "IMAGE";
            case "mp4":
            case "mov":
            case "mkv":
            case "avi":
                return "VIDEO";
            case "mp3":
            case "wav":
            case "aac":
            case "m4a":
                return "AUDIO";
            default:
                return "OTHER";
        }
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
