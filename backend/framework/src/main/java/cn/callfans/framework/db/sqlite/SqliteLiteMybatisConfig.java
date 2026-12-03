package cn.callfans.framework.db.sqlite;

import com.baomidou.mybatisplus.autoconfigure.ConfigurationCustomizer;
import org.apache.ibatis.mapping.DatabaseIdProvider;
import org.apache.ibatis.mapping.VendorDatabaseIdProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;
import java.util.Properties;

/**
 * 仅在 {@code callfans.db.mode=sqlite} 时生效（MySQL 模式下完全不改变现有行为）：
 * <ul>
 *   <li>databaseId = sqlite：让 Mapper 里 {@code databaseId="sqlite"} 的语句与 {@code _databaseId == 'sqlite'} 的分支生效；</li>
 *   <li>LocalDateTime 以空格分隔的文本读写。</li>
 * </ul>
 */
@Configuration
@ConditionalOnProperty(name = "callfans.db.mode", havingValue = "sqlite")
public class SqliteLiteMybatisConfig {

    @Bean
    public DatabaseIdProvider databaseIdProvider() {
        VendorDatabaseIdProvider p = new VendorDatabaseIdProvider();
        Properties props = new Properties();
        props.setProperty("SQLite", "sqlite");
        props.setProperty("MySQL", "mysql");
        p.setProperties(props);
        return p;
    }

    @Bean
    public ConfigurationCustomizer sqliteTypeHandlers() {
        return cfg -> cfg.getTypeHandlerRegistry().register(LocalDateTime.class, new SqliteLocalDateTimeTypeHandler());
    }
}
