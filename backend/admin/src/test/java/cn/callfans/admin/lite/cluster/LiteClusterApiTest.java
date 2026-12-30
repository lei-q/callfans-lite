package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.cluster.LiteClusterServer;
import cn.callfans.commons.local.ISysUserService;
import cn.callfans.framework.web.service.TokenService;
import cn.callfans.framework.web.service.UserDetailsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 集群对外 /team/cluster/** 接口的鉴权与只读权限拦截。 */
class LiteClusterApiTest {
    private MockMvc mvc;
    private LiteClusterPeerService peers;
    private LiteClusterRouteService routes;
    private LiteClusterDeviceService devices;
    private final String goodToken = "good-token-good-token-good-token-1";
    private final String viewToken = "view-token-view-token-view-token-1";

    private LiteClusterPeerService.Peer peer(String nodeId, String permission) {
        return new LiteClusterPeerService.Peer(1, nodeId, "remote", "https://172.25.59.1:13202", ClusterTestSupport.fp('a'),
                "tok", permission, "active", true, System.currentTimeMillis(), 5, null, null, System.currentTimeMillis());
    }

    @BeforeEach
    void setUp() throws Exception {
        LiteClusterIdentity identity = mock(LiteClusterIdentity.class);
        when(identity.nodeId()).thenReturn("node-self-001");
        when(identity.name()).thenReturn("self-node");
        peers = mock(LiteClusterPeerService.class);
        routes = mock(LiteClusterRouteService.class);
        devices = mock(LiteClusterDeviceService.class);
        LiteClusterEventService events = mock(LiteClusterEventService.class);
        LiteClusterServer server = mock(LiteClusterServer.class);
        when(server.isEnabled()).thenReturn(true);
        when(peers.authenticate(goodToken)).thenReturn(peer("node-a-0001", "operate"));
        when(peers.authenticate(viewToken)).thenReturn(peer("node-b-0002", "view"));
        when(peers.selfInfo()).thenReturn(new LiteClusterCodec.NodeInfo("node-self-001", "self-node",
                java.util.List.of("https://127.0.0.1:13202"), ClusterTestSupport.fp('s')));
        when(events.deviceVersion()).thenReturn(7L);
        when(events.deviceHash()).thenReturn("hash-123");
        when(devices.deviceCount()).thenReturn(2);
        when(routes.existsInfo("USB-1")).thenReturn(Map.of("code", 200, "exists", true, "status", "ONLINE", "connectionType", "usb", "deviceName", "Pixel"));
        lenient().when(devices.peerCanAccess(anyString(), anyString())).thenReturn(true);
        lenient().when(devices.isDeviceReadOnly(anyString())).thenReturn(false);

        LiteClusterController controller = new LiteClusterController(identity, peers, routes, devices, events, server);
        ISysUserService userService = mock(ISysUserService.class);
        UserDetailsServiceImpl userDetails = mock(UserDetailsServiceImpl.class);
        TokenService tokenService = mock(TokenService.class);
        LiteClusterDeviceController deviceController = new LiteClusterDeviceController(peers, devices, userService, userDetails, tokenService, 13200);
        mvc = MockMvcBuilders.standaloneSetup(controller, deviceController).build();
    }

    @Test
    void heartbeatRequiresValidClusterTokenAndReturnsDeviceDigest() throws Exception {
        mvc.perform(get("/team/cluster/heartbeat")).andExpect(status().isUnauthorized());
        mvc.perform(get("/team/cluster/heartbeat").header("X-Cluster-Token", "bad-token-bad-token-bad-token-00")).andExpect(status().isUnauthorized());
        mvc.perform(get("/team/cluster/heartbeat").header("X-Cluster-Token", goodToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodeId").value("node-self-001"))
                .andExpect(jsonPath("$.deviceVersion").value(7))
                .andExpect(jsonPath("$.deviceHash").value("hash-123"))
                .andExpect(jsonPath("$.deviceCount").value(2));
    }

    @Test
    void existsAndDeviceApiCheckAuthAndViewPermission() throws Exception {
        mvc.perform(get("/team/cluster/device/USB-1/exists")).andExpect(status().isUnauthorized());
        mvc.perform(get("/team/cluster/device/USB-1/exists").header("X-Cluster-Token", goodToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exists").value(true));

        // 只读节点不能操作设备（input）
        mvc.perform(post("/team/cluster/api/device/USB-1/input").header("X-Cluster-Token", viewToken).contentType("application/json").content("{\"type\":\"key\",\"key\":\"HOME\"}"))
                .andExpect(status().isForbidden());
        verify(devices, never()).findLocalDeviceId(anyString());

        // 只读节点可以取投屏票据（stream-ticket）
        when(devices.findLocalDeviceId("USB-1")).thenReturn(9L);
        // 未真正的本地服务：转发会失败，但至少不是 403（路径参数/权限通过）
        mvc.perform(post("/team/cluster/api/device/USB-1/stream-ticket").header("X-Cluster-Token", viewToken))
                .andExpect(status().is5xxServerError());
    }
}
