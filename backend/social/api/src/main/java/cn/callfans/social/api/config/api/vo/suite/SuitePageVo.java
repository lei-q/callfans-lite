package cn.callfans.social.api.config.api.vo.suite;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.SuiteTypeEnum;
import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.util.Date;
import java.util.List;

/**
 * @描述：获取设备分组分页信息
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月12日 13:43
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class SuitePageVo extends BaseDTO<SuiteUpdDTO.SuiteMobile> {

    /**
     * 分组编号
     */
    private String id;
    /**
     * 分组序号
     */
    private String suiteIdx;
    /**
     * 分组名称
     */
    private String suiteName;
    /**
     * 分组描述
     */
    private String suiteDesc;
    /**
     * 设备数量
     */
    private Integer amount;
    /**
     * 代理数量
     */
    private long proxyAmount;
    /**
     * 分组类型（PRODUCT：产品分组/USER：用户分组）
     */
    private SuiteTypeEnum suiteType;
    /**
     * 账号数量
     */
    private Integer accAmount;
    /**
     * 创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;
    /**
     * 关联的设备编号集合
     */
    private List<String> orgDeviceIds;
    /**
     * 创建者编号
     */
    private String creatorId;
    /**
     * 创建人姓名
     */
    private String createUserName;

    @Override
    public SuiteUpdDTO.SuiteMobile toEntity() {
        return null;
    }
}
