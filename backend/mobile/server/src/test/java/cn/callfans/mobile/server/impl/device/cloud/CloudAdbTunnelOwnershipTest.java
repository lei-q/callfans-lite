package cn.callfans.mobile.server.impl.device.cloud;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 云机 ADB 隧道归属租约单元测试。
 *
 * @author everyBody
 */
class CloudAdbTunnelOwnershipTest {

    private CloudAdbTunnelOwnership ownership;

    private StringRedisTemplate redisTemplate;

    private ValueOperations<String, String> valueOperations;

    @BeforeEach
    void setUp() throws Exception {
        ownership = new CloudAdbTunnelOwnership();
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        setField(ownership, "stringRedisTemplate", redisTemplate);
        setField(ownership, "ownerLeaseMs", 120_000L);
    }

    @Test
    @DisplayName("锁还没人占时，本实例拿到归属")
    void acquiresWhenFree() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        assertTrue(ownership.tryOwn("P1"));
    }

    @Test
    @DisplayName("锁在别人手里时，本实例不接管这台云机")
    void doesNotStealForeignLock() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        when(valueOperations.get(anyString())).thenReturn("other-host/1/abcdef");

        assertFalse(ownership.tryOwn("P1"));
    }

    @Test
    @DisplayName("锁本来就是自己的时续期，仍然算自己拥有")
    void renewsOwnLock() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        when(valueOperations.get(anyString())).thenReturn(ownership.getInstanceId());
        when(redisTemplate.expire(anyString(), any(Duration.class))).thenReturn(true);

        assertTrue(ownership.tryOwn("P1"));
    }

    @Test
    @DisplayName("Redis 不可用时放行，不能因为协调机制故障把 ADB 弄挂")
    void failsOpenWhenRedisDown() {
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RuntimeException("redis 连不上"));

        assertTrue(ownership.tryOwn("P1"));
    }

    private static void setField(Object target, String field, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }
}
