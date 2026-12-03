package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 「建立通道时撞 409「ADB 状态或执行版本冲突」」的单元测试。
 * <p>
 * 平台的幂等重放会把上一次那条（已经被取消掉的）会话原样返回：这条会话没有密码，
 * 重签凭据也会被平台 409 拒掉。不换幂等标识重新申请，这台云机就会一轮接一轮地
 * 撞同一个 409，建立记录表里全是「建立异常」。
 *
 * @author everyBody
 */
class CloudAdbTunnelCreateConflictTest {

    /**
     * 平台拒绝时的报文
     */
    private static final String CONFLICT = "云平台接口调用失败，HTTP 状态码 409："
            + "{\"code\":409604801,\"message\":\"ADB 状态或执行版本冲突\"}";

    /**
     * 云机业务编号
     */
    private static final String PHONE = "P1";

    private CloudAdbTunnelManager manager;

    private CloudAdbSessionService sessionService;

    /**
     * 每次创建会话用过的幂等标识
     */
    private final List<String> idempotencyKeys = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        manager = new CloudAdbTunnelManager();
        sessionService = mock(CloudAdbSessionService.class);
        setField(manager, "sessionService", sessionService);
        setField(manager, "tunnelLogService", mock(CloudAdbTunnelLogService.class));
        // 这个类专测老同步接口（/open-api/adb-sessions）的幂等标识语义，
        // 异步接口（34001）没有幂等标识，所以显式跑在 sync 模式
        setField(manager, "createApi", "sync");
        when(sessionService.parseTime(anyString())).thenReturn(null);
        when(sessionService.interruptSession(anyString())).thenReturn(new cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem());
        when(sessionService.cancelSession(anyString())).thenReturn(new cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem());
    }

    @Test
    @DisplayName("幂等重放命中已作废的旧会话时，换一个幂等标识重新申请")
    void createAgainWithNewKeyWhenReplaySessionCannotBeRenewed() throws Exception {
        // 第一次：平台幂等重放了上一条已作废的会话，没有密码
        when(sessionService.createSession(anyString(), anyInt(), anyInt(), anyBoolean(), anyString()))
                .thenAnswer(invocation -> {
                    idempotencyKeys.add(invocation.getArgument(4));
                    return idempotencyKeys.size() == 1 ? credentials("9001", null) : credentials("9003", "pwd");
                });
        // 对已作废的会话重签凭据，平台 409 拒绝
        when(sessionService.renewCredentials("9001")).thenThrow(new BusinessException(CONFLICT));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9003", tunnel.getSessionId());
        assertEquals(2, idempotencyKeys.size());
        // 两次申请的幂等标识必须不同，否则还是命中同一条已作废的会话
        assertNotEquals(idempotencyKeys.get(0), idempotencyKeys.get(1));
    }

    @Test
    @DisplayName("创建会话直接被平台 409 拒绝时，换一个幂等标识重试一次")
    void retryCreateWithNewKeyWhenPlatformRejectsCreate() throws Exception {
        when(sessionService.createSession(anyString(), anyInt(), anyInt(), anyBoolean(), anyString()))
                .thenAnswer(invocation -> {
                    idempotencyKeys.add(invocation.getArgument(4));
                    if (idempotencyKeys.size() == 1) {
                        throw new BusinessException(CONFLICT);
                    }
                    return credentials("9003", "pwd");
                });

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9003", tunnel.getSessionId());
        assertEquals(2, idempotencyKeys.size());
        assertNotEquals(idempotencyKeys.get(0), idempotencyKeys.get(1));
    }

    @Test
    @DisplayName("作废一条会话之后，下一次申请用新的幂等标识")
    void useNewIdempotencyKeyAfterSessionCancelled() throws Exception {
        when(sessionService.createSession(anyString(), anyInt(), anyInt(), anyBoolean(), anyString()))
                .thenAnswer(invocation -> {
                    idempotencyKeys.add(invocation.getArgument(4));
                    return credentials("900" + idempotencyKeys.size(), "pwd");
                });

        CloudAdbTunnel tunnel = invokeBuildSession();
        assertEquals("9001", tunnel.getSessionId());

        // 作废旧会话重建：旧会话被取消之后，幂等标识必须换掉，
        // 否则平台会把这条已作废的会话原样重放回来
        invokeBuildSession(tunnel, true);

        assertEquals(2, idempotencyKeys.size());
        assertNotEquals(idempotencyKeys.get(0), idempotencyKeys.get(1));
    }

    @Test
    @DisplayName("平台确实拒绝了两次时，原始异常照常抛出，不无限重试")
    void giveUpWhenPlatformKeepsRejecting() {
        when(sessionService.createSession(anyString(), anyInt(), anyInt(), anyBoolean(), anyString()))
                .thenAnswer(invocation -> {
                    idempotencyKeys.add(invocation.getArgument(4));
                    throw new BusinessException(CONFLICT);
                });

        BusinessException e = org.junit.jupiter.api.Assertions.assertThrows(
                BusinessException.class, () -> invokeBuildSessionUnchecked());

        assertTrue(e.getMessage().contains("409604801"));
        // 只重试一次
        assertEquals(2, idempotencyKeys.size());
    }

    /**
     * 造一份会话凭据。
     *
     * @param id       会话编号
     * @param password 密码，为 null 表示平台幂等重放没有返回密码
     * @return 凭据
     */
    private static CloudAdbCredentials credentials(String id, String password) {
        CloudAdbCredentials credentials = new CloudAdbCredentials();
        credentials.setId(id);
        credentials.setUsername("adb_" + id);
        credentials.setPassword(password);
        return credentials;
    }

    private CloudAdbTunnel invokeBuildSession() throws Exception {
        return invokeBuildSession(new CloudAdbTunnel(PHONE, "127.0.0.1", 5555), false);
    }

    private CloudAdbTunnel invokeBuildSession(CloudAdbTunnel tunnel, boolean forceNewSession) throws Exception {
        Method method = CloudAdbTunnelManager.class
                .getDeclaredMethod("buildSession", CloudAdbTunnel.class, String.class, boolean.class);
        method.setAccessible(true);
        method.invoke(manager, tunnel, "INITIAL", forceNewSession);
        return tunnel;
    }

    private CloudAdbTunnel invokeBuildSessionUnchecked() {
        try {
            return invokeBuildSession();
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException(e.getCause());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void setField(Object target, String field, Object value) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field f = type.getDeclaredField(field);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(field);
    }
}
