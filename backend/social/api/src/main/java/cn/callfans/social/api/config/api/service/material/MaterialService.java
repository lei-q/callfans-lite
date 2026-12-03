package cn.callfans.social.api.config.api.service.material;

import cn.callfans.social.api.config.api.dto.material.library.*;
import cn.callfans.social.api.config.api.vo.material.library.MaterialLibraryBasicVO;
import cn.callfans.social.api.config.api.vo.material.library.MaterialLibraryInfoVO;
import cn.callfans.social.api.config.api.vo.material.library.MaterialNumVO;
import cn.callfans.social.api.config.api.vo.material.library.materialTotalVO;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.List;

public interface MaterialService {
    /**
     * 根据分类查询素材库
     * @param materialLibraryFindDTO 查询条件
     * @return 结果
     */
    IPage<MaterialLibraryBasicVO> pageMaterialLibrary(MaterialLibraryPageDTO pageDTO);

    /**
     * 更新素材库分值
     * @param materialLibraryUpdateDTO 更新条件
     */
    void updateMaterialScore(MaterialLibraryUpdateDTO materialLibraryUpdateDTO);

    /**
     * 根据id查询素材详情
     * @param id id
     * @return 结果
     */
    MaterialLibraryInfoVO findMaterialLibraryById(String id);

    /**
     * 上传素材
     * @param files 文件
     * @param folderName 文件夹名称
     */
    void uploadFile(List<MultipartFile> files, String folderName);

    /**
     * 更新素材
     * @param materialUpdateDTO 更新条件
     */
    void updateMaterialLibrary(MaterialUpdateDTO materialUpdateDTO);

    /**
     * 获取素材总数
     * @return 结果
     */
    MaterialNumVO getTotalMaterialCount();

    /**
     * 获取素材库总数量
     * @return 结果
     */
    materialTotalVO findLibraryTotalNum(MaterialLibraryFindDTO materialLibraryFindDTO);

    /**
     * 批量删除素材
     * @param ids 素材id列表
     */
    void deleteBatchMaterial(List<String> ids);

    /**
     * 批量下载素材
     * @param ids 素材id列表
     */
    List<MaterialLibrary> downloadBatchMaterial(List<String> ids);

    /**
     * 获取素材文件输入流
     * @param fileUrl 文件url
     * @return 文件输入流
     */
    InputStream getFileInputStream(String fileUrl);

    /**
     * 下载文件夹素材
     * @param folderId 文件夹id
     * @return 素材列表
     */
    List<MaterialLibrary> downloadFolderMaterial(String folderId);

    /**
     * 根据文件夹id获取文件夹名称
     * @param folderId 文件夹id
     * @return 文件夹名称
     */
    String getFolderNameById(String folderId);

    /**
     * 还原回收站素材
     * @param dto
     */
    void callbackLibByIds(MaterialDownloadOrDeleteDTO dto);
}
