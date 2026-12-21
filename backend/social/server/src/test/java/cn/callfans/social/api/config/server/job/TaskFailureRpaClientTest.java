package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.service.task.TaskFailure;
import com.dtflys.forest.config.ForestConfiguration;
import com.dtflys.forest.config.ForestProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TaskFailureRpaClientTest {
    @Test
    void fetchesTaskLogByRpaTaskId() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> request = new AtomicReference<>();
        server.createContext("/", exchange -> {
            request.set(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            byte[] json = "{\"id\":1,\"task\":987,\"log\":\"Adb Connect Error! 192.0.2.15\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, json.length);
            try (var body = exchange.getResponseBody()) {
                body.write(json);
            }
        });
        server.start();
        try {
            var config = ForestConfiguration.createConfiguration();
            config.setProperties(new ForestProperties() {
                @Override
                public String getProperty(String name, String defaultValue) {
                    if (!"callfans.rpa.baseUrl".equals(name)) return defaultValue;
                    return "http://127.0.0.1:" + server.getAddress().getPort() + "/rpa/v1";
                }
            });
            RpaClient client = config.createInstance(RpaClient.class);
            var response = client.getTaskLog("987");
            assertEquals("GET /rpa/v1/jobs/tasklog/?task_id=987", request.get());
            assertEquals("AdbConnectError", TaskFailure.extract(response.content()));
        } finally {
            server.stop(0);
        }
    }
}
