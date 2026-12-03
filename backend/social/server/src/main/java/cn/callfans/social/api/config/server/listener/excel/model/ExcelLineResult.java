package cn.callfans.social.api.config.server.listener.excel.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashSet;
import java.util.Set;

/**
 * @描述：存储Excel解析后的结构
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月10日 16:49
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ExcelLineResult<T> {
    /**
     * 行号, 从0开始
     */
    private Integer rowIndex;
    /**
     * 导入的数据
     */
    private T target;
    /**
     * 校验结果
     */
    private Set<String> violationMsg;
    /**
     * 业务异常错误信息
     */
    private String bizError;

    /**
     * 检查状态 true 通过 false 失败
     */
    private Boolean state = false;

    //    public Boolean getState() {
//        return (null == this.getViolationMsg() || this.getViolationMsg().isEmpty());
//    }

    public Set<String> getViolationMsg() {
        if (this.violationMsg == null) {
            return new HashSet<>();
        } else {
            return violationMsg;
        }
    }
}
