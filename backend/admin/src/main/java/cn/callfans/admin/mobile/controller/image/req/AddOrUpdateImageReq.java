package cn.callfans.admin.mobile.controller.image.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;
import org.springframework.web.multipart.MultipartFile;

/**
 * 镜像信息更新-入参
 */
@Data
public class AddOrUpdateImageReq extends BaseEntity {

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
    private MultipartFile file;

    /**
     *镜像文件地址，和 file(镜像文件) 二选一，如果 filePath 不为空优先选filePath
     */
    private String filePath;
}
