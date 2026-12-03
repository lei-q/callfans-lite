package cn.callfans.social.api.config.server.impl.dispatch.rhythm;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 特征测试的"金标"文件读写工具。
 * <p>金标由重构前的旧实现生成（环境变量 RHYTHM_GOLDEN_DUMP 指向输出目录时写出），
 * 之后新实现必须与金标逐行一致。
 */
final class GoldenFile {

    private GoldenFile() {
    }

    static Map<String, String> load(String name) throws IOException {
        Map<String, String> map = new LinkedHashMap<>();
        try (InputStream in = GoldenFile.class.getResourceAsStream("/rhythm/" + name)) {
            if (in == null) {
                throw new IllegalStateException("golden file missing: " + name);
            }
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank()) continue;
                int idx = line.indexOf('\t');
                map.put(line.substring(0, idx), line.substring(idx + 1));
            }
        }
        return map;
    }

    /** 若设置了 RHYTHM_GOLDEN_DUMP 则写出并返回 true */
    static boolean dumpIfRequested(String name, Map<String, String> actual) throws IOException {
        String dir = System.getenv("RHYTHM_GOLDEN_DUMP");
        if (dir == null || dir.isBlank()) return false;
        StringBuilder sb = new StringBuilder();
        new TreeMap<>(actual).forEach((k, v) -> sb.append(k).append('\t').append(v).append('\n'));
        Files.writeString(Path.of(dir, name), sb.toString());
        return true;
    }
}
