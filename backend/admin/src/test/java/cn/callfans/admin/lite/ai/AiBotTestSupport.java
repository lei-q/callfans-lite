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
        final java.util.Set<String> envInstalled = new java.util.HashSet<>();
        int envConfigured = 0;
        int adbRestarts = 0;
        int projectionRecoveries = 0;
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
                if (method.equals("POST") && path.equals("/platform/asset/proxy/page")) {
                    String q = body == null ? "" : body.path("proxy").asText("");
                    if (q.isEmpty() || "204.1.93.3".contains(q) || "proxy-us".contains(q) || "p1".equals(q)) {
                        ObjectNode proxy = J.createObjectNode().put("proxyId", "501").put("ip", "204.1.93.3").put("proxyLinkIp", "204.1.93.3")
                                .put("proxyLinkPort", "1080").put("area", "US").put("agreementName", "SOCKS5")
                                .put("networkStatus", "LEISURE").put("networkStatusName", "空闲").put("operationStatus", false)
                                .put("remark", "proxy-us").put("username", "proxyuser").put("password", "PROXYSECRET")
                                .put("link", "socks5://proxyuser:PROXYSECRET@204.1.93.3:1080");
                        proxy.putArray("deviceIp");
                        return page(proxy.toString());
                    }
                    return page();
                }
                if (method.equals("POST") && path.equals("/platform/asset/enable")) return J.nullNode();
                if (method.equals("PUT") && path.equals("/social/mobile-network/bind")) return J.nullNode();
                if (method.equals("GET") && path.startsWith("/social/demo/"))
                    return J.readTree("{\"ok\":\"yes\",\"password\":\"SECRETPW\",\"username\":\"proxyuser\","
                            + "\"networkLink\":\"socks5://u:TOPSECRET@1.2.3.4:1080\",\"nested\":{\"apiKey\":\"SECRETKEY\"}}");
                if (method.equals("POST") && path.equals("/social/demo/remark")) return J.readTree("{\"result\":\"remarked\"}");
                if (method.equals("DELETE") && path.equals("/social/demo/remove")) return J.readTree("{\"deleted\":true}");
                if (method.equals("GET") && path.equals("/lite/env/check")) {
                    ArrayNode items = J.createArrayNode();
                    for (String[] d : new String[][]{{"adb", "adb（Android 调试桥）", "连接真机需要"}, {"node", "Node.js", "安装 Appium 需要"},
                            {"appium", "Appium", "执行脚本任务需要"}, {"python", "Python 脚本环境", "执行自动化脚本需要"}}) {
                        ObjectNode o = items.addObject();
                        boolean installed = envInstalled.contains(d[0]);
                        o.put("key", d[0]).put("name", d[1]).put("required", true).put("installed", installed)
                                .put("version", installed ? "1.0" : "").put("detail", installed ? "/fake/" + d[0] : d[2])
                                .put("canInstall", true).put("guide", "点击安装 " + d[1]);
                    }
                    ObjectNode out = J.createObjectNode();
                    ArrayNode missing = out.putArray("missingRequired");
                    for (JsonNode it : items) if (!it.path("installed").asBoolean(false) && it.path("required").asBoolean(false)) missing.add(it.path("key").asText());
                    out.set("items", items);
                    return out;
                }
                if (path.startsWith("/lite/env/install/")) {
                    String key = path.substring("/lite/env/install/".length());
                    if (key.contains("?")) key = key.substring(0, key.indexOf('?'));
                    if (method.equals("POST")) envInstalled.add(key);
                    ObjectNode job = J.createObjectNode().put("state", "done")
                            .put("message", key + " 安装完成，已自动配置环境变量，请重启应用后生效")
                            .put("restartRequired", true);
                    job.putArray("log").add("正在下载 " + key).add("安装完成");
                    return job;
                }
                if (method.equals("POST") && path.equals("/lite/env/configure")) {
                    envConfigured++;
                    ObjectNode conf = J.createObjectNode().put("message", "环境变量已配置，请重启应用后生效").put("restartRequired", true);
                    conf.putObject("vars").put("ANDROID_HOME", "/fake/sdk");
                    conf.putArray("pathDirs").add("/fake/adb/bin");
                    return conf;
                }
                if (method.equals("GET") && path.equals("/lite/diagnostics/system"))
                    return J.readTree("{\"os\":\"Mac OS X\",\"arch\":\"aarch64\",\"backendPort\":13200,\"diskFreeMb\":2048,\"homeWritable\":true,\"processEnv\":{\"PATH\":\"/usr/bin\"},\"runtimeEnvPlan\":{\"vars\":{},\"pathDirs\":[]}}");
                if (method.equals("GET") && path.startsWith("/lite/diagnostics/logs")) {
                    ObjectNode o = J.createObjectNode().put("exists", true).put("lineCount", 2);
                    o.put("text", "line1\nERROR password=SECRET log line");
                    return o;
                }
                if (method.equals("GET") && path.equals("/lite/diagnostics/adb")) {
                    if (!envInstalled.contains("adb")) return J.createObjectNode().put("adbInstalled", false);
                    return J.createObjectNode().put("adbInstalled", true).put("adbPath", "/fake/adb/adb").put("dedicatedPort", 15037)
                            .put("devicesOutput", "List of devices attached\nSER1 offline");
                }
                if (method.equals("POST") && path.equals("/lite/diagnostics/adb/restart")) {
                    adbRestarts++;
                    return J.createObjectNode().put("message", "adb 服务已重启").put("devicesOutput", "List of devices attached\nSER1 device");
                }
                if (method.equals("GET") && path.startsWith("/lite/diagnostics/projection")) {
                    ObjectNode o = J.createObjectNode();
                    o.putObject("adb").put("installed", true).put("adbPath", "/fake/adb/adb").put("devicesOutput", "List of devices attached\nSER1 offline");
                    ObjectNode st = o.putObject("streams");
                    st.put("activeSessions", 1).put("maxStreams", 8).putArray("sessions").addObject()
                            .put("serial", "SER1").put("viewers", 1).put("closed", false).put("serverAlive", false);
                    o.putObject("device").put("deviceId", 101).put("serial", "SER1").put("available", false).put("error", "设备离线");
                    o.put("recentProjectionLogs", "实时投屏已停止：SER1\nscrcpy 服务端启动失败");
                    return o;
                }
                if (method.equals("POST") && path.equals("/lite/diagnostics/projection/recover")) {
                    projectionRecoveries++;
                    ObjectNode o = J.createObjectNode();
                    o.put("success", true).put("streamsClosed", 1).put("adbRestarted", true).put("screenshotOk", true)
                            .put("failureReason", "").put("message", "投屏环境已重置，请重新打开投屏确认");
                    o.putArray("actions").add("关闭了 1 路投屏会话").add("已重启 adb 服务").add("设备截图校验通过");
                    o.putObject("device").put("deviceId", 101).put("serial", "SER1").put("available", true).put("screenshotOk", true);
                    return o;
                }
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
