package cn.callfans.framework.job;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.framework.job.req.JobInfo;
import com.alibaba.fastjson2.JSON;
import com.dtflys.forest.http.ForestResponse;
import com.xxl.job.core.biz.model.ReturnT;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
public class CallfansJobService {

    private static final Logger logger = LoggerFactory.getLogger(CallfansJobService.class);

    /**
     * xxl-job-admin 2.4.0 服务端未注册 CharacterEncodingFilter，对 form-urlencoded body 中
     * 紧邻 UTF-8 多字节字段的 `%`（会被 Forest form encoder 编码为 %25）解析不稳，导致
     * {@code jobDesc} 等字段被绑定成空串、触发 "请输入任务描述" 校验。
     * <p>
     * 在客户端侧把白名单字符串字段里的半角 {@code %} 替换为视觉等价的全角 {@code ％}（U+FF05），
     * 既能避开 form-encoded 链路上 `%` 引发的所有子层问题，又不破坏运维/客户在
     * xxl-job-admin UI 上的可读性。
     */
    private static final String PERCENT_FULL_WIDTH = "％";

    private static final Set<String> FORM_TEXT_FIELDS = Set.of(
            "jobDesc", "glueRemark", "author", "alarmEmail",
            "executorParam", "executorHandler", "childJobId"
    );

    /** 取 cookie：配置了调度中心账号密码时自动登录，否则用 callfans.job.cookie。 */
    @Resource
    private XxlCookieProvider cookies;

    @Resource
    private JobClient jobClient;

    /** callfans.job.mode=local 时存在：任务改由本机调度，不再请求 XXL-JOB 调度中心。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.framework.job.local.LocalJobScheduler local;

    private static ReturnT<String> ok(Object content) {
        ReturnT<String> r = new ReturnT<>(ReturnT.SUCCESS_CODE, null);
        r.setContent(String.valueOf(content));
        return r;
    }

    private ReturnT<String> localCall(String action, java.util.function.Supplier<Object> call) {
        try {
            return ok(call.get());
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new BusinessException("本地定时任务 " + action + " 失败: " + e.getMessage());
        }
    }

    public ReturnT<String> add(JobInfo jobInfo) {
        if (local != null) return localCall("add", () -> local.add(jobInfo.getExecutorHandler(), jobInfo.getExecutorParam(), jobInfo.getScheduleConf(), jobInfo.getJobDesc()));
        ForestResponse response = withCookie(c -> jobClient.add(toFormData(jobInfo), c));
        return handleResponse(response, "add");
    }

    public ReturnT<String> update(JobInfo jobInfo){
        if (local != null) return localCall("update", () -> { local.update(jobInfo.getId(), jobInfo.getExecutorHandler(), jobInfo.getExecutorParam(), jobInfo.getScheduleConf(), jobInfo.getJobDesc()); return jobInfo.getId(); });
        ForestResponse response = withCookie(c -> jobClient.update(toFormData(jobInfo), c));
        return handleResponse(response, "update");
    }

    public ReturnT<String> start(int id){
        if (local != null) return localCall("start", () -> { local.start(id); return id; });
        ForestResponse response = withCookie(c -> jobClient.start(toIdFormData(id), c));
        return handleResponse(response, "start");
    }

    public ReturnT<String> remove(int id){
        if (local != null) return localCall("remove", () -> { local.remove(id); return id; });
        ForestResponse response = withCookie(c -> jobClient.remove(toIdFormData(id), c));
        return handleResponse(response, "remove");
    }

    public ReturnT<String> stop(int id) {
        if (local != null) return localCall("stop", () -> { local.stop(id); return id; });
        ForestResponse response = withCookie(c -> jobClient.stop(toIdFormData(id), c));
        return handleResponse(response, "stop");
    }

    /** 带 cookie 调用；cookie 失效（302 / 401 / 403 / 登录页）且配置了自动登录时，重新登录后重试一次。 */
    private ForestResponse withCookie(java.util.function.Function<String, ForestResponse> call) {
        ForestResponse r = call.apply(cookies.cookie());
        if (cookies.autoLogin() && unauthenticated(r)) {
            cookies.invalidate();
            r = call.apply(cookies.cookie());
        }
        return r;
    }

    static boolean unauthenticated(ForestResponse r) {
        if (r == null) return false;
        int s = r.getStatusCode();
        if (s == 302 || s == 401 || s == 403) return true;
        String c = r.getContent();
        return c != null && c.trim().startsWith("<!DOCTYPE html");
    }

    private Map<String, Object> toFormData(JobInfo jobInfo) {
        String json = JSON.toJSONString(jobInfo);
        Map<String, Object> map = JSON.parseObject(json, Map.class);
        map.values().removeIf(v -> v == null);
        // 替换白名单字符串字段里的半角 % 为全角 ％，规避 xxl-job-admin 2.4.0 form 绑定问题
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (FORM_TEXT_FIELDS.contains(entry.getKey())
                    && entry.getValue() instanceof String s
                    && s.indexOf('%') >= 0) {
                entry.setValue(s.replace("%", PERCENT_FULL_WIDTH));
            }
        }
        return map;
    }

    private Map<String, Object> toIdFormData(int id) {
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", id);
        return map;
    }

    private ReturnT<String> handleResponse(ForestResponse response, String action) {
        if (response == null) {
            throw new BusinessException("XXL-Job " + action + " 请求失败: 响应为空");
        }
        int statusCode = response.getStatusCode();
        if (statusCode == 302) {
            logger.error("XXL-Job {} 请求被重定向到登录页，cookie 已失效", action);
            throw new BusinessException("XXL-Job 登录凭证已失效，请联系管理员更新cookie");
        }
        String content = response.getContent();
        if (content != null && content.trim().startsWith("<!DOCTYPE html")) {
            logger.error("XXL-Job {} 请求返回登录页HTML，cookie 已失效，status={}", action, statusCode);
            throw new BusinessException("XXL-Job 登录凭证已失效，请联系管理员更新cookie");
        }
        if (!response.isSuccess()) {
            logger.error("XXL-Job {} 请求失败, status={}, response={}", action, statusCode, content);
            throw new BusinessException("XXL-Job " + action + " 请求失败, 状态码: " + statusCode);
        }
        if (content == null || content.isEmpty()) {
            throw new BusinessException("XXL-Job " + action + " 响应内容为空");
        }
        ReturnT<String> result;
        try {
            result = com.alibaba.fastjson2.JSON.parseObject(content, ReturnT.class);
        } catch (Exception e) {
            logger.error("XXL-Job {} 响应解析失败, response={}", action, content, e);
            throw new BusinessException("XXL-Job " + action + " 响应解析失败: " + e.getMessage());
        }
        if (result.getCode() != ReturnT.SUCCESS_CODE) {
            String msg = result.getMsg();
            logger.error("XXL-Job {} 返回错误, code={}, msg={}", action, result.getCode(), msg);
            throw new BusinessException("XXL-Job " + action + " 失败: " + (msg != null ? msg : "未知错误"));
        }
        return result;
    }
}
