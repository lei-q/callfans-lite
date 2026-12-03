package cn.callfans.mobile.server.impl.forest.cmdexec;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 执行结果
 * @author lay
 */
@Data
public class ExecResult {
    public ExecResult(Boolean states){
        this.states = states;
        this.lineResult = new ArrayList<>();
    }
    public ExecResult(Boolean states, String result){
        this.states = states;
        this.result = result;
    }
    public ExecResult(Boolean states, String result, boolean timeout){
        this.states = states;
        this.result = result;
        this.timeout = timeout;
    }

    /**
     * true执行成功，false执行报错
     */
    private Boolean states;

    /**
     * 执行结果
     */
    private String result;

    /**
     * 执行结果 - 按行返回
     */
    private List<String> lineResult;

    /**
     * 是否因超时被强制终止
     */
    private boolean timeout;
}
