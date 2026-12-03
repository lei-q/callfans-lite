package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneLocation;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneLocationRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 云机环境设置服务。
 * <p>
 * 云机跑在云平台的容器里，设备表里的 {@code device_ip} 是平台内网地址，
 * 本地通过 {@code http://deviceIp:8080/api} 注入 GPS 的老路子连不上，
 * 统一改走云 IaaS 开放平台的异步环境设置任务接口：
 * <ul>
 *     <li>设置位置：{@code POST /open-api/phone/environment/location}</li>
 * </ul>
 * 平台只受理当前租户运行且在线的云机，单次最多 100 台；受理结果里
 * {@code acceptedTasks} 是已受理任务（含任务号），{@code rejectedTasks} 是未受理任务及原因。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneEnvironmentService {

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
     * 设置云机 GPS 位置。
     * <p>
     * 平台单次最多受理 100 台，超出时自动分批；分批结果合并返回。
     * 海拔为空时由平台保留原值，不会被重置。
     *
     * @param phoneCodes     云机编号集合
     * @param latitude       纬度，范围 -90 ~ 90
     * @param longitude      经度，范围 -180 ~ 180
     * @param altitudeMeters 海拔（米），可为空
     * @return 平台受理结果（已受理任务 + 未受理任务）
     */
    public CloudPhoneTaskData setLocation(List<String> phoneCodes, Double latitude, Double longitude,
                                          Double altitudeMeters) {
        validate(phoneCodes, latitude, longitude, altitudeMeters);
        List<CloudPhoneAcceptedTask> accepted = new ArrayList<>();
        List<CloudPhoneRejectedTask> rejected = new ArrayList<>();
        for (List<String> batch : partition(phoneCodes)) {
            CloudPhoneTaskData taskData = request(batch, latitude, longitude, altitudeMeters);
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
     * 调用平台接口创建位置设置任务。
     *
     * @param phoneCodes     本批云机编号
     * @param latitude       纬度
     * @param longitude      经度
     * @param altitudeMeters 海拔（米），可为空
     * @return 平台受理结果
     */
    private CloudPhoneTaskData request(List<String> phoneCodes, Double latitude, Double longitude,
                                       Double altitudeMeters) {
        try {
            CloudApiResponse<CloudPhoneTaskData> response = cloudClient.setPhoneLocation(
                    CloudPhoneLocationRequest.builder()
                            .phoneCodes(phoneCodes)
                            .location(CloudPhoneLocation.builder()
                                    .latitude(latitude)
                                    .longitude(longitude)
                                    .altitudeMeters(altitudeMeters)
                                    .build())
                            .build());
            return cloudApiService.unwrap(response);
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 校验平台要求的位置参数范围。
     *
     * @param phoneCodes     云机编号集合
     * @param latitude       纬度
     * @param longitude      经度
     * @param altitudeMeters 海拔（米）
     */
    private void validate(List<String> phoneCodes, Double latitude, Double longitude, Double altitudeMeters) {
        if (CollUtil.isEmpty(phoneCodes)) {
            throw new BusinessException("云机编号不可为空");
        }
        for (String phoneCode : phoneCodes) {
            if (StrUtil.isBlank(phoneCode)) {
                throw new BusinessException("云机编号不可为空");
            }
        }
        if (latitude == null || longitude == null) {
            throw new BusinessException("设置位置需要提供经纬度");
        }
        if (latitude < -90 || latitude > 90) {
            throw new BusinessException("纬度必须在 -90 到 90 之间");
        }
        if (longitude < -180 || longitude > 180) {
            throw new BusinessException("经度必须在 -180 到 180 之间");
        }
        if (altitudeMeters != null && (altitudeMeters < -10000 || altitudeMeters > 100000)) {
            throw new BusinessException("海拔必须在 -10000 到 100000 米之间");
        }
    }

    /**
     * 按平台单次上限分批。
     *
     * @param phoneCodes 云机编号集合
     * @return 分批结果
     */
    private List<List<String>> partition(List<String> phoneCodes) {
        List<List<String>> batches = new ArrayList<>();
        List<String> batch = new ArrayList<>();
        for (String phoneCode : phoneCodes) {
            batch.add(phoneCode.trim());
            if (batch.size() >= MAX_PHONE_CODES_PER_REQUEST) {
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
