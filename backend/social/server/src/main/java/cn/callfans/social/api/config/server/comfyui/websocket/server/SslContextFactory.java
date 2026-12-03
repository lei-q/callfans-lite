package cn.callfans.social.api.config.server.comfyui.websocket.server;

import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import javax.net.ssl.KeyManagerFactory;
import java.io.*;
import java.security.KeyStore;

@Component
public class SslContextFactory {
    @jakarta.annotation.Resource
    private ApplicationContext applicationContext;

    public SslContext createSslContext() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("JKS");
//        URL resource = SslContextFactory.class.getClassLoader().getResource("wss.jks");
//        resource.getPath()

        keyStore.load(new FileInputStream(readFileFromDependencyJarAsTempFile("wss.jks")), "swift@123".toCharArray());

        KeyManagerFactory keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagerFactory.init(keyStore, "swift@123".toCharArray());
        return SslContextBuilder.forServer(keyManagerFactory).build();
    }

    public File readFileFromDependencyJarAsTempFile(String fileName) {
        Resource resource = applicationContext.getResource("classpath:" + fileName);
        try (InputStream inputStream = resource.getInputStream()) {
            if (inputStream!= null) {
                File tempFile = File.createTempFile("temp", null);
                System.out.println("tempFile.getAbsolutePath() = " + tempFile.getAbsolutePath());
                try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                    byte[] buffer = new byte[1024];
                    int bytesRead;
                    while ((bytesRead = inputStream.read(buffer))!= -1) {
                        fos.write(buffer, 0, bytesRead);
                    }
                    return tempFile;
                }
            } else {
                return null;
            }
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

    public String readFileFromDependencyJar(String fileName) {
        Resource resource = applicationContext.getResource("classpath:" + fileName);
        try (InputStream inputStream = resource.getInputStream()) {
            if (inputStream!= null) {
                byte[] bytes = inputStream.readAllBytes();
                return new String(bytes);
            } else {
                return null;
            }
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }
}
