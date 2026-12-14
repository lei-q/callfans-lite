package cn.callfans.framework.web.exception;

import cn.callfans.commons.enums.BusinessCode;
import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.StrUtil;
import com.dtflys.forest.exceptions.ForestVariableUndefinedException;
import jakarta.servlet.http.HttpServletRequest;

import cn.callfans.commons.constants.ServiceStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.AuthorizationServiceException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.exception.DemoModeException;
import cn.callfans.commons.exception.ServiceException;
import cn.callfans.commons.utils.DeviceMessageUtils;
import cn.callfans.commons.utils.StringUtils;

import java.sql.SQLIntegrityConstraintViolationException;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * 全局异常处理器
 * 
 * @author leiqiang
 */
@RestControllerAdvice
public class GlobalExceptionHandler
{
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    @Value("${spring.servlet.multipart.max-file-size}")
    private String multipartLimit;

    /**
     * 单个 multipart 分段（part）的请求头长度上限，与文件体积无关
     */
    @Value("${server.tomcat.max-part-header-size:512B}")
    private String multipartPartHeaderLimit;

    @Autowired
    private MessageSource messageSource;

    /**
     * 权限校验异常
     */
    @ExceptionHandler(AccessDeniedException.class)
    public AjaxResult handleAccessDeniedException(AccessDeniedException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求地址'{}',权限校验失败'{}'", requestURI, e.getMessage());
        return AjaxResult.error(ServiceStatus.FORBIDDEN, "没有权限，请联系管理员授权");
    }

    /**
     * 业务异常
     */
    @ExceptionHandler(ServiceException.class)
    public AjaxResult handleServiceException(ServiceException e, HttpServletRequest request)
    {
        log.error(e.getMessage(), e);
        String code = e.getCode();
        String message = DeviceMessageUtils.sanitize(e.getMessage());
        return StringUtils.isNotNull(code) ? AjaxResult.error(code, message) : AjaxResult.error(message);
    }

    /**
     * 请求路径中缺少必需的路径变量
     */
    @ExceptionHandler(MissingPathVariableException.class)
    public AjaxResult handleMissingPathVariableException(MissingPathVariableException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求路径中缺少必需的路径变量'{}',发生系统异常.", requestURI, e);
        return AjaxResult.error(String.format("请求路径中缺少必需的路径变量[%s]", e.getVariableName()));
    }

    /**
     * 请求参数类型不匹配
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public AjaxResult handleMethodArgumentTypeMismatchException(MethodArgumentTypeMismatchException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求参数类型不匹配'{}',发生系统异常.", requestURI, e);
        return AjaxResult.error(String.format("请求参数类型不匹配，参数[%s]要求类型为：'%s'，但输入值为：'%s'", e.getName(), e.getRequiredType().getName(), e.getValue()));
    }

    /**
     * 拦截未知的运行时异常
     */
    @ExceptionHandler(RuntimeException.class)
    public AjaxResult handleRuntimeException(RuntimeException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求地址'{}',发生未知异常.", requestURI, e);
        return AjaxResult.error(DeviceMessageUtils.sanitize(e.getMessage()));
    }

    /**
     * 自定义验证异常
     */
    @ExceptionHandler(BindException.class)
    public AjaxResult handleBindException(BindException e)
    {
        log.error(e.getMessage(), e);
        String message = e.getAllErrors().get(0).getDefaultMessage();
        return AjaxResult.error(message);
    }

    /**
     * 自定义验证异常
     */
    /*@ExceptionHandler(MethodArgumentNotValidException.class)
    public Object handleMethodArgumentNotValidException(MethodArgumentNotValidException e)
    {
        log.error(e.getMessage(), e);
        String message = e.getBindingResult().getFieldError().getDefaultMessage();
        return AjaxResult.error(message);
    }*/

    /**
     * 演示模式异常
     */
    @ExceptionHandler(DemoModeException.class)
    public AjaxResult handleDemoModeException(DemoModeException e)
    {
        return AjaxResult.error("演示模式，不允许操作");
    }


