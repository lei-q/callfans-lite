package cn.callfans.social.api.config.api.dto.suite;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;

/**
 * @描述：设备、账号分组
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月11日 15:50
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
public class SuiteUpdDTO extends BaseDTO<MobileSuite> {

    /**
     * 分组编号
     */
    private String suiteId;

    /**
     * 分组名称
     */
    @NotNull(message = "分组名称不可为空")
    private String suiteName;

    /**
     * 分组描述
     */
    private String suiteDesc;

    /**
     * 设备信息
     */
    private List<SuiteMobile> mobiles = new ArrayList<>();

    /**
     * 账号编号集合
     */
    private List<String> accountIds;

    /**
     * 代理id集合
     */
    private List<String> proxyIds;


    @Override
    public MobileSuite toEntity() {
        return super.convert2entity(this, MobileSuite.class);
    }

    /**
     * 分组设备信息
     */
    @Data
    @Accessors(chain = true)
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class SuiteMobile extends BaseDTO<MobileSuiteOrg> {

        /**
         * 关联编号
         */
        private String id;
        /**
         * 设备编号
         */
        private String deviceId;

        /**
         * 设备Ip
         */
        private String deviceIp;
        /**
         * 品牌
         */
        private String deviceCategory;
        /**
         * 设备状态
         */
        private String deviceStatus;
        /**
         * 设备序号
         */
        private String deviceIdx;
        /**
         * 设备别名
         */
        private String deviceAliases;

        @Override
        public MobileSuiteOrg toEntity() {
            return super.convert2entity(this, MobileSuiteOrg.class);
        }
    }

}
