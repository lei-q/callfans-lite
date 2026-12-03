package cn.callfans.social.api.config.server.comfyui.websocket.cglib;


import cn.callfans.social.api.config.server.comfyui.websocket.event.AbstractEvent;
import cn.callfans.social.api.config.server.comfyui.websocket.event.respond.Respond;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cglib.proxy.MethodInterceptor;
import org.springframework.cglib.proxy.MethodProxy;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

@Slf4j
public class MyMethodInterceptor implements MethodInterceptor {
    /**
     * 忽略拦截列表
     */
    private List<String> ignoreInterceptMethods = Arrays.asList("setListener", "getListener", "setClientId", "getClientId", "toString", "comfyScript", "extra", "callback");

    @Override
    public Object intercept(Object obj, Method method, Object[] args, MethodProxy proxy) throws Throwable {
        if (ignoreInterceptMethods.contains(method.getName())) {
            return proxy.invokeSuper(obj, args);
        }
        AbstractEvent abstractEvent = (AbstractEvent) obj;
        // 在方法调用前的操作
        log.info("Before method invocation");

        // 调用被代理对象的方法
        Respond result = null;
        String errMsg = "";
        try {
            result = (Respond) proxy.invokeSuper(abstractEvent, args);
            System.out.println("result = " + result);
        } catch (Exception e) {
            errMsg = e.getMessage();
            log.error("执行失败", e);
        } finally {
            // 在方法调用后的操作
            log.info("After method invocation");
            EventInvoke.Listener listener = abstractEvent.getListener();
            if (Objects.isNull(result)) {
                listener.getOnFailed().accept(new Respond(errMsg));
            } else if (result.isOk()) {
                listener.getOnSuccess().accept(result);
            } else {
                listener.getOnFailed().accept(result);
            }
        }


        return result;
    }

}
