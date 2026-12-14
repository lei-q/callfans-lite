package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import lombok.Getter;

/**
 * 云机已有未结束的 ADB 会话（平台原因码 409504001）。
 * <p>
 * 平台对同一台云机同时只允许一条 ADB 会话：已经有一条没结束时，新的创建任务会被直接拒绝。
 * 拒绝响应里会带上那条已有会话的编号，调用方应该据此接管（重签能签出来的话）或者先关掉它，
 * 而不是直接把这一轮判死 —— 否则每个保活周期都会卡在同一条会话上：
 * 旧的关不掉、新的建不了，隧道永远起不来。
 *
 * @author everyBody
 */
@Getter
public class CloudAdbSessionConflictException extends BusinessException {

    /**
     * 平台指出的、这台云机上已存在的 ADB 会话编号；平台没带回来时为 null
     */
    private final String sessionId;

    public CloudAdbSessionConflictException(String message, String sessionId) {
        super(message);
        this.sessionId = sessionId;
    }
}