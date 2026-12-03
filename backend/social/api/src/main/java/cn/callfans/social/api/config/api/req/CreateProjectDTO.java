package cn.callfans.social.api.config.api.req;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 新建项目参数。
 * <p>
 * 对应 UI "项目编组" 表单:
 * <pre>
 *   项目名称   [projectName]
 *   父项目 ID  [parentId]    ← 选填,null = 创建顶级项目,非 null = 创建子项目(parent 必须 Level 1)
 *   设备 ID    [deviceIds]    ← 必填,直接绑定到设备的设备级绑定(mobile_device.id 列表)
 *   社媒平台   [appId]        ← 选填,来自 social_application_management.id,单选
 * </pre>
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class CreateProjectDTO {

    /** 项目名称,必填 */
    private String projectName;

    /**
     * 设备 ID(mobile_device.id)列表,必填,字符串防 JS 丢精度。
     * <p>按 mobile_device.node_id 分组生成 slot_index;
     * 设备必须存在且未被软删(deleted=0)。
     */
    private List<String> deviceIds;

    /** 社媒平台 ID(选填,来自 social_application_management.id),单选 */
    private String appId;

    /**
     * 父项目 ID(选填);null = 创建顶级项目(默认),非 null = 创建二级子项目。
     * <p>约束:parent 必须是 Level 1 顶级项目(parent_id IS NULL),
     * 系统最多支持 2 层(parent 不允许再有自己的子项目)。
     */
    private String parentId;

}