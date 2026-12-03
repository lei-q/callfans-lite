package cn.callfans.admin.mobile.controller.image.req;

import cn.callfans.commons.core.page.PageDomain;

import lombok.Data;
import org.springframework.util.StringUtils;

/**
 * 镜像信息列表查询-入参
 */
@Data
public class GetImagePageReq  extends PageDomain {
    /**
     * 镜像名称
     */
    private String imgName;
    /**
     * 模糊查询（支持镜像名称及版本号）
     */
    private String vagueSearchContent;

    public void setImgName(String imgName) {
        this.imgName = imgName;
        if (StringUtils.isEmpty(imgName)) {
            this.imgName = imgName.trim();
        }
    }

    public void setVagueSearchContent(String vagueSearchContent) {
        this.vagueSearchContent = vagueSearchContent;
        if (!StringUtils.isEmpty(vagueSearchContent)) {
            this.vagueSearchContent = vagueSearchContent.trim();
        }
    }
}
