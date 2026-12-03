package cn.callfans.ingest.api.dto.resp;

import cn.callfans.ingest.api.enums.ErrorCode;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * APP 通知采集 - 接收方统一响应包装
 * 所有 /v1/** 端点均使用此包装类返回（除非 404 或框架层错误）。
 *
 * <p>成功：httpStatus=2xx，code="OK"，data=业务数据
 * <br>失败：httpStatus=4xx/5xx，code=ErrorCode.code，message=ErrorCode.message 或覆盖</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RxResponse<T> {

    private int httpStatus;
    private String code;
    private String message;
    private T data;
    /** 逐条拒绝列表（仅上送端点可能返回） */
    private List<RejectedItem> rejected;

    // ========== 静态工厂 ==========

    public static <T> RxResponse<T> ok(T data) {
        RxResponse<T> resp = new RxResponse<>();
        resp.httpStatus = 200;
        resp.code = "OK";
        resp.data = data;
        return resp;
    }

    public static <T> RxResponse<T> ok(T data, int httpStatus) {
        RxResponse<T> resp = new RxResponse<>();
        resp.httpStatus = httpStatus;
        resp.code = "OK";
        resp.data = data;
        return resp;
    }

    public static <T> RxResponse<T> error(ErrorCode ec) {
        RxResponse<T> resp = new RxResponse<>();
        resp.httpStatus = ec.getHttpStatus();
        resp.code = ec.getCode();
        resp.message = ec.getMessage();
        return resp;
    }

    public static <T> RxResponse<T> error(ErrorCode ec, String message) {
        RxResponse<T> resp = new RxResponse<>();
        resp.httpStatus = ec.getHttpStatus();
        resp.code = ec.getCode();
        resp.message = message;
        return resp;
    }

    public static <T> RxResponse<T> error(ErrorCode ec, List<RejectedItem> rejected) {
        RxResponse<T> resp = new RxResponse<>();
        resp.httpStatus = ec.getHttpStatus();
        resp.code = ec.getCode();
        resp.message = ec.getMessage();
        resp.rejected = rejected;
        return resp;
    }
}
