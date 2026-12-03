package cn.callfans.mobile.server.impl.arm;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.constants.KeyValue;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.constants.CloudCacheJobKeyUtil;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceModeEnum;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.OperateEnum_ARM;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.arm.dto.PageSelectNodeDTO;
import cn.callfans.mobile.api.service.arm.param.GetNodesParam;
import cn.callfans.mobile.api.service.arm.param.ListNodeParam;
import cn.callfans.mobile.api.service.arm.param.ReloadNodeParam;
import cn.callfans.mobile.api.service.arm.param.SelectPageNodeParam;
import cn.callfans.mobile.api.service.arm.template.ArmNodeExcelModel;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.param.UpdateDeviceParam;
import cn.callfans.mobile.server.config.api.*;
import cn.callfans.mobile.server.config.api.linked.ArmLinkedNode;
import cn.callfans.mobile.server.config.api.linked.CircularLinkedList;
import cn.callfans.mobile.server.config.mq.consumer.ExcelListener;
import cn.callfans.mobile.server.impl.arm.mapper.ArmNodesMapper;
import cn.callfans.mobile.server.impl.arm.mapper.ArmServerMapper;
import cn.callfans.mobile.server.impl.arm.utils.NodeUtil;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.ContainerClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudPhoneDeviceService;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudPhoneNodeService;
import cn.callfans.mobile.server.impl.forest.client.DeviceClient;
import cn.callfans.mobile.server.impl.forest.client.MobileRpaService;
import cn.callfans.mobile.server.impl.forest.client.NodeClient;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.server.impl.forest.client.param.RealMobileJobParam;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.net.NetUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import jakarta.annotation.Resource;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/**
 * <p>
 * ARM节点服务实现类
 * </p>
 *
 * @author everyBody
 * @since 2023-12-23
 */
@Slf4j
@Service
@DS(DB.CS)
public class ArmNodesServiceImpl extends ServiceImpl<ArmNodesMapper, ArmNodes> implements IArmNodesService {

    @Value("${mobile.bmc.node-user:inkfish}")
    private String nodeUser;

    @Value("${mobile.bmc.node-password:}")
    private String nodePawd;

    @Resource
    private ArmServerMapper armServerMapper;
    @Resource
    @Lazy
    private IArmServerService armServerService;
    @Resource
    private ArmNodesMapper armNodesMapper;
    @Resource
    @Lazy
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private CloudPhoneDeviceService cloudPhoneDeviceService;
    @Resource
    private CloudPhoneNodeService cloudPhoneNodeService;

    @Resource
    private MobileDeviceMapper mobileDeviceMapper;

    //    private final DelayQueue<String> delayQueue = new DelayQueue<>(1024);
    @Resource(name = "mobile-thread")
    private ThreadPoolTaskExecutor threadPool;

    @Resource
    private RedisUtil redis;

    @Resource(name = "mobileRpaService")
    @Lazy
    private MobileRpaService mobileRpaService;

