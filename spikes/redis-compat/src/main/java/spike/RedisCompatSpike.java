package spike;

import org.redisson.Redisson;
import org.redisson.api.RLock;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 验证「内置 Redis 兼容进程」能否承载 backend 现有的用法：
 * 1) Spring Data Redis 的常用数据结构与 scan / keys / expire / pub-sub；
 * 2) backend 里 4 段真实 Lua（限流、令牌桶、解锁、定长列表）；
 * 3) Redisson 3.26.1 的 bucket / 分布式锁（含看门狗与唤醒）/ topic。
 * 用法：java -cp ... spike.RedisCompatSpike [host] [port]
 */
public class RedisCompatSpike {
    static final List<String[]> results = new ArrayList<>();

    static void check(String name, Supplier<Boolean> body) {
        long t = System.currentTimeMillis();
        try {
            boolean ok = body.get();
            results.add(new String[]{ok ? "PASS" : "FAIL", name, (System.currentTimeMillis() - t) + "ms", ""});
        } catch (Throwable e) {
            Throwable r = e;
            while (r.getCause() != null) r = r.getCause();
            results.add(new String[]{"ERROR", name, (System.currentTimeMillis() - t) + "ms", r.getClass().getSimpleName() + ": " + String.valueOf(r.getMessage()).split("\n")[0]});
        }
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 6390;

        LettuceConnectionFactory cf = new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port));
        cf.afterPropertiesSet();
        StringRedisTemplate t = new StringRedisTemplate(cf);
        t.afterPropertiesSet();
        String info = t.execute((org.springframework.data.redis.core.RedisCallback<String>) c -> c.serverCommands().info("server").getProperty("redis_version"));
        System.out.println("server redis_version=" + info);
        t.getConnectionFactory().getConnection().serverCommands().flushAll();

        // ---------- 1. Spring Data Redis 常用用法 ----------
        check("string: set/get/setIfAbsent/increment/expire", () -> {
            t.opsForValue().set("s:a", "1", 10, TimeUnit.SECONDS);
            boolean nx1 = Boolean.TRUE.equals(t.opsForValue().setIfAbsent("s:nx", "x"));
            boolean nx2 = Boolean.TRUE.equals(t.opsForValue().setIfAbsent("s:nx", "y"));
            Long inc = t.opsForValue().increment("s:cnt");
            Long ttl = t.getExpire("s:a");
            return "1".equals(t.opsForValue().get("s:a")) && nx1 && !nx2 && inc == 1 && ttl != null && ttl > 0 && ttl <= 10;
        });
        check("list: rightPush/leftPush/range/index/set/remove/trim/leftPop/size", () -> {
            var l = t.opsForList();
            l.rightPush("l", "b"); l.leftPush("l", "a"); l.rightPushAll("l", "c", "d", "c");
            boolean r = l.range("l", 0, -1).equals(List.of("a", "b", "c", "d", "c")) && "b".equals(l.index("l", 1));
            l.set("l", 0, "A"); l.remove("l", 1, "c"); l.trim("l", 0, 2);
            return r && l.range("l", 0, -1).equals(List.of("A", "b", "d")) && "A".equals(l.leftPop("l")) && l.size("l") == 2;
        });
        check("hash: put/putAll/get/multiGet/increment/entries/delete/hasKey/size", () -> {
            var h = t.opsForHash();
            h.put("h", "a", "1"); h.putAll("h", Map.of("b", "2", "c", "3"));
            h.increment("h", "a", 5);
            boolean r = "6".equals(h.get("h", "a")) && h.multiGet("h", List.of("b", "c")).equals(List.of("2", "3")) && h.entries("h").size() == 3;
            h.delete("h", "c");
            return r && Boolean.TRUE.equals(h.hasKey("h", "a")) && h.size("h") == 2;
        });
        check("set: add/members/isMember/remove/size", () -> {
            var s = t.opsForSet();
            s.add("st", "a", "b", "c"); s.remove("st", "c");
            return s.members("st").equals(Set.of("a", "b")) && Boolean.TRUE.equals(s.isMember("st", "a")) && s.size("st") == 2;
        });
        check("zset: add/rangeByScore/remove", () -> {
            var z = t.opsForZSet();
            z.add("z", "m1", 1); z.add("z", "m2", 2); z.add("z", "m3", 3); z.remove("z", "m2");
            return z.rangeByScore("z", 0, 10).equals(new LinkedHashSet<>(List.of("m1", "m3")));
        });
        check("scan(count) + keys(pattern)", () -> {
            for (int i = 0; i < 50; i++) t.opsForValue().set("scan:" + i, "v");
            int n = 0;
            try (Cursor<String> c = t.scan(ScanOptions.scanOptions().match("scan:*").count(20).build())) {
                while (c.hasNext()) { c.next(); n++; }
            }
            Set<String> ks = t.keys("scan:*");
            return n == 50 && ks != null && ks.size() == 50;
        });
        check("pub/sub: convertAndSend -> MessageListener", () -> {
            RedisMessageListenerContainer box = new RedisMessageListenerContainer();
            box.setConnectionFactory(cf);
            box.afterPropertiesSet(); box.start();
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<String> got = new AtomicReference<>();
            box.addMessageListener((m, p) -> { got.set(new String(m.getBody())); latch.countDown(); }, new ChannelTopic("ws:fanout"));
            try {
                Thread.sleep(300);
                t.convertAndSend("ws:fanout", "hello");
                return latch.await(3, TimeUnit.SECONDS) && "hello".equals(got.get());
            } catch (InterruptedException e) { return false; }
            finally { try { box.stop(); box.destroy(); } catch (Exception ignored) { } }
        });

        // ---------- 2. backend 里的 Lua ----------
        String limit = "local key = KEYS[1]\nlocal count = tonumber(ARGV[1])\nlocal time = tonumber(ARGV[2])\n"
                + "local current = redis.call('get', key);\nif current and tonumber(current) > count then\n    return tonumber(current);\nend\n"
                + "current = redis.call('incr', key)\nif tonumber(current) == 1 then\n    redis.call('expire', key, time)\nend\nreturn tonumber(current);";
        check("lua: RedisConfig 限流脚本", () -> {
            var sc = new DefaultRedisScript<>(limit, Long.class);
            Long a = t.execute(sc, List.of("lim"), "2", "30"), b = t.execute(sc, List.of("lim"), "2", "30");
            Long c = t.execute(sc, List.of("lim"), "2", "30"), d = t.execute(sc, List.of("lim"), "2", "30");
            Long ttl = t.getExpire("lim");
            return a == 1 && b == 2 && c == 3 && d == 3 && ttl != null && ttl > 0;
        });
        String bucket = """
                local key = KEYS[1]
                local now = tonumber(ARGV[1])
                local maxTokens = tonumber(ARGV[2])
                local ratePerSec = tonumber(ARGV[3])
                local expireSec = tonumber(ARGV[4])
                local bucket = redis.call('HMGET', key, 'lastTs', 'tokens')
                local lastTs = tonumber(bucket[1])
                local tokens = tonumber(bucket[2])
                if lastTs == nil then
                    redis.call('HMSET', key, 'lastTs', now, 'tokens', maxTokens)
                    redis.call('EXPIRE', key, expireSec)
                    return 1
                end
                local deltaMs = now - lastTs
                if deltaMs > 0 then
                    local added = math.floor(deltaMs * ratePerSec / 1000)
                    if added > 0 then
                        tokens = math.min(maxTokens, tokens + added)
                        redis.call('HMSET', key, 'lastTs', now, 'tokens', tokens)
                        redis.call('EXPIRE', key, expireSec)
                    end
                end
                if tokens >= 1 then
                    redis.call('HINCRBY', key, 'tokens', -1)
                    return 1
                else
                    return 0
                end
                """;
        check("lua: TokenBucketLimiter 令牌桶（与同算法的 Java 参考实现逐次比对 30 次）", () -> {
            var sc = new DefaultRedisScript<>(bucket, Long.class);
            // 参考实现：逐行照搬脚本逻辑（首次调用只初始化、不扣令牌，所以容量 2 时前三次都放行——这是脚本本身的行为）
            Long refLast = null; double refTokens = 0;
            long[] times = new long[30];
            long now = 1_000_000L;
            for (int i = 0; i < 30; i++) { now += (i % 7 == 0) ? 1500 : (i % 3 == 0 ? 300 : 0); times[i] = now; }
            for (int i = 0; i < 30; i++) {
                long ts = times[i];
                long expect;
                if (refLast == null) { refLast = ts; refTokens = 2; expect = 1; }
                else {
                    long delta = ts - refLast;
                    if (delta > 0) {
                        long added = (long) Math.floor(delta * 1.0 / 1000);
                        if (added > 0) { refTokens = Math.min(2, refTokens + added); refLast = ts; }
                    }
                    if (refTokens >= 1) { refTokens -= 1; expect = 1; } else expect = 0;
                }
                Long got = t.execute(sc, List.of("tb2"), String.valueOf(ts), "2", "1", "60");
                if (got == null || got != expect) { System.out.println("  令牌桶第 " + i + " 次：期望 " + expect + " 实际 " + got); return false; }
            }
            return true;
        });
        check("lua: TaskTimeoutGuardService 解锁（值相同才删）", () -> {
            var sc = new DefaultRedisScript<>("if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end", Long.class);
            t.opsForValue().set("lk", "tokenA");
            Long wrong = t.execute(sc, List.of("lk"), "tokenB");
            Long right = t.execute(sc, List.of("lk"), "tokenA");
            return wrong == 0 && right == 1 && t.opsForValue().get("lk") == null;
        });
        String cache = "local key = KEYS[1]\nlocal data = ARGV[1]\nlocal maxSize = 50\n\nlocal size = redis.call('LLEN', key)\n"
                + "if size < maxSize then\n    redis.call('LPUSH', key, data)\nelse\n    redis.call('RPOP', key)\n    redis.call('LPUSH', key, data)\nend\nreturn redis.call('LLEN', key)";
        check("lua: CacheService 定长列表（上限50）", () -> {
            var sc = new DefaultRedisScript<>(cache, Long.class);
            Long last = 0L;
            for (int i = 0; i < 60; i++) last = t.execute(sc, List.of("cl"), "item" + i);
            return last == 50 && "item59".equals(t.opsForList().index("cl", 0));
        });

        // ---------- 3. Redisson 3.26.1 ----------
        Config cfg = new Config();
        cfg.useSingleServer().setAddress("redis://" + host + ":" + port).setConnectionMinimumIdleSize(1).setConnectionPoolSize(4);
        cfg.setLockWatchdogTimeout(3000);
        RedissonClient rA = null, rB = null;
        try {
            rA = Redisson.create(cfg);
            rB = Redisson.create(cfg);
        } catch (Throwable e) {
            results.add(new String[]{"ERROR", "redisson: 建立客户端", "", e.getClass().getSimpleName() + ": " + e.getMessage()});
        }
        if (rA != null && rB != null) {
            final RedissonClient A = rA, B = rB;
            check("redisson: getBucket set/get/过期", () -> {
                A.getBucket("rb").set("v", 5, TimeUnit.SECONDS);
                return "v".equals(B.getBucket("rb").get()) && B.getBucket("rb").remainTimeToLive() > 0;
            });
            check("redisson: 锁互斥（A 持有，B tryLock 失败；A 释放后 B 成功）", () -> {
                RLock la = A.getLock("lk:mutex"), lb = B.getLock("lk:mutex");
                try {
                    la.lock();
                    boolean bFail = !lb.tryLock(500, 5000, TimeUnit.MILLISECONDS);
                    la.unlock();
                    boolean bOk = lb.tryLock(500, 5000, TimeUnit.MILLISECONDS);
                    if (bOk) lb.unlock();
                    return bFail && bOk;
                } catch (InterruptedException e) { return false; }
            });
            check("redisson: 阻塞等待被 unlock 唤醒（依赖 pub/sub，应 <1s）", () -> {
                RLock la = A.getLock("lk:wake"), lb = B.getLock("lk:wake");
                la.lock();
                long[] waited = new long[1];
                Thread th = new Thread(() -> {
                    long s = System.currentTimeMillis();
                    lb.lock(); waited[0] = System.currentTimeMillis() - s; lb.unlock();
                });
                th.start();
                try {
                    Thread.sleep(800);
                    la.unlock();
                    th.join(5000);
                } catch (InterruptedException e) { return false; }
                return waited[0] > 0 && waited[0] < 1500;
            });
            check("redisson: 看门狗续期（watchdog=3s，持有 8s 期间 B 始终拿不到）", () -> {
                RLock la = A.getLock("lk:dog"), lb = B.getLock("lk:dog");
                la.lock();
                try {
                    for (int i = 0; i < 8; i++) {
                        Thread.sleep(1000);
                        if (lb.tryLock()) { lb.unlock(); la.unlock(); return false; }
                    }
                } catch (InterruptedException e) { return false; }
                la.unlock();
                return true;
            });
            check("redisson: 指定 leaseTime 到期自动释放（2s）", () -> {
                RLock la = A.getLock("lk:lease"), lb = B.getLock("lk:lease");
                la.lock(2, TimeUnit.SECONDS);
                try {
                    boolean early = lb.tryLock(0, 1, TimeUnit.SECONDS);
                    boolean late = lb.tryLock(3, 1, TimeUnit.SECONDS);
                    if (late) lb.unlock();
                    return !early && late;
                } catch (InterruptedException e) { return false; }
            });
            check("redisson: topic 跨客户端发布 / 订阅", () -> {
                RTopic ta = A.getTopic("tp"), tb = B.getTopic("tp");
                CountDownLatch l = new CountDownLatch(1);
                AtomicReference<String> got = new AtomicReference<>();
                tb.addListener(String.class, (ch, msg) -> { got.set(msg); l.countDown(); });
                ta.publish("ping");
                try { return l.await(3, TimeUnit.SECONDS) && "ping".equals(got.get()); } catch (InterruptedException e) { return false; }
            });
            A.shutdown(); B.shutdown();
        }

        System.out.println();
        int bad = 0;
        for (String[] r : results) {
            if (!r[0].equals("PASS")) bad++;
            System.out.printf("%-6s %-62s %8s  %s%n", r[0], r[1], r[2], r[3]);
        }
        System.out.println("\n合计 " + results.size() + " 项，未通过 " + bad + " 项");
        cf.destroy();
        System.exit(bad == 0 ? 0 : 1);
    }
}
