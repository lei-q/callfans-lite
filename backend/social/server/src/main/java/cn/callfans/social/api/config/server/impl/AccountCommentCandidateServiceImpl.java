package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.AccountCommentCandidate;
import cn.callfans.social.api.config.server.mapper.AccountCommentCandidateMapper;
import cn.callfans.social.api.config.api.service.IAccountCommentCandidateService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 评论候选语 服务实现类
 * </p>
 *
 * @author lay
 * @since 2024-05-12
 */
@Service
@DS(DB.CS)

public class AccountCommentCandidateServiceImpl extends ServiceImpl<AccountCommentCandidateMapper, AccountCommentCandidate> implements IAccountCommentCandidateService {

}
