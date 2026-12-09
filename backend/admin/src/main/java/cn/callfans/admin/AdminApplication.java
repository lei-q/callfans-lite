package cn.callfans.admin;

import cn.callfans.framework.config.SecurityConfig;
import com.dtflys.forest.springboot.annotation.ForestScan;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;


@EnableScheduling
@SpringBootApplication(scanBasePackages= {"cn.callfans", "com.gy"})
@MapperScan(value = {"cn.callfans.mobile.server.impl.**.mapper", "cn.callfans.ingest.server.dao.mapper"}, annotationClass = Mapper.class)
@ForestScan(basePackages = {"cn.callfans.mobile", "cn.callfans.social", "cn.callfans.framework.job", "com.gy.android.client"})
@Import(SecurityConfig.class)
@Slf4j
public class AdminApplication {

    public static void main(String[] args) {
        // 桌面版从 Finder/开始菜单启动时，工作目录是 / 或安装目录（不可写），日志不能写到相对路径 ./logs：
        // 在 logback 初始化之前把日志目录指到 <callfans.home>/logs（logback.xml 读取 CALLFANS_LOG_DIR）。
        if (System.getProperty("CALLFANS_LOG_DIR") == null && System.getenv("CALLFANS_LOG_DIR") == null
                && String.valueOf(System.getProperty("spring.profiles.active", System.getenv("SPRING_PROFILES_ACTIVE"))).contains("lite")) {
            String home = System.getProperty("callfans.home", System.getenv("CALLFANS_HOME"));
            if (home == null || home.isBlank()) home = cn.callfans.framework.runtime.LegacyHome.resolve(java.nio.file.Paths.get(System.getProperty("user.home"))).toString();
            System.setProperty("CALLFANS_LOG_DIR", home + java.io.File.separator + "logs");
        }
        try {
            SpringApplication.run(AdminApplication.class, args);
        } catch (Throwable t) {
            // 桌面版没有控制台：启动失败时弹窗告诉用户原因和日志位置，否则表现为「点开没反应」
            if ("true".equals(System.getProperty("callfans.lite.open-browser"))) showStartupError(t);
            throw t;
        }
        System.out.println("服务启动完成");
    }

    private static void showStartupError(Throwable t) {
        try {
            Throwable r = t;
            while (r.getCause() != null && r.getCause() != r) r = r.getCause();
            String logDir = System.getProperty("CALLFANS_LOG_DIR", "~/.callfans/logs");
            String msg = "CallFans Lite 启动失败：" + String.valueOf(r.getMessage()).replace("\"", "'").replace("\\", "/")
                    + "\\n\\n详细日志：" + logDir;
            if (msg.length() > 400) msg = msg.substring(0, 400) + "…";
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("mac")) {
                new ProcessBuilder("osascript", "-e", "display dialog \"" + msg + "\" with title \"CallFans Lite\" buttons {\"好\"} with icon stop giving up after 300").start().waitFor();
            } else if (os.contains("win")) {
                new ProcessBuilder("msg", "*", msg.replace("\\n", " ")).start().waitFor();
            }
        } catch (Throwable ignored) {
            // 弹窗失败不影响原异常
        }
    }

}
