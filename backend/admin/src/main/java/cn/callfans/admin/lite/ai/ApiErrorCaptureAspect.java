package cn.callfans.admin.lite.ai;

import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 拦截全局异常处理器的调用，把后端异常对象/堆栈按 X-Request-Id 记入 ErrorContextRegistry（不改变原返回值）。 */
@Aspect
@Component
public class ApiErrorCaptureAspect {
    private final ErrorContextRegistry registry;

    public ApiErrorCaptureAspect(ErrorContextRegistry registry) { this.registry = registry; }

    @Around("execution(public * cn.callfans.framework.web.exception.GlobalExceptionHandler.*(..))")
    public Object capture(ProceedingJoinPoint pjp) throws Throwable {
        Object out = pjp.proceed();
        try {
            Throwable error = null;
            HttpServletRequest req = null;
            for (Object arg : pjp.getArgs()) {
                if (error == null && arg instanceof Throwable t) error = t;
                if (arg instanceof HttpServletRequest r) req = r;
            }
            if (req == null) {
                var attrs = RequestContextHolder.getRequestAttributes();
                if (attrs instanceof ServletRequestAttributes sra) req = sra.getRequest();
            }
            if (error != null && req != null) registry.record(req, error);
        } catch (Exception ignored) {
            // 采集失败不影响原异常响应
        }
        return out;
    }
}
