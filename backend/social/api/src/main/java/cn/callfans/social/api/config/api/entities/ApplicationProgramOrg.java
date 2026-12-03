package cn.callfans.social.api.config.api.entities;


import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;


@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_application_program_org")
public class ApplicationProgramOrg extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * logo路径
     */
    private String logoPath;

    /**
     * 功能名称
     */
    private String programName;

    /**
     * 脚本id
     */
    private String scriptId;

    /**
     * 版本
     */
    private Integer version;

    /**
     * 应用管理表id
     */
    private Long applicationManagementId;

    /**
     * 是否展示任务
     */
    private Integer isDisplayTask;

}
