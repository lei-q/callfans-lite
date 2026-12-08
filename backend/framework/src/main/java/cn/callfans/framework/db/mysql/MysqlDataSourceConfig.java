package cn.callfans.framework.db.mysql;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;

/**
 * 高性能模式的数据库：{@code callfans.db.mode=mysql} 时用**单个** MySQL 库（决策：三个库合成一个，见 docs/MIGRATION-PLAN.md）。
 * 与 SQLite 模式一样要同时关闭 dynamic-datasource（{@code spring.datasource.dynamic.enabled=false}），
 * 所以 {@code @DS("…")} 不再起作用，所有语句走这一个库。
 * <pre>
 * callfans.db.mysql.host      必填
 * callfans.db.mysql.port      默认 3306
 * callfans.db.mysql.database  默认 callfans-standard
 * callfans.db.mysql.username / password
 * callfans.db.mysql.pool-size 默认 20
 * </pre>
 * 凭据只来自 runtime.json（0600）或启动参数，不写进任何默认配置；日志里不出现账号密码。
 */
@Configuration
@ConditionalOnProperty(name = "callfans.db.mode", havingValue = "mysql")
public class MysqlDataSourceConfig {
    private static final Log log = LogFactory.getLog(MysqlDataSourceConfig.class);

    @Bean(destroyMethod = "close")
    @Primary
    public DataSource dataSource(Environment env) {
        String host = env.getProperty("callfans.db.mysql.host", "");
        if (host.isBlank()) throw new IllegalStateException("callfans.db.mode=mysql 但没有配置 callfans.db.mysql.host");
        int port = env.getProperty("callfans.db.mysql.port", Integer.class, 3306);
        String db = env.getProperty("callfans.db.mysql.database", "callfans-standard");
        int pool = env.getProperty("callfans.db.mysql.pool-size", Integer.class, 20);
        // serverTimezone 与业务时区一致（默认东八区）；rewriteBatchedStatements 加速批量写入；useSSL=false 因内网常无证书（需要时可在主机后加参数）
        String url = "jdbc:mysql://" + host + ":" + port + "/" + db
                + "?useUnicode=true&characterEncoding=utf8&zeroDateTimeBehavior=convertToNull&useSSL=false"
                + "&serverTimezone=" + env.getProperty("callfans.db.mysql.time-zone", "Asia/Shanghai")
                + "&rewriteBatchedStatements=true&allowPublicKeyRetrieval=true";
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(url);
        hc.setUsername(env.getProperty("callfans.db.mysql.username", ""));
        hc.setPassword(env.getProperty("callfans.db.mysql.password", ""));
        hc.setDriverClassName("com.mysql.cj.jdbc.Driver");
        hc.setPoolName("lite-mysql");
        hc.setMaximumPoolSize(pool);
        hc.setMinimumIdle(2);
        hc.setConnectionTestQuery("SELECT 1");
        log.info("MySQL 数据库：" + host + ":" + port + "/" + db + "，连接池 " + pool);
        return new HikariDataSource(hc);
    }
}
