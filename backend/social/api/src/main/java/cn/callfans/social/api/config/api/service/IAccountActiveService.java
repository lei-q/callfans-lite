package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.account.AccountActiveQueryDTO;
import cn.callfans.social.api.config.api.vo.AccountActiveVO;
import cn.callfans.social.api.config.api.entities.AccountActive;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface IAccountActiveService extends IService<AccountActive> {
    /**
     * 根据id查询账号活跃度信息
     * @param accountActiveQueryDTO 账号id
     * @return 结果
     */
    List<AccountActiveVO> findAccountActive(AccountActiveQueryDTO accountActiveQueryDTO);
}