    @SneakyThrows
    @Override
    public void reload(ReloadNodeParam nodeParam) {
        // 1.应判断该节点是否存在（和服务器编号配合查询）
        if (nodeParam.getArmId() == null || nodeParam.getArmId().isBlank()) {
            throw new BusinessException("服务器编号不能为空");
        }
        ArmServer armCon = armServerMapper.selectById(nodeParam.getArmId());
        if (Objects.isNull(armCon)) {
            throw new BusinessException("服务器不存在，编号：" + nodeParam.getArmId());
        }
        // 云机节点：节点（板卡）与设备都不在本地节点上，统一从云 IaaS 开放平台同步
        // 重复刷新只更新不新增，云平台新增的板卡会补出节点
        if (ArmChipEnum.CLOUD_PHONE == armCon.getChipCode()) {
            syncCloudPhoneNodes(armCon.getId());
            return;
        }
        // 2.查询原节点上设备信息
        List<ArmNodes> allNodes = baseMapper.selectList(Wrappers.lambdaQuery(ArmNodes.class).in(ArmNodes::getId, nodeParam.getNodeIds()));
        List<ArmNodes> list = allNodes.stream()
                .filter(node -> DeviceStateEnum.ONLINE.equals(node.getNodeState()))
                .collect(Collectors.toList());
        // 线程更新等待
        List<Future<?>> futures = new ArrayList<>();
        for (ArmNodes node : list) {
            List<MobileDevice> originalMobile = mobileDeviceService.listByNodeId(node.getId());
            Future<?> future = threadPool.submitListenable(() -> {
                // 3.若存在则根据节点信息获取该节点下设备信息（包括分辨率、厂商等信息）
                try {
                    Integer reloadServiceResp = mobileDeviceService.updateDevicesFromNodes(UpdateDeviceParam.builder().nodeUser(armCon.getNodeUser())
                            .nodeId(node.getId()).nodeIp(node.getNodeAddress()).chip(armCon.getChipCode())
                            .nodeCode(node.getNodeCode()).nodePassword(armCon.getNodePasswd())
                            .armId(node.getArmId()).proxyIp(node.getNodeProxyIp()).boardSn(node.getBoardSn())
                            .connIp(node.getNodeConnIp()).originalMobile(originalMobile)
                            .build());
//                    node.setSyncMsg(reloadServiceResp.getMsg());
//                    if (reloadServiceResp.isSuccess() && null != reloadServiceResp.getData()){
//                        node.setImageNum(reloadServiceResp.getData());
//                    }
                } catch (IOException e) {
                    log.error(e.getMessage(), e);
                } finally {
                    // 更新节点下设备数量
                    log.info("更新节点[{}]下设备数量：[{}]", node.getNodeAddress(), node.getImageNum());
                    armNodesMapper.updateById(node);
                }
            });
            futures.add(future);
        }
        for (Future<?> future : futures) {
            future.get();
        }
//        futures.forEach(Future::get);

        try {
            mobileRpaService.syncNodes(list);
        } catch (Exception e) {
            log.warn("同步节点到 cloud_phone 失败: {}", e.getMessage());
        }
    }

    @Override
    public void syncCloudPhoneNodes(Long armId) {
        ArmServer armCon = armServerMapper.selectById(armId);
        if (Objects.isNull(armCon)) {
            log.warn("云机节点同步跳过，服务器[{}]不存在", armId);
            return;
        }
        if (ArmChipEnum.CLOUD_PHONE != armCon.getChipCode()) {
            log.warn("云机节点同步跳过，服务器[{}]不是云机类型，当前类型：[{}]", armId, armCon.getChipCode());
            return;
        }
        // 1.拉取云平台板卡，构建节点（已存在的板卡复用主键，新板卡新增）
        List<ArmNodes> existing = this.list(Wrappers.lambdaQuery(ArmNodes.class).eq(ArmNodes::getArmId, armId));
        List<ArmNodes> nodes = cloudPhoneNodeService.buildNodes(armId, existing);
        if (CollUtil.isEmpty(nodes)) {
            log.warn("云平台没有可同步的板卡，云机服务器[{}]节点未变更", armId);
            return;
        }
        // 2.节点编号全局唯一，给新增板卡分配空闲编号
        assignNodeCodes(nodes);
        // 3.节点落库
        this.saveOrUpdateBatch(nodes);
        // 4.云机设备落库
        int deviceCount = cloudPhoneDeviceService.syncNodeDevices(nodes, armCon);
        // 5.回写节点上的设备数量与在线状态
        nodes.forEach(armNodesMapper::updateById);
        try {
            mobileRpaService.syncNodes(nodes);
        } catch (Exception e) {
            log.warn("同步节点到 cloud_phone 失败: {}", e.getMessage());
        }
        log.info("云机服务器[{}]节点同步完成，节点数：[{}]，设备数：[{}]", armId, nodes.size(), deviceCount);
    }

