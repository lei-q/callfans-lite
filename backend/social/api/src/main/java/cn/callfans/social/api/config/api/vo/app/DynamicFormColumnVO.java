package cn.callfans.social.api.config.api.vo.app;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 动态表单扩展列VO
 */
@Data
public class DynamicFormColumnVO {
    /**
     * 表名
     */
    private String tableName;
    /**
     * 字段名
     */
    private String field;
    /**
     * 类型
     */
    private String type;
    /**
     * 备注
     */
    private String comment;
    // 用于存储子节点，构建树形结构
    private List<DynamicFormColumnVO> children;

    public DynamicFormColumnVO() {
        this.children = new ArrayList<>();
    }

    public void addChild(DynamicFormColumnVO newColumn) {
        children.add(newColumn);
    }
}
