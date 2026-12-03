package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

/**
 * <p>
 *   Images对象
 * </p>
 *
 * @author zhuyakang
 * @since 2024-03-01
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_Images")
public class Images extends BaseDO {

    private static final long serialVersionUID = 1L;

    /**镜像主键*/
    @TableId(value = "img_id", type = IdType.ASSIGN_ID)
    private String imgId;

    /**镜像名称*/
    private String imgName;

    /**镜像版本*/
    private String imgVersion;

    /**仓库项目名称*/
    private String imgProject;

    /**芯片类型*/
    private String chipCode;

    /**品牌*/
    private String brand;

    /**型号*/
    private String model;

    /**上传文件名*/
    private String fileName;
}
