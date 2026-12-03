package cn.callfans.mobile.api.service.mount;

import cn.callfans.mobile.api.entities.DiskResources;
import cn.callfans.mobile.api.service.mount.dto.AddOrEditDiskDTO;
import cn.callfans.mobile.api.service.mount.dto.BackupNodeDTO;
import cn.callfans.mobile.api.service.mount.dto.MountDTO;
import cn.callfans.mobile.api.service.mount.dto.OutsideDiskDTO;
import cn.callfans.commons.core.domain.AjaxResult;
import com.baomidou.mybatisplus.extension.service.IService;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;

import java.io.IOException;
import java.util.List;

/**
 * <p>
 * 磁盘资源表 服务类
 * </p>
 *
 * @author zhuyakang
 * @since 2025-01-13
 */
public interface DiskResourcesService extends IService<DiskResources> {

    /**
     * 新增或编辑外部磁盘信息
     * @param diskDTO
     * @return
     */
    String addOrEditDisk(AddOrEditDiskDTO diskDTO) throws JSchException, IOException;

    /**
     * 根据磁盘编号删除磁盘信息
     * @param diskId
     */
    void delDiskById(String diskId);

    /**
     * 根据节点编号移除磁盘信息
     * @param nodeId
     */
    void removeDiskById(String nodeId) throws JSchException, IOException;


    /**
     * 获取全部磁盘信息
     * @return
     */
    List<OutsideDiskDTO> all(String nodeId);

    /**
     * 磁盘挂载
     * @param mountDTO
     * @return
     */
    String mount(MountDTO mountDTO);

    /**
     * 外部磁盘健康检查
     * @param diskDTO
     * @return
     */
    String healthExamination(AddOrEditDiskDTO diskDTO);

    /**
     * 安装nfs-server插件
     * @param diskId 外部磁盘ID
     * @return
     */
    Boolean installNftServer(String diskId);

    /**
     * 节点备份
     * @param backupNodeDTO
     * @return
     */
    Boolean backup(BackupNodeDTO backupNodeDTO);
}
