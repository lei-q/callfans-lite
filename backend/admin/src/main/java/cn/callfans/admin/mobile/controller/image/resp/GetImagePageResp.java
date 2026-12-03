package cn.callfans.admin.mobile.controller.image.resp;

import com.fasterxml.jackson.annotation.JsonFormat;
import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import java.util.Date;

/**
 * 镜像信息列表查询-响应
 */
@Data
public class GetImagePageResp extends BaseEntity {
    /**
     *镜像ID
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
     *创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;
    /**
     *设备数量
     */
    private Integer deviceNum;
    /**
     *模糊查询结果 （镜像名称:镜像编号）
     */
    private String vagueSearchResult;
}
