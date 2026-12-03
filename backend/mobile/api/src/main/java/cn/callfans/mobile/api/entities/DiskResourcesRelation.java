package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;

import cn.callfans.mobile.api.enums.MountState;
import com.baomidou.mybatisplus.annotation.*;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * <p>
 * 记录外部磁盘挂载信息
 * </p>
 *
 * @author zhuyakang
 * @since 2025-01-13
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName("mobile_disk_resources_relation")
public class DiskResourcesRelation extends BaseDO {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 磁盘名称
     */
    private Long diskId;

    /**
     * 节点编号
     */
    private Long nodeId;

    /**
     * arm服务器编号
     */
    private Long armId;
    /**
     * 节点挂载路径
     */
    private String mountLink;
    /**
     * 备份文件名
     */
    private String backFilename;
    /**
     * 挂载目录全路径
     */
    private String mountDirectoryRoute;
    /**
     * 备份状态 "0：未备份
1：已备份
2：备份中"
     */
    private Integer isBackup;
    /**
     * 挂载任务状态
     */
    private MountState mountState;
    /**
     * 挂载任务失败原因
     */
    private String failMsg;

    /**
     * 版本号
     */
    @Version
    private Integer version;



}
