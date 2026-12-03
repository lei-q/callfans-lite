package cn.callfans.framework.file;

import cn.hutool.core.util.StrUtil;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ZipFileCreator {

    public static void createZipFile(String zipFileName, String[] filePaths) {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFileName))) {
            for (String filePath : filePaths) {
                File file = new File(filePath);
                if (file.exists()) {
                    try (FileInputStream fis = new FileInputStream(file)) {
                        ZipEntry zipEntry = new ZipEntry(file.getName());
                        zos.putNextEntry(zipEntry);
                        byte[] buffer = new byte[1024];
                        int len;
                        while ((len = fis.read(buffer)) > 0) {
                            zos.write(buffer, 0, len);
                        }
                        zos.closeEntry();
                    }
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }


    public static void zipFolders(List<String> folderPaths, String outputZipFilePath) {
        try (ZipArchiveOutputStream zos = new ZipArchiveOutputStream(new FileOutputStream(outputZipFilePath))) {
            for (String folderPath : folderPaths) {
                File folder = new File(folderPath);
                if (folder.exists() && folder.isDirectory()) {
                    String parentPath = StrUtil.subAfter(folderPath, StrUtil.SLASH, true);
                    addFolderToZip(folder, parentPath, zos);
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void addFolderToZip(File folder, String parentPath, ZipArchiveOutputStream zos) throws IOException {
        for (File file : folder.listFiles()) {
            String entryName = parentPath + "/" + file.getName();
            if(StrUtil.equals(entryName, ".DS_Store")){
                continue;
            }
            if (file.isDirectory()) {
                addFolderToZip(file, entryName + "/", zos);
            } else {
                ZipArchiveEntry zipEntry = new ZipArchiveEntry(entryName);
                zos.putArchiveEntry(zipEntry);
                try (FileInputStream fis = new FileInputStream(file)) {
                    IOUtils.copy(fis, zos);
                }
                zos.closeArchiveEntry();
            }
        }
    }
}