package cn.callfans.social.api.config.api.dto.task;

import cn.callfans.social.api.config.api.typehandler.MapJsonTypeHandler;
import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.type.JdbcType;

import java.util.HashMap;
import java.util.Map;
public class SystemTaskUpdateDTO extends HashMap<String,Object> {
    /**
     * 任务id
     */
    private String id;
    public String getId() {
        if (null != this.get("id")) {
            return this.get("id").toString();
        }
        return null;
    }

    /**
     * 应用功能id
     */
    private String programId;
    public String getProgramId() {
        if (null != this.get("programId")) {
            return this.get("programId").toString();
        }
        return null;
    }
    /**
     * 任务数据
     */
    @Getter
    @Setter
    @TableField(typeHandler = MapJsonTypeHandler.class, jdbcType = JdbcType.JAVA_OBJECT)
    private Map<String,Object> taskData;
}
