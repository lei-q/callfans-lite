package cn.callfans.social.api.config.api.vo.post;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

/**
 * 发帖任务上传的文件的结果
 * @author lay
 */
@Data
public class AccountPostTaskUploadVO extends BaseDO{
    private static final long serialVersionUID = 1L;

    /**
     * 访问地址(多个地址，分号隔开)
     */
    public String link;


    public AccountPostTaskUploadVO(){}

    public AccountPostTaskUploadVO(String link){
        this.link = link;
    }


    @Override
    public String toString() {
        return super.toString();
    }
}
