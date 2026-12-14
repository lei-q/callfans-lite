package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/** 测试辅助：假的 OpenAI 兼容服务（按脚本回复并记录请求）+ 假的平台接口。 */
final class AiBotTestSupport {
    static final ObjectMapper J = new ObjectMapper();
    private AiBotTestSupport() { }

    /** 本地假模型服务：每次请求弹出脚本里的下一条回复；记录收到的 Authorization 和请求体。 */
    static final class FakeLlm implements AutoCloseable {
        final HttpServer server;
        final ConcurrentLinkedQueue<String> script = new ConcurrentLinkedQueue<>();
        final List<String> requests = new ArrayList<>();
        final List<String> authHeaders = new ArrayList<>();
        volatile int forcedStatus = 0;
        volatile String forcedBody = "";

        FakeLlm() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", ex -> {
                synchronized (requests) {
                    requests.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                    authHeaders.add(ex.getRequestHeaders().getFirst("Authorization"));
                }
                String out = forcedStatus != 0 ? forcedBody : script.poll();
                int status = forcedStatus != 0 ? forcedStatus : (out == null ? 500 : 200);
                if (out == null) out = "{\"error\":\"script exhausted\"}";
                byte[] b = out.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(status, b.length);
                ex.getResponseBody().write(b);
                ex.close();
            });
            server.start();
        }

        String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1"; }
        int callCount() { synchronized (requests) { return requests.size(); } }
        @Override public void close() { server.stop(0); }

        FakeLlm say(String content) { script.add(reply(content)); return this; }
        /** 一条带工具调用的回复：calls 形如 {"find_devices", "{\"ip\":\"1.2.3.4\"}"} */
        FakeLlm call(String... nameArgsPairs) {
            ObjectNode root = J.createObjectNode();
            ObjectNode msg = root.putArray("choices").addObject().putObject("message");
            msg.put("role", "assistant").putNull("content");
            ArrayNode tc = msg.putArray("tool_calls");
            for (int i = 0; i < nameArgsPairs.length; i += 2) {
                ObjectNode c = tc.addObject();
                c.put("id", "call_" + script.size() + "_" + i).put("type", "function");
                c.putObject("function").put("name", nameArgsPairs[i]).put("arguments", nameArgsPairs[i + 1]);
            }
            script.add(root.toString());
            return this;
        }
        static String reply(String content) {
            ObjectNode root = J.createObjectNode();
            root.putArray("choices").addObject().putObject("message").put("role", "assistant").put("content", content);
            return root.toString();
        }
    }

    interface Handler { JsonNode handle(String method, String path, JsonNode body); }

    /** 假的平台接口：记录所有调用，按路径返回预置数据。 */
    static final class FakePlatform implements PlatformApi {
        final List<String> calls = new ArrayList<>();
        final List<JsonNode> bodies = new ArrayList<>();
        String deviceName = "dev-a";
        static final String FORM = "[{\"prop\":\"seconds\",\"label\":\"养号时长(s)\",\"type\":\"inputNumber\",\"required\":true,\"min\":1,\"max\":99999,\"precision\":0,\"status\":\"enable\"},{\"prop\":\"like_prob\",\"label\":\"点赞概率(%)\",\"type\":\"inputNumber\",\"required\":false,\"min\":1,\"max\":100,\"precision\":0,\"defaultValue\":\"30\",\"status\":\"enable\"},{\"prop\":\"ai\",\"label\":\"是否AI模型\",\"type\":\"select\",\"required\":false,\"options\":[{\"name\":\"1\",\"content\":\"是\"},{\"name\":\"0\",\"content\":\"否\"}],\"status\":\"enable\"},{\"prop\":\"search_word\",\"label\":\"搜索关键词\",\"type\":\"textarea\",\"required\":false,\"maxLength\":100,\"status\":\"enable\"},{\"prop\":\"pic\",\"label\":\"图片\",\"type\":\"uploadFile\",\"required\":false,\"status\":\"enable\"}]";

        @Override
        public JsonNode call(String method, String path, JsonNode body) {
            calls.add(method + " " + path);
            bodies.add(body);
            try {
                if (path.startsWith("/social/application/management/page")) return page("{\"id\":\"1\",\"applicationName\":\"TikTok\"}", "{\"id\":\"2\",\"applicationName\":\"Instagram\"}");
                if (path.startsWith("/social/device/page"))
                    return page(J.createObjectNode().put("deviceId", "101").put("deviceIp", "172.25.1.21").put("deviceAliases", deviceName).put("deviceStatus", "ON").toString());
                if (path.startsWith("/social/account/list")) {
                    if (body != null && body.has("accountIds")) {
                        String id = body.get("accountIds").get(0).asText();
                        return page(acct(id, switch (id) { case "201" -> "first_acc"; case "202" -> "second_acc"; default -> "third_acc"; }, ""));
                    }
                    return page(acct("201", "first_acc", ""), acct("202", "second_acc", ""), acct("203", "third_acc", ""));
                }
                if (path.startsWith("/social/dynamic/form/page"))
                    return page("{\"id\":\"301\",\"programName\":\"养号\",\"programCategory\":\"YH\"}", "{\"id\":\"302\",\"programName\":\"发帖\",\"programCategory\":\"FT\"}");
                if (path.startsWith("/social/dynamic/form/301")) { ObjectNode n = (ObjectNode) J.readTree("{\"id\":\"301\",\"programName\":\"养号\",\"programCategory\":\"YH\",\"applicationManagementId\":\"1\"}"); n.set("form", J.readTree(FORM)); return n; }
                if (path.startsWith("/social/dynamic/form/")) return J.nullNode();
                if (method.equals("PUT") && path.equals("/social/account/bind")) return J.nullNode();
                if (method.equals("POST") && path.equals("/social/task")) return J.readTree("{\"id\":\"9001\"}");
                if (method.equals("POST") && path.equals("/social/task/page"))
                    return page(J.createObjectNode().put("id", "9001").put("title", "养号").put("appName", "TikTok")
                            .put("taskStatus", "FAIL").put("taskStatusEnum", "FAIL").put("failReason", "设备离线")
                            .put("deviceIp", "172.25.1.21").put("createTime", "2026-12-14 10:00:00").toString());
                if (method.equals("GET") && path.equals("/social/task/9001"))
                    return J.readTree("{\"id\":\"9001\",\"title\":\"养号\",\"appName\":\"TikTok\",\"taskStatus\":\"FAIL\",\"taskStatusEnum\":\"FAIL\","
                            + "\"failReason\":\"设备离线\",\"deviceIps\":[\"172.25.1.21\"],\"taskData\":{\"seconds\":10}}");
                if (method.equals("POST") && path.equals("/social/task/log"))
                    return page(J.createObjectNode().put("id", "l1").put("deviceIp", "172.25.1.21")
                            .put("taskStatus", "FAIL").put("failReason", "设备离线").put("rpaTaskId", "rpa-1").toString());
                if (method.equals("GET") && path.startsWith("/cloud/rpa/v1/jobs/tasklog"))
                    return J.readTree("{\"log\":\"line1\\nline2\",\"finished\":true,\"found\":true}");
                if (method.equals("POST") && path.equals("/social/task/perform")) return J.nullNode();
            } catch (IOException e) { throw new RuntimeException(e); }
            throw new ToolException("fake: unexpected " + method + " " + path);
        }

        private static String acct(String id, String name, String ip) {
            return J.createObjectNode().put("id", id).put("appAccount", name).put("nickName", "nick-" + name).put("appName", "TikTok")
                    .put("deviceIp", ip).put("accountPasswd", "SECRET-PASSWORD").put("emailPasswd", "SECRET-MAILPW").toString();
        }

        private static JsonNode page(String... recs) throws IOException {
            ObjectNode o = J.createObjectNode();
            ArrayNode a = o.putArray("records");
            for (String r : recs) a.add(J.readTree(r));
            return o;
        }

        long writes() { return calls.stream().filter(c -> c.startsWith("PUT ") || (c.startsWith("POST /social/task"))).count(); }
    }

    static AiModelStore storeWithModel(java.nio.file.Path home, String baseUrl, String key) throws IOException {
        AiModelStore store = new AiModelStore(home);
        AiModelStore.Config c = new AiModelStore.Config();
        AiModelStore.Model m = new AiModelStore.Model();
        m.id = "m1"; m.name = "test"; m.baseUrl = baseUrl; m.model = "gpt-test"; m.apiKey = key;
        c.models.add(m); c.activeId = "m1";
        store.save(c);
        return store;
    }
}
