package cn.callfans.admin.mobile.controller.device.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.mobile.server.config.uitree.UiTreeNode;
import lombok.Data;

/**
 * Ui 树信息
 * @author lay
 */
@Data
public class UiTreeResp extends BaseEntity {
    private static final long serialVersionUID = 1L;

    /**
     *图片
     */
    private String imgData;

    /**
     *ui tree
     */
    private UiTreeNode uiTreeNode;
}
