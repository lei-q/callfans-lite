package cn.callfans.framework.runtime;

/** 配置不合法或操作不被允许；消息可直接展示给用户（不含凭据）。 */
public class RuntimeConfigException extends RuntimeException {
    public RuntimeConfigException(String message) { super(message); }
}
