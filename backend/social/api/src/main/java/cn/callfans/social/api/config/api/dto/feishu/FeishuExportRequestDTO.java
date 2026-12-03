package cn.callfans.social.api.config.api.dto.feishu;

import lombok.Data;

import java.util.List;

/**
 * 飞书多维表格导出请求。
 */
@Data
public class FeishuExportRequestDTO {

    /**
     * 要导出的任务 id 集合（与「直接导出」口径一致）
     */
    private List<String> taskIds;

    /**
     * 飞书授权会话标识（即授权接口返回的 state）
     */
    private String sessionId;

    /**
     * 多维表格名称，为空时后端按导出时间自动生成
     */
    private String tableName;

    /**
     * 前端当前语言（如 zh-CN / en-US），用于后端提示语与多维表格命名国际化
     */
    private String locale;
}
