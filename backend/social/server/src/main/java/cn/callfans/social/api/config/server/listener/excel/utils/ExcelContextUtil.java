package cn.callfans.social.api.config.server.listener.excel.utils;

import jakarta.servlet.http.HttpServletResponse;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
/**
 * @描述：用于设置下载Excel时处理文件名
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月10日 16:58
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class ExcelContextUtil {

    private static final String SUFFIX = ".xlsx";

    /**
     * 为下载文件设置响应头
     *
     * @param response 响应
     * @param filename 文件名
     */
    public static void setDownloadHeader(HttpServletResponse response, String filename) throws UnsupportedEncodingException {
        if (!filename.endsWith(SUFFIX)) {
            filename += SUFFIX;
        }
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Content-Disposition", "attachment;filename=" + URLEncoder.encode(filename, StandardCharsets.UTF_8.name()));
        response.setContentType("application/vnd.ms-excel;charset=UTF-8");
    }
}
