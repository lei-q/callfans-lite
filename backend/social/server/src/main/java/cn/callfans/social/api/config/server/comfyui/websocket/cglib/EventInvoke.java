package cn.callfans.social.api.config.server.comfyui.websocket.cglib;

import cn.callfans.social.api.config.server.comfyui.websocket.event.respond.Respond;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@Slf4j
public class EventInvoke {


    public static void invokeNow(JSONObject json, String clientId, Consumer<Respond> onSuccess, Consumer<Respond> onFailed) throws ClassNotFoundException, NoSuchMethodException {
        AtomicReference<Respond> respond = new AtomicReference<>();
        EventMapper eventMapper = new EventMapper();
        eventMapper.mapping(json.getStr("path"), (proxy, method) -> {

            // 给event 代理设置客户端 id
            proxy.setClientId(clientId);

            // 给event 代理设置设置监听
            proxy.setListener(new Listener(onSuccess, onFailed));

            // TODO json 转结构化

            log.info(" 3 代理执行");
            log.info("proxy: {}", JSONUtil.toJsonStr(proxy));
            log.info("method: {}", JSONUtil.toJsonStr(method));

            Respond payload = ReflectUtil.invoke(proxy, method, json.getJSONObject("payload"));
            respond.set(payload);
        });
        respond.get();
    }


    @Data
    public static class Listener {
        private Consumer<Respond> onSuccess;
        private Consumer<Respond> onFailed;

        public Listener(Consumer<Respond> onSuccess, Consumer<Respond> onFailed) {
            this.onSuccess = onSuccess;
            this.onFailed = onFailed;
        }
    }

}
