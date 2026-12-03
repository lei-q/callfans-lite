package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

/**
 * <p>
 * 应用话术表
 * </p>
 *
 * @author Harman/Kardon
 * @since 2024-07-31
 */
@Getter
@Setter
@TableName("social_application_script")
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ApplicationScript extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 话术编号
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 话术类型
     */
    private String scriptType;
    /**
     * 文件名
     */
    private String fileName;
    /**
     * 文件路径
     */
    private String filePath;

    /**
     * 话术来源 (txt、minio、ai)
     */
    private String scriptFrom;

    /**
     * 话术
     */
    private String content;
}
