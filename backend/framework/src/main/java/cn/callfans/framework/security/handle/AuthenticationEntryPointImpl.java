package cn.callfans.framework.security.handle;

import cn.callfans.commons.constants.ServiceStatus;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.ServletUtils;
import cn.callfans.commons.utils.StringUtils;
import com.alibaba.fastjson2.JSON;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Serializable;

/**
 * 认证失败处理类 返回未授权
 * 
 * @author leiqiang
 */
@Component
public class AuthenticationEntryPointImpl implements AuthenticationEntryPoint, Serializable
{
    private static final long serialVersionUID = -8970718410437077606L;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException
    {
        String code = ServiceStatus.UNAUTHORIZED;
        // 获取 Token 验证失败的具体原因
        String tokenReason = (String) request.getAttribute("token_invalid_reason");
        String msg;
        if (StringUtils.isNotEmpty(tokenReason)) {
            msg = tokenReason;
        } else {
            msg = StringUtils.format("请求访问：{}，认证失败，无法访问系统资源", request.getRequestURI());
        }
        ServletUtils.renderString(response, JSON.toJSONString(AjaxResult.error_unauthorized(code, msg)));
    }
}
