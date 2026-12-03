package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 文件查询结果项（OpenAPI schema: FileQueryItem）。
 * <p>
 * 租户文件元数据；不返回物理对象路径、全局文件 ID 或存储凭据。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudFileQueryItem {

    /**
     * 租户文件 ID，十进制字符串，可用于文件推送和下载
     */
    private String fileTid;

    /**
     * 租户网盘完整文件路径
     */
    private String tenantPath;

    /**
     * 文件名
     */
    private String fileName;

    /**
     * 文件后缀，可能为 null
     */
    private String fileSuffix;

    /**
     * 文件 MIME 类型，可能为 null
     */
    private String mimeType;

    /**
     * 文件分类字典编码
     */
    private String fileCategory;

    /**
     * 声明的文件字节数，以十进制字符串传输，可能为 null；可用状态表示已完成校验
     */
    private String sizeBytes;

    /**
     * 文件备注，可能为 null
     */
    private String remark;

    /**
     * 处理状态：-2 超时、-1 失败、0 处理中、1 可用
     */
    private Integer status;

    /**
     * 是否启用；下载或推送还须满足文件可用条件
     */
    private Boolean enabled;

    /**
     * 创建时间，RFC 3339 带 offset
     */
    private String createdAt;

    /**
     * 最后更新时间，RFC 3339 带 offset
     */
    private String updatedAt;
}
