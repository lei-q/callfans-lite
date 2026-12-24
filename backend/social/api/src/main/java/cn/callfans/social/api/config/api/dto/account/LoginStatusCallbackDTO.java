package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

import java.io.Serializable;

/**
 * RPA 登录作业状态回调请求。
 * <p>
 * RPA 平台无 token，登录作业结束后匿名回调平台回传终态；平台按 {@code rpaJobId}
 * 定位 {@code social_account.job_id} 对应的账号并落库登录状态。
 * <p>
 * 与 {@code RpaTaskCallbackReq} 同构（纯请求体，不继承 BaseDTO —— 回调请求没有实体映射语义）。
 *
 * @author lay
 */
@Data
public class LoginStatusCallbackDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * RPA 作业编号，对应 {@code social_account.job_id}
     */
    private String rpaJobId;

    /**
     * RPA 终态；取值同 {@code RunProcessVo.State}：
     * Successful / Failed / Canceled / Timeout（大小写不敏感）
     */
    private String state;

    /**
     * 失败原因；state 为失败类时建议传，超长会被截断到 DB 列宽
     */
    private String failReason;

    /**
     * 结束时间戳，秒或毫秒均可，内部归一到秒
     */
    private Long endTime;
}
