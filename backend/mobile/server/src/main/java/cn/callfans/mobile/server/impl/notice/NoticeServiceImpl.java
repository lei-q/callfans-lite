package cn.callfans.mobile.server.impl.notice;


import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.mobile.server.impl.forest.client.NodeClient;
import cn.callfans.mobile.server.impl.forest.client.vo.SystemInfoVo;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.callfans.mobile.server.impl.arm.mapper.ArmNodesMapper;
import cn.callfans.mobile.server.impl.arm.mapper.ArmServerMapper;
import cn.callfans.mobile.server.impl.mount.mapper.DiskResourcesMapper;
import cn.callfans.mobile.server.impl.mount.mapper.DiskResourcesRelationMapper;
import cn.callfans.mobile.api.entities.*;
import cn.callfans.mobile.api.constants.RedisKeyConstants;
import cn.callfans.mobile.api.service.notice.NoticeService;
import cn.callfans.mobile.api.service.notice.param.NotifySystemRespVo;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.framework.cache.RedisUtil;
import com.alibaba.fastjson.JSONObject;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.google.common.annotations.VisibleForTesting;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeMapper;
import cn.callfans.mobile.api.service.notice.param.NoticePageReqVO;
import cn.callfans.mobile.api.service.notice.param.NoticeSaveReqVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.hutool.core.bean.BeanUtil;
import com.jcraft.jsch.JSchException;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;


/**
 * @描述：通知公告 Service 实现类
 * @創建人： Harman/Kardon
 * @創建時間：2024年09月14日 10:39
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class NoticeServiceImpl implements NoticeService {

    private static final Logger logger = LoggerFactory.getLogger(NoticeServiceImpl.class);

    @Resource
    private NoticeMapper noticeMapper;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private ArmServerMapper armServerMapper;
    @Resource
    private ArmNodesMapper armNodesMapper;
    @Resource
    private DiskResourcesRelationMapper resourcesRelationMapper;
    @Resource
    private DiskResourcesMapper resourcesMapper;

    @Override
    public Long createNotice(NoticeSaveReqVO createReqVO) {
        NoticeDO notice = PropertyUtils.toBean(createReqVO, NoticeDO.class);
        noticeMapper.insert(notice);
        return notice.getId();
    }

    @Override
    public void updateNotice(NoticeSaveReqVO updateReqVO) {
        // 校验是否存在
        validateNoticeExists(updateReqVO.getId());
        // 更新通知公告
        NoticeDO updateObj = PropertyUtils.toBean(updateReqVO, NoticeDO.class);
        noticeMapper.updateById(updateObj);
    }

    @Override
    public void deleteNotice(Long id) {
        // 校验是否存在
        validateNoticeExists(id);
        // 删除通知公告
        noticeMapper.deleteById(id);
    }

    @Override
    public Page<NoticeDO> getNoticePage(NoticePageReqVO reqVO) {
        return noticeMapper.selectPage(reqVO);
    }

    @Override
    public NoticeDO getNotice(Long id) {
        return noticeMapper.selectById(id);
    }

    @VisibleForTesting
    public void validateNoticeExists(Long id) {
        if (id == null) {
            return;
        }
        NoticeDO notice = noticeMapper.selectById(id);
        if (notice == null) {
//            throw exception(NOTICE_NOT_FOUND);
            throw new BusinessException(I18nUtils.getMessage("error.notice.not.found"));
        }
    }


    @Override
    public NotifySystemRespVo getSystemInfoNotice(String nodeId) {
        ArmNodes armNodes = armNodesMapper.selectById(nodeId);
        ArmServer armServer = armServerMapper.selectById(armNodes.getArmId());
        NotifySystemRespVo.NotifySystemRespVoBuilder notifySystemRespVoBuilder = NotifySystemRespVo.builder()
                .nodeId(nodeId).nodeIp(armNodes.getNodeAddress()).nodeName(armNodes.getNodeName());
        ExecRemote execRemote = new ExecRemote(armNodes.getNodeAddress(), armServer.getNodeUser(), armServer.getNodePasswd(), true);
        try {
            // TODO 3399服务器开机后查看下方代码是否可以合并
            switch (armServer.getChipCode()) {
                case ARM_3588 -> {
                    if (redisUtil.hasKey(RedisKeyConstants._3588)) {
                        SystemInfoVo infoVo = JSONObject.parseObject(redisUtil.get(RedisKeyConstants._3588).toString(), SystemInfoVo.class);
                        notifySystemRespVoBuilder.systemName(infoVo.getNAME()).systemVersion(infoVo.getVERSION());
                    } else {
                        SystemInfoVo systemInfo = NodeClient.getSystemInfo(execRemote);
                        redisUtil.set(RedisKeyConstants._3588, JSONObject.toJSONString(systemInfo));
                        notifySystemRespVoBuilder.systemName(systemInfo.getNAME()).systemVersion(systemInfo.getVERSION());
                    }
                }
                case ARM_3399 -> {
                    if (redisUtil.hasKey(RedisKeyConstants._3399)) {
                        SystemInfoVo infoVo =  JSONObject.parseObject(redisUtil.get(RedisKeyConstants._3399).toString(), SystemInfoVo.class);
                        notifySystemRespVoBuilder.systemName(infoVo.getNAME()).systemVersion(infoVo.getVERSION());
                    } else {
                        SystemInfoVo systemInfo = NodeClient.getSystemInfo(execRemote);
                        redisUtil.set(RedisKeyConstants._3399, JSONObject.toJSONString(systemInfo));
                        notifySystemRespVoBuilder.systemName(systemInfo.getNAME()).systemVersion(systemInfo.getVERSION());
                    }
                }
                case AIBOX_L02 -> {
                    throw new BusinessException(I18nUtils.getMessage("exception.product.not.support"));
                }
                default -> throw new BusinessException(I18nUtils.getMessage("error.config.not.exists"));
            }
            // 获取网络信息
            notifySystemRespVoBuilder.networkInfo(new NotifySystemRespVo.NetworkInfo().setSpeed(NodeClient.getNetwork(execRemote)));
            // 硬盘信息
            List<NotifySystemRespVo.Partition> copy = PropertyUtils.toBean(NodeClient.getPartitions(execRemote), NotifySystemRespVo.Partition.class);
            if (copy.size() == 1) {
                List<DiskResourcesRelation> diskResourcesRelations = resourcesRelationMapper.selectList(Wrappers.lambdaQuery(DiskResourcesRelation.class).eq(DiskResourcesRelation::getNodeId, armNodes.getId()));
                if (!diskResourcesRelations.isEmpty()) {
                    for (DiskResourcesRelation relation : diskResourcesRelations) {
                        DiskResources disk = resourcesMapper.selectById(relation.getDiskId());
                        copy.add(NotifySystemRespVo.Partition.builder().partitionName(relation.getMountDirectoryRoute()).type("nfs4")
                                .mountedOn(relation.getMountLink()).size(disk.getCapacity()).build());
                    }
                }
            }
            notifySystemRespVoBuilder.partitions(copy);
            // 内存信息
            notifySystemRespVoBuilder.memoryInfo(BeanUtil.copyProperties(NodeClient.getMemory(execRemote), NotifySystemRespVo.MemoryInfo.class));
            // CPU
            notifySystemRespVoBuilder.cpuInfos(NodeClient.getCpu("execRemote"));
        } catch (JSchException | IOException | IllegalAccessException e) {
            logger.error("获取系统参数失败");
        } finally {
            // 手动关闭通道
            execRemote.allCloseChannel();
        }

        return notifySystemRespVoBuilder.build();
    }
}
