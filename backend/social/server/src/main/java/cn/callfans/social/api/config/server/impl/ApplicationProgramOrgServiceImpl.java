package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.ApplicationProgramOrg;
import cn.callfans.social.api.config.server.mapper.ApplicationProgramOrgMapper;
import cn.callfans.social.api.config.api.service.IApplicationProgramOrgService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

@Slf4j
public class ApplicationProgramOrgServiceImpl extends ServiceImpl<ApplicationProgramOrgMapper, ApplicationProgramOrg> implements IApplicationProgramOrgService {

}
