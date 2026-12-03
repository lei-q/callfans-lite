package cn.callfans.social.api.config.server.forest.vo.rpa;

import lombok.Data;

/**
 * 作业执行结果
 * @author lay
 */
@Data
public class JobResultVo<T>  extends RpaVo{
    private static final long serialVersionUID = 1L;
    private String state;
    private T data;
    private String msg;


    public boolean waiting(){
        return State.WAITING.equals(state);
    }
    public boolean running(){
        return State.RUNNING.equals(state);
    }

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
}
