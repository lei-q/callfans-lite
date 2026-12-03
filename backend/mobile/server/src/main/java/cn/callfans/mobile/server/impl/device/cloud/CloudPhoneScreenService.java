package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPreviewItemVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPreviewVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScreenFollowerGroupVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScreenMemberVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScreenTicketDetailVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScreenTicketVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneConnectionTicketRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneConnectionTicketResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketFollowers;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketMember;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScreenshotTokenRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScreenshotTokenResponse;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 云机投屏服务。
 * <p>
 * 云机的画面在云平台容器内，本地盒子那套「SSH 端口映射 + 投屏代理」对云机不适用，
 * 必须由后端向云平台申请一次性连接凭证，再把信令地址、TURN 地址与 Token 透传给前端，
 * 前端用 WebRTC SDK 建立投屏连接。AK/SK 只在本服务内部参与签名，绝不下发。
 * <p>
 * 单控与群控对前端是同一个接口：单控就是「主控 + 0 个从控」，响应结构一致，
 * 前端一套代码即可处理（主控走一路 WebRTC，从控按信令地址分组走纯 WebSocket 控制连接）。
 * <p>
 * 平台侧对应接口：
 * <ul>
 *     <li>单控投屏：{@code POST /open-api/phone/connection-ticket}</li>
 *     <li>群控投屏：{@code POST /open-api/phone/group-connection-ticket}
 *     （平台强制至少 1 台从控，所以单台云机只能走单控接口）</li>
 *     <li>实时预览：{@code POST /open-api/phone/screenshot-token}</li>
 * </ul>
 * <p>
 * 平台只认云机业务编号（{@code phoneCode}），与 {@code mobile_device.device_code} 一致；
 * 设备编号（{@code mobile_device.id}）只在业务侧使用，前端拿不到云机编号也能投屏。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneScreenService {

    /**
     * 连接票据最小有效时长（毫秒），平台下限 5 秒
     */
    private static final int MIN_TICKET_DURATION_MS = 5000;

    /**
     * 连接票据最大有效时长（毫秒），平台上限 5 分钟
     */
    private static final int MAX_TICKET_DURATION_MS = 300000;

    /**
     * 连接票据默认有效时长（毫秒），与平台默认值一致
     */
    private static final int DEFAULT_TICKET_DURATION_MS = 25000;

    /**
     * 截图预览令牌默认有效时长（毫秒）
     */
    private static final int DEFAULT_PREVIEW_DURATION_MS = 120000;

    /**
     * 截图预览令牌最大有效时长（毫秒），平台上限 20 分钟
     */
    private static final int MAX_PREVIEW_DURATION_MS = 1200000;

    /**
     * 群控单次最多云机数（主控 + 从控），平台上限 100
     */
    private static final int MAX_GROUP_SIZE = 100;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    /**
     * 签发云机投屏连接凭证（单控 / 群控统一入口）。
     * <p>
     * 只用一个设备编号集合：第 1 台是主控，其余是从控。
     * 只有 1 台时按单控处理：调用平台单控接口，{@code followerGroups} 返回空数组；
     * 多台时调用平台群控接口，主控与从控整批校验。
     * <p>
     * 云机没开机（已关机 / 已离线）不当作错误：直接返回空凭证，不抛异常，
     * 也不去找平台要凭证；平台返回「云机未运行」时同样返回空凭证。
     *
     * @param deviceIds   设备编号集合（{@code mobile_device.id}），第 1 台是主控，其余是从控
     * @param durationMs 凭证有效时长（毫秒），为空取默认 25 秒
     * @return 投屏连接凭证，云机没开机时返回空凭证
     */
    public CloudScreenTicketVO issueTicket(List<String> deviceIds, Integer durationMs) {
        if (CollUtil.isEmpty(deviceIds)) {
            throw new BusinessException("设备编号集合不可为空");
        }
        // 去重并保持前端给的顺序，第 1 台是主控
        Set<String> distinctIds = new LinkedHashSet<>();
        for (String deviceId : deviceIds) {
            if (StrUtil.isNotBlank(deviceId)) {
                distinctIds.add(deviceId);
            }
        }
        if (distinctIds.isEmpty()) {
            throw new BusinessException("设备编号集合不可为空");
        }
        List<String> allIds = new ArrayList<>(distinctIds);
        if (allIds.size() > MAX_GROUP_SIZE) {
            throw new BusinessException("群控云机数量不能超过 " + MAX_GROUP_SIZE + " 台");
        }
        int duration = normalizeTicketDuration(durationMs);

        Map<String, CloudDeviceInfoDTO> deviceMap = loadCloudDevices(allIds);
        // 校验设备存在、是云机、有云机编号
        for (int i = 0; i < allIds.size(); i++) {
            requireCloudDevice(deviceMap, allIds.get(i), i == 0 ? "主控" : "从控");
        }
        // 云机没开机：直接返回空凭证，不抛异常，也不去找平台要凭证
        for (String deviceId : allIds) {
            if (!isPoweredOn(deviceMap.get(deviceId))) {
                log.info("云机投屏凭证签发：云机没开机，返回空凭证，设备编号：【{}】", deviceId);
                return emptyTicket();
            }
        }
        String mainDeviceId = allIds.get(0);
        List<String> followerIds = allIds.subList(1, allIds.size());
        CloudScreenTicketVO ticket = followerIds.isEmpty()
                ? issueSingleTicket(mainDeviceId, duration, deviceMap)
                : issueGroupTicket(mainDeviceId, followerIds, duration, deviceMap);
        // 平台说云机没运行（本地状态快照可能还没刷新）时不报错，返回空凭证
        if (ticket == null) {
            log.warn("云机投屏凭证签发：平台返回云机未运行，返回空凭证，设备编号：【{}】", allIds);
            return emptyTicket();
        }
        return ticket;
    }

    /**
     * 构造没有凭证的空结果（云机没开机时返回）。
     *
     * @return 空凭证结果
     */
    private CloudScreenTicketVO emptyTicket() {
        return CloudScreenTicketVO.builder()
                .main(null)
                .followerGroups(new ArrayList<>())
                .build();
    }

    /**
     * 判断云机是否开机。
     * <p>
     * {@code mobile_device.device_status} 是刷新节点时落的运行状态快照，
     * {@code ONLINE} / {@code POWER_ON} 表示在跑，{@code OFFLINE} / {@code SHUTDOWN} 表示没开机；
     * 快照为空（还没刷新过）时不做判断，交给平台返回。
     *
     * @param device 云机设备信息
     * @return 是开机状态返回 true
     */
    private boolean isPoweredOn(CloudDeviceInfoDTO device) {
        String status = device.getDeviceStatus();
        if (StrUtil.isBlank(status)) {
            return true;
        }
        return !DeviceStateEnum.OFFLINE.name().equalsIgnoreCase(status)
                && !"SHUTDOWN".equalsIgnoreCase(status);
    }

    /**
     * 签发云机实时截图预览令牌。
     * <p>
     * 返回的预览地址已包含 token，前端直接 GET 取图即可；预览地址不要落库、不要打印日志。
     *
     * @param deviceIds  设备编号集合
     * @param durationMs 令牌有效时长（毫秒），为空取默认 2 分钟
     * @return 各云机的预览地址
     */
    public CloudPreviewVO issuePreview(List<String> deviceIds, Integer durationMs) {
        if (CollUtil.isEmpty(deviceIds)) {
            throw new BusinessException("设备编号集合不可为空");
        }
        Set<String> distinctIds = new LinkedHashSet<>();
        for (String deviceId : deviceIds) {
            if (StrUtil.isNotBlank(deviceId)) {
                distinctIds.add(deviceId);
            }
        }
        if (distinctIds.isEmpty()) {
            throw new BusinessException("设备编号集合不可为空");
        }
        Map<String, CloudDeviceInfoDTO> deviceMap = loadCloudDevices(new ArrayList<>(distinctIds));
        List<String> phoneCodes = new ArrayList<>();
        for (String deviceId : distinctIds) {
            phoneCodes.add(requireCloudDevice(deviceMap, deviceId, "").getDeviceCode());
        }
        int duration = normalizePreviewDuration(durationMs);
        log.info("签发云机截图预览令牌，云机数量：【{}】，有效期：【{}】毫秒", phoneCodes.size(), duration);
        CloudPhoneScreenshotTokenResponse response = requestScreenshotTokens(phoneCodes, duration);
        List<CloudPreviewItemVO> previews = new ArrayList<>();
        if (response != null && CollUtil.isNotEmpty(response.getPreviews())) {
            for (CloudPhoneScreenshotTokenResponse.Preview preview : response.getPreviews()) {
                previews.add(CloudPreviewItemVO.builder()
                        .deviceId(deviceIdOfPhoneCode(deviceMap, preview.getPhoneCode()))
                        .phoneCode(preview.getPhoneCode())
                        .previewUrl(preview.getPreviewUrl())
                        .build());
            }
        }
        return CloudPreviewVO.builder().previews(previews).build();
    }

    /**
     * 签发单台云机的投屏连接凭证。
     *
     * @param deviceId  主控设备编号
     * @param duration  凭证有效时长
     * @param deviceMap 设备编号 -> 设备信息
     * @return 投屏连接凭证，云机没开机时返回 null
     */
    private CloudScreenTicketVO issueSingleTicket(String deviceId, int duration, Map<String, CloudDeviceInfoDTO> deviceMap) {
        CloudDeviceInfoDTO device = deviceMap.get(deviceId);
        log.info("签发云机投屏凭证（单控），设备编号：【{}】，云机编号：【{}】，有效期：【{}】毫秒",
                deviceId, device.getDeviceCode(), duration);
        CloudPhoneConnectionTicketResponse ticket = requestSingleTicket(device.getDeviceCode(), duration);
        if (ticket == null) {
            return null;
        }
        return CloudScreenTicketVO.builder()
                .main(CloudScreenMemberVO.builder()
                        .deviceId(deviceId)
                        .phoneCode(device.getDeviceCode())
                        .ticket(toTicketDetail(deviceId, device.getDeviceCode(), ticket))
                        .build())
                .followerGroups(new ArrayList<>())
                .build();
    }

    /**
     * 签发群控投屏连接凭证。
     *
     * @param mainDeviceId 主控设备编号
     * @param followerIds  从控设备编号
     * @param duration     凭证有效时长
     * @param deviceMap    设备编号 -> 设备信息
     * @return 群控投屏连接凭证，云机没开机时返回 null
     */
    private CloudScreenTicketVO issueGroupTicket(String mainDeviceId, List<String> followerIds, int duration,
                                                 Map<String, CloudDeviceInfoDTO> deviceMap) {
        CloudDeviceInfoDTO main = deviceMap.get(mainDeviceId);
        List<String> followerPhoneCodes = new ArrayList<>();
        for (String followerDeviceId : followerIds) {
            CloudDeviceInfoDTO follower = deviceMap.get(followerDeviceId);
            // 跨板卡的云机也能群控（平台按信令地址分组），这里只提示一下
            if (!follower.getNodeId().equals(main.getNodeId())) {
                log.warn("群控投屏：主控设备【{}】与从控设备【{}】不在同一板卡（节点编号分别为 {}、{}）",
                        mainDeviceId, followerDeviceId, main.getNodeId(), follower.getNodeId());
            }
            followerPhoneCodes.add(follower.getDeviceCode());
        }
        log.info("签发群控云机投屏凭证，主控设备：【{}】，从控数量：【{}】，有效期：【{}】毫秒",
                mainDeviceId, followerPhoneCodes.size(), duration);
        CloudPhoneGroupConnectionTicketResponse response = requestGroupTicket(
                main.getDeviceCode(), followerPhoneCodes, duration);
        if (response == null) {
            return null;
        }
        return toScreenTicket(deviceMap, response);
    }

    /**
     * 查询设备信息，只保留云机。
     *
     * @param deviceIds 设备编号集合
     * @return 设备编号 -> 设备信息
     */
    private Map<String, CloudDeviceInfoDTO> loadCloudDevices(List<String> deviceIds) {
        List<CloudDeviceInfoDTO> devices = mobileDeviceMapper.selectCloudDevices(deviceIds);
        Map<String, CloudDeviceInfoDTO> deviceMap = new LinkedHashMap<>();
        if (CollUtil.isEmpty(devices)) {
            return deviceMap;
        }
        for (CloudDeviceInfoDTO device : devices) {
            deviceMap.put(String.valueOf(device.getDeviceId()), device);
        }
        return deviceMap;
    }

    /**
     * 取设备信息并校验是云机。
     *
     * @param deviceMap 设备信息
     * @param deviceId  设备编号
     * @param roleLabel 角色标签（主控 / 从控），用于错误提示
     * @return 设备信息
     */
    private CloudDeviceInfoDTO requireCloudDevice(Map<String, CloudDeviceInfoDTO> deviceMap, String deviceId, String roleLabel) {
        CloudDeviceInfoDTO device = deviceMap.get(deviceId);
        if (device == null) {
            throw new BusinessException(roleLabel + "设备不存在：" + deviceId);
        }
        if (!ArmChipEnum.CLOUD_PHONE.equals(device.getChip())) {
            throw new BusinessException(roleLabel + "设备不是云机，无法投屏：" + deviceId);
        }
        if (StrUtil.isBlank(device.getDeviceCode())) {
            throw new BusinessException(roleLabel + "设备缺少云机编号，请先刷新节点后再投屏：" + deviceId);
        }
        return device;
    }

    /**
     * 校验并归一化连接票据有效时长。
     *
     * @param durationMs 传入的有效时长
     * @return 有效时长
     */
    private int normalizeTicketDuration(Integer durationMs) {
        if (durationMs == null) {
            return DEFAULT_TICKET_DURATION_MS;
        }
        if (durationMs < MIN_TICKET_DURATION_MS || durationMs > MAX_TICKET_DURATION_MS) {
            throw new BusinessException("连接凭证有效时长需在 " + MIN_TICKET_DURATION_MS + " ~ " + MAX_TICKET_DURATION_MS + " 毫秒之间");
        }
        return durationMs;
    }

    /**
     * 校验并归一化截图预览令牌有效时长。
     *
     * @param durationMs 传入的有效时长
     * @return 有效时长
     */
    private int normalizePreviewDuration(Integer durationMs) {
        if (durationMs == null) {
            return DEFAULT_PREVIEW_DURATION_MS;
        }
        if (durationMs < 1 || durationMs > MAX_PREVIEW_DURATION_MS) {
            throw new BusinessException("截图预览令牌有效时长需在 1 ~ " + MAX_PREVIEW_DURATION_MS + " 毫秒之间");
        }
        return durationMs;
    }

    /**
     * 请求单台云机的连接凭证。
     *
     * @param phoneCode 云机编号
     * @param duration  有效时长
     * @return 平台返回的连接凭证，云机没开机时返回 null
     */
    private CloudPhoneConnectionTicketResponse requestSingleTicket(String phoneCode, int duration) {
        try {
            CloudApiResponse<CloudPhoneConnectionTicketResponse> response = cloudClient.issueConnectionTicket(
                    CloudPhoneConnectionTicketRequest.builder().phoneCode(phoneCode).durationMs(duration).build());
            return cloudApiService.unwrap(response);
        } catch (BusinessException e) {
            // 云机没开机不算错误，返回 null 让上层返回空凭证
            if (errorTranslator.isDeviceNotRunning(e)) {
                return null;
            }
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 请求群控连接凭证。
     *
     * @param mainPhoneCode      主控云机编号
     * @param followerPhoneCodes 从控云机编号
     * @param duration           有效时长
     * @return 平台返回的群控连接凭证，云机没开机时返回 null
     */
    private CloudPhoneGroupConnectionTicketResponse requestGroupTicket(String mainPhoneCode, List<String> followerPhoneCodes, int duration) {
        try {
            CloudApiResponse<CloudPhoneGroupConnectionTicketResponse> response = cloudClient.issueGroupConnectionTicket(
                    CloudPhoneGroupConnectionTicketRequest.builder()
                            .mainPhoneCode(mainPhoneCode)
                            .followerPhoneCodes(followerPhoneCodes)
                            .durationMs(duration)
                            .build());
            return cloudApiService.unwrap(response);
        } catch (BusinessException e) {
            // 云机没开机不算错误，返回 null 让上层返回空凭证
            if (errorTranslator.isDeviceNotRunning(e)) {
                return null;
            }
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 请求截图预览令牌。
     *
     * @param phoneCodes 云机编号
     * @param duration   有效时长
     * @return 平台返回的预览地址
     */
    private CloudPhoneScreenshotTokenResponse requestScreenshotTokens(List<String> phoneCodes, int duration) {
        try {
            CloudApiResponse<CloudPhoneScreenshotTokenResponse> response = cloudClient.issueScreenshotTokens(
                    CloudPhoneScreenshotTokenRequest.builder().phoneCodes(phoneCodes).durationMs(duration).build());
            return cloudApiService.unwrap(response);
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 把平台返回的连接凭证转换成业务响应。
     *
     * @param deviceId  设备编号
     * @param phoneCode 云机编号
     * @param ticket    平台连接凭证
     * @return 连接凭证详情
     */
    private CloudScreenTicketDetailVO toTicketDetail(String deviceId, String phoneCode, CloudPhoneConnectionTicketResponse ticket) {
        if (ticket == null) {
            throw new BusinessException("云平台未返回投屏连接凭证");
        }
        return CloudScreenTicketDetailVO.builder()
                .deviceId(deviceId)
                .phoneCode(phoneCode)
                .signalServerUrl(ticket.getSignalServerUrl())
                .roomId(ticket.getRoomId())
                .token(ticket.getToken())
                .turnServerUris(ticket.getTurnServerUris())
                .expiresAt(ticket.getExpiresAt())
                .build();
    }

    /**
     * 把平台返回的群控连接凭证转换成业务响应。
     *
     * @param deviceMap 设备编号 -> 设备信息
     * @param response  平台群控连接凭证
     * @return 业务响应
     */
    private CloudScreenTicketVO toScreenTicket(Map<String, CloudDeviceInfoDTO> deviceMap, CloudPhoneGroupConnectionTicketResponse response) {
        if (response == null) {
            throw new BusinessException("云平台未返回群控投屏连接凭证");
        }
        CloudPhoneGroupConnectionTicketMember main = response.getMain();
        if (main == null) {
            throw new BusinessException("云平台未返回主控云机的投屏连接凭证");
        }
        List<CloudScreenFollowerGroupVO> followerGroups = new ArrayList<>();
        if (CollUtil.isNotEmpty(response.getFollowerGroups())) {
            for (CloudPhoneGroupConnectionTicketFollowers group : response.getFollowerGroups()) {
                List<CloudScreenMemberVO> members = new ArrayList<>();
                if (CollUtil.isNotEmpty(group.getMembers())) {
                    for (CloudPhoneGroupConnectionTicketMember member : group.getMembers()) {
                        String deviceId = deviceIdOfPhoneCode(deviceMap, member.getPhoneCode());
                        members.add(CloudScreenMemberVO.builder()
                                .deviceId(deviceId)
                                .phoneCode(member.getPhoneCode())
                                .ticket(toTicketDetail(deviceId, member.getPhoneCode(), member.getTicket()))
                                .build());
                    }
                }
                followerGroups.add(CloudScreenFollowerGroupVO.builder()
                        .signalServerUrl(group.getSignalServerUrl())
                        .members(members)
                        .build());
            }
        }
        String mainDeviceId = deviceIdOfPhoneCode(deviceMap, main.getPhoneCode());
        return CloudScreenTicketVO.builder()
                .main(CloudScreenMemberVO.builder()
                        .deviceId(mainDeviceId)
                        .phoneCode(main.getPhoneCode())
                        .ticket(toTicketDetail(mainDeviceId, main.getPhoneCode(), main.getTicket()))
                        .build())
                .followerGroups(followerGroups)
                .build();
    }

    /**
     * 按云机编号反查设备编号。
     *
     * @param deviceMap 设备编号 -> 设备信息
     * @param phoneCode 云机编号
     * @return 设备编号，匹配不到时返回 null
     */
    private String deviceIdOfPhoneCode(Map<String, CloudDeviceInfoDTO> deviceMap, String phoneCode) {
        if (StrUtil.isBlank(phoneCode)) {
            return null;
        }
        for (CloudDeviceInfoDTO device : deviceMap.values()) {
            if (phoneCode.equals(device.getDeviceCode())) {
                return String.valueOf(device.getDeviceId());
            }
        }
        return null;
    }
}
