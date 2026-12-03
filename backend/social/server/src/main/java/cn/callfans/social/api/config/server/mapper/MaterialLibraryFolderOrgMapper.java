package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.entities.MaterialFolder;
import cn.callfans.social.api.config.api.entities.MaterialLibraryFolderOrg;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import java.util.List;

public interface MaterialLibraryFolderOrgMapper extends BaseMapper<MaterialLibraryFolderOrg> {

    List<MaterialFolder> getFolderListAndNum();
}
