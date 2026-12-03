package cn.callfans.social.api.config.api.dto.suite;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.enums.SuiteTypeEnum;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * @描述：设备分组信息分页查询
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月12日 13:50
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class SuitePageDTO extends Page<MobileSuite> {

    /**
     * 分组名称
     */
    private String suiteName;
    /**
     * 设备地址
     */
    private String deviceIp;
    /**
     * 设备状态
     */
    private List<String> deviceStatuses = new ArrayList<>();
    /**
     * 分组编号
     */
    private String suiteId;
    /**
     * 设备序号
     */
    private String deviceIdx;
    /**
     * 节点地址
     */
    private String nodeIp;

    /**
     * 分组类型
     */
    private SuiteTypeEnum suiteType;

    /**
     * 是否忽略条数为0的记录 true: 忽略展示 false: 展示
     * 默认 展示
     */
    private Boolean ignoreZero = Boolean.FALSE;

    @Override
    public MobileSuite toEntity() {
        return super.convert2entity(this, MobileSuite.class);
    }
}
