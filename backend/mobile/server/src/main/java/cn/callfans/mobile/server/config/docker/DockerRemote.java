//package cn.callfans.mobile.server.config.docker;
//
//import cn.hutool.core.util.StrUtil;
//import cn.hutool.json.JSONUtil;
//import com.github.dockerjava.api.DockerClient;
//import com.github.dockerjava.api.model.AuthConfig;
//import com.github.dockerjava.core.DefaultDockerClientConfig;
//import com.github.dockerjava.core.DockerClientConfig;
//import com.github.dockerjava.core.DockerClientImpl;
//import com.github.dockerjava.httpclient5.ApacheDockerHttpClient;
//import com.github.dockerjava.transport.DockerHttpClient;
//import cn.callfans.commons.utils.bean.http.HttpUtil;
//import lombok.extern.slf4j.Slf4j;
//import org.springframework.beans.factory.annotation.Value;
//import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
//
//import java.io.File;
//import java.io.IOException;
//import java.io.InputStream;
//import java.nio.file.Files;
//import java.time.Duration;
//
///**
// * @author yuhuofei
// * @version 1.0
// * @description 镜像上传工具类
// * @date 2022/6/13 21:19
// */
//@Service
//@DS(DB.CS)//
//@Slf4j
//public class DockerRemote {
//
//
//    @Value("${mobile.docker.env:local}")
//    private String dockerEnv;
//    @Value("${mobile.docker.server.url}")
//    private String dockerServerUrl;
//
//    @Value("${mobile.docker.cert.path:/home/user/.docker/certs}")
//    private String dcokerCertPath;
//
//    @Value("${mobile.registry.user}")
//    private String registryUser;
//
//    @Value("${mobile.registry.pass}")
//    private String registryPass;
//
//    @Value("${mobile.registry.email}")
//    private String registryMail;
//
//    @Value("${mobile.registry.url:https://index.docker.io/v1/}")
//    private String registryUrl;
//
//    //harbor仓库登录用户名
//    @Value("${mobile.harbor.username}")
//    private String harborUserName;
//    //harbor仓库登录密码
//    @Value("${mobile.harbor.password}")
//    private String harborPassWord;
//
//    @Value("${mobile.harbor.address}")
//    private String harborAddress;
//
//    @Value("${mobile.harbor.project:library}")
//    private String harborProject;
//
//    /**
//     * local、remote
//     */
//    private final static String ENV_FLAG_REMOTE = "remote";
//
//    /**
//     * 获取dockerClient对象
//     */
//    public DockerClient getDockerClient() {
//
//        //创建DefaultDockerClientConfig（指定docker服务器的配置）
//
//        DockerClientConfig config;
//        if (StrUtil.equals(dockerEnv, ENV_FLAG_REMOTE)) {
//            config = DefaultDockerClientConfig.createDefaultConfigBuilder()
//                    .withDockerHost(dockerServerUrl)
//                .withDockerTlsVerify(true)
//                .withDockerCertPath(dcokerCertPath)
//                .withRegistryUsername(registryUser)
//                .withRegistryPassword(registryPass)
////                .withRegistryEmail(registryMail)
//                    .withRegistryUrl(registryUrl)
//                    .build();
//        } else {
//             config = DefaultDockerClientConfig.createDefaultConfigBuilder().build();
//        }
//
//        //创建DockerHttpClient
//        DockerHttpClient httpClient = new ApacheDockerHttpClient.Builder()
//                .dockerHost(config.getDockerHost())
//                .maxConnections(100)
//                .connectionTimeout(Duration.ofSeconds(30))
//                .responseTimeout(Duration.ofSeconds(60*5))
//                .sslConfig(config.getSSLConfig())
//                .build();
//
//        //创建DockerClient
//        return DockerClientImpl.getInstance(config, httpClient);
//
//    }
//
//    /**
//     * @param file            镜像文件
//     * @param imageNameAndTag 镜像名称，格式最好是：镜像名:tag
//     */
//    public void uploadImage(File file, String project, String imageNameAndTag) {
//        log.info("上传镜像文件时，传递的参数：{},{},{},{}", file.getAbsolutePath(), imageNameAndTag, harborAddress);
//        try {
//            InputStream inputStream = Files.newInputStream(file.toPath());
//            DockerClient dockerClient = getDockerClient();
//
//            //加载镜像
//            log.info("====开始加载镜像====，{}", inputStream);
//            dockerClient.loadImageCmd(inputStream).exec();
//
//
//            String tag = getTag(imageNameAndTag);
//            // 新标记的镜像名，包含 harbor 地址和 project
//            String imageNew = StrUtil.format("{}/{}/{}", HttpUtil.getIPorDomain(harborAddress), StrUtil.isBlank(project) ? harborProject : project, imageNameAndTag);
//            log.info("重新标记镜像，完整名称：{}", imageNew);
//            dockerClient.tagImageCmd(imageNameAndTag, imageNew, tag).exec();
////
//            //Harbor登录信息
//            AuthConfig autoConfig = new AuthConfig().withRegistryAddress(harborAddress).withUsername(harborUserName).withPassword(harborPassWord);
//            log.info("harbor仓库登录参数：{}", JSONUtil.toJsonStr(autoConfig));
//            log.info("开始推送镜像...");
//            //推送镜像至镜像仓库
////            dockerClient.pushImageCmd(imageNew).withAuthConfig(autoConfig).start().awaitCompletion();
//            dockerClient.pushImageCmd(imageNew).start().awaitCompletion();
//            log.info("成功推送镜像至 harbor 仓库");
//            log.info("开始删除本地镜像...");
//            //push成功后，删除本地加载的镜像
//            dockerClient.removeImageCmd(imageNameAndTag).exec();
//            dockerClient.removeImageCmd(imageNew).exec();
//
//        } catch (InterruptedException | IOException exception) {
//            log.error(exception.getMessage());
//            exception.printStackTrace();
//            throw new RuntimeException(exception);
////            throw new IllegalAccessException(StrUtil.format("推送镜像到镜像仓库异常：{}", exception));
//        }
//    }
//
//
//    public void removeImage(String imageId) {
//        DockerClient dockerClient = getDockerClient();
//        dockerClient.removeImageCmd(imageId).exec();
//    }
//
//
//    /**
//     * 获取 tag
//     *
//     * @param imageNameAndTag
//     * @return
//     */
//    public static String getTag(String imageNameAndTag) {
//        return StrUtil.subAfter(imageNameAndTag, StrUtil.COLON, true);
//    }
//}
//
