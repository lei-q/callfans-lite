package cn.callfans.admin.mobile.controller.admin.mount;

import cn.callfans.admin.mobile.controller.admin.mount.req.AddOrEditDiskReq;
import cn.callfans.admin.mobile.controller.admin.mount.req.BackupDiskReq;
import cn.callfans.admin.mobile.controller.admin.mount.req.MountReq;
import cn.callfans.admin.mobile.controller.admin.mount.req.RemoveDiskReq;
import cn.callfans.admin.mobile.controller.admin.mount.resp.AddOrEditDiskResp;
import cn.callfans.admin.mobile.controller.admin.mount.resp.DetailDiskResp;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.encryption.AESSupport;
import cn.callfans.mobile.api.service.mount.DiskResourcesService;
import cn.callfans.mobile.api.service.mount.dto.AddOrEditDiskDTO;
import cn.callfans.mobile.api.service.mount.dto.BackupNodeDTO;
import cn.callfans.mobile.api.service.mount.dto.MountDTO;
import cn.callfans.mobile.api.service.mount.dto.OutsideDiskDTO;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.jcraft.jsch.JSchException;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;

import static cn.callfans.commons.core.domain.AjaxResult.error;
import static cn.callfans.commons.core.domain.AjaxResult.success;

/**
 * 磁盘挂载服务
 *
 * @author Harman/Kardon
 * @since 2025年01月13日 10:51
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Slf4j
@RestController
@RequestMapping("/mcc/api/mount")
public class MountController {

    @Resource
    private DiskResourcesService diskResourcesService;
    @Value("${mobile.data.encryptKey}")
    private String encryptKey;


    /**
     * 获取可用外部磁盘列表
     *
     * @param nodeId 节点 ID
     * @return 外部磁盘列表
     */
    @GetMapping({"/list/{nodeId}", "/list"})
    public AjaxResult<List<OutsideDiskDTO>> list(@PathVariable("nodeId") String nodeId) {
        log.info("开始获取外部磁盘信息列表");
        if (StrUtil.isEmpty(nodeId)) return error(I18nUtils.getMessage("error.mount.node.id.empty"));
        List<OutsideDiskDTO> availableDisks = diskResourcesService.all(nodeId);
        log.info("获取外部磁盘信息列表结束, {}", JSON.toJSONString(availableDisks));
        return success(availableDisks);
    }

    /**
     * 新增或编辑磁盘信息
     *
     * @param diskReq 磁盘请求参数
     * @return 磁盘 ID
     */
    @PostMapping("/update")
    @PreAuthorize("@ss.hasPermission('system:disk:update')")
    public AjaxResult<AddOrEditDiskResp> create(@Valid @RequestBody AddOrEditDiskReq diskReq) throws JSchException, IOException {
        log.info("开始更新磁盘信息, req:{}", JSON.toJSON(diskReq));
        String diskId = diskResourcesService.addOrEditDisk(BeanUtil.copyProperties(diskReq, AddOrEditDiskDTO.class));
        log.info("更新磁盘信息结束, resp:{}", diskId);
        return success(AddOrEditDiskResp.builder().diskId(diskId).build());
    }

    /**
     * 删除外部磁盘信息
     *
     * @param diskId 磁盘 ID
     * @return 结果
     */
    @DeleteMapping("/{diskId}")
    public AjaxResult<String> delete(@PathVariable("diskId") String diskId) {
        log.info("开始删除外部磁盘信息, diskId:{}", diskId);
        diskResourcesService.delDiskById(diskId);
        log.info("删除外部磁盘信息结束");
        return success();
    }

    /**
     * 移除外部磁盘信息
     *
     * @param diskReq 节点及磁盘信息
     * @return 结果
     */
    @DeleteMapping("/remove")
    public AjaxResult<String> remove(@Valid @RequestBody RemoveDiskReq diskReq) throws JSchException, IOException {
        log.info("开始移除外部磁盘信息, diskId:{}", diskReq);
        diskResourcesService.removeDiskById(diskReq.getNodeId());
        log.info("移除外部磁盘信息结束");
        return success();
    }

    /**
     * 获取磁盘详情
     *
     * @param diskId 磁盘 ID
     * @return 磁盘详情
     */
    @GetMapping("/detail/{diskId}")
    public AjaxResult<DetailDiskResp> detail(@PathVariable("diskId") String diskId) {
        log.info("开始获取磁盘详情：req {}", diskId);
        DetailDiskResp result = BeanUtil.copyProperties(diskResourcesService.getById(diskId), DetailDiskResp.class);
        result.setDiskPawd(AESSupport.decrypt(result.getDiskPawd(), encryptKey));
        result.setDiskId(diskId);
        log.info("获取磁盘详情结束");
        return success(result);
    }
    /**
     * 备份节点数据
     *
     * @param diskReq 备份请求参数
     * @return 结果
     */
    @PutMapping("/backup")
    public AjaxResult<String> backup(@RequestBody BackupDiskReq diskReq) throws JSchException, IOException {
        log.info("开始备份节点数据：{}", JSON.toJSONString(diskReq));
        diskResourcesService.backup(BeanUtil.copyProperties(diskReq, BackupNodeDTO.class));
        log.info("备份节点结束");
        return success();
    }

    /**
     * 磁盘挂载
     *
     * @param mountReq 挂载请求参数
     * @return 挂载结果
     */
    @PutMapping("/doing")
    public AjaxResult<String> doing(@Valid @RequestBody MountReq mountReq) {
        log.info("开始做磁盘挂载任务,req:{}", JSON.toJSONString(mountReq));
        String mount = diskResourcesService.mount(BeanUtil.copyProperties(mountReq, MountDTO.class));
        log.info("磁盘挂载任务结束");
        return success(mount);
    }

    /**
     * 外部磁盘健康检查
     *
     * @param diskReq 磁盘信息
     * @return 检查结果
     */
    @PutMapping("/check")
    public AjaxResult<String> check(@RequestBody AddOrEditDiskReq diskReq) {
        log.info("开始检查外部磁盘及节点信息");
        String serviceResponse = diskResourcesService.healthExamination(BeanUtil.copyProperties(diskReq, AddOrEditDiskDTO.class));
        log.info("检查外部磁盘及节点信息结束");
//        if (serviceResponse.isError()) return error(ERROR_OUTER_SIDE.getCode(), serviceResponse);
        return success(serviceResponse);
    }

    /**
     * 安装 nftserver 插件
     *
     * @param diskId 磁盘 ID
     * @return 结果
     */
    @PutMapping("install/{diskId}")
    public AjaxResult<String> install(@PathVariable("diskId") String diskId) {
        log.info("对外部磁盘, diskId:{} 安装nfserver插件", diskId);
        diskResourcesService.installNftServer(diskId);
        log.info("对外部磁盘, diskId:{} 安装nfserver插件结束", diskId);
        return success();
    }
}
