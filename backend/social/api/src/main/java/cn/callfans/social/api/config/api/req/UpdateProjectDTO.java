package cn.callfans.social.api.config.api.req;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 更新项目参数(部分更新)。
 * <p>所有字段 nullable:仅非空字段才会被更新;为 null 表示"不动该字段"。
 * 允许只改名称 / 只改其中一项 / 全改等任意组合。
 *
 * <p>字段语义:
 * <ul>
 *   <li>id — 必填,被改动的项目主键(social_workstation_project.id),字符串防 JS 丢精度</li>
 *   <li>projectName — null/空 = 不改;非空 = trim 后覆盖</li>
 *   <li>deviceIds — null = 不改绑定;[] = 清空所有绑定;[ids] = <b>增量</b>绑定,
 *         仅插入该项目下当前未绑定的设备;已绑定的设备(命中 project_id+device_id)直接跳过,
 *         不删 slot、不动 slot_number,前端可放心重复下发相同清单</li>
 *   <li>appId — null = 不改;非空 = 覆盖</li>
 *   <li>parentId — null = 不改归属;非空 = 修改父项目(必须 Level 1,且不能形成 3 层)</li>
 * </ul>
 * <p>绑定关系统一走 deviceIds(精确到设备),不再使用 chipIds 节点范围绑定。
 * <p>注:slotRange / deviceStatus 不再支持编辑(建组时定一次)。
 *
 * @author l l
 * @since 2026-09-02
 */
@Data
@Accessors(chain = true)
public class UpdateProjectDTO {

    /** 项目主键,必填(social_workstation_project.id),字符串防 JS 丢精度 */
    private String id;

    /** 项目名称,选填;非空时 trim 后覆盖 */
    private String projectName;

    /** 社媒平台 ID(单选),选填 */
    private String appId;

    /**
     * 设备 ID(mobile_device.id)列表,选填,字符串防 JS 丢精度。
     * <p>编辑时前端直接选设备用此字段:null = 不改绑定;[] = 清空所有绑定;
     * [ids] = <b>增量绑定</b>:仅插入该项目下当前未绑定的设备;已绑定的设备
     * (按 project_id+device_id 命中)直接跳过,不删 slot、不动 slot_number。
     * 新增设备的 slot_number 按所在节点当前 max+1 递增。
     */
    private List<String> deviceIds;

    /**
     * 父项目 ID(选填)。
     * <p>语义:
     * <ul>
     *   <li>null — 不改归属(保留现有 parentId)</li>
     *   <li>非 null — 修改归属为目标父项目(必须 Level 1 顶级项目)</li>
     * </ul>
     */
    private String parentId;
}