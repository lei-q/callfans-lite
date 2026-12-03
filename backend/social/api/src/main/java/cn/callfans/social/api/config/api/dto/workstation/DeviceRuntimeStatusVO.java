package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.social.api.config.api.enums.workstation.RuntimeStatusEnum;
import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 设备运行时状态(矩阵总览设备卡 · 右上角运行状态)。
 * <p>挂在 {@link DeviceVO#runtime} 上,替代/叠加老 {@code effectiveStatus:DeviceStateEnum}。
 *
 * @author lja
 * @since 2026-09-07
 */
@Data
@Accessors(chain = true)
public class DeviceRuntimeStatusVO {

    /**
     * 运行时状态枚举名(业务用)。
     * <p>值为 {@link RuntimeStatusEnum} 之一;STARTING 本轮不查,可能为 null。
     */
    private RuntimeStatusEnum runtime;

    /**
     * 最近一次心跳/状态原因 i18n key(供 UI 悬停展示时翻译)。
     * <p>由 {@link cn.callfans.social.api.config.server.service.impl.workstation.MatrixQueryServiceImpl#resolveRuntime}
     * 根据判定结果装填,值为 {@code runtime.status.reason.{runtime}.{子原因}} 形式的 key;
     * 服务端翻译后写入 {@link #reasonText},避免中文/英文硬编码。
     */
    private String lastStatusReasonKey;

    /**
     * i18n 翻译后的原因文案(展示用)。
     * <p>由 Service 翻译后写入。前端可直接渲染。
     */
    private String reasonText;

    /**
     * i18n 翻译后的文案(展示用)。
     * <p>由 Service 在装填时调用 {@code I18nUtils.getMessage(runtime.getContent())} 写入,
     * 前端可直接渲染。
     */
    private String runtimeText;
}