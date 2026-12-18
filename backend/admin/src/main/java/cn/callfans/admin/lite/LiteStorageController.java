package cn.callfans.admin.lite;

import com.gy.oss.OssUtil;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.HandlerMapping;
import jakarta.servlet.http.HttpServletRequest;

import java.io.InputStream;
import java.nio.file.Files;

/**
 * 本地存储的签名下载入口：{@code /lite/storage/<桶>/<对象>?exp=&sig=}，签名由 OssUtil#getPresignedObjectUrl 生成。
 * <p>
 * 支持 HTTP Range（206）：任务录屏（mp4）在 &lt;video&gt; 里拖动进度条时需要，普通下载带 Range 也能断点续传。
 */
@RestController
public class LiteStorageController {
    private final OssUtil oss;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.ClusterJobRouter clusterRouter;

    public LiteStorageController(OssUtil oss) { this.oss = oss; }

    @GetMapping("/lite/storage/{bucket}/**")
    public void download(@PathVariable String bucket, @RequestParam long exp, @RequestParam String sig,
                         @RequestHeader(value = "Range", required = false) String range,
                         HttpServletRequest req, HttpServletResponse resp) throws Exception {
        String full = (String) req.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
        String object = full.substring(("/lite/storage/" + bucket + "/").length());
        if (oss.isMinio()) { resp.setStatus(HttpStatus.NOT_FOUND.value()); return; }
        if (!oss.verify(bucket, object, exp, sig)) { resp.setStatus(HttpStatus.FORBIDDEN.value()); return; }
        if (!oss.isObjectExist(bucket, object)) {
            // 跨节点任务录屏：本机不落盘，向设备归属节点流式代理（支持 Range）
            if ("task-recordings".equals(bucket) && clusterRouter != null
                    && clusterRouter.isRemoteRecordingObject(object)
                    && clusterRouter.proxyRecordingFile(object, range, resp)) {
                return;
            }
            resp.setStatus(HttpStatus.NOT_FOUND.value());
            return;
        }

        long total = Files.size(oss.resolve(bucket, object));
        resp.setContentType(object.toLowerCase().endsWith(".mp4") ? "video/mp4" : "application/octet-stream");
        resp.setHeader("Accept-Ranges", "bytes");

        if (range != null && range.startsWith("bytes=")) {
            long start = -1, end = -1;
            try {
                String[] parts = range.substring("bytes=".length()).split("-", -1);
                start = Long.parseLong(parts[0].trim());
                end = parts.length > 1 && !parts[1].isBlank() ? Long.parseLong(parts[1].trim()) : total - 1;
            } catch (NumberFormatException ignored) {
                // 落到 416
            }
            if (start < 0 || start >= total || end < start) {
                resp.setStatus(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE.value());
                resp.setHeader("Content-Range", "bytes */" + total);
                return;
            }
            if (end > total - 1) end = total - 1;
            // 单次最多回 8MB：本地实现会把这段读进内存，避免一次请求整个大文件
            long maxChunk = 8L * 1024 * 1024;
            if (end - start + 1 > maxChunk) end = start + maxChunk - 1;
            long len = end - start + 1;
            resp.setStatus(HttpStatus.PARTIAL_CONTENT.value());
            resp.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + total);
            resp.setContentLengthLong(len);
            try (InputStream in = oss.getObject(bucket, object, start, len)) { in.transferTo(resp.getOutputStream()); }
            return;
        }

        resp.setContentLengthLong(total);
        try (InputStream in = oss.getObject(bucket, object)) { in.transferTo(resp.getOutputStream()); }
    }
}
