package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.api.service.device.dto.OnClickNewDeviceDTO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQuickNewRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 云机一键新机服务。
 * <p>
 * 云机跑在云平台容器里，本地那套「SSH 登盒子 + adb 改机」的路子对云机不适用，
 * 一键新机走云 IaaS 开放平台：{@code POST /open-api/phone/quick-new}，
 * 为云机重新生成实例与设备身份信息（机型、镜像都可以在请求里指定，不指定就保持当前取值）。
 * <p>
 * 平台侧是异步任务：接口同步返回受理结果（{@code acceptedTasks} / {@code rejectedTasks}），
 * 真正的新机动作在后台执行。所以这里的处理是：
 * <ol>
 *     <li>提交任务，被平台拒绝直接把平台给的原因抛给前端；</li>
 *     <li>在 {@code callfans.cloud.quick-new.wait-ms} 内轮询任务状态；</li>
 *     <li>任务成功就把平台侧新的运行画像（机型、品牌、镜像、IP、状态）刷回设备行；</li>
 *     <li>等待超时的，转后台线程继续等并刷新，本次请求先返回成功。</li>
 * </ol>
 *
 * @author everyBody
 * @since 2026-11-04
 */
@Slf4j
@Service
public class CloudPhoneQuickNewService {

    /**
     * 任务状态：执行成功
     */
    private static final int TASK_STATUS_SUCCESS = 6;

    /**
     * 任务终态：执行失败、执行前取消、执行超时
     */
    private static final List<Integer> TASK_FINAL_STATUS = List.of(-1, -2, -3);

    /**
     * 同步等待任务完成的时长（毫秒）
     */
    @Value("${callfans.cloud.quick-new.wait-ms:60000}")
    private long waitMs;

    /**
     * 轮询任务状态的间隔（毫秒）
     */
    @Value("${callfans.cloud.quick-new.poll-interval-ms:3000}")
    private long pollIntervalMs;

    /**
     * 转后台等待时最长等待时长（毫秒）
     */
    @Value("${callfans.cloud.quick-new.async-timeout-ms:300000}")
    private long asyncTimeoutMs;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    @Resource
    private CloudPhoneDeviceProfile deviceProfile;

    @Resource
    private CloudPhoneCatalogService catalogService;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    @Resource(name = "device-thread")
    private ThreadPoolTaskExecutor threadPool;

    /**
     * 判断设备是不是云机。
     * <p>
     * 以数据库里「设备 → 所属服务器」的芯片类型为准（{@code mobile_arm_server.chip_code = CLOUD_PHONE}），
     * 不依赖前端传的 chipCode，避免前端漏传时把云机当普通盒子处理。
     *
     * @param device 设备
     * @return 是云机返回 true
     */
    public boolean isCloudDevice(MobileDevice device) {
        CloudDeviceInfoDTO info = loadCloudInfo(device);
        return info != null && ArmChipEnum.CLOUD_PHONE.equals(info.getChip());
    }

    /**
     * 查设备的云机信息。
     *
     * @param device 设备
     * @return 云机信息，查不到返回 null
     */
    private CloudDeviceInfoDTO loadCloudInfo(MobileDevice device) {
        if (device == null || device.getId() == null) {
            return null;
        }
        List<CloudDeviceInfoDTO> cloudDevices =
                mobileDeviceMapper.selectCloudDevices(List.of(String.valueOf(device.getId())));
        if (CollUtil.isEmpty(cloudDevices)) {
            return null;
        }
        return cloudDevices.get(0);
    }

    /**
     * 取云机的平台编号。
     * <p>
     * 以数据库里的平台云机编号为准（刷新节点时落的），取不到再退回设备行上已落的编号。
     *
     * @param device 设备
     * @return 平台云机编号
     */
    private String resolvePhoneCode(MobileDevice device) {
        CloudDeviceInfoDTO info = loadCloudInfo(device);
        if (info != null && StrUtil.isNotBlank(info.getDeviceCode())) {
            return info.getDeviceCode();
        }
        return device == null ? null : device.getDeviceCode();
    }

