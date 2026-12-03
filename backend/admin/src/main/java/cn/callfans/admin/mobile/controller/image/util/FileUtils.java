package cn.callfans.admin.mobile.controller.image.util;

import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;

public class FileUtils {

    /**
     * MultipartFile 转 File
     *
     * @param multipartFile
     * @throws Exception
     */
    public static File multiPartFileToFile(MultipartFile multipartFile) {
        File file = null;
        if (multipartFile.isEmpty()) {
            return null;
        }

        try {
            //本质上还是在项目根路径创建文件
            long currentTimeMillis = System.currentTimeMillis();
            file = new File("/tmp/" + currentTimeMillis + "-" + multipartFile.getOriginalFilename());

            //使用对外内存 将MultipartFile的byte[]写入到file中
            multipartFile.transferTo(file);

        } catch (IOException e) {
            e.printStackTrace();
        }
        return file;
    }
}
