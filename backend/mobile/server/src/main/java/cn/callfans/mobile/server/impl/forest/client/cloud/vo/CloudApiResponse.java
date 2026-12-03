package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.Data;

/**
 * 云开放平台统一响应封装。
 * <p>
 * 成功时 {@code message} 固定为 {@code success}，{@code data} 为业务数据；
 * 失败时 {@code data} 固定为 {@code null}，{@code code} 为九位业务返回码。
 *
 * @param <T> 业务数据类型
 * @author everyBody
 */
@Data
public class CloudApiResponse<T> {

    /**
     * 平台返回码（成功为九位成功码，失败为九位错误码）
     */
    private Integer code;

    /**
     * 提示信息，成功固定为 success
     */
    private String message;

    /**
     * 业务数据，失败时为 null
     */
    private T data;

    /**
     * 请求追踪编号，便于排查问题
     */
    private String traceId;
}
