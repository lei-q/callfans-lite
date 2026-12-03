package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.dto.task.DownloadTaskDTO;
import cn.callfans.social.api.config.api.vo.task.DownloadSystemTaskLogVO;
import cn.callfans.social.api.config.api.entities.SystemTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface SystemTaskMapper extends BaseMapper<SystemTask> {

    List<DownloadSystemTaskLogVO> selectTaskLog(@Param(Constants.WRAPPER) DownloadTaskDTO dto);
}
