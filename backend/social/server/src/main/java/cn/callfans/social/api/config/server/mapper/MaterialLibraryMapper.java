package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.dto.material.library.MaterialDownloadOrDeleteDTO;
import cn.callfans.social.api.config.api.dto.material.library.MaterialLibraryDTO;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface MaterialLibraryMapper extends BaseMapper<MaterialLibrary> {

    Page<MaterialLibrary> pageList(Page<MaterialLibrary> page, @Param(Constants.WRAPPER) MaterialLibraryDTO req);

    List<MaterialLibrary> selectRecycleBinLibs();

    void updateRecycleBinLibs(@Param(Constants.WRAPPER) MaterialDownloadOrDeleteDTO dto);

    void deleteBatchByIds(List<Long> ids);
}
