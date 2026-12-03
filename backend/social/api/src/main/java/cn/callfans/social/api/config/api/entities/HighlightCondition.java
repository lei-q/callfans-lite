package cn.callfans.social.api.config.api.entities;

import lombok.Data;

@Data
public class HighlightCondition {
    /**
     * 标记的数据项（字段名）
     */
    private String field;
    
    /**
     * 操作符（大于、小于、等于等）
     */
    private String operator;
    
    /**
     * 值
     */
    private Object value;
    
    /**
     * 颜色值（十六进制格式）
     */
    private String color;
}
