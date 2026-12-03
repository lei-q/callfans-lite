package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.ApplicationScript;
import cn.callfans.social.api.config.server.mapper.ApplicationScriptMapper;
import cn.callfans.social.api.config.api.service.IApplicationScriptService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 应用话术表 服务实现类
 * </p>
 *
 * @author Harman/Kardon
 * @since 2024-07-31
 */
@Service
@DS(DB.CS)

public class ApplicationScriptServiceImpl extends ServiceImpl<ApplicationScriptMapper, ApplicationScript> implements IApplicationScriptService {

}
