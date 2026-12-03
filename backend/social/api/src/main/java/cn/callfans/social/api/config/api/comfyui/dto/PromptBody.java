package cn.callfans.social.api.config.api.comfyui.dto;


import lombok.Data;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

@Data
public class PromptBody implements Serializable {
    private static final long serialVersionUID = 1L;

    // 客户端的唯一标识符
    private String client_id;

    // 可能是与客户端请求相关的提示或指令，目前为空
    private Map<String, Object> prompt;
    // 额外的(节点的连接线信息)
    private Map<String, Object> extra_data;

    /**
     * api的名称
     */
    private String api;


    public void setWorkflow(HashMap<String, Object> workflow) {
        HashMap<String, Object> extra_data = new HashMap<>();
        HashMap<String, Object> extra_pnginfo = new HashMap<>();
        extra_pnginfo.put("workflow", workflow);
        extra_data.put("extra_pnginfo", extra_pnginfo);
        this.extra_data = extra_data;
    }


}
