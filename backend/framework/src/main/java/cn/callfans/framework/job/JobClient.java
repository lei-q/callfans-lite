package cn.callfans.framework.job;

import cn.callfans.framework.job.req.JobInfo;
import com.dtflys.forest.annotation.*;
import com.dtflys.forest.http.ForestResponse;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@BaseRequest(baseURL = "#{callfans.job.admin.addresses}")
public interface JobClient {


    @Post(url = "/jobinfo/add", connectTimeout = 10000, readTimeout = 15000)
    ForestResponse add(@Body Map<String, Object> formData, @Header("cookie") String cookie);

    @Post(url = "/jobinfo/update", connectTimeout = 10000, readTimeout = 15000)
    ForestResponse update(@Body Map<String, Object> formData, @Header("cookie") String cookie);

    @Post(url = "/jobinfo/start", connectTimeout = 10000, readTimeout = 15000)
    ForestResponse start(@Body Map<String, Object> formData, @Header("cookie") String cookie);

    @Post(url = "/jobinfo/remove", connectTimeout = 10000, readTimeout = 15000)
    ForestResponse remove(@Body Map<String, Object> formData, @Header("cookie") String cookie);

    @Post(url = "/jobinfo/stop", connectTimeout = 10000, readTimeout = 15000)
    ForestResponse stop(@Body Map<String, Object> formData, @Header("cookie") String cookie);
}
