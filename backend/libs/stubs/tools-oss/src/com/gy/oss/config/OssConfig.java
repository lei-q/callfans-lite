package com.gy.oss.config;

/** 编译期桩：只有公开 getter/setter，不含任何凭据、不创建 MinioClient。运行时由 admin 模块里的 Lite 实现取代。 */
public class OssConfig {
    private int pendingAcquireMaxCount;
    private int maxConnections;
    private String endpoint;
    private String accessKey;
    private String secretKey;
    private String bucketName;
    public int getPendingAcquireMaxCount() { return pendingAcquireMaxCount; }
    public int getMaxConnections() { return maxConnections; }
    public String getEndpoint() { return endpoint; }
    public String getAccessKey() { return accessKey; }
    public String getSecretKey() { return secretKey; }
    public String getBucketName() { return bucketName; }
    public void setPendingAcquireMaxCount(int v) { this.pendingAcquireMaxCount = v; }
    public void setMaxConnections(int v) { this.maxConnections = v; }
    public void setEndpoint(String v) { this.endpoint = v; }
    public void setAccessKey(String v) { this.accessKey = v; }
    public void setSecretKey(String v) { this.secretKey = v; }
    public void setBucketName(String v) { this.bucketName = v; }
}
