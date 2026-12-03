package com.gy.oss;

/** 编译期桩：与 tools-oss 同名类的公开签名一致。运行时由 admin 模块里的 Lite 实现取代（见 libs/README.md）。 */
public class OssVO {
    private String filePath;
    private String fileLink;
    private String tempLink;
    public String getFilePath() { return filePath; }
    public void setFilePath(String v) { this.filePath = v; }
    public String getFileLink() { return fileLink; }
    public void setFileLink(String v) { this.fileLink = v; }
    public String getTempLink() { return tempLink; }
    public void setTempLink(String v) { this.tempLink = v; }
}
