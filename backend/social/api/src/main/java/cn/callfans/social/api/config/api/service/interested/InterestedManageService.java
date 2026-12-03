package cn.callfans.social.api.config.api.service.interested;

import cn.callfans.social.api.config.api.dto.interes.InterestedQueryDTO;
import cn.callfans.social.api.config.api.vo.InterestedVo;
import com.baomidou.mybatisplus.core.metadata.IPage;

/**
 * @描述：个人兴趣服务
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月11日 11:50
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface InterestedManageService {

    IPage<InterestedVo> interestedPage(InterestedQueryDTO interestedQueryDTO);
}
