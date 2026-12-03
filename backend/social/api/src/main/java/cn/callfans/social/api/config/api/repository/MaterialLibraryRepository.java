package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.dto.material.library.MaterialDownloadOrDeleteDTO;
import cn.callfans.social.api.config.api.dto.material.library.MaterialLibraryPageDTO;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;

public interface MaterialLibraryRepository extends BaseRepository<MaterialLibrary>{

    IPage<MaterialLibrary> pageMaterialLibrary(MaterialLibraryPageDTO pageDTO);

    List<MaterialLibrary> getRecycleBinLibs();

    /**
     * 还原素材
     * @param dto
     */
    void putRecycleBinLibs(MaterialDownloadOrDeleteDTO dto);
}
