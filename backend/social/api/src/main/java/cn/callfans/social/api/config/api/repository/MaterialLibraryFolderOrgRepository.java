package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.MaterialFolder;
import cn.callfans.social.api.config.api.entities.MaterialLibraryFolderOrg;

import java.util.List;

public interface MaterialLibraryFolderOrgRepository extends BaseRepository<MaterialLibraryFolderOrg>{

    /**
     * 获取全部文件夹及直接与文件夹关联数量
     * @return
     */
    List<MaterialFolder> getFolderTotal();
}
