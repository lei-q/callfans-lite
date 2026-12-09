package cn.callfans.framework.db.sqlite;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.core.io.support.ResourcePatternResolver;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Lite 的数据源：{@code callfans.db.mode=sqlite} 时用单个 SQLite 文件代替原来的三个 MySQL 库
 * （callfans-standard / gy_gateway / callfans_rx）。需要同时设置 {@code spring.datasource.dynamic.enabled=false}
 * 关闭 dynamic-datasource；此时 {@code @DS("…")} 注解不再起作用，全部语句走这一个库（三个库的表名本来就不冲突）。
 * <p>配置项：
 * <pre>
 * callfans.home                    默认 ~/.callfans
 * callfans.db.sqlite.path          默认 ${callfans.home}/db/app.sqlite
 * callfans.db.sqlite.pool-size     默认 8（SQLite 同一时刻只有一个写者；WAL 下读可并发）
 * </pre>
 */
@Configuration
@ConditionalOnProperty(name = "callfans.db.mode", havingValue = "sqlite")
public class SqliteDataSourceConfig {
    private static final Log log = LogFactory.getLog(SqliteDataSourceConfig.class);

    @Bean(destroyMethod = "close")
    @Primary
    public DataSource dataSource(Environment env, ResourcePatternResolver resolver) throws IOException {
        Path home = Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"));
        Path file = Paths.get(env.getProperty("callfans.db.sqlite.path", home.resolve("db/app.sqlite").toString()));
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        int pool = env.getProperty("callfans.db.sqlite.pool-size", Integer.class, 8);

        LiteSqliteDataSource raw = new LiteSqliteDataSource("jdbc:sqlite:" + file.toAbsolutePath());
        int version = SqliteSchemaMigrator.migrate(raw, resolver);
        log.info("SQLite 数据库就绪：" + file + "，结构版本 " + version + "，连接池 " + pool);

        HikariConfig hc = new HikariConfig();
        hc.setDataSource(raw);               // 每个新连接都会注册 MySQL 兼容函数并应用 PRAGMA（见 LiteSqliteDataSource）
        hc.setPoolName("lite-sqlite");
        hc.setMaximumPoolSize(pool);
        hc.setMinimumIdle(1);
        return new HikariDataSource(hc);
    }
}
