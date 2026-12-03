package cn.callfans.commons.utils;

import java.io.*;
import java.util.Base64;

public class Base64Utils {

    /**
     * 将 file 转为 base64
     * @param file
     * @return
     */
    public static String fileToBase64(File file) {
        try (FileInputStream fileInputStream = new FileInputStream(file)) {
            byte[] buffer = new byte[(int) file.length()];
            fileInputStream.read(buffer);
            return Base64.getEncoder().encodeToString(buffer);
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

    /**
     * 将input stream 转为 base64
     * @param inputStream 文件输入流
     * @return
     * @throws IOException
     */
    public static String convertInputStreamToBase64(InputStream inputStream) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int nRead;
        byte[] data = new byte[1024];
        while ((nRead = inputStream.read(data, 0, data.length))!= -1) {
            buffer.write(data, 0, nRead);
        }
        buffer.flush();
        byte[] bytes = buffer.toByteArray();
        return Base64.getEncoder().encodeToString(bytes);
    }
}
