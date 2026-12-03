package cn.callfans.commons.constants;

import lombok.Data;

/**
 * @描述：全局错误码，占用 [0, 999], 参见 {@link GlobalErrorCodeConstants}
 *  * 业务异常错误码，占用 [1 000 000 000, +∞)，参见 {@link ServiceErrorCodeRange}
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月25日 11:22
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ErrorCode {

    /**
     * 错误码
     */
    private final Integer code;
    /**
     * 错误提示
     */
    private final String msg;

    public ErrorCode(Integer code, String message) {
        this.code = code;
        this.msg = message;
    }
}
