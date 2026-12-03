package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.social.api.config.api.dto.material.library.MaterialDownloadOrDeleteDTO;
import cn.callfans.social.api.config.api.dto.material.library.MaterialLibraryDTO;
import cn.callfans.social.api.config.api.dto.material.library.MaterialLibraryPageDTO;
import cn.callfans.social.api.config.api.repository.MaterialLibraryRepository;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import cn.callfans.social.api.config.server.mapper.MaterialLibraryMapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.List;

@Service
@DS(DB.CS)

public class MaterialLibraryRepositoryImpl extends BaseRepositoryImpl<MaterialLibrary> implements MaterialLibraryRepository {

    @Resource
    private MaterialLibraryMapper libraryMapper;

    @Override
    public IPage<MaterialLibrary> pageMaterialLibrary(MaterialLibraryPageDTO pageDTO) {
        return libraryMapper.pageList(new Page<>(pageDTO.getCurrent(), pageDTO.getSize()), PropertyUtils.copy(pageDTO, MaterialLibraryDTO.class));
    }

    @Override
    public List<MaterialLibrary> getRecycleBinLibs() {
        return libraryMapper.selectRecycleBinLibs();
    }

    @Override
    public void putRecycleBinLibs(MaterialDownloadOrDeleteDTO dto) {
        libraryMapper.updateRecycleBinLibs(dto);
    }

    @Override
    public BaseMapper<MaterialLibrary> getMapper() {
        return buildMapper(MaterialLibrary.class);
    }

    @Override
    public IService<MaterialLibrary> getService() {
        return buildService(MaterialLibrary.class);
    }
}
