package cn.callfans.admin.lite;

import com.gy.oss.OssUtil;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.HandlerMapping;
import jakarta.servlet.http.HttpServletRequest;

import java.io.InputStream;
import java.nio.file.Files;

/** 本地存储的签名下载入口：{@code /lite/storage/<桶>/<对象>?exp=&sig=}，签名由 OssUtil#getPresignedObjectUrl 生成。 */
@RestController
public class LiteStorageController {
    private final OssUtil oss;

    public LiteStorageController(OssUtil oss) { this.oss = oss; }

    @GetMapping("/lite/storage/{bucket}/**")
    public void download(@PathVariable String bucket, @RequestParam long exp, @RequestParam String sig,
                         HttpServletRequest req, HttpServletResponse resp) throws Exception {
        String full = (String) req.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
        String object = full.substring(("/lite/storage/" + bucket + "/").length());
        if (oss.isMinio()) { resp.setStatus(HttpStatus.NOT_FOUND.value()); return; }
        if (!oss.verify(bucket, object, exp, sig)) { resp.setStatus(HttpStatus.FORBIDDEN.value()); return; }
        if (!oss.isObjectExist(bucket, object)) { resp.setStatus(HttpStatus.NOT_FOUND.value()); return; }
        resp.setContentType("application/octet-stream");
        resp.setContentLengthLong(Files.size(oss.resolve(bucket, object)));
        try (InputStream in = oss.getObject(bucket, object)) { in.transferTo(resp.getOutputStream()); }
    }
}