    /**
     * 授权异常
     * @param authorizationServiceException 授权异常
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = AuthorizationServiceException.class)
    public AjaxResult error(AuthorizationServiceException authorizationServiceException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("auth.exception", null, "Authorization Exception", locale);
        log.error(logMessage, authorizationServiceException);
        String errorMessage = messageSource.getMessage("error.no.authentication",
                null,
                "No authentication",
                locale);
        return AjaxResult.error(BusinessCode.NO_AUTHENTICATION, errorMessage);
    }

    /**
     * 数据库异常
     * @param sqlIntegrityConstraintViolationException 数据库异常
     * @return  AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = SQLIntegrityConstraintViolationException.class)
    public AjaxResult error(SQLIntegrityConstraintViolationException sqlIntegrityConstraintViolationException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("database.exception", null, "Database Exception", locale);
        log.error(logMessage, sqlIntegrityConstraintViolationException);
        return BusinessCode.UNKNOWN_ERROR.build();
    }

    /**
     * 数据库异常
     * @param dataIntegrityViolationException 数据库异常
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = DataIntegrityViolationException.class)
    public AjaxResult error(DataIntegrityViolationException dataIntegrityViolationException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("database.exception", null, "Database Exception", locale);
        log.error(logMessage, dataIntegrityViolationException);

        if (StrUtil.contains(dataIntegrityViolationException.getMessage(), "Data too long for column")) {
            String columnName = StrUtil.subBetween(dataIntegrityViolationException.getMessage(), "'", "'");
            String errorMessage = messageSource.getMessage("data.too.long",
                    new Object[]{columnName},
                    StrUtil.format("Parameter '{}' exceeds maximum length", columnName),
                    locale);
            return AjaxResult.error(errorMessage);
        }

        return BusinessCode.UNKNOWN_ERROR.build();
    }

    /**
     * 唯一键冲突
     * @param duplicateKeyException 唯一键冲突
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = DuplicateKeyException.class)
    public AjaxResult error(DuplicateKeyException duplicateKeyException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("duplicate.key", null, "Duplicate Key", locale);
        log.error(logMessage, duplicateKeyException);

        if (duplicateKeyException.getMessage().contains("account_post_task.uk_job_name")) {
            String jobName = StrUtil.subBetween(duplicateKeyException.getMessage(), "'", "'");
            String errorMessage = messageSource.getMessage("duplicate.job.name",
                    new Object[]{jobName},
                    StrUtil.format("Task name cannot be duplicated: {}", jobName),
                    locale);
            return AjaxResult.error(BusinessCode.PARAM_ERROR, errorMessage);
        }
        return BusinessCode.UNKNOWN_ERROR.build();
    }

    /**
     * 空指针异常
     * @param nullPointerException 空指针异常
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = NullPointerException.class)
    public AjaxResult error(NullPointerException nullPointerException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("null.pointer.exception", null, "Null Pointer Exception", locale);
        log.error(logMessage, nullPointerException);
        return BusinessCode.UNKNOWN_ERROR.build();
    }

    /**
     * 时间转换异常
     * @param dateTimeParseException 时间转换异常
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = DateTimeParseException.class)
    public AjaxResult error(DateTimeParseException dateTimeParseException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("datetime.parse.exception", null, "Date Time Parse Exception", locale);
        log.error(logMessage, dateTimeParseException);
        String errorMessage = messageSource.getMessage("datetime.parse.error",
                null,
                "Date format error",
                locale);
        return AjaxResult.error(BusinessCode.PARAM_ERROR, errorMessage);
    }

    /**
     * 请求参数转换异常
     * @param httpMessageNotReadableException 请求参数转换异常
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = HttpMessageNotReadableException.class)
    public AjaxResult error(HttpMessageNotReadableException httpMessageNotReadableException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("param.conversion.exception", null, "Parameter Conversion Exception", locale);
        log.error(logMessage, httpMessageNotReadableException);

        String errorMessage = httpMessageNotReadableException.getMessage();
        if (StrUtil.contains(errorMessage, "Enum")) {
            String paramName = StrUtil.subBetween(httpMessageNotReadableException.getCause().getMessage(), "[\"", "\"]");
            String enumErrorDetail = StrUtil.subAfter(errorMessage, "not one of the values accepted for Enum class: ", true);
            String formattedMessage = messageSource.getMessage("enum.param.error",
                    new Object[]{paramName, enumErrorDetail},
                    StrUtil.format("[{}] Please enter correct parameter {}", paramName, enumErrorDetail),
                    locale);
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, formattedMessage);
        }
        return BusinessCode.PARAM_MESSAGE_ERROR.build();
    }

    /**
     * 请求方法不支持
     * @param httpRequestMethodNotSupportedException 请求方法不支持
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = HttpRequestMethodNotSupportedException.class)
    public AjaxResult error(HttpRequestMethodNotSupportedException httpRequestMethodNotSupportedException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("http.method.exception", null, "HTTP Method Exception", locale);
        log.error(logMessage, httpRequestMethodNotSupportedException);
        String errorMessage = messageSource.getMessage("method.not.supported",
                null,
                "Method not supported",
                locale);
        return AjaxResult.error(BusinessCode.PARAM_METHOD_ERROR, errorMessage);
    }

    /**
     * Forest变量未定义
     * @param forestVariableUndefinedException Forest变量未定义
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = ForestVariableUndefinedException.class)
    public AjaxResult error(ForestVariableUndefinedException forestVariableUndefinedException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("internal.service.exception", null, "Internal Service Exception", locale);
        log.error(logMessage, forestVariableUndefinedException);
        String errorMessage = messageSource.getMessage("interior.service.error",
                null,
                "Internal service error",
                locale);
        return AjaxResult.error(BusinessCode.INTERIOR_SERVICE_ERROR, errorMessage);
    }

    /**
     * 参数校验失败
     * @param methodArgumentNotValidException 参数校验失败
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = MethodArgumentNotValidException.class)
    public AjaxResult error(MethodArgumentNotValidException methodArgumentNotValidException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("internal.service.exception", null, "Internal Service Exception", locale);
        log.error(logMessage, methodArgumentNotValidException);

        String firstErrorMessage = methodArgumentNotValidException.getBindingResult()
                .getAllErrors()
                .get(0)
                .getDefaultMessage();
        return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, firstErrorMessage);
    }

    /**
     * 文件上传大小超出限制
     * @param maxUploadSizeExceededException 文件上传大小超出限制
     * @param request 当前请求
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public AjaxResult error(org.springframework.web.multipart.MaxUploadSizeExceededException maxUploadSizeExceededException,
                            HttpServletRequest request) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("internal.service.exception", null, "Internal Service Exception", locale);
        log.error(logMessage, maxUploadSizeExceededException);

        // Tomcat 会把「分段请求头超限」和「文件体积超限」统一包装成 MaxUploadSizeExceededException，
        // 这里按根因区分，否则请求头的问题会被误报成「文件过大」
        String rootMessage = rootCauseMessage(maxUploadSizeExceededException);
        if (rootMessage != null && rootMessage.contains("Header section has more than")) {
            log.error("multipart part header exceeds limit, uri={}, contentType={}, contentLength={}, partHeaderLimit={}",
                    request.getRequestURI(), request.getContentType(), request.getContentLength(), multipartPartHeaderLimit);
            String errorMessage = messageSource.getMessage("file.part.header.exceeded",
                    new Object[]{multipartPartHeaderLimit},
                    StrUtil.format("Upload request header exceeds maximum size limit, please do not exceed {} per part",
                            multipartPartHeaderLimit),
                    locale);
            return AjaxResult.error(BusinessCode.BUSINESS_ERROR, errorMessage);
        }

        String errorMessage = messageSource.getMessage("file.size.exceeded",
                new Object[]{multipartLimit},
                StrUtil.format("File exceeds maximum size limit, single file should not exceed {}", multipartLimit),
                locale);
        return AjaxResult.error(BusinessCode.BUSINESS_ERROR, errorMessage);
    }

    /**
     * multipart 请求解析失败（最常见原因：Content-Type 声明了 multipart/form-data 但没有 boundary）
     *
     * @param multipartException multipart 解析异常
     * @param request            当前请求
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = org.springframework.web.multipart.MultipartException.class)
    public AjaxResult error(org.springframework.web.multipart.MultipartException multipartException,
                            HttpServletRequest request) {
        String rootMessage = rootCauseMessage(multipartException);
        log.error("multipart 请求解析失败, uri={}, contentType={}, contentLength={}, cause={}",
                request.getRequestURI(), request.getContentType(), request.getContentLength(), rootMessage);
        if (rootMessage != null && rootMessage.contains("no multipart boundary")) {
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR,
                    "请求格式错误：multipart 请求缺少 boundary，请使用 form-data 上传文件，不要手工设置 Content-Type");
        }
        Locale locale = LocaleContextHolder.getLocale();
        return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR,
                messageSource.getMessage("file.upload.parse.failed", null,
                        "文件上传请求解析失败，请检查上传格式", locale));
    }

    /**
     * 取异常链最底层的描述
     * @param throwable 异常
     * @return 最底层异常信息，没有则返回 null
     */
    private String rootCauseMessage(Throwable throwable) {
        String message = null;
        Throwable current = throwable;
        for (int depth = 0; current != null && depth < 20; depth++) {
            if (current.getMessage() != null) {
                message = current.getMessage();
            }
            current = current.getCause();
        }
        return message;
    }