    /**
     * 云机一键新机。
     *
     * @param device 待新机的云机设备
     * @param dto    一键新机参数（机型取 {@code category}，镜像取 {@code image}，
     *               两者都可不传，不传就保持云机当前取值）
     * @return 设备编号
     */
    public String quickNew(MobileDevice device, OnClickNewDeviceDTO dto) {
        String phoneCode = resolvePhoneCode(device);
        if (StrUtil.isBlank(phoneCode)) {
            throw new BusinessException("云机缺少平台编号，请先刷新节点后再新机");
        }
        CloudPhoneQuickNewRequest request = CloudPhoneQuickNewRequest.builder()
                .phoneCodes(List.of(phoneCode))
                .phoneModelCode(catalogService.resolveModelCode(dto.getBrand(), dto.getCategory()))
                .image(catalogService.resolveImage(dto.getImage()))
                .build();
        CloudPhoneTaskData taskData = submit(request);
        CloudPhoneAcceptedTask accepted = findAccepted(taskData, phoneCode);
        if (accepted == null) {
            throw new BusinessException(rejectReason(taskData, phoneCode));
        }
        log.info("云机[{}]一键新机任务已被云平台受理，任务编号=[{}]，目标机型=[{}]，目标镜像=[{}]",
                phoneCode, accepted.getTaskId(), request.getPhoneModelCode(),
                request.getImage() == null ? "保持当前" : request.getImage().getName() + ":"
                        + request.getImage().getTag());

        Integer status = awaitTask(accepted.getTaskId(), waitMs);
        if (status == null) {
            // 平台侧新机要重新生成实例，耗时比一般任务长，同步等不到就转后台继续等
            log.warn("云机[{}]一键新机任务[{}]在 {}ms 内未完成，转后台等待", phoneCode, accepted.getTaskId(), waitMs);
            refreshInBackground(accepted.getTaskId(), phoneCode);
            return device.getId() == null ? null : device.getId().toString();
        }
        if (status != TASK_STATUS_SUCCESS) {
            throw new BusinessException("云机一键新机任务执行失败，任务状态：" + status);
        }
        refreshDeviceProfile(device, phoneCode);
        return device.getId() == null ? null : device.getId().toString();
    }

