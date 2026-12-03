package cn.callfans.commons.utils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.*;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class XapkParserUtils {
    private final ZipFile xapkFile;
    private JsonNode manifest;
    private byte[] iconData;
    private String iconName;

    public XapkParserUtils(InputStream inputStream) throws IOException {
        // 创建临时文件来存储输入流
        File tempFile = File.createTempFile("xapk_", ".tmp");
        tempFile.deleteOnExit();
        
        try (FileOutputStream fos = new FileOutputStream(tempFile)) {
            byte[] buffer = new byte[1024];
            int length;
            while ((length = inputStream.read(buffer)) > 0) {
                fos.write(buffer, 0, length);
            }
        }
        
        this.xapkFile = new ZipFile(tempFile);
        parseManifest();
        extractIcon();
    }

    private void parseManifest() throws IOException {
        Enumeration<? extends ZipEntry> entries = xapkFile.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if ("manifest.json".equals(entry.getName())) {
                try (InputStream is = xapkFile.getInputStream(entry)) {
                    ObjectMapper mapper = new ObjectMapper();
                    manifest = mapper.readTree(is);
                }
                break;
            }
        }
    }

    private void extractIcon() throws IOException {
        if (manifest == null) return;
        
        JsonNode iconNode = manifest.get("icon");
        if (iconNode != null) {
            iconName = iconNode.asText();
            
            Enumeration<? extends ZipEntry> entries = xapkFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().endsWith(iconName)) {
                    byte[] candidate;
                    try (InputStream is = xapkFile.getInputStream(entry);
                         ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                        byte[] buffer = new byte[1024];
                        int length;
                        while ((length = is.read(buffer)) > 0) {
                            baos.write(buffer, 0, length);
                        }
                        candidate = baos.toByteArray();
                    }
                    // 同名可能命中自适应图标的 xml，非位图则继续找下一个候选
                    if (!ImageDataUriUtils.isBitmap(candidate)) {
                        continue;
                    }
                    iconData = candidate;
                    break;
                }
            }
        }
    }

    public String getIcon() {
        String dataUri = ImageDataUriUtils.fromBytes(iconData);
        return dataUri != null ? dataUri : "default_icon";
    }

    public String getAppName() {
        if (manifest != null) {
            JsonNode appNameNode = manifest.get("name");
            if (appNameNode != null) {
                return appNameNode.asText();
            }
        }
        return "Unknown App";
    }

    public String getVersionName() {
        if (manifest != null) {
            JsonNode versionNode = manifest.get("versionName");
            if (versionNode != null) {
                return versionNode.asText();
            }
        }
        return "1.0";
    }

    public Long getSize() {
        if (manifest != null) {
            JsonNode sizeNode = manifest.get("total_size");
            if (sizeNode != null) {
                return sizeNode.asLong();
            }
        }
        return 0L;
    }

    public String getPackageName() {
        if (manifest != null) {
            JsonNode pkgNode = manifest.get("package_name");
            if (pkgNode != null) {
                return pkgNode.asText();
            }
        }
        return "unknown.package.name";
    }

    public void close() throws IOException {
        if (xapkFile != null) {
            xapkFile.close();
        }
    }
}
