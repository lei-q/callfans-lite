package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.PlatformOperationCatalog.Operation;
import cn.callfans.admin.lite.ai.PlatformOperationCatalog.Risk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiSkillControllerTest {
    private static void op(PlatformOperationCatalog catalog, String id, String module, String title) {
        Operation op = new Operation();
        op.id = id;
        op.module = module;
        op.title = title;
        op.method = "GET";
        op.pathTemplate = "/social/demo/" + id;
        op.risk = Risk.READ;
        catalog.add(op);
    }

    @Test
    @SuppressWarnings("unchecked")
    void listDetailToggleDeleteAndLearn(@TempDir Path home) throws Exception {
        PlatformOperationCatalog catalog = new PlatformOperationCatalog();
        op(catalog, "get_demo", "演示模块", "查询演示");
        PlatformMapService maps = new PlatformMapService(catalog, home);
        AiSkillStore store = new AiSkillStore(home);
        AiSkillLearner learner = new AiSkillLearner(catalog, maps, store, (sys, user) -> null);
        AiSkillController controller = new AiSkillController(store, maps, learner);
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("127.0.0.1");

        ResponseEntity<?> listRes = controller.list(req);
        assertEquals(200, listRes.getStatusCode().value());
        Map<String, Object> root = (Map<String, Object>) listRes.getBody();
        assertEquals(200, root.get("code"));
        Map<String, Object> data = (Map<String, Object>) root.get("data");
        List<Map<String, Object>> skills = (List<Map<String, Object>>) data.get("skills");
        assertTrue(skills.size() >= AiSkillStore.BUILTIN_NAMES.size());
        Map<String, Object> snapshot = (Map<String, Object>) data.get("snapshot");
        assertEquals(1, snapshot.get("operationCount"));

        Map<String, Object> detailRoot = (Map<String, Object>) controller.detail("proxy-network", req).getBody();
        Map<String, Object> detail = (Map<String, Object>) detailRoot.get("data");
        assertTrue(String.valueOf(detail.get("body")).contains("代理"));

        ResponseEntity<?> toggle = controller.setEnabled("proxy-network", AiBotTestSupport.J.readTree("{\"enabled\":false}"), req);
        assertEquals(200, toggle.getStatusCode().value());
        assertFalse((Boolean) ((Map<String, Object>) ((Map<String, Object>) toggle.getBody()).get("data")).get("enabled"));

        assertEquals(400, controller.delete("proxy-network", req).getStatusCode().value(), "内置技能不能删除");

        Map<String, Object> learnRoot = (Map<String, Object>) controller.learn(AiBotTestSupport.J.readTree("{}"), req).getBody();
        Map<String, Object> learned = (Map<String, Object>) learnRoot.get("data");
        assertEquals(Boolean.TRUE, learned.get("changed"));
        assertEquals(1, ((Number) learned.get("created")).intValue());
        String autoName = store.all().stream().filter(s -> "auto".equals(s.source)).findFirst().orElseThrow().name;

        Map<String, Object> delRoot = (Map<String, Object>) controller.delete(autoName, req).getBody();
        assertEquals(Boolean.TRUE, ((Map<String, Object>) delRoot.get("data")).get("deleted"));
        assertNull(store.find(autoName));
    }
}
