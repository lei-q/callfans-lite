package cn.callfans.social.api.config.api.req;

import lombok.Data;

import java.util.List;

/**
 * 项目矩阵总览 · 按设备集合解绑请求体。
 * <p>POST body 入参,所有字段集中在 DTO 中(不再走路径参数):
 * <ul>
 *   <li>{@link #projectId} — 项目 ID(social_workstation_project.id),字符串防 JS 丢精度;<b>必填</b></li>
 *   <li>{@link #deviceIds} — 待解绑的设备 ID 集合(mobile_device.id),字符串防 JS 丢精度。
 *       <br>语义:
 *       <ul>
 *         <li>{@code null} / 不传 — 视为"不动现有绑定",接口直接返回当前 slotCount(等同 no-op)</li>
 *         <li>{@code []} 空集合 — 视为"解绑该项目下所有设备"(显式清空)</li>
 *         <li>{@code [ids]} — 仅解绑这些设备中"当前该项目下已绑定"的那部分;
 *             没在该项目下绑定的设备静默跳过,不报错</li>
 *       </ul>
 *   </li>
 * </ul>
 *
 * @author lja
 * @since 2026-09-15
 */
@Data
public class UnbindDevicesDTO {

    /**
     * 项目 ID(social_workstation_project.id),字符串防 JS 丢精度。<b>必填</b>。
     */
    private String projectId;

    /**
     * 设备 ID 集合(mobile_device.id),字符串防 JS 丢精度。
     * <p>不传 / null = no-op;[] = 解绑全部;[ids] = 解绑子集,未命中跳过。
     */
    private List<String> deviceIds;
}