    /**
     * 给没有节点编号的节点分配全局空闲编号。
     * <p>
     * 节点编号在 {@code mobile_arm_node} 里全局唯一（投屏端口按编号换算），
     * 已有的节点保留原编号，新增的节点取最小的空闲编号。
     *
     * @param nodes 待分配编号的节点列表
     */
    private void assignNodeCodes(List<ArmNodes> nodes) {
        Set<Integer> used = this.list().stream()
                .map(ArmNodes::getNodeCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        for (ArmNodes node : nodes) {
            if (Objects.nonNull(node.getNodeCode())) {
                continue;
            }
            int code = 1;
            while (used.contains(code)) {
                code++;
            }
            node.setNodeCode(code);
            used.add(code);
        }
    }


    @Override
    public Boolean restartMappingServer(Long armId, Long nodeId) {
        ArmServer byId = armServerMapper.selectById(armId);
        ArmBean bean = ArmFactory.getBean(byId.getChipCode(), byId.getAddress(), byId.getId());
        List<ArmNodes> list = this.listByListNodeParam(ListNodeParam.builder().armId(byId.getId()).deviceStateEnum(DeviceStateEnum.ONLINE).nodeIds(nodeId != null ? Collections.singletonList(nodeId.toString()) : null).build());
        switch (byId.getChipCode()) {
            case ARM_3588:
                for (ArmNodes current : list) {
                    bean.getThreadPool().submitListenable(() -> {
                        try {
                            // TODO 下方投屏IP不再使用代理IP要使用设备IP
                            bean.restartMapping(NodeJobParam.builder().nodeIp(current.getNodeAddress())
                                    .nodeUser(byId.getNodeUser()).nodePasd(byId.getNodePasswd())
                                    .targetIp(NodeUtil.createConnIp(current.getNodeNextIp())).scriptName("node_restart.sh")
                                    .armChip(byId.getChipCode()).loopNum(current.getImageNum())
                                    .build());
                        } catch (IOException | JSchException e) {
                            log.error("端口映射失败【{}】", current.getNodeAddress());
                        }
                    });
                }
                break;
            case ARM_3399:
                List<String> collect = list.stream().map(ArmNodes::getNodeAddress).collect(Collectors.toList());
                List<MobileDevice> mobileDevices = mobileDeviceMapper.selectList(new LambdaQueryWrapper<MobileDevice>().in(MobileDevice::getConnIp, collect).orderByDesc(MobileDevice::getCreateTime));
                mobileDevices.forEach(mobile -> {
                    bean.getThreadPool().submitListenable(() -> {
                        try {
                            bean.restartMapping(NodeJobParam.builder().nodeIp(mobile.getConnIp()).scriptName("websocket_start.py")
                                    .nodeUser(byId.getNodeUser()).nodePasd(byId.getNodePasswd())
                                    .localPort(mobile.getConnPort()).targetIp(mobile.getDeviceIp())
                                    .build());
                        } catch (IOException | JSchException e) {
                            log.error("端口映射失败【{}】", mobile.getConnIp());
                        }
                    });
                });
                break;
            case REAL_MOBILE:
                List<MobileDevice> realMobiles = mobileDeviceMapper.selectList(new LambdaQueryWrapper<MobileDevice>().eq(MobileDevice::getConnIp, byId.getId()));
                realMobiles.forEach(mobile -> {
                    bean.getThreadPool().submitListenable(() -> {
                        try {
                            bean.restartMapping(RealMobileJobParam.builder().nodeIp(InetAddress.getLocalHost().getHostAddress())
                                    .nodeUser("swift").nodePasd("ss123456").scriptName("websocket_start.py")
                                    .localPort(mobile.getConnPort()).targetIp(mobile.getDeviceIp())
                                    .build());
                        } catch (JSchException | IOException e) {
                            log.error("端口映射失败【{}】", bean.getNodes());
                        }
                    });
                });
                break;
            default:
                throw new BusinessException(I18nUtils.getMessage("error.chip.type.not.supported"));
        }
        return Boolean.TRUE;
    }

    @Override
    public List<ArmNodes> listByListNodeParam(ListNodeParam param) {
        return baseMapper.selectList(new LambdaQueryWrapper<ArmNodes>()
                .in(null != param.getNodeIds() && !param.getNodeIds().isEmpty(), ArmNodes::getId, param.getNodeIds())
                .eq(null != param.getArmId(), ArmNodes::getArmId, param.getArmId())
                .eq(null != param.getDeviceStateEnum(), ArmNodes::getNodeState, param.getDeviceStateEnum()));
    }

    @Override
    public List<ArmNodes> getNodesByArmIp(GetNodesParam param) {
        log.info("开始根据ARM服务器地址获取节点信息");
        return switch (param.getChip()) {
            case ARM_3399 -> {
                // 3399 暂时不需要服务器bmc服务端口，通过ip分配逻辑计算
                ArmBean bean3399 = new ArmFactory(new ArmBean_3399(param.getArmId(), param.getArmIp(),
                        param.getNodeUser(), param.getNodePass())).getObject();
                yield bean3399.getNodes();
            }
            case ARM_3588 -> {
                ArmBean bean3588 = new ArmFactory(new ArmBean_3588(param.getArmId(), param.getArmIp(), param.getArmPort(),
                        param.getNodeUser(), param.getNodePass())).getObject();
                yield bean3588.getNodes();
            }
            case REAL_MOBILE -> {
                yield ArmFactory.getBean(ArmChipEnum.REAL_MOBILE, param.getArmIp(), param.getArmId()).getNodes();
                //todo 真机录入返回仅一条需处理
            }
            case C_ARM_392000 -> {
                C_ARM_BMC392000 bean = new C_ARM_BMC392000(param.getArmId(), param.getArmIp());
                yield bean.getNodes();
            }
            case AIBOX_L02 -> {
                ArmBean bean = new ArmBean_AiBox(param.getArmId(), param.getArmIp());
                yield bean.getNodes();
            }
            case CLOUD_PHONE -> {
                // 云机节点由云平台维护，不通过 BMC 扫描获取：
                // 一块板卡对应一条 mobile_arm_node 记录，已存在的板卡复用主键
                List<ArmNodes> cloudNodes = this.list(Wrappers.lambdaQuery(ArmNodes.class)
                        .eq(ArmNodes::getArmId, param.getArmId()));
                yield cloudPhoneNodeService.buildNodes(param.getArmId(), cloudNodes);
            }
        };
    }

    @Override
    public void scanImageFromNode() {
        List<ArmNodes> list = this.list(new LambdaQueryWrapper<ArmNodes>().eq(ArmNodes::getNodeState, DeviceStateEnum.ONLINE));
        List<String> collect = list.stream().map(ArmNodes::getNodeAddress).collect(Collectors.toList());
        Map<String, Integer> stringIntegerMap = null;
        try {
            stringIntegerMap = new DeviceClient().countNum(collect);
        } catch (JSchException | IOException e) {
            log.error("计数失败");
        }
        if (null != stringIntegerMap) {
            List<ArmNodes> updateDbList = new ArrayList<>();
            for (ArmNodes nodes : list) {
                Integer i = stringIntegerMap.get(nodes.getNodeAddress());
                log.error("ip：【{}】，Num:[{}]", nodes.getNodeAddress(), i);
                nodes.setImageNum(i);
                updateDbList.add(nodes);
            }
            this.saveOrUpdateBatch(updateDbList);
        }
    }

    @Override
    public List<MobileDevice> addImageNode() {
        List<ArmNodes> list = this.list(new LambdaQueryWrapper<ArmNodes>().eq(ArmNodes::getNodeState, DeviceStateEnum.ONLINE));
        List<MobileDevice> updateDeviceList = new ArrayList<>();
        for (ArmNodes node : list) {
            for (Integer i = node.getImageNum(); i < 6; i++) {
                MobileDevice device = new MobileDevice();
                List<DeviceVo> deviceVos;
                try {
                    deviceVos = new DeviceClient().resetDeviceImages(node.getNodeAddress(), i.toString(), "rk3588:ANDROID12_RKR12-ycj10271429");
                    if (null == deviceVos || deviceVos.isEmpty()) continue;
                } catch (JSchException  | IOException e) {
                    log.error("设备重置失败，deviceId:[{}]", device.getId());
                    throw new RuntimeException(I18nUtils.getMessage("error.device.reset.failed"));
                } catch (IllegalAccessException e) {
                    log.error("获取重置后镜像ID失败：【{}】", device);
                    throw new RuntimeException(I18nUtils.getMessage("error.device.reset.failed"));
                }
                DeviceVo deviceVo = deviceVos.get(0);
                device.setNodeId(node.getId());
                if (deviceVo.getStatus().contains("Up")) {
                    device.setDeviceStatus(DeviceStateEnum.ONLINE.name());
                } else if (deviceVo.getStatus().contains("Exited")) {
                    device.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
                }
                device.setDeviceCode(deviceVo.getContainerId());
                device.setDeviceMode(deviceVo.getImage());
                device.setDeviceIp(deviceVo.getIp());
                device.setDeviceCategory(DeviceModeEnum.OTHER.name());
                device.setResolutionRatio(deviceVo.getWm());
                device.setSystemVersion("12");
                device.setManufacturer("");
                device.setDeviceName(deviceVo.getNames());
                updateDeviceList.add(device);
            }
        }
        return updateDeviceList;
    }

    @Override
//    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Boolean updateNodeAndMobileBatchFromUpload(List<ArmNodeExcelModel> armNodeExcelModels) {
        List<ArmNodes> dbNodes = new ArrayList<>();
        Map<String, List<ArmNodeExcelModel>> collect = armNodeExcelModels.stream().collect(Collectors.groupingBy(ArmNodeExcelModel::getNodeIp));
        for (Map.Entry<String, List<ArmNodeExcelModel>> stringListEntry : collect.entrySet()) {
            ArmNodeExcelModel value = stringListEntry.getValue().get(0);
            ArmNodes dbNode = new ArmNodes();
            dbNode.setNodeAddress(value.getNodeIp());
            dbNode.setNodeState(DeviceStateEnum.ONLINE);
            dbNode.setArmId(this.getArmIdByArmIp(value.getArmIp()));
            dbNode.setGateway(value.getGateway());
            dbNode.setNodeMac(value.getNodeMac());
            dbNode.setBoardSn(value.getBoardSn());
            dbNode.setNodeCode(null==value.getNodeCode()? null:value.getNodeCode());
            dbNodes.add(dbNode);
        }
//        doJoinLoop();
        return saveLinkedBatch(ArmChipEnum.ARM_3399, dbNodes);
    }


