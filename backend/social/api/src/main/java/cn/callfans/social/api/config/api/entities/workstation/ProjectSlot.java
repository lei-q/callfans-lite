package cn.callfans.social.api.config.api.entities.workstation;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.experimental.Accessors;

/**
 * 矩阵总览 · 项目-槽位绑定。
 * 对应表 {@code social_workstation_project_slot}。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Accessors(chain = true)
@TableName("social_workstation_project_slot")
public class ProjectSlot extends BaseProfile {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    private Long projectId;
    private Long nodeId;

    /** 槽位序号(1-image_num),对应表列 slot_index */
    @TableField("slot_index")
    private Integer slotNumber;

    private Long deviceId;
}