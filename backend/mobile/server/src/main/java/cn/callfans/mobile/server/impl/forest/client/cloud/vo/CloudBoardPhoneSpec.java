package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.Data;

/**
 * 云机规格。
 * <p>
 * 开数为单板容量，CPU、内存和存储为单台云机配额，不代表板卡总资源或实时使用量。
 *
 * @author everyBody
 */
@Data
public class CloudBoardPhoneSpec {

    /**
     * 开数：当前规格允许单张板卡同时容纳的云机数量，不是当前已创建数量
     */
    private Integer phoneCount;

    /**
     * 当前规格为单台云机分配的 CPU 核数
     */
    private Integer cpuCoreCount;

    /**
     * 当前规格为单台云机分配的内存，单位字节，以十进制字符串传输
     */
    private String memoryBytes;

    /**
     * 当前规格为单台云机分配的存储，单位字节，以十进制字符串传输
     */
    private String storageBytes;
}
