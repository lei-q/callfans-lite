package cn.callfans.framework.job;

import cn.callfans.commons.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 给 {@link CallfansJobService} 提供调用调度中心用的 cookie。
 * 配置了 callfans.job.admin.user / password 时自动登录并缓存（失效后重新登录）；否则沿用写死的 callfans.job.cookie。
 */
@Component
public class XxlCookieProvider {
    @Value("${callfans.job.admin.addresses:}")
    private String addresses;
    @Value("${callfans.job.admin.user:}")
    private String user;
    @Value("${callfans.job.admin.password:}")
    private String password;
    @Value("${callfans.job.cookie:}")
    private String staticCookie;

    private volatile String cached;

    public boolean autoLogin() { return !user.isEmpty() && !password.isEmpty() && !addresses.isEmpty(); }

    public synchronized String cookie() {
        if (!autoLogin()) return staticCookie;
        if (cached == null) cached = doLogin();
        return cached;
    }

    /** cookie 过期（302 / 401 / 登录页）后调用，下次取值会重新登录。 */
    public synchronized void invalidate() { cached = null; }

    private String doLogin() {
        try {
            return XxlLogin.login(addresses, user, password, Duration.ofSeconds(10));
        } catch (XxlLogin.LoginException e) {
            throw new BusinessException("XXL-JOB " + e.getMessage());
        }
    }

    // 测试用
    void configure(String addresses, String user, String password, String staticCookie) {
        this.addresses = addresses; this.user = user; this.password = password; this.staticCookie = staticCookie;
    }
}