    /**
     * 提交一键新机任务。
     *
     * @param request 一键新机请求
     * @return 平台受理结果
     */
    private CloudPhoneTaskData submit(CloudPhoneQuickNewRequest request) {
        try {
            return cloudApiService.unwrap(cloudClient.quickNewPhones(request));
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 从受理结果里找云机对应的已受理任务。
     *
     * @param taskData  受理结果
     * @param phoneCode 云机编号
     * @return 已受理任务，未受理时返回 null
     */
    private CloudPhoneAcceptedTask findAccepted(CloudPhoneTaskData taskData, String phoneCode) {
        if (taskData == null || CollUtil.isEmpty(taskData.getAcceptedTasks())) {
            return null;
        }
        return taskData.getAcceptedTasks().stream()
                .filter(task -> phoneCode.equals(task.getPhoneCode()))
                .findFirst()
                .orElse(null);
    }

    /**
     * 取平台给出的未受理原因。
     *
     * @param taskData  受理结果
     * @param phoneCode 云机编号
     * @return 拒绝原因
     */
    private String rejectReason(CloudPhoneTaskData taskData, String phoneCode) {
        if (taskData != null && CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
            for (CloudPhoneRejectedTask rejected : taskData.getRejectedTasks()) {
                if (phoneCode.equals(rejected.getPhoneCode())) {
                    return StrUtil.isBlank(rejected.getReasonMessage())
                            ? "云平台拒绝了一键新机" : rejected.getReasonMessage();
                }
            }
        }
        return "云平台未受理该云机的一键新机";
    }

    /**
     * 轮询任务状态直到任务进入终态。
     *
     * @param taskId    任务编号
     * @param timeoutMs 最长等待时长
     * @return 任务状态；超时返回 null
     */
    private Integer awaitTask(String taskId, long timeoutMs) {
        if (StrUtil.isBlank(taskId)) {
            return null;
        }
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            Integer status = taskStatus(taskId);
            if (status != null) {
                if (status == TASK_STATUS_SUCCESS || TASK_FINAL_STATUS.contains(status)) {
                    return status;
                }
            }
            if (System.currentTimeMillis() >= deadline) {
                return null;
            }
            try {
                Thread.sleep(pollIntervalMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
    }

    /**
     * 查询任务状态。
     *
     * @param taskId 任务编号
     * @return 任务状态，查不到时返回 null
     */
    private Integer taskStatus(String taskId) {
        try {
            CloudTaskInfoItem info = cloudApiService.unwrap(cloudClient.getTaskInfo(
                    CloudTaskInfoRequest.builder().taskId(taskId).build()));
            return info == null ? null : info.getStatus();
        } catch (BusinessException e) {
            log.warn("查询云平台任务[{}]状态失败：{}", taskId, e.getMessage());
            return null;
        }
    }

    /**
     * 刷新设备行上的云机运行画像。
     *
     * @param device    设备
     * @param phoneCode 云机编号
     */
    private void refreshDeviceProfile(MobileDevice device, String phoneCode) {
        CloudPhoneQueryItem phone = queryPhone(phoneCode);
        if (phone == null) {
            log.warn("云平台未查到云机[{}]的新画像，设备信息保持不变", phoneCode);
            return;
        }
        deviceProfile.apply(device, phone);
        mobileDeviceMapper.updateById(device);
        log.info("云机[{}]一键新机完成，设备画像已刷新：机型=[{}] 品牌=[{}] IP=[{}] 状态=[{}]",
                phoneCode, device.getDeviceMode(), device.getBrand(), device.getDeviceIp(), device.getDeviceStatus());
    }

    /**
     * 查云机在平台上的最新信息。
     * <p>
     * 平台的云机查询接口没有按云机编号精确过滤的条件，只能滚动拉取后按编号匹配。
     *
     * @param phoneCode 云机编号
     * @return 云机信息，查不到时返回 null
     */
    private CloudPhoneQueryItem queryPhone(String phoneCode) {
        try {
            List<CloudPhoneQueryItem> phones = cloudApiService.scrollAll(
                    scroller -> cloudClient.queryPhones(
                            CloudPhoneQueryRequest.builder().scroller(scroller).build()));
            return phones.stream()
                    .filter(phone -> phoneCode.equals(phone.getPhoneCode()))
                    .findFirst()
                    .orElse(null);
        } catch (BusinessException e) {
            log.warn("查询云机[{}]信息失败：{}", phoneCode, e.getMessage());
            return null;
        }
    }

    /**
     * 后台等待任务完成并刷新设备画像。
     *
     * @param taskId    任务编号
     * @param phoneCode 云机编号
     */
    private void refreshInBackground(String taskId, String phoneCode) {
        try {
            threadPool.execute(() -> {
                Integer status = awaitTask(taskId, asyncTimeoutMs);
                if (status == null) {
                    log.warn("云机[{}]一键新机任务[{}]后台等待超时，设备信息未刷新", phoneCode, taskId);
                    return;
                }
                if (status != TASK_STATUS_SUCCESS) {
                    log.warn("云机[{}]一键新机任务[{}]执行失败，任务状态：{}", phoneCode, taskId, status);
                    return;
                }
                MobileDevice device = mobileDeviceMapper.selectOne(
                        new LambdaQueryWrapper<MobileDevice>()
                                .eq(MobileDevice::getDeviceCode, phoneCode));
                if (device != null) {
                    refreshDeviceProfile(device, phoneCode);
                }
            });
        } catch (Exception e) {
            log.warn("云机[{}]一键新机后台刷新任务提交失败：{}", phoneCode, e.getMessage());
        }
    }
}
