package cn.callfans.social.api.config.api.service.account;

import cn.callfans.social.api.config.api.dto.account.*;
import cn.callfans.social.api.config.api.vo.post.AccountPostTaskDetVO;
import cn.callfans.social.api.config.api.vo.post.AccountPostTaskVO;
import cn.callfans.social.api.config.api.entities.AccountPostTask;
import com.baomidou.mybatisplus.core.metadata.IPage;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public interface AccountPostTaskAdminService {
    AccountPostTaskVO detail(String postSpreadId);

    IPage<AccountPostTaskDetVO> pageDetList(AccountPostTaskDetQueryDTO accountPostTaskDetQueryDTO);

    AccountPostTask savePostTask(AccountPostTaskSaveDTO accountPostTaskDTO);

    /**
     * 根据主表 id 集成查询所有的明细数量
     * @param masterIds
     * @return
     */
    Map<Long, Long> getDetCountByMasterIds(List<Long> masterIds);

    /**
     * 取消
     * @param cancelDTO
     * @return
     */
    Boolean cancel(AccountPostTaskCancelDTO cancelDTO);

    /**
     * 发布
     * @param publishDTO
     * @return
     */
    Boolean publish(AccountPostTaskSaveDTO publishDTO);
    /**
     * 重新发布
     * @param publishDTO
     * @return
     */
    Boolean rePublish(AccountPostTaskPublishDTO publishDTO) throws IOException;

    Boolean deleteBatch(AccountPostTaskDeleteDTO accountPostTaskDeleteDTO);

}
