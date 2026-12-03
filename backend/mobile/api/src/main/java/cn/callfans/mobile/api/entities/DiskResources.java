package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.mobile.api.enums.MountState;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;


/**
 * <p>
 * 磁盘资源表
 * </p>
 *
 * @author zhuyakang
 * @since 2025-01-13
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_disk_resources")
public class DiskResources extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键信息
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 磁盘名称
     */
    private String diskName;

    /**
     * 服务器IP
     */
    private String diskIp;

    /**
     * 服务器用户名
     */
    private String diskUserName;

    /**
     * 服务器密码
     */
    private String diskPawd;

    /**
     * 挂载目录
     */
    private String mountDirectory;

    /**
     * 外部磁盘备份路径
     */
    private String outDirPath;

    /**
     * 磁盘容量
     */
    private String capacity;
    /**
     * 是否可用 0 不可用 1 可用
     */
    private Boolean isAvailable;
    /**
     * 不可用原因
     */
    private String notAvailableReason;

    public void setIsAvailable(Boolean available) {
        this.isAvailable = available;
        if (isAvailable) {
            this.setNotAvailableReason(MountState.SUCCESS.name());
        }
    }
}
