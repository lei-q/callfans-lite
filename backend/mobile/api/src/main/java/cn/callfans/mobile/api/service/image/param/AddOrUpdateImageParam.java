package cn.callfans.mobile.api.service.image.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

/**
 * @描述：镜像信息更新-入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月05日 13:20
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AddOrUpdateImageParam extends BaseEntity {

    /**
     *镜像ID, 空时为新增，非空为编辑
     */
    private String imgId;

    /**
     *镜像名称
     */
    private String imgName;

    /**
     *镜像版本
     */
    private String imgVersion;

    /**
     *芯片类型编码
     */
    private String chipCode;

    /**
     *品牌
     */
    private String brand;

    /**
     *型号
     */
    private String model;

    /**
     *镜像文件和 filePath(镜像文件地址) 二选一，如果 filePath 不为空优先选filePath
     */
    private String fileName;

    /**
     *镜像文件地址，和 file(镜像文件) 二选一，如果 filePath 不为空优先选filePath
     */
    private String filePath;
}
