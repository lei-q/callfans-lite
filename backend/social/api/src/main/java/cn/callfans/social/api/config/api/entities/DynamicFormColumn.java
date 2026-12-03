package cn.callfans.social.api.config.api.entities;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 动态表单动态列实体
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_app_form")
public class DynamicFormColumn {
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
}
