package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneDeviceProfile;
import cn.callfans.mobile.server.impl.device.dao.MobileDeviceLockDAO;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryRequest;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static cn.callfans.mobile.api.service.device.util.DeviceMaxNumLockUtil.LOCK_EXPIRE;
import static cn.callfans.mobile.api.service.device.util.DeviceMaxNumLockUtil.NUM_PREFIX;

/**
 * 云机设备同步服务。
 * <p>
 * 云机（{@code mobile_arm_server.chip_code = CLOUD_PHONE}）不跑在本地节点上，
 * 设备信息统一从云 IaaS 开放平台查询后落库到 {@code mobile_device}：
 * <ol>
 *     <li>{@code /open-api/board/query} 滚动查询全部板卡，按板卡管理网 IP（与节点地址一致）
 *     找到该节点对应的板卡，IP 对不上时按板卡序列号兜底匹配；</li>
 *     <li>{@code /open-api/phone/query} 滚动查询全部云机（一次拉完），按 {@code boardCode} 分组，
 *     取出该节点对应板卡下的云机；</li>
 *     <li>把云机映射成 {@link MobileDevice} 后按 {@code device_code}（平台云机编码）增量落库，
 *     已存在的设备只刷新运行画像等易变字段，设备序号保持不变。</li>
 * </ol>
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneDeviceService {

    /**
     * 设备更新锁 key 前缀，与 {@code MobileDeviceServiceImpl} 保持一致，避免同一台设备并发刷新
     */
    private static final String DEVICE_UPDATE_LOCK_PREFIX = "device:update:";

    /**
     * 设备更新锁的持有时长（秒）
     */
    private static final long DEVICE_UPDATE_LOCK_SECONDS = 120L;

    /**
     * 云机运行画像到设备实体的字段映射
     */
    @Resource
    private CloudPhoneDeviceProfile deviceProfile;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private MobileDeviceLockDAO deviceLockDao;

    /**
     * 刷新一批节点下的云机设备信息并落库。
     *
     * @param nodes     待刷新的节点列表
     * @param armServer 节点所属的云机服务器
     * @return 本次落库的设备数量
     */
    public int syncNodeDevices(List<ArmNodes> nodes, ArmServer armServer) {
        if (CollUtil.isEmpty(nodes)) {
            return 0;
        }
        // 板卡、云机列表在一次刷新内各查一次，避免节点多时反复全量滚动查询
        List<CloudBoardQueryItem> boards = listAllBoards();
        Map<String, List<CloudPhoneQueryItem>> phonesByBoard = groupPhonesByBoard(listAllPhones());
        log.info("云平台板卡总数：[{}]，云机总数：[{}]，待刷新节点数：[{}]",
                boards.size(), phonesByBoard.values().stream().mapToInt(List::size).sum(), nodes.size());
        Long armId = armServer.getId();
        int total = 0;
        for (ArmNodes node : nodes) {
            // 设备列表（/social/device/page）是按「设备 → 节点 → 服务器」关联的，
            // 节点的 arm_id 必须指向云机服务器，否则设备在设备列表里查不到，这里兜底修正
            if (!Objects.equals(node.getArmId(), armId)) {
                log.warn("节点[{}]的服务器编号[{}]与本次刷新的服务器[{}]不一致，已修正", node.getId(), node.getArmId(), armId);
                node.setArmId(armId);
            }
            CloudBoardQueryItem board = matchBoard(node, boards);
            if (board == null) {
                log.warn("云平台未找到节点[{}]对应的板卡，节点地址：[{}]，核心板SN：[{}]",
                        node.getId(), node.getNodeAddress(), node.getBoardSn());
                continue;
            }
            List<CloudPhoneQueryItem> phones = phonesByBoard.getOrDefault(board.getBoardCode(), List.of());
            total += saveNodeDevices(node, armId, board, phones);
            // 节点下的设备数量即该板卡上的云机数量
            node.setImageNum(phones.size());
            // 节点在线状态跟随板卡上报的在线状态
            if (board.getOnline() != null) {
                node.setNodeState(board.getOnline() ? DeviceStateEnum.ONLINE : DeviceStateEnum.OFFLINE);
            }
            log.info("节点[{}]匹配到板卡[{}](ip:{})，板卡下云机数量：[{}]",
                    node.getId(), board.getBoardCode(), board.getIpAddress(), phones.size());
        }
        return total;
    }

    /**
     * 滚动查询云平台全部板卡。
     *
     * @return 板卡列表
     */
    public List<CloudBoardQueryItem> listAllBoards() {
        return cloudApiService.scrollAll(scroller -> cloudClient.queryBoards(
                CloudBoardQueryRequest.builder().scroller(scroller).build()));
    }

    /**
     * 滚动查询云平台全部云机。
     *
     * @return 云机列表
     */
    public List<CloudPhoneQueryItem> listAllPhones() {
        return cloudApiService.scrollAll(scroller -> cloudClient.queryPhones(
                CloudPhoneQueryRequest.builder().scroller(scroller).build()));
    }

    /**
     * 把云机按所属板卡编码分组。
     *
     * @param phones 云机列表
     * @return 板卡编码 -> 该板卡下的云机
     */
    Map<String, List<CloudPhoneQueryItem>> groupPhonesByBoard(List<CloudPhoneQueryItem> phones) {
        Map<String, List<CloudPhoneQueryItem>> grouped = new HashMap<>();
        if (CollUtil.isEmpty(phones)) {
            return grouped;
        }
        for (CloudPhoneQueryItem phone : phones) {
            if (StrUtil.isBlank(phone.getBoardCode())) {
                continue;
            }
            grouped.computeIfAbsent(phone.getBoardCode(), k -> new ArrayList<>()).add(phone);
        }
        return grouped;
    }

    /**
     * 滚动查询指定板卡下的全部云机。
     *
     * @param boardCode 板卡编码
     * @return 云机列表
     */
    public List<CloudPhoneQueryItem> listPhonesByBoard(String boardCode) {
        if (StrUtil.isBlank(boardCode)) {
            return new ArrayList<>();
        }
        return cloudApiService.scrollAll(scroller -> cloudClient.queryPhones(
                CloudPhoneQueryRequest.builder().scroller(scroller).boardCode(boardCode).build()));
    }

    /**
     * 找到节点对应的板卡。
     * <p>优先按板卡管理网 IP 匹配（与节点地址一致），匹配不上时按核心板 SN 与板卡序列号兜底。
     *
     * @param node   节点
     * @param boards 全部板卡
     * @return 匹配的板卡，未匹配到时返回 null
     */
    public CloudBoardQueryItem matchBoard(ArmNodes node, List<CloudBoardQueryItem> boards) {
        for (String nodeIp : List.of(nullToEmpty(node.getNodeAddress()), nullToEmpty(node.getNodeAddressIpv6()))) {
            if (StrUtil.isBlank(nodeIp)) {
                continue;
            }
            for (CloudBoardQueryItem board : boards) {
                if (nodeIp.equalsIgnoreCase(nullToEmpty(board.getIpAddress()))) {
                    return board;
                }
            }
        }
        if (StrUtil.isNotBlank(node.getBoardSn())) {
            for (CloudBoardQueryItem board : boards) {
                if (node.getBoardSn().equalsIgnoreCase(nullToEmpty(board.getSerialNumber()))) {
                    return board;
                }
            }
        }
        return null;
    }

    /**
     * 把板卡下的云机落库到设备表。
     *
     * @param node    节点
     * @param armId   设备所属的云机服务器 ID
     * @param board   板卡
     * @param phones  板卡下的云机
     * @return 本次落库的设备数量
     */
    private int saveNodeDevices(ArmNodes node, Long armId, CloudBoardQueryItem board,
                                List<CloudPhoneQueryItem> phones) {
        if (CollUtil.isEmpty(phones)) {
            log.warn("板卡[{}]下没有云机，节点[{}]设备信息不做变更", board.getBoardCode(), node.getId());
            return 0;
        }
        // 已存在设备按平台云机编码匹配，保证同一台云机刷新时不会重复插入
        Map<String, MobileDevice> existingMap = new HashMap<>();
        for (MobileDevice device : mobileDeviceService.listByNodeId(node.getId())) {
            if (StrUtil.isNotBlank(device.getDeviceCode())) {
                existingMap.put(device.getDeviceCode(), device);
            }
        }
        List<MobileDevice> devices = new ArrayList<>();
        for (CloudPhoneQueryItem phone : phones) {
            if (StrUtil.isBlank(phone.getPhoneCode())) {
                continue;
            }
            String lockKey = DEVICE_UPDATE_LOCK_PREFIX + node.getId() + ":" + phone.getPhoneCode();
            Optional<RLock> lockOptional = deviceLockDao.tryLockWithKey(lockKey, 0, DEVICE_UPDATE_LOCK_SECONDS, TimeUnit.SECONDS);
            if (lockOptional.isEmpty()) {
                log.info("云机[{}]正在更新中，跳过本次处理", phone.getPhoneCode());
                continue;
            }
            RLock lock = lockOptional.get();
            try {
                MobileDevice existing = existingMap.get(phone.getPhoneCode());
                MobileDevice device = existing == null ? new MobileDevice() : existing;
                boolean isNew = existing == null;
                fillDevice(device, node, armId, board, phone);
                if (isNew) {
                    assignDeviceNo(device, node.getId(), armId);
                }
                devices.add(device);
            } finally {
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            }
        }
        if (devices.isEmpty()) {
            return 0;
        }
        mobileDeviceService.saveOrUpdateBatch(devices);
        log.info("节点[{}]云机设备信息落库完成，共[{}]台", node.getId(), devices.size());
        return devices.size();
    }

    /**
     * 用云机的最新运行画像填充设备信息。
     *
     * @param device 设备
     * @param node   节点
     * @param armId  设备所属的服务器 ID
     * @param board  板卡
     * @param phone  云机
     */
    private void fillDevice(MobileDevice device, ArmNodes node, Long armId,
                            CloudBoardQueryItem board, CloudPhoneQueryItem phone) {
        device.setDeviceCode(phone.getPhoneCode());
        device.setDeviceName(phone.getPhoneCode());
        // 运行画像（机型、品牌、镜像、IP、状态、分辨率）统一走公共映射，保证与一键新机后的刷新口径一致
        deviceProfile.apply(device, phone);
        device.setNodeIp(board.getIpAddress());
        device.setArmId(armId);
        device.setNodeId(node.getId());
        // 云机不经过本地投屏代理，投屏由云平台侧处理
        // conn_ip 是「在服务器上连这台云机的地址」，由 ADB 隧道保活任务回写，
        // 节点同步不要把它冲掉（否则刚建好的隧道地址会被清空）
        if (StrUtil.isBlank(device.getConnIp())) {
            device.setConnIp("");
        }
        device.setProxyIp("");
    }

    /**
     * 新增设备时分配设备序号与设备序号组合。
     *
     * @param device 设备
     * @param nodeId 节点 ID
     * @param armId  服务器 ID
     */
    private void assignDeviceNo(MobileDevice device, Long nodeId, Long armId) {
        deviceLockDao.lock(nodeId, LOCK_EXPIRE, () ->
                device.setDeviceNo(String.valueOf(deviceLockDao.getDeviceIdx(NUM_PREFIX))));
        int conIdx = device.getConIdx() == null ? 0 : device.getConIdx();
        device.setDeviceIdx(deviceLockDao.getDeviceIdx(conIdx, device.getDeviceNo(), String.valueOf(armId)));
    }

    /**
     * 云机运行状态转设备状态。
     * <p>优先用运行状态（2=运行中、1=启动中 视为在线），没有运行画像时用上报的在线状态。
     *
     * @param phone 云机
     * @return 设备状态
     */
    String toDeviceStatus(CloudPhoneQueryItem phone) {
        return deviceProfile.toDeviceStatus(phone);
    }

    /**
     * 云机分辨率。
     *
     * @param phone 云机
     * @return 分辨率，形如 {@code 1080x1920}，采集不到时返回 null
     */
    String toResolution(CloudPhoneQueryItem phone) {
        return deviceProfile.toResolution(phone);
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
