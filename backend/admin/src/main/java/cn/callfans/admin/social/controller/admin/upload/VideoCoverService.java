package cn.callfans.admin.social.controller.admin.upload;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.gy.oss.OssUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class VideoCoverService {
    private final OssUtil ossUtil;
    private final String ffmpeg;
    private final Semaphore permits = new Semaphore(2, true);
    private final Cache<CoverKey, byte[]> covers = Caffeine.newBuilder()
            .maximumSize(128)
            .expireAfterAccess(Duration.ofMinutes(30))
            .build();

    public VideoCoverService(OssUtil ossUtil, @Value("${material.cover.ffmpeg:ffmpeg}") String ffmpeg) {
        this.ossUtil = ossUtil;
        this.ffmpeg = ffmpeg;
    }

    byte[] getCover(String bucket, String name, String etag, String format) throws Exception {
        CoverKey key = new CoverKey(bucket, name, etag);
        byte[] cached = covers.getIfPresent(key);
        if (cached != null) return cached;

        if (!permits.tryAcquire(15, TimeUnit.SECONDS)) {
            throw new IOException("Video cover workers are busy");
        }
        try {
            cached = covers.getIfPresent(key);
            if (cached != null) return cached;
            byte[] cover = generateCover(bucket, name, format);
            covers.put(key, cover);
            return cover;
        } finally {
            permits.release();
        }
    }

    private byte[] generateCover(String bucket, String name, String format) throws Exception {
        Path source = Files.createTempFile("material-cover-input-", ".video");
        Path cover = null;
        try {
            try (InputStream stream = ossUtil.getObject(bucket, name)) {
                Files.copy(stream, source, StandardCopyOption.REPLACE_EXISTING);
            }
            cover = Files.createTempFile("material-cover-output-", ".jpg");
            Process process = new ProcessBuilder(
                    ffmpeg, "-nostdin", "-loglevel", "error", "-y",
                    "-protocol_whitelist", "file", "-f", format, "-threads", "1",
                    "-i", source.toString(), "-map", "0:v:0", "-frames:v", "1",
                    "-vf", "scale=320:320:force_original_aspect_ratio=decrease",
                    "-threads", "1", "-q:v", "4", "-f", "image2pipe", "-c:v", "mjpeg", "pipe:1")
                    .redirectOutput(cover.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            try {
                if (!process.waitFor(15, TimeUnit.SECONDS) || process.exitValue() != 0
                        || Files.size(cover) == 0) {
                    throw new IOException("Could not generate a video cover");
                }
                return Files.readAllBytes(cover);
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        } finally {
            deleteTemporaryFile(cover);
            deleteTemporaryFile(source);
        }
    }

    private void deleteTemporaryFile(Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("Could not remove a temporary video cover file", e);
        }
    }

    private record CoverKey(String bucket, String name, String etag) {}
}
