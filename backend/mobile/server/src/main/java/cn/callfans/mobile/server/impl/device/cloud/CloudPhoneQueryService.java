package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneItemVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneQueryVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudScroller;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 云机查询服务。
 * <p>
 * 对平台 {@code POST /open-api/phone/query} 的封装：查当前租户的云机资产与最新运行画像
 * （运行状态、在线状态、容器 IP、机型镜像、CPU / 内存 / 存储 / 流量、前台应用等）。
 * <p>
 * 平台的查询是「按云机 ID 降序的键集分页」：没有 OFFSET、也不返回总数，
 * 下一批要把响应里的 {@code nextCursor} 原样回传到 {@code scroller.cursor}，
 * 筛选条件必须保持不变。这里把这套分页原样透传给调用方，
 * 请求体与响应体的结构和平台接口完全一致，调用方照着平台文档写就行。
 * <p>
 * 平台 AK/SK 只在本服务内部参与签名，不会出现在响应里。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneQueryService {

    /**
     * 云机类型：1 标准云机
     */
    private static final int PHONE_TYPE_STANDARD = 1;

    /**
     * 云机类型：2 高端真机
     */
    private static final int PHONE_TYPE_HIGH_END = 2;

    /**
     * 运行状态：0 未知、1 启动中、2 运行中、3 已停机、4 异常
     */
    private static final Map<Integer, String> STATUS_LABELS = Map.of(
            0, "未知",
            1, "启动中",
            2, "运行中",
            3, "已停机",
            4, "异常");

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    /**
     * 查询云机（对应平台 {@code POST /open-api/phone/query}）。
     *
     * @param cursor    排他滚动游标，首次查询传 null；之后原样回传上批响应的 nextCursor
     * @param size      单次返回的最大记录数，范围 1～2000，为空取默认 200
     * @param status    运行状态筛选，为空表示不限
     * @param phoneType 云机类型筛选，为空表示不限
     * @param online    在线状态筛选，为空表示不限
     * @param boardCode 板卡编码筛选，为空表示不限
     * @return 本批云机与下一页游标
     */
    public CloudPhoneQueryVO query(Map<String, Object> cursor, Integer size, Integer status, Integer phoneType,
                                   Boolean online, String boardCode) {
        CloudScroller scroller = CloudScroller.builder()
                .cursor(cursor)
                .size(size == null || size <= 0 ? 200 : size)
                .build();
        CloudPhoneScrollResult page;
        try {
            page = cloudApiService.unwrap(cloudClient.queryPhones(CloudPhoneQueryRequest.builder()
                    .scroller(scroller)
                    .status(status)
                    .phoneType(phoneType)
                    .online(online)
                    .boardCode(boardCode)
                    .build()));
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
        if (page == null) {
            return CloudPhoneQueryVO.builder()
                    .items(new ArrayList<>())
                    .nextCursor(null)
                    .hasMore(false)
                    .size(scroller.getSize())
                    .build();
        }
        List<CloudPhoneItemVO> items = new ArrayList<>();
        Map<String, CloudPhoneItemVO> itemMap = new LinkedHashMap<>();
        if (CollUtil.isNotEmpty(page.getItems())) {
            for (CloudPhoneQueryItem phone : page.getItems()) {
                itemMap.put(phone.getPhoneCode(), toItemVo(phone));
            }
            // 回填本地的设备编号、设备名与 ADB 连接地址
            fillLocalDeviceInfo(itemMap);
            items.addAll(itemMap.values());
        }
        log.info("查询云机列表完成，返回 [{}] 台，是否还有下一批：[{}]，筛选条件[状态 {}，类型 {}，在线 {}，板卡 {}]",
                items.size(), page.getHasMore(), status, phoneType, online, boardCode);
        return CloudPhoneQueryVO.builder()
                .items(items)
                .nextCursor(page.getNextCursor())
                .hasMore(page.getHasMore())
                .size(page.getSize() == null ? scroller.getSize() : page.getSize())
                .build();
    }

    /**
     * 平台云机转视图模型。
     *
     * @param phone 平台云机
     * @return 视图模型
     */
    private CloudPhoneItemVO toItemVo(CloudPhoneQueryItem phone) {
        return CloudPhoneItemVO.builder()
                .phoneCode(phone.getPhoneCode())
                .boardCode(phone.getBoardCode())
                .phoneType(phone.getPhoneType())
                .phoneTypeLabel(phoneTypeLabel(phone.getPhoneType()))
                .status(phone.getStatus())
                .statusLabel(STATUS_LABELS.get(phone.getStatus()))
                .online(phone.getOnline())
                .ipAddress(phone.getIpAddress())
                .slotIndex(phone.getSlotIndex())
                .phoneModelName(phone.getPhoneModelName())
                .phoneModelCode(phone.getPhoneModelCode())
                .imageName(phone.getImageName())
                .imageTag(phone.getImageTag())
                .brand(phone.getBrand())
                .manufacturer(phone.getManufacturer())
                .model(phone.getModel())
                .androidVersion(phone.getAndroidVersion())
                .androidApiLevel(phone.getAndroidApiLevel())
                .screenWidth(phone.getScreenWidth())
                .screenHeight(phone.getScreenHeight())
                .timezone(phone.getTimezone())
                .idcName(phone.getIdcName())
                .egressIp(phone.getEgressIp())
                .bootAt(phone.getBootAt())
                .reportedAt(phone.getReportedAt())
                .cpuUsagePercent(phone.getCpuUsagePercent())
                .memoryUsed(phone.getMemoryUsed())
                .memoryLimit(phone.getMemoryLimit())
                .memoryUsagePercent(phone.getMemoryUsagePercent())
                .storageUsed(phone.getStorageUsed())
                .storageLimit(phone.getStorageLimit())
                .networkRx(phone.getNetworkRx())
                .networkTx(phone.getNetworkTx())
                .foregroundApps(phone.getForegroundApps())
                .createdAt(phone.getCreatedAt())
                .updatedAt(phone.getUpdatedAt())
                .build();
    }

    /**
     * 回填本地的设备编号、设备名与 ADB 连接地址。
     * <p>
     * 平台侧只有云机编号，业务侧的操作都认设备编号（{@code mobile_device.id}），
     * 这里按云机编号把两边的编号对上，调用方不用再查一次设备表。
     *
     * @param itemMap 云机编号 -&gt; 视图模型
     */
    private void fillLocalDeviceInfo(Map<String, CloudPhoneItemVO> itemMap) {
        if (CollUtil.isEmpty(itemMap)) {
            return;
        }
        List<MobileDevice> devices;
        try {
            devices = mobileDeviceMapper.selectList(new LambdaQueryWrapper<MobileDevice>()
                    .in(MobileDevice::getDeviceCode, itemMap.keySet()));
        } catch (Exception e) {
            log.warn("查询云机对应的本地设备信息失败，设备编号与 ADB 地址将为空：{}", e.getMessage());
            return;
        }
        for (MobileDevice device : CollUtil.isEmpty(devices) ? List.<MobileDevice>of() : devices) {
            CloudPhoneItemVO item = itemMap.get(device.getDeviceCode());
            if (item == null) {
                continue;
            }
            item.setDeviceId(String.valueOf(device.getId()));
            item.setDeviceName(device.getDeviceName());
            item.setDeviceStatus(device.getDeviceStatus());
            if (StrUtil.isNotBlank(device.getConnIp()) && StrUtil.isNotBlank(device.getConnPort())) {
                item.setAdbAddress(device.getConnIp() + ":" + device.getConnPort());
            }
        }
    }

    /**
     * 云机类型名称。
     *
     * @param phoneType 云机类型
     * @return 类型名称，未知类型返回 null
     */
    private String phoneTypeLabel(Integer phoneType) {
        if (phoneType == null) {
            return null;
        }
        if (phoneType == PHONE_TYPE_STANDARD) {
            return "标准云机";
        }
        if (phoneType == PHONE_TYPE_HIGH_END) {
            return "高端真机";
        }
        return null;
    }
}
