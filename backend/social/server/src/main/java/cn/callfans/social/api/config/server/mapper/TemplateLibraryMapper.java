package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import java.util.List;

public interface TemplateLibraryMapper extends BaseMapper<TemplateLibrary> {

    List<TemplateLibrary> selectProductTemplate();
}
