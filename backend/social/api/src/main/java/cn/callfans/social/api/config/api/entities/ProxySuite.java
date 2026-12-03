package cn.callfans.social.api.config.api.entities;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("social_proxy_suite_org")
public class ProxySuite {
    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 分组id
     */
    private Long suiteId;
    /**
     * 代理id
     */
    private Long proxyId;
    /**
     * 部门id
     */
    private Long deptId;
}
