package cn.callfans.social.api.config.server.forest;

import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.server.impl.model.ModelAutomationEnvService;
import com.dtflys.forest.http.ForestRequest;
import com.dtflys.forest.interceptor.Interceptor;
import com.dtflys.forest.reflection.ForestMethod;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 调用 RPA 启动任务前，将平台自动化模型配置注入为任务临时环境变量。
 */
@Slf4j
@Component
public class RpaJobEnvInterceptor implements Interceptor<Object> {

    @Resource
    private ModelAutomationEnvService modelAutomationEnvService;

    @Override
    public void onInvokeMethod(ForestRequest request, ForestMethod method, Object[] args) {
        if (args == null || args.length == 0) {
            return;
        }
        for (Object arg : args) {
            if (arg instanceof RunJobBody body) {
                try {
                    modelAutomationEnvService.applyTo(body);
                } catch (Exception e) {
                    // 环境变量注入失败不能阻断任务下发
                    log.warn("注入 RPA 任务环境变量失败，本次跳过: {}", e.getMessage(), e);
                }
                return;
            }
        }
    }
}
