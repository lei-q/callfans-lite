package cn.callfans.admin.mobile.controller.image.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

/**
 * 镜像信息列表查询-响应
 * @author lay
 */
@Data
public class ImagesUpdateResp extends BaseEntity {
    /**
     * 临时路径,文件不会长期有效
     */
    private String tempPath;

    /**
     * 镜像名称
     */
    private String imagesName;

    /**
     * tag名称、版本号
     */
    private String tagName;

    public ImagesUpdateResp(String path, String imagesName, String tagName) {
        this.tempPath = path;
        this.imagesName = imagesName;
        this.tagName = tagName;
    }
}
