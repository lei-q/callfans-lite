package cn.callfans.admin.mobile.controller.image.resp;

import com.fasterxml.jackson.annotation.JsonFormat;
import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import java.util.Date;

/**
 * 获取镜像详情
 */
@Data
public class GetImageDetailResp extends BaseEntity {

    /**
     *镜像主键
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
     *芯片类型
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
     *上传文件名
     */
    private String fileName;

    /**
     *创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /**
     *镜像下设备数量
     */
    private Integer deviceNum;
}
