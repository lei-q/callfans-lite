package cn.callfans.social.api.config.api.vo.material.library;

import lombok.Data;

@Data
public class MaterialNumVO {

    /**
     * 全部的数量
     */
    private String all;

    /**
     * 未分类的数量
     */
    private String unclassified;

    /**
     * 未标签的数量
     */
    private String unlabeled;

    /**
     * 未评分的数量
     */
    private String unscored;

}