    @Override
    public Page<PageSelectNodeDTO> selectNodePage(IPage<PageSelectNodeDTO> page, SelectPageNodeParam req) {
        return baseMapper.selectPage(page, req);
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Boolean updateNodeRunStateBatch(List<ArmNodes> operationNodes, String operation) {
        log.info("开始操作节点启停");
        List<Long> armIds = operationNodes.stream().map(ArmNodes::getArmId).collect(Collectors.toList());
        // TODO 下方代码
        List<ArmServer> armInfos = armServerService.list(new LambdaQueryWrapper<ArmServer>().in(ArmServer::getId, armIds));
        Map<Long, ArmServer> armIpMap = armInfos.stream().collect(Collectors.toMap(ArmServer::getId, armServer -> armServer));
        OperateEnum_ARM convert = OperateEnum_ARM.convert(operation);
        if (Objects.isNull(convert)) throw new BusinessException(I18nUtils.getMessage("error.operation.invalid"));

        operationNodes.removeIf(node -> DeviceStateEnum.ONLINE.equals(node.getNodeState()) && Objects.equals(operation, OperateEnum_ARM.POWER_ON.name()));
        operationNodes.removeIf(node -> DeviceStateEnum.OFFLINE.equals(node.getNodeState()) && Objects.equals(operation, OperateEnum_ARM.SHUTDOWN.name()));
        if (CollUtil.isEmpty(operationNodes)) {
            log.warn("无需操作设备");
            return Boolean.TRUE;
        }

        NodeClient client = new NodeClient();

        switch (convert) {
            case POWER_ON:
                operationNodes.forEach(node -> {
                    ArmServer armServer = armIpMap.get(node.getArmId());
                    ArmBean bean = ArmFactory.getBean(armServer.getChipCode(), armServer.getAddress(), armServer.getId());
                    client.syncNodeRunStatus(bean, convert, node, () -> this.updateNodeAndMobile(node, DeviceStateEnum.ONLINE));
                });
                break;
            case SHUTDOWN:
                operationNodes.forEach(node -> {
                    ArmServer armServer = armIpMap.get(node.getArmId());
                    client.syncNodeRunStatus(ArmFactory.getBean(armServer.getChipCode(), armServer.getAddress(),
                            armServer.getId()), convert, node, () -> this.updateNodeAndMobile(node, DeviceStateEnum.OFFLINE));
                });

                break;
            case RESTART:
                operationNodes.forEach(node -> {
                    ArmServer armServer = armIpMap.get(node.getArmId());
                    client.syncNodeRunStatus(ArmFactory.getBean(armServer.getChipCode(), armServer.getAddress(), armServer.getId()), convert,
                            node, () -> this.updateNodeAndMobile(node, DeviceStateEnum.ONLINE));
                });
                break;
            default:
                log.error("暂不支持的操作");
                break;
        }
        log.info("操作节点启停成功");
        return Boolean.TRUE;
    }

    /**
     * 根据节点操作类型动态变更节点下设备状态
     *
     * @param nodes
     * @param deviceStateEnum
     */
    private void updateNodeAndMobile(ArmNodes nodes, DeviceStateEnum deviceStateEnum) {
        nodes.setNodeState(deviceStateEnum);
        ContainerClient containerClient = new ContainerClient();
        if (this.updateById(nodes)) {
            List<MobileDevice> list = mobileDeviceService.list(new LambdaQueryWrapper<MobileDevice>().eq(MobileDevice::getNodeId, nodes.getId()));
            list.forEach(mobileDevice -> {
                mobileDevice.setDeviceStatus(deviceStateEnum.name());
                if (deviceStateEnum.equals(DeviceStateEnum.ONLINE)) {
                }
            });

            if (mobileDeviceService.updateBatchById(list) && !deviceStateEnum.equals(DeviceStateEnum.OFFLINE)) {
                threadPool.submitListenable(() -> {
                    this.setNodeRestartDelayQueue(nodes.getNodeAddress(), NodeUtil.createConnIp(nodes.getNodeNextIp()), nodes.getImageNum().toString());
                });
            }

        }
    }

    /**
     * 节点重启延时5s启动动socket任务
     *
     * @param nodeIp  节点ip
     * @param proxyIp 任务ip
     * @param loopNum 循环次数
     */
    private void setNodeRestartDelayQueue(String nodeIp, String proxyIp, String loopNum) {
        log.info("准备在【{}】上映射 {{}} 任务, 映射数量：{}", nodeIp, proxyIp, loopNum);
        try {
            new NodeClient().portWebSocketMapping("node_restart.sh", nodeIp, proxyIp, loopNum, nodeUser, nodePawd);
        } catch (Exception e) {
            log.error("映射任务失败：[{}] --> [{}], 8s后开始重试", nodeIp, proxyIp);
            setNodeRestartDelayQueue(nodeIp, proxyIp, loopNum);
        }

//        delayQueue.write(nodeIp.concat("-->").concat(proxyIp).concat(":").concat(loopNum), Duration.ofSeconds(8), (item) -> {
//
//        });
    }

    private Long getNodeIdByNodeIp(String ip) {
        ArmNodes one = this.getOne(new LambdaQueryWrapper<ArmNodes>().eq(ArmNodes::getNodeAddress, ip));
        if (null != one) {
            return one.getId();
        }
        return null;
    }

    private Long getArmIdByArmIp(String armIp) {
        ArmServer one = armServerService.getOne(new LambdaQueryWrapper<ArmServer>().eq(ArmServer::getAddress, armIp));
        if (!Objects.isNull(one)) {
            return one.getId();
        }
        return null;
    }


    @Override
    public Boolean saveLinkedBatch(ArmChipEnum chip, List<ArmNodes> nodes) {
        log.info("开始转化节点数据为链表，链表长度：【{}】", nodes.size());
        switch (chip) {
            case C_ARM_392000, REAL_MOBILE, CLOUD_PHONE/*, AIBOX_L02*/ -> {
                log.info("{} 不需要转换ip", chip.name());
            }
            default -> {
                convertLinkedList(nodes);
            }
        }
        boolean result = this.saveBatch(nodes);
        if (result) {
            try {
                mobileRpaService.syncNodes(nodes);
            } catch (Exception e) {
                log.warn("同步节点到 cloud_phone 失败: {}", e.getMessage());
            }
        }
        return result;
    }


    @Override
    public List<ArmNodes> doJoinLoop(List<ArmNodes> loopNodes, List<ArmNodes> joinNodes) {
        log.info("starting --> 节点长度：{} 上线节点加入循环链表：{}", loopNodes.size(), JSON.toJSONString(joinNodes));
        loopNodes.addAll(loopNodes.size(), joinNodes);
        loopNodes = new ArrayList<>(new LinkedHashSet<>(loopNodes));
        this.convertLinkedList(loopNodes);
        // 仅需要修改更新首尾及新加入节点信息
        List<ArmNodes> updateNodes = loopNodes.subList(0, joinNodes.size() + 1);
        updateNodes.add(0, loopNodes.get(loopNodes.size() - 1));
        updateBatchById(updateNodes);


        // -----------------------------------------------
        List<MobileDevice> updateConnIpMobiles = new ArrayList<>();
        for (ArmNodes loopNode : updateNodes) {
            List<MobileDevice> mobileDevices = mobileDeviceService.list(new LambdaQueryWrapper<MobileDevice>().eq(MobileDevice::getNodeId,
                    loopNode.getId()));
            mobileDevices.forEach(mobileDevice -> mobileDevice.setConnIp(loopNode.getNodeConnIp()));
            updateConnIpMobiles.addAll(mobileDevices);
        }
        if (!updateConnIpMobiles.isEmpty() && mobileDeviceService.updateBatchById(updateConnIpMobiles)) {
            log.info("更新设备投屏链接IP完成");
        }

        log.info("ending --> 上线节点加入循环链表,链表当前长度：{}", loopNodes.size());
        return updateNodes;
    }
    @Override
    public KeyValue<Integer, Integer> expireNodeStateJob() {
        Object o = redis.get(CloudCacheJobKeyUtil.NODE_PANT_ONLINE_CACHE_PREFIX);
        List<ArmNodes> nodes;
        if (Objects.nonNull(o)) {
            nodes = JSON.parseArray(o.toString(), ArmNodes.class);
        } else nodes = this.list();
        KeyValue<Integer, Integer> keyValue = new KeyValue<>(0, 0);
        nodes.forEach(node -> {
            String onlineKey = CloudCacheJobKeyUtil.NODE_PANT_ONLINE_CACHE_PREFIX.concat(node.getId().toString()).concat("-".concat(node.getNodeAddress()));
            if (NetUtil.ping(node.getNodeAddress())) {
                if (node.getNodeState().equals(DeviceStateEnum.OFFLINE)) {
                    node.setNodeState(DeviceStateEnum.ONLINE);
                    this.getBaseMapper().updateById(node);
                }
                if (!redis.hasKey(onlineKey)) {
                    redis.set(onlineKey, node);
                }
                keyValue.setValue(keyValue.getValue() + 1);
                // TODO 节点上线如何
            } else {
                String offlineKey = CloudCacheJobKeyUtil.NODE_PANT_OFFLINE_CACHE_PREFIX.concat(node.getId().toString()).concat("-".concat(node.getNodeAddress()));
                if (node.getNodeState().equals(DeviceStateEnum.ONLINE)) {
                    node.setNodeState(DeviceStateEnum.OFFLINE);
                    this.getBaseMapper().updateById(node);
                }
                redis.move(onlineKey, offlineKey, node);
                keyValue.setValue(keyValue.getValue() + 1);
                // TODO 节点下线如何
            }
        });
        return keyValue;
    }
    /**
     * 转换为循环链表
     *
     * @param list
     */
    public static void convertLinkedList(List<ArmNodes> list) {
        if (null == list || list.isEmpty()) {
            log.error("需保存节点数据为空");
            throw new BusinessException(I18nUtils.getMessage("error.node.data.empty"));
        }
        ArmLinkedNode linkedNode = new ArmLinkedNode(list);
        if (!linkedNode.isEmpty()) {
            CircularLinkedList.Node<ArmNodes> current = linkedNode.getHead();
            do {
                log.info("转换中");
                ArmNodes data = current.getData();
//                if (data.getNodeState().equals(DeviceStateEnum.OFFLINE)) continue;
                data.setNodeConnIp(current.getPrev().getData().getNodeAddress());
                data.setNodePrevIp(current.getPrev().getData().getNodeAddress());
                data.setNodeNextIp(current.getNext().getData().getNodeAddress());
                current = current.getNext();
            } while (current != linkedNode.getHead());
        }
        log.info("转换结束");
    }

    @Override
    public List<ArmNodes> getNodesByArmId(String armId) {
        return this.list(Wrappers.lambdaQuery(ArmNodes.class).eq(ArmNodes::getArmId, armId));
    }

    @Override
    public List<ArmNodeExcelModel> readExcelFile(MultipartFile file) throws IOException {
        return EasyExcel.read(file.getInputStream(), ArmNodeExcelModel.class, new ExcelListener<ArmNodeExcelModel>()).sheet().doReadSync();

    }

    @Override
    public void pushScript(ArmServer byId, List<ArmNodes> list) {
        ArmBean bean = ArmFactory.getBean(byId.getChipCode(), byId.getAddress(), byId.getId());
        list.forEach(node -> {
            bean.getThreadPool().submitListenable(() -> {
                try {
                    bean.pushScript(NodeJobParam.builder().nodeIp(node.getNodeAddress()).
                            nodeUser(byId.getNodeUser()).nodePasd(byId.getNodePasswd()).build());
                } catch (IOException | JSchException | SftpException e) {
                    log.error("发生异常：【{}】, e:{}", node.getNodeAddress(), e.getMessage());
                }
            });
        });
    }

    @Override
    public Integer getNextAvailableNodeCode() {
        List<ArmNodes> allNodes = this.list();
        if (CollUtil.isEmpty(allNodes)) {
            return 1;
        }
        List<Integer> usedCodes = allNodes.stream()
                .map(ArmNodes::getNodeCode)
                .filter(Objects::nonNull)
                .sorted()
                .collect(Collectors.toList());
        if (usedCodes.isEmpty()) {
            return 1;
        }
        int maxCode = usedCodes.get(usedCodes.size() - 1);
        for (int i = 1; i <= maxCode; i++) {
            if (!usedCodes.contains(i)) {
                return i;
            }
        }
        return maxCode + 1;
    }
}