package cn.callfans.commons.utils;

import lombok.Data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * @描述：文件时间处理工具类
 * @創建人： Harman/Kardon
 * @創建時間：2025年11月04日 9:54
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class AdvancedFileTimeModifier {

    /**
     * 跨平台文件时间修改工具
     * 处理不同操作系统的限制
     */
    @Data
    public static class FileTimeResult {
        private boolean success;
        private String message;
        private boolean creationTimeSupported;
        private boolean accessTimeSupported;
        private boolean modifyTimeSupported;

        // 构造函数、getter 和 setter
        public FileTimeResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }

        public boolean isSuccess() { return success; }
        public String getMessage() { return message; }
        public boolean isCreationTimeSupported() { return creationTimeSupported; }
        public void setCreationTimeSupported(boolean supported) { this.creationTimeSupported = supported; }
        public boolean isAccessTimeSupported() { return accessTimeSupported; }
        public void setAccessTimeSupported(boolean supported) { this.accessTimeSupported = supported; }
        public boolean isModifyTimeSupported() { return modifyTimeSupported; }
        public void setModifyTimeSupported(boolean supported) { this.modifyTimeSupported = supported; }
    }

    /**
     * 智能设置文件时间（自动检测系统支持）
     */
    public static FileTimeResult setFileTimesSmart(String filePath,
                                                   LocalDateTime createTime,
                                                   LocalDateTime modifyTime,
                                                   LocalDateTime accessTime) {
        FileTimeResult result = new FileTimeResult(false, "");

        try {
            Path path = Paths.get(filePath);

            if (!Files.exists(path)) {
                result.setMessage("文件不存在: " + filePath);
                return result;
            }

            // 检测操作系统
            String os = System.getProperty("os.name").toLowerCase();
            boolean isWindows = os.contains("win");

            // 转换为 FileTime
            FileTime creationTime = toFileTime(createTime);
            FileTime lastModifiedTime = toFileTime(modifyTime);
            FileTime lastAccessTime = toFileTime(accessTime);

            BasicFileAttributeView basicView =
                    Files.getFileAttributeView(path, BasicFileAttributeView.class);

            if (isWindows) {
                // Windows 系统支持所有时间属性
                basicView.setTimes(lastModifiedTime, lastAccessTime, creationTime);
                result.setCreationTimeSupported(true);
                result.setAccessTimeSupported(true);
                result.setModifyTimeSupported(true);
                result.setSuccess(true);
                result.setMessage("所有时间属性设置成功（Windows系统）");
            } else {
                // Unix/Linux/Mac 系统，创建时间可能不支持
                try {
                    basicView.setTimes(lastModifiedTime, lastAccessTime, creationTime);
                    result.setCreationTimeSupported(true);
                } catch (IOException e) {
                    // 创建时间设置失败，尝试只设置修改和访问时间
                    basicView.setTimes(lastModifiedTime, lastAccessTime, null);
                    result.setCreationTimeSupported(false);
                    result.setMessage("创建时间设置失败，但修改和访问时间已设置（Unix系统限制）");
                }
                result.setAccessTimeSupported(true);
                result.setModifyTimeSupported(true);
                result.setSuccess(true);
            }

        } catch (IOException e) {
            result.setMessage("设置文件时间失败: " + e.getMessage());
        }

        return result;
    }

    /**
     * 设置文件时间为特定日期
     */
    public static boolean setFileTimeToDate(String filePath, int year, int month, int day) {
        LocalDateTime dateTime = LocalDateTime.of(year, month, day, 12, 0, 0);
        return setFileTimesSmart(filePath, dateTime, dateTime, dateTime).isSuccess();
    }

    /**
     * 设置文件时间为当前时间
     */
    public static boolean setFileTimeToCurrent(String filePath) {
        LocalDateTime now = LocalDateTime.now();
        return setFileTimesSmart(filePath, now, now, now).isSuccess();
    }

    /**
     * 仅设置修改时间（最兼容的方法）
     */
    public static boolean setModifyTimeOnly(String filePath, LocalDateTime modifyTime) {
        try {
            Path path = Paths.get(filePath);
            FileTime fileTime = toFileTime(modifyTime);
            Files.setLastModifiedTime(path, fileTime);
            return true;
        } catch (IOException e) {
            System.err.println("设置修改时间失败: " + e.getMessage());
            return false;
        }
    }

    private static FileTime toFileTime(LocalDateTime dateTime) {
        if (dateTime == null) return null;
        return FileTime.from(dateTime.atZone(ZoneId.systemDefault()).toInstant());
    }

    public static void main(String[] args) {

        String filePath = "C:\\Users\\84585\\Downloads\\17618786401729LDbm.jpg";

        // 创建不同的时间
        LocalDateTime createTime = LocalDateTime.of(2019, 5, 10, 9, 30, 0);
        LocalDateTime modifyTime = LocalDateTime.of(2020, 3, 15, 14, 45, 0);
        LocalDateTime accessTime = LocalDateTime.now();

        // 使用智能设置（跨平台兼容）
        FileTimeResult result =
                AdvancedFileTimeModifier.setFileTimesSmart(filePath, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now());

        System.out.println("操作结果: " + result.isSuccess());
        System.out.println("支持情况 - 创建时间: " + result.isCreationTimeSupported() +
                ", 修改时间: " + result.isModifyTimeSupported() +
                ", 访问时间: " + result.isAccessTimeSupported());
    }
}
