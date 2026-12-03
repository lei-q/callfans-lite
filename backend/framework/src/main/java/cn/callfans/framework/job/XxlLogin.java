package cn.callfans.framework.job;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/** 登录 XXL-JOB 调度中心取会话 cookie（XXL_JOB_LOGIN_IDENTITY）。不记录账号、密码、cookie。 */
public final class XxlLogin {
    public static final String COOKIE_NAME = "XXL_JOB_LOGIN_IDENTITY";

    private XxlLogin() {}

    /** 登录失败（账号密码错误、不可达、响应异常）；消息可展示给用户，不含凭据。 */
    public static class LoginException extends IOException {
        public final boolean authFailed;
        public LoginException(String m, boolean authFailed, Throwable cause) { super(m, cause); this.authFailed = authFailed; }
    }

    /** @return 形如 {@code XXL_JOB_LOGIN_IDENTITY=xxxx} 的 cookie 头值 */
    public static String login(String adminAddresses, String user, String password, Duration timeout) throws LoginException {
        String first = adminAddresses.split(",")[0].trim();
        String base = first.endsWith("/") ? first.substring(0, first.length() - 1) : first;
        try {
            HttpClient http = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
            String form = "userName=" + enc(user) + "&password=" + enc(password) + "&ifRemember=on";
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/login")).timeout(timeout)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form)).build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            String cookie = extractCookie(resp.headers().allValues("set-cookie"));
            String body = resp.body() == null ? "" : resp.body();
            boolean codeOk = body.replace(" ", "").contains("\"code\":200");
            if (resp.statusCode() == 200 && codeOk && cookie != null) return cookie;
            if (resp.statusCode() >= 500 || resp.statusCode() == 404) throw new LoginException("调度中心返回异常（HTTP " + resp.statusCode() + "），请确认地址包含正确的上下文路径", false, null);
            throw new LoginException("调度中心登录失败：账号或密码错误", true, null);
        } catch (LoginException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LoginException("登录被中断", false, e);
        } catch (java.net.http.HttpTimeoutException e) {
            throw new LoginException("连接调度中心超时", false, e);
        } catch (java.net.ConnectException e) {
            throw new LoginException("连接调度中心被拒绝或无法连接", false, e);
        } catch (IOException | IllegalArgumentException e) {
            throw new LoginException("无法连接调度中心", false, e);
        }
    }

    static String extractCookie(List<String> setCookies) {
        for (String c : setCookies) {
            if (c.startsWith(COOKIE_NAME + "=")) {
                int end = c.indexOf(';');
                String kv = end < 0 ? c : c.substring(0, end);
                if (kv.length() > COOKIE_NAME.length() + 1) return kv;
            }
        }
        return null;
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
}
