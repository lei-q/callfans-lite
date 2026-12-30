package cn.callfans.social.api.config.server.forest.vo.rpa;

import lombok.Data;

import java.lang.reflect.Field;
import java.util.Objects;

/**
 * 流程触发结果
 * @author lay
 */
@Data
public class RunProcessVo<T>  extends RpaVo{
    private static final long serialVersionUID = 1L;
    private Boolean success;
    private T data;
    private String msg;

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }

    /**
     * 状态值
     */
    public class State{
        public static final String WAITING = "Waiting";
        public static final String RUNNING = "Running";
        public static final String SUCCESSFUL = "Successful";
        public static final String CANCELED = "Canceled";
        public static final String FAILED = "Failed";
        public static final String TIMEOUT = "Timeout";

    }

    @Override
    public String getJob_id(){
        if (data == null) {
            return this.job_id;
        }
        try {
            Field job_id = data.getClass().getSuperclass().getDeclaredField("job_id");
            Object o = job_id.get(data);
            if(Objects.nonNull(o)){
                return String.valueOf(o);
            }
        } catch (Exception e) {
            // data 不是 AccountInfoVo 结构（例如失败响应里为空 Map/对象）时回退顶层 job_id
        }

        return this.job_id;
    }
}
