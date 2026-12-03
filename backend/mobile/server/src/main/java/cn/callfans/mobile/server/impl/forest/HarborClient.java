package cn.callfans.mobile.server.impl.forest;

import com.dtflys.forest.annotation.*;
import com.dtflys.forest.http.ForestResponse;
import cn.callfans.mobile.server.impl.forest.rlt.ArtifactInfoRlt;
import org.springframework.stereotype.Component;

@Component
@BaseRequest(baseURL = "${mobile.harbor.base-url}")
public interface HarborClient {

    @Delete(value = "/projects/{project}/repositories/{imageName}",
            headers = {
                    "accept: application/json",
                    "X-Harbor-CSRF-Token: ${mobile.harbor.csrf-token}",
                    "authorization: ${mobile.harbor.authorization}"
            })
    /**
     * 删除镜像
     */
    ForestResponse<Object> deletedImage(@Header("X-Request-Id") String requestId, @Var("project") String project, @Var("imageName") String imageName);


    @Get(value = "/projects/{project}/repositories/{imageName}/artifacts/{tag}?page=1&page_size=1&with_tag=true",
            headers = {
                    "accept: application/json",
                    "X-Harbor-CSRF-Token: ${mobile.harbor.csrf-token}",
                    "authorization: ${mobile.harbor.authorization}"
            })
    /**
     * 获取镜像，包含摘要信息作为镜像不同版本的唯一识别码
     */
    ArtifactInfoRlt getArtifact(@Header("X-Request-Id") String requestId, @Var("project") String project, @Var("imageName") String imageName, @Var("tag") String tag);
}
