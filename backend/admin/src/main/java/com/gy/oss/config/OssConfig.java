package com.gy.oss.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lite 版对象存储配置：与 tools-oss 库里的同名类保持相同的公开 getter，但<b>不含任何访问密钥</b>，也不创建 MinioClient。
 * 本类在 admin 模块里，运行时优先于 tools-oss 的同名类（BOOT-INF/classes 先于 BOOT-INF/lib）。
 */
@Component
public class OssConfig {
    @Value("${gy.oss.bucketName:social-media}")
    private String bucketName;

    public String getBucketName() { return bucketName; }
    public void setBucketName(String bucketName) { this.bucketName = bucketName; }

    /** 本地磁盘模式没有服务端地址。 */
    public String getEndpoint() { return ""; }
    public String getAccessKey() { return ""; }
    public String getSecretKey() { return ""; }
    public int getMaxConnections() { return 0; }
    public int getPendingAcquireMaxCount() { return 0; }

    @Override public String toString() { return "OssConfig(local disk, bucketName=" + bucketName + ")"; }
}
