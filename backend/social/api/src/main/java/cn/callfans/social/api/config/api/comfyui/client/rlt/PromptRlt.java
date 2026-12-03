package cn.callfans.social.api.config.api.comfyui.client.rlt;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * @author lay
 */
@Data
public class PromptRlt {
    // 提示的唯一标识符
    private String prompt_id;

    // 可能与顺序或数量相关的数字
    private int number;

    // 与节点相关的错误（目前为空）
    private Map<String, Object> error;

    private List<Map<String, Object>> node_errors;

}
