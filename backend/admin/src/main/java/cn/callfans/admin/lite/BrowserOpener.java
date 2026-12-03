package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.awt.Desktop;
import java.net.URI;

/** 桌面版启动完成后用系统浏览器打开本机界面（callfans.lite.open-browser=true，安装包默认打开）。 */
@Component
@ConditionalOnProperty(name = "callfans.lite.open-browser", havingValue = "true")
public class BrowserOpener {
    private static final Log log = LogFactory.getLog(BrowserOpener.class);

    @Value("${server.port:13200}")
    private int port;

    @EventListener(ApplicationReadyEvent.class)
    public void open() {
        String url = "http://127.0.0.1:" + port + "/";
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("mac")) new ProcessBuilder("open", url).start();
            else if (os.contains("win")) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            else if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url));
            log.info("已打开浏览器：" + url);
        } catch (Exception e) {
            log.warn("无法自动打开浏览器，请手动访问 " + url + "：" + e.getMessage());
        }
    }
}
