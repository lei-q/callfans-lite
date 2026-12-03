package cn.callfans.ingest.server.advice;

import cn.callfans.ingest.api.dto.resp.RxResponse;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.config.IngestProperties;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import jakarta.validation.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

/**
 * 接收方 REST 控制器统一异常处理
 * 所有异常按 ErrorCode 转换，保持 /v1/** 响应格式一致。
 */
@Slf4j
@RestControllerAdvice(basePackages = {"cn.callfans.ingest.server.controller"})
@RequiredArgsConstructor
public class IngestExceptionHandler {

    private final IngestProperties properties;

    /**
     * 业务层 RuntimeException — 直接携带 ErrorCode.code
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<RxResponse<Void>> handleBusiness(RuntimeException ex) {
        String msg = ex.getMessage();
        ErrorCode ec = mapCodeFromMessage(msg);
        log.warn("[IngestExceptionHandler] 业务异常: {} - {}", ec.getCode(), msg);
        return buildResponse(ec);
    }

    /**
     * 参数校验失败（@Valid + @RequestBody）
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<RxResponse<Void>> handleValid(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .reduce((a, b) -> a + "; " + b).orElse("validation failed");
        log.warn("[IngestExceptionHandler] 参数校验失败: {}", detail);
        return buildResponse(ErrorCode.INVALID_PAYLOAD, detail);
    }

    /**
     * 参数校验失败（@Validated + 路径/查询参数）
     */
    @ExceptionHandler({BindException.class, ConstraintViolationException.class})
    public ResponseEntity<RxResponse<Void>> handleBind(Exception ex) {
        log.warn("[IngestExceptionHandler] 参数绑定失败: {}", ex.getMessage());
        return buildResponse(ErrorCode.INVALID_PAYLOAD);
    }

    /**
     * JSON 解析失败 / 格式错误
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<RxResponse<Void>> handleJson(HttpMessageNotReadableException ex) {
        log.warn("[IngestExceptionHandler] 请求体不可读: {}", ex.getMessage());
        return buildResponse(ErrorCode.INVALID_PAYLOAD);
    }

    @ExceptionHandler(MismatchedInputException.class)
    public ResponseEntity<RxResponse<Void>> handleMismatched(MismatchedInputException ex) {
        log.warn("[IngestExceptionHandler] 字段类型不匹配: {}", ex.getMessage());
        return buildResponse(ErrorCode.INVALID_PAYLOAD);
    }

    /**
     * 请求体过大（Filter 层也会拦，这里是 Tomcat/Multipart 层兜底）
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<RxResponse<Void>> handleMaxSize(MaxUploadSizeExceededException ex) {
        log.warn("[IngestExceptionHandler] 请求体超限: {}", ex.getMessage());
        return buildResponse(ErrorCode.BATCH_TOO_LARGE);
    }

    /**
     * 404 / 通用 status exception
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<RxResponse<Void>> handleStatus(ResponseStatusException ex) {
        int status = ex.getStatusCode().value();
        String reason = ex.getReason();
        log.warn("[IngestExceptionHandler] status={}: {}", status, reason);
        if (status == HttpStatus.NOT_FOUND.value()) {
            return buildResponse(ErrorCode.NOT_FOUND);
        }
        if (status == HttpStatus.BAD_REQUEST.value()) {
            return buildResponse(ErrorCode.INVALID_PAYLOAD, reason);
        }
        // 其他情况按 INTERNAL_ERROR
        return buildResponse(ErrorCode.INTERNAL_ERROR, reason);
    }

    /**
     * 兜底：未知异常
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<RxResponse<Void>> handleUnknown(Exception ex) {
        log.error("[IngestExceptionHandler] 未知异常", ex);
        return buildResponse(ErrorCode.INTERNAL_ERROR);
    }

    // ========== 辅助 ==========

    private ResponseEntity<RxResponse<Void>> buildResponse(ErrorCode ec) {
        return buildResponse(ec, ec.getMessage());
    }

    private ResponseEntity<RxResponse<Void>> buildResponse(ErrorCode ec, String message) {
        RxResponse<Void> resp = new RxResponse<>();
        resp.setHttpStatus(ec.getHttpStatus());
        resp.setCode(ec.getCode());
        resp.setMessage(message);
        HttpStatus status = HttpStatus.valueOf(ec.getHttpStatus());
        return ResponseEntity.status(status).body(resp);
    }

    /** 从 RuntimeException message 里提取 ErrorCode.code，找不到时默认 INTERNAL_ERROR */
    private ErrorCode mapCodeFromMessage(String msg) {
        if (msg == null) return ErrorCode.INTERNAL_ERROR;
        for (ErrorCode ec : ErrorCode.values()) {
            if (ec.getCode().equals(msg)) return ec;
        }
        return ErrorCode.INTERNAL_ERROR;
    }
}
