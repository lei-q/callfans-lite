package cn.callfans.social.api.config.api.dto.insertion;


import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.ImportDataTask;
import cn.callfans.social.api.config.api.enums.BusinessTypeEnum;
import lombok.Data;

@Data
public class ImportDataTaskPageDTO extends Page<ImportDataTask> {

    /**
     * 操作人
     */
    private String userName;

    /**
     * 业务类型 网络导入/账号导入
     */
    private BusinessTypeEnum businessType;

    /**
     * 任务ID
     */
    private String taskId;


    @Override
    public ImportDataTask toEntity() {
        return super.convert2entity(this, ImportDataTask.class);
    }
}
