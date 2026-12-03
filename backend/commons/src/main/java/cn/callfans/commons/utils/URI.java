package cn.callfans.commons.utils;

import cn.hutool.core.util.StrUtil;

import java.net.MalformedURLException;
import java.net.URL;

/**
 * 地址解析工具
 * @author lay
 */
public class URI {

    public static String getPathByUrl(String urlstr) {
        try {
            URL url = new URL(urlstr);
            String path = url.getPath();
            String imgName = path.replaceAll("^/|/$", "");
            if(!StrUtil.contains(imgName, StrUtil.DOT)){
                imgName = "social-media/"+RegexUtils.extractBetween(urlstr, "filename=", "&");
            }
            return imgName;
        } catch (MalformedURLException e) {
            throw new RuntimeException(e);
        }

    }
    public static String getFilenameByUrl(String urlstr) {

        return StrUtil.subAfter(urlstr, StrUtil.SLASH, true);

    }

    public static void main(String[] args) {
        String filenameByUrl = getFilenameByUrl("https://10.0.3.223:8045/social/oss/view/1727248521264k8bk1.png");

        System.out.println("filenameByUrl = " + filenameByUrl);

    }
}
