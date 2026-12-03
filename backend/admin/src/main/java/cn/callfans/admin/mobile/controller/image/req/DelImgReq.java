package cn.callfans.admin.mobile.controller.image.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * 删除镜像
 */
@Data
public class DelImgReq extends BaseEntity {
    /**
     * 镜像ID集合
     */
    @NotEmpty(message = "删除镜像ID集合不可为空")
    private List<String> imgIds;
}
