package cn.callfans.mobile.server.impl.mount;


import cn.callfans.commons.utils.DateUtils;
import cn.callfans.commons.utils.encryption.AESSupport;
import cn.callfans.mobile.server.impl.forest.client.NodeClient;
import cn.callfans.mobile.server.impl.forest.client.vo.PartitionVo;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.callfans.mobile.server.config.mq.envet.dto.DisResourcesEventDTO;
import cn.callfans.mobile.server.config.handler.chain.ChainServiceHandler;
import cn.callfans.mobile.server.config.handler.chain.enums.DiskHandlerMarkEnum;
import cn.callfans.mobile.server.config.handler.chain.param.DiskChainParam;
import cn.callfans.mobile.server.config.mq.envet.MountEvent;
import cn.callfans.mobile.server.config.mq.product.NodeMQProducer;
import cn.callfans.mobile.server.impl.arm.mapper.ArmNodesMapper;
import cn.callfans.mobile.server.impl.arm.mapper.ArmServerMapper;
import cn.callfans.mobile.server.impl.mount.mapper.DiskResourcesMapper;
import cn.callfans.mobile.server.impl.mount.mapper.DiskResourcesRelationMapper;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.DiskResources;
import cn.callfans.mobile.api.entities.DiskResourcesRelation;
import cn.callfans.mobile.api.enums.MountState;
import cn.callfans.mobile.api.config.handler.base.HandlerBO;
import cn.callfans.mobile.api.service.mount.DiskResourcesService;
import cn.callfans.mobile.api.service.mount.dto.AddOrEditDiskDTO;
import cn.callfans.mobile.api.service.mount.dto.BackupNodeDTO;
import cn.callfans.mobile.api.service.mount.dto.MountDTO;
import cn.callfans.mobile.api.service.mount.dto.OutsideDiskDTO;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.net.NetUtil;
import cn.hutool.core.util.StrUtil;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static cn.callfans.mobile.api.enums.DeviceStateEnum.OFFLINE;
import static cn.callfans.mobile.api.enums.MountState.SUCCESS;
import static cn.callfans.commons.constants.TopicConstants.NODE_MOUNT_INIT;
import static cn.callfans.commons.utils.encryption.AESSupport.encrypt;

