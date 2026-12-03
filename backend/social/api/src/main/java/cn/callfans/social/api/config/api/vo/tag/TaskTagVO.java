package cn.callfans.social.api.config.api.vo.tag;

import lombok.Data;

import java.util.List;

@Data
public class TaskTagVO {
    /**
     * 标签id
     */
    private String id;

    /**
     * 父标签id
     */
    private String parentId;

    /**
     *  标签名
     */
    private String tagName;

    /**
     * 子标签列表
     */
    private List<TaskTagVO> children;
}
