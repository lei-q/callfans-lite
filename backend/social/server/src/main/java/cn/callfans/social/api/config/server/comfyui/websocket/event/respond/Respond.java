package cn.callfans.social.api.config.server.comfyui.websocket.event.respond;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import lombok.Data;

import java.util.HashMap;
import java.util.Map;

/**
 * 响应类
 */
@Data
public class Respond {
    private String type = "client";
    private String errMsg;
    private Map<String, Object> data;
    public boolean isOk() {
        return StrUtil.isBlank(errMsg);
    }

    public Respond(){}

    public Respond(String errMsg){
        this.errMsg = errMsg;
    }

    public void addAttribute(String key, Object value){
        if(CollUtil.isEmpty(data)){
            data = new HashMap<>();
        }
        data.put(key, value);
    }

    public Object getAttribute(String key){
        if(CollUtil.isEmpty(data)){
            data = new HashMap<>();
        }
        return data.get(key);
    }

}
