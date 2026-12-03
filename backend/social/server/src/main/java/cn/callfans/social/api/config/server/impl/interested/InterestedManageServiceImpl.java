package cn.callfans.social.api.config.server.impl.interested;

import cn.callfans.social.api.config.api.dto.interes.InterestedQueryDTO;
import cn.callfans.social.api.config.api.repository.InterestedRepository;
import cn.callfans.social.api.config.api.service.interested.InterestedManageService;
import cn.callfans.social.api.config.api.vo.InterestedVo;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月11日 13:44
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class InterestedManageServiceImpl implements InterestedManageService {

    private static final Logger logger = LoggerFactory.getLogger(InterestedManageServiceImpl.class);

    @Resource
    private InterestedRepository interestedRepository;

    @Override
    public IPage<InterestedVo> interestedPage(InterestedQueryDTO interestedQueryDTO) {
        logger.info("查询个人兴趣总面板");
        return interestedRepository.pageList(interestedQueryDTO, records ->
                JSONUtil.toBean(JSONUtil.parseObj(records), InterestedVo.class));
    }
}
