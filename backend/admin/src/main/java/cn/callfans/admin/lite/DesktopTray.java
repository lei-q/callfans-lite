package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * 桌面版托盘图标（macOS 菜单栏 / Windows 通知区）：「打开界面」「退出」。
 * 应用没有自己的窗口，没有托盘就没法退出，所以安装包里这是必需的。
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.open-browser", havingValue = "true")
public class DesktopTray {
    private static final Log log = LogFactory.getLog(DesktopTray.class);

    private final ConfigurableApplicationContext ctx;
    private final BrowserOpener opener;

    @Value("${server.port:13200}")
    private int port;

    public DesktopTray(ConfigurableApplicationContext ctx, BrowserOpener opener) {
        this.ctx = ctx;
        this.opener = opener;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void install() {
        if (GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) {
            log.warn("当前环境不支持托盘图标（headless=" + GraphicsEnvironment.isHeadless() + "），只能通过浏览器访问，退出请结束进程。");
            return;
        }
        try {
            PopupMenu menu = new PopupMenu();
            MenuItem open = new MenuItem("打开 CallFans Lite");
            open.addActionListener(e -> opener.open());
            MenuItem quit = new MenuItem("退出");
            quit.addActionListener(e -> new Thread(() -> { ctx.close(); System.exit(0); }, "tray-quit").start());
            menu.add(open);
            menu.addSeparator();
            menu.add(quit);
            TrayIcon icon = new TrayIcon(image(), "CallFans Lite（127.0.0.1:" + port + "）", menu);
            icon.setImageAutoSize(true);
            icon.addActionListener(e -> opener.open());
            SystemTray.getSystemTray().add(icon);
        } catch (Exception e) {
            log.warn("托盘图标创建失败：" + e.getMessage());
        }
    }

    private static Image image() {
        int s = 64;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x3B6CF6));
        g.fillRoundRect(4, 4, s - 8, s - 8, 22, 22);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 38));
        FontMetrics m = g.getFontMetrics();
        g.drawString("C", (s - m.stringWidth("C")) / 2, (s + m.getAscent() - m.getDescent()) / 2);
        g.dispose();
        return img;
    }
}
