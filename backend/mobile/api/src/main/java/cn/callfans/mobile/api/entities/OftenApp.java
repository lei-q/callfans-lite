package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * <p> 
 *   oftenApp对象
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-06
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName("mobile_often_app")
public class OftenApp extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**软件ID*/
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**软件名称*/
    private String appName;
    /**
     * 应用全称
     */
    private String appFullName;

    /**软件路径*/
    private String filePath;

    /**资源路径ID*/
    private Long filePathId;

    /**软件版本*/
    private String appVersion;

    /**软件图片*/
    private String appPicture;

    /**安装包名称*/
    private String packageName;

    /**安装包大小*/
    private String packageSize;

}
