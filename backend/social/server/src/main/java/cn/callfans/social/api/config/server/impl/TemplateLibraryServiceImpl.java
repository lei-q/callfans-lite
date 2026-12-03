package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import cn.callfans.social.api.config.server.mapper.TemplateLibraryMapper;
import cn.callfans.social.api.config.api.service.ITemplateLibraryService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

@Slf4j
public class TemplateLibraryServiceImpl extends ServiceImpl<TemplateLibraryMapper, TemplateLibrary> implements ITemplateLibraryService {


}
