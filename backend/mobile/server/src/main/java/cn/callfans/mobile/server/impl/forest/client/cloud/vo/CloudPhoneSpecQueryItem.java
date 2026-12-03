package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 已启用的公共云机规格（OpenAPI schema: PhoneSpecQueryItem）。
 * <p>
 * 不返回数据库主键；内存与存储配额以十进制字符串返回。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneSpecQueryItem {

    /**
     * 云机规格业务编号
     */
    private String phoneSpecCode;

    /**
     * 云机规格名称
     */
    private String name;

    /**
     * 所属板卡型号业务编号；关联数据缺失时为 null
     */
    private String boardModelCode;

    /**
     * 所属板卡型号名称；关联数据缺失时为 null
     */
    private String boardModelName;

    /**
     * 单张板卡最大同时启动数量（开数）
     */
    private Integer phoneCount;

    /**
     * 单台云机分配的 CPU 核心数
     */
    private Integer cpuCoreCount;

    /**
     * 单台云机内存配额，单位字节，以十进制字符串返回
     */
    private String memoryBytes;

    /**
     * 单台云机存储配额，单位字节，以十进制字符串返回
     */
    private String storageBytes;

    /**
     * 云机规格备注
     */
    private String remark;

    /**
     * 单张板卡最大云机数；未配置时返回开数
     */
    private Integer maxPhoneCount;
}
