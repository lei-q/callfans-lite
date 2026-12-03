package cn.callfans.framework.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConfigurationProperties(prefix = "spring.data.redis")
public class RedisProperties {

    private String host = "localhost";
    private int port = 6379;
    private int database = 0;
    private String password;
    private Duration timeout = Duration.ofSeconds(5);

    private Lettuce lettuce = new Lettuce();

    // getters 和 setters
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }

    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }

    public int getDatabase() { return database; }
    public void setDatabase(int database) { this.database = database; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public Duration getTimeout() { return timeout; }
    public void setTimeout(Duration timeout) { this.timeout = timeout; }

    public Lettuce getLettuce() { return lettuce; }
    public void setLettuce(Lettuce lettuce) { this.lettuce = lettuce; }

    public static class Lettuce {
        private Pool pool = new Pool();

        public Pool getPool() { return pool; }
        public void setPool(Pool pool) { this.pool = pool; }
    }

    public static class Pool {
        private int maxActive = 20;
        private int maxIdle = 5;
        private int minIdle = 0;
        private Duration maxWait = Duration.ofSeconds(3);

        // ⭐ 健康检查配置
        private boolean testOnBorrow = true;
        private boolean testWhileIdle = true;
        private Duration timeBetweenEvictionRuns = Duration.ofSeconds(30);
        private Duration minEvictableIdleTime = Duration.ofMinutes(5);

        // getters 和 setters
        public int getMaxActive() { return maxActive; }
        public void setMaxActive(int maxActive) { this.maxActive = maxActive; }

        public int getMaxIdle() { return maxIdle; }
        public void setMaxIdle(int maxIdle) { this.maxIdle = maxIdle; }

        public int getMinIdle() { return minIdle; }
        public void setMinIdle(int minIdle) { this.minIdle = minIdle; }

        public Duration getMaxWait() { return maxWait; }
        public void setMaxWait(Duration maxWait) { this.maxWait = maxWait; }

        public boolean isTestOnBorrow() { return testOnBorrow; }
        public void setTestOnBorrow(boolean testOnBorrow) { this.testOnBorrow = testOnBorrow; }

        public boolean isTestWhileIdle() { return testWhileIdle; }
        public void setTestWhileIdle(boolean testWhileIdle) { this.testWhileIdle = testWhileIdle; }

        public Duration getTimeBetweenEvictionRuns() { return timeBetweenEvictionRuns; }
        public void setTimeBetweenEvictionRuns(Duration timeBetweenEvictionRuns) {
            this.timeBetweenEvictionRuns = timeBetweenEvictionRuns;
        }

        public Duration getMinEvictableIdleTime() { return minEvictableIdleTime; }
        public void setMinEvictableIdleTime(Duration minEvictableIdleTime) {
            this.minEvictableIdleTime = minEvictableIdleTime;
        }
    }
}