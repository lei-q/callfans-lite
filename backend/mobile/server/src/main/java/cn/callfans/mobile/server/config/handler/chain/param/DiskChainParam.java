package cn.callfans.mobile.server.config.handler.chain.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：责任链检查入参
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月22日 15:59
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class DiskChainParam extends BaseEntity {

    /**
     * 磁盘地址
     */
    private String diskIp;
    /**
     * 用户名
     */
    private String diskUserName;
    /**
     * 密码
     */
    private String diskPawd;
    /**
     * 挂载目录
     */
    private String mountDirectory;
}
