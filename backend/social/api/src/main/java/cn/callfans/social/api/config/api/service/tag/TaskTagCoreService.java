package cn.callfans.social.api.config.api.service.tag;


import cn.callfans.social.api.config.api.vo.tag.TaskTagVO;

import java.util.List;

public interface TaskTagCoreService {
    /**
     * 查询任务标签集合
     * @return 任务标签VO列表
     */
    List<TaskTagVO> listTaskTag();
}
