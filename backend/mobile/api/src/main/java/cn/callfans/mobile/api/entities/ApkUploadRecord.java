package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.Date;

/**
 * <p>
 *      TApkUploadRecord对象
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-08
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Builder
@TableName("mobile_apk_upload_record")
public class ApkUploadRecord extends BaseDO {

    private static final long serialVersionUID = 1L;

    /**
     * 上传记录主键 
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 应用名
     */
    private String appName;

    /**
     * 应用全称
     */
    private String appFullName;

    /**安装包位置*/
    private String apkFilePath;

    /**安装包名称*/
    private String packageName;

    /**安装包版本号*/
    private String apkVersion;

    /**appLogo*/
    private String appIcon;

    /**安装包大小*/
    private String packageSize;

    /**上传时间*/
    private Date uploadTime;

    /**上传状态（SUCC：成功，FAIL：失败）*/
    private String uploadStatus;

}
