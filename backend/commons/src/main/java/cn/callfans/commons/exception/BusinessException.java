package cn.callfans.commons.exception;

import cn.callfans.commons.core.domain.model.ParamErrorDetail;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@EqualsAndHashCode(callSuper = true)
@Data
public class BusinessException extends RuntimeException{

    private String errorCode;

    private String errorMessage;

    private List<ParamErrorDetail> details;

    public BusinessException(String errorMessage) {
        super(errorMessage);
        this.errorMessage = errorMessage;
    }

    public BusinessException(String errorMessage, List<ParamErrorDetail> details) {
        super(errorMessage);
        this.errorMessage = errorMessage;
        this.details = details;
    }

    public BusinessException() {
        super();
    }

    @Override
    public Throwable fillInStackTrace() {
        return this;
    }

}
