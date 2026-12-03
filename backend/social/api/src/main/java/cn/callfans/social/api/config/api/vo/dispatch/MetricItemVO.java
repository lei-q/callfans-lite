package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.Data;

@Data
public class MetricItemVO {
    /**
     * 字段
     */
    private String fieldCode;
    /**
     * 字段名称
     */
    private String fieldName;
    /**
     * 字段值
     */
    private Object value;
    /**
     * 单位
     */
    private String unit;
}