/**
 * <p>
 * 磁盘资源表 服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2025-01-13
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class DiskResourcesServiceImpl extends ServiceImpl<DiskResourcesMapper, DiskResources> implements DiskResourcesService {

    private static final Logger logger = LoggerFactory.getLogger(DiskResourcesServiceImpl.class);

    @Value("${mobile.data.encryptKey}")
    private String encryptKey;
    @Resource
    private DiskResourcesRelationMapper resourcesRelationMapper;
    @Resource
    private ArmNodesMapper armNodesMapper;
    @Resource
    private NodeMQProducer nodeMQProducer;
    @Resource
    private ArmServerMapper armServerMapper;
    @Resource
    private ChainServiceHandler<DiskChainParam> serviceHandler;
    @Resource(name = "node-data-backup")
    private ThreadPoolTaskExecutor threadPool;

    @Override
    public List<OutsideDiskDTO> all(String nodeId) {
        List<DiskResourcesRelation> diskResourcesRelations = resourcesRelationMapper.selectList(new LambdaQueryWrapper<DiskResourcesRelation>()
                .eq(DiskResourcesRelation::getNodeId, nodeId));
        List<Long> list = diskResourcesRelations.stream().map(DiskResourcesRelation::getDiskId).toList();
        List<DiskResources> disks = this.list(Wrappers.<DiskResources>lambdaQuery()
                        .notIn(!list.isEmpty(), DiskResources::getId, list)
                .orderByAsc(DiskResources::getCreateTime));
        List<OutsideDiskDTO> availableDisks = new ArrayList<>();

            disks.forEach(disk -> {
                OutsideDiskDTO dto = BeanUtil.copyProperties(disk, OutsideDiskDTO.class);
                dto.setDiskId(disk.getId().toString());
                dto.setDiskSize(disk.getCapacity());
                if (disk.getIsAvailable()) {
                    // 可用则校验IP即可
                    boolean ping = NetUtil.ping(disk.getDiskIp());
                    dto.setIsAvailable(ping);
                    if (!ping) dto.setNotAvailableReason(I18nUtils.getMessage("tip.external.disk.ip.unreachable"));
                    else {
                        try {
                            List<PartitionVo> partitions = NodeClient.getPartitions(new ExecRemote(disk.getDiskIp(), disk.getDiskUserName(),
                                    AESSupport.decrypt(disk.getDiskPawd(), encryptKey), false));
                            dto.setAvail(partitions.get(0).getAvail());
                            dto.setMountedOn(partitions.get(0).getMountedOn());
                            dto.setPartitionName(partitions.get(0).getPartitionName());
                            dto.setType(partitions.get(0).getType());
                            dto.setSize(partitions.get(0).getSize());
                            dto.setUse(partitions.get(0).getUse());
                            dto.setUsed(partitions.get(0).getUsed());
                        } catch (JSchException | IOException | IllegalAccessException e) {
                            logger.error("获取磁盘：{}信息失败：{}", dto.getDiskIp(), e.getMessage());
                        }
                    }
                }
                availableDisks.add(dto);
            });
        return availableDisks;
    }

    @Override
    public String addOrEditDisk(AddOrEditDiskDTO diskDTO) throws JSchException, IOException {
        DiskResources one = this.getOne(Wrappers.<DiskResources>lambdaQuery().eq(DiskResources::getDiskName, diskDTO.getDiskName()));
        // 检查名称是否重复
        if (one != null && !one.getId().toString().equals(diskDTO.getDiskId())) {
            throw new BusinessException(I18nUtils.getMessage("exception.disk.name.duplicate"));
        }
        // 新建
        DiskResources one1 = this.getOne(Wrappers.<DiskResources>lambdaQuery().eq(DiskResources::getDiskIp, diskDTO.getDiskIp()));
        // 检查ip是否重复
        if (one1 != null&& !one1.getId().toString().equals(diskDTO.getDiskId())) {
            throw new BusinessException(I18nUtils.getMessage("exception.disk.ip.duplicate"));
        }
        ExecRemote execRemote = new ExecRemote(diskDTO.getDiskIp(), diskDTO.getDiskUserName(), diskDTO.getDiskPawd(), true);
        String diskId;
        if (StrUtil.isNotBlank(diskDTO.getDiskId())) {
            diskId = diskDTO.getDiskId();
            // 更新
            DiskResources updateDb = BeanUtil.copyProperties(diskDTO, DiskResources.class);
            updateDb.setId(Long.valueOf(diskId));
            updateDb.setCapacity(NodeClient.getPartitionsSize(execRemote));
            updateDb.setDiskPawd(encrypt(diskDTO.getDiskPawd(), encryptKey));
            this.updateById(updateDb);
        } else  {
            DiskResources dbDisk = BeanUtil.copyProperties(diskDTO, DiskResources.class);
            dbDisk.setCapacity(NodeClient.getPartitionsSize(execRemote));
            dbDisk.setDiskPawd(encrypt(diskDTO.getDiskPawd(), encryptKey));
            this.save(dbDisk);
            diskId = dbDisk.getId().toString();
        }
        return diskId;
    }


    @Override
    public void delDiskById(String diskId) {
        if (resourcesRelationMapper.exists(Wrappers.lambdaQuery(DiskResourcesRelation.class).eq(DiskResourcesRelation::getDiskId, diskId))) {
            throw new BusinessException(I18nUtils.getMessage("exception.disk.in.use"));
        }
        this.removeById(diskId);
    }

    @Override
    public void removeDiskById(String nodeId) throws JSchException, IOException {
        ArmNodes node = armNodesMapper.selectById(nodeId);
        if (null == node) {throw new BusinessException(I18nUtils.getMessage("exception.node.not.exist"));}
        DiskResourcesRelation relation = resourcesRelationMapper.selectOne(Wrappers.lambdaQuery(DiskResourcesRelation.class).eq(DiskResourcesRelation::getNodeId, nodeId));
        if (null == relation) throw new BusinessException(I18nUtils.getMessage("exception.relation.empty"));
        if (MountState.INIT.equals(relation.getMountState()) || MountState.MOUNTING.equals(relation.getMountState()))
            throw new BusinessException(I18nUtils.getMessage("exception.disk.mounting"));
        if (relation.getIsBackup() == 2)
            throw new BusinessException(I18nUtils.getMessage("exception.backup.processing"));
        ArmServer armServer = armServerMapper.selectById(node.getArmId());
        Boolean b = NodeClient.UMOUNT_DIR(new ExecRemote(node.getNodeAddress(), armServer.getNodeUser(), armServer.getNodePasswd(), false), relation.getMountLink());
        logger.info("执行脚本结果：{}", b);
        resourcesRelationMapper.delete(Wrappers.lambdaQuery(DiskResourcesRelation.class).eq(DiskResourcesRelation::getNodeId, nodeId));
    }

    @Override
    public String mount(MountDTO mountDTO) {

        DiskResources diskResources = baseMapper.selectById(mountDTO.getDiskId());
        // TODO 条件返回信息分离
        if (diskResources == null || !diskResources.getIsAvailable()) {
            log.error("外部磁盘不可用");
            return I18nUtils.getMessage("exception.disk.unavailable");
        }
        if (resourcesRelationMapper.exists(Wrappers.lambdaQuery(DiskResourcesRelation.class)
                .eq(DiskResourcesRelation::getNodeId, mountDTO.getNodeId())))
            return I18nUtils.getMessage("exception.node.mounted");
        ArmNodes armNode = armNodesMapper.selectById(mountDTO.getNodeId());
        ArmServer armServer = armServerMapper.selectById(armNode.getArmId());
        if (ArmChipEnum.ARM_3399.equals(armServer.getChipCode()))  throw new BusinessException(I18nUtils.getMessage("exception.iscsi.not.support"));
        DiskResourcesRelation dbBuild = DiskResourcesRelation.builder()
                .diskId(diskResources.getId())
                .armId(armNode.getArmId())
                .nodeId(armNode.getId())
                .mountState(MountState.INIT)
                .mountLink("/mnt/nas") // 默认挂载目录
                .mountDirectoryRoute(diskResources.getDiskIp().concat(":".concat(diskResources.getMountDirectory()))).build();
        resourcesRelationMapper.insert(dbBuild);
        nodeMQProducer.sendNodeMessage(MountEvent.builder()
                        .diskExecRemote(new ExecRemote(diskResources.getDiskIp(), diskResources.getDiskUserName(),
                                AESSupport.decrypt(diskResources.getDiskPawd(), encryptKey), false))
                        .nodeExecRemote(new ExecRemote(armNode.getNodeAddress(), armServer.getNodeUser(),
                                armServer.getNodePasswd(), false)).topic(NODE_MOUNT_INIT)
                        .todoRelation(DisResourcesEventDTO.builder().diskResources(diskResources).diskResourcesRelation(dbBuild).build())
                .build());
        return dbBuild.getId().toString();
    }


    @Override
    public String healthExamination(AddOrEditDiskDTO diskDTO) {
        HandlerBO<DiskChainParam> handler = serviceHandler.handler(DiskHandlerMarkEnum.DISK_HANDLER.name(),
                HandlerBO.<DiskChainParam> builder().data(BeanUtil.copyProperties(diskDTO, DiskChainParam.class)).isSuccess(Boolean.TRUE).build());
        if (handler.getIsSuccess()) {
            return I18nUtils.getMessage("success.health.check.pass");
        }
        return handler.getErrorMsg();
    }

    @Override
    public Boolean installNftServer(String diskId) {
        DiskResources diskResources = baseMapper.selectById(diskId);
        if (diskResources == null)  throw new BusinessException(I18nUtils.getMessage("exception.disk.not.exist"));
        ExecRemote execRemote = new ExecRemote(diskResources.getDiskIp(), diskResources.getDiskUserName(),
                AESSupport.decrypt(diskResources.getDiskPawd(), encryptKey), false);
        try {
            diskResources.setIsAvailable(NodeClient.installMountServer(execRemote, diskResources.getMountDirectory()));
        } catch (JSchException | IOException | SftpException | BusinessException e) {
            logger.error("{}:安装插件失败：{}", diskResources.getDiskIp(), e.getMessage());
            diskResources.setNotAvailableReason(e.getMessage());
        }
        return baseMapper.updateById(diskResources) == 1;
    }

    @Override
    public Boolean backup(BackupNodeDTO backupNodeDTO){
        // 获取节点信息并进行相关的作业检查
        ArmNodes node = armNodesMapper.selectById(backupNodeDTO.getNodeId());
        if (OFFLINE.equals(node.getNodeState())) throw new BusinessException(I18nUtils.getMessage("exception.node.offline"));
        DiskResourcesRelation relation = resourcesRelationMapper.selectOne(Wrappers.<DiskResourcesRelation>lambdaQuery().eq(DiskResourcesRelation::getNodeId, backupNodeDTO.getNodeId()));
        if (null == relation) { throw new BusinessException(I18nUtils.getMessage("exception.no.external.disk"));  }
        if (!SUCCESS.equals(relation.getMountState())) {  throw new BusinessException(I18nUtils.getMessage("exception.mount.state.error"));  }
        if (2 == relation.getIsBackup())  throw new BusinessException(I18nUtils.getMessage("exception.backup.in.progress"));
        // 获取节点链接用户名及密码
        ArmServer arm = armServerMapper.selectById(node.getArmId());
        switch (backupNodeDTO.getBackupType()) {
            case INNER -> {
                // 内部备份
                ExecRemote execRemote = new ExecRemote(node.getNodeAddress(), arm.getNodeUser(), arm.getNodePasswd(), false);
                String oriFilename = relation.getBackFilename();
                // 生成新的备份文件名
                String fileName = node.getNodeAddress().replace(".", "").concat(DateUtils.getDate()).concat(".tar.gz");
                // 将备份文件名及初始化状态为备份中
                resourcesRelationMapper.update(Wrappers.<DiskResourcesRelation>lambdaUpdate()
                        .set(DiskResourcesRelation::getIsBackup, 2/*备份中*/)
                        .set(DiskResourcesRelation::getBackFilename, fileName)
                        .eq(DiskResourcesRelation::getId, relation.getId()));
                // 开启新的线程执行备份作业
                threadPool.submitListenable(() ->  {
                    try {
                        NodeClient.backup_android(execRemote, fileName);
                    } catch (JSchException | IOException | SftpException e) {
                        relation.setFailMsg(e.getMessage());
                    }
                    if (StrUtil.isNotBlank(oriFilename)) {
                        // 删除以往备份文件
                        try {
                            NodeClient.rm_backup_android(execRemote, relation.getMountLink().concat("/".concat(oriFilename)));
                        } catch (JSchException | IOException e) {
                            logger.error("删除原备份文件失败");
                        }
                    }
                    // 备份成功时，回改作业状态
                    resourcesRelationMapper.update(Wrappers.<DiskResourcesRelation>lambdaUpdate().set(DiskResourcesRelation::getIsBackup, 1/*完成*/)
                            .eq(DiskResourcesRelation::getId, relation.getId()));
                });
            }
            case OUTER -> {
                // 外部备份，先获取外部磁盘信息
                DiskResources disk = this.getById(relation.getDiskId());
                ExecRemote execRemoteOut = new ExecRemote(disk.getDiskIp(), disk.getDiskUserName(), AESSupport.decrypt(disk.getDiskPawd(), encryptKey), false);
                if (relation.getIsBackup() == 0 && StrUtil.isBlank(relation.getBackFilename())) {
                    // 生成新的备份文件名
                    String fileName = node.getNodeAddress().replace(".", "").concat(DateUtils.getDate().concat(".tar.gz"));
                    // 将备份文件名及初始化状态为备份中
                    resourcesRelationMapper.update(Wrappers.<DiskResourcesRelation>lambdaUpdate()
                            .set(DiskResourcesRelation::getIsBackup, 2/*备份中*/)
                            .set(DiskResourcesRelation::getBackFilename, fileName)
                            .eq(DiskResourcesRelation::getId, relation.getId()));
                    // 内部备份
                    ExecRemote execRemote = new ExecRemote(node.getNodeAddress(), arm.getNodeUser(), arm.getNodePasswd(), true);
                    // 需要备份的文件根路径
                    String backFilePath = disk.getMountDirectory().concat("/".concat(fileName));
                    // 开启新的线程执行备份作业
                    threadPool.submitListenable(() ->  {
                        try {
                            NodeClient.backup_android(execRemote, fileName);
                            // 挪移目标文件
                            NodeClient.cp_backup_android(execRemoteOut, backFilePath, disk.getOutDirPath());
                        } catch (JSchException | IOException | SftpException e) {
                            relation.setFailMsg(e.getMessage());
                        }
                        // 备份成功时，回改作业状态
                        resourcesRelationMapper.update(Wrappers.<DiskResourcesRelation>lambdaUpdate().set(DiskResourcesRelation::getIsBackup, 1/*完成*/)
                                .eq(DiskResourcesRelation::getId, relation.getId()));
                    });
                } else {
//                    ExecRemote execRemote = new ExecRemote(node.getNodeAddress(), disk.getDiskUserName(), AESSupport.decrypt(disk.getDiskPawd(), encryptKey), false);
                    // 需要备份的文件根路径
                    String backFilePath = disk.getMountDirectory().concat("/".concat(relation.getBackFilename()));
                    // 若存在原有的备份文件，先删除后备份
                    String targetOldFile = disk.getOutDirPath().concat("/".concat(relation.getBackFilename()));
                    try {
                        // 删除/mnt/out 源文件
                        NodeClient.rm_backup_android(execRemoteOut, targetOldFile);
                        // 挪移目标文件
                        NodeClient.cp_backup_android(execRemoteOut, backFilePath, disk.getOutDirPath());
                    } catch (JSchException | IOException e) {
                        throw new BusinessException(e.getMessage());
                    }
                }
            }
        }
        return Boolean.TRUE;
    }
}