    /**
     * 业务异常
     * @param businessException 业务异常
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = BusinessException.class)
    public AjaxResult error(BusinessException businessException) {
        Locale locale = LocaleContextHolder.getLocale();
        String logMessage = messageSource.getMessage("internal.service.exception", null, "Internal Service Exception", locale);
        log.error(logMessage, businessException);

        String errorMessage = messageSource.getMessage("business.exception",
                new Object[]{businessException.getMessage()},
                businessException.getMessage(),
                locale);
        return AjaxResult.error(BusinessCode.BUSINESS_ERROR, DeviceMessageUtils.sanitize(errorMessage));
    }

//    /**
//     * 旧业务异常
//     * @param businessException 业务异常
//     * @return AjaxResult
//     */
//    @ResponseBody
//    @ExceptionHandler(value = BusinessException.class)
//    public AjaxResult error(BusinessException businessException) {
//        Locale locale = LocaleContextHolder.getLocale();
//        String logMessage = messageSource.getMessage("internal.service.exception", null, "Internal Service Exception", locale);
//        log.error(logMessage, businessException);
//
//        String errorMessage = messageSource.getMessage("business.exception",
//                new Object[]{businessException.getMessage()},
//                businessException.getMessage(),
//                locale);
//        return AjaxResult.error(BusinessCode.BUSINESS_ERROR, errorMessage);
//    }

    /**
     * 默认异常处理
     * @param exception 默认异常
     * @return AjaxResult
     */
    @ResponseBody
    @ExceptionHandler(value = Exception.class)
    public AjaxResult error(Exception exception) {
        Locale locale = LocaleContextHolder.getLocale();
        if (exception instanceof AccessDeniedException) {
            String logMessage = messageSource.getMessage("error.no.authentication",
                    null,
                    BusinessCode.NO_AUTHENTICATION.getContent(),
                    locale);
            log.error(logMessage, exception);
            throw (AccessDeniedException) exception;
        }
        String logMessage = messageSource.getMessage("unknown.exception", null, "Unknown Exception", locale);
        log.error(logMessage, exception);
        return BusinessCode.UNKNOWN_ERROR.build();
    }
}
