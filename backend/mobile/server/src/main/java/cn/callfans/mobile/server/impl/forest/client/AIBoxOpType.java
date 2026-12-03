package cn.callfans.mobile.server.impl.forest.client;

/**
 * AIBOX 盒子容器操作类型。
 * <p>
 * 常量名遵循 Java 枚举全大写规范；盒子接口实际收的 {@code opType} 是小写字符串，
 * 由 {@link #getCode()} 映射，并由 {@code AIBOXOperation#getOpType()} 以 String 形式对外序列化，
 * 因此常量改名不会改变请求报文（仍是 {@code "opType":"reset"}）。
 *
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月09日 16:30
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum AIBoxOpType {

    RESET("reset"),
    START("start"),
    STOP("stop"),
    RESTART("restart"),
    CREATE("create"),
    REMOVE("remove"),
    RENAME("rename"),
    BACKUP("backup"),
    RESTORE("restore"),
    INFO("info"),
    ;

    /**
     * 盒子接口协议值（小写）
     */
    private final String code;

    AIBoxOpType(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
