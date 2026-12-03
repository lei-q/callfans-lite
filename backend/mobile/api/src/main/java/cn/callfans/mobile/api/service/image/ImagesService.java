package cn.callfans.mobile.api.service.image;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import cn.callfans.mobile.api.entities.Images;
import cn.callfans.mobile.api.service.image.dto.ImagesInfoDTO;
import cn.callfans.mobile.api.service.image.dto.PageSelectImageDTO;
import cn.callfans.mobile.api.service.image.param.AddOrUpdateImageParam;
import cn.callfans.mobile.api.service.image.param.SelectPageImageParam;
import cn.callfans.commons.core.domain.AjaxResult;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-03-01
 */
public interface ImagesService extends IService<Images> {

    /**
     * 增加或修改镜像
     * @param imageReq
     * @return
     */
    String addOrModifyImages(AddOrUpdateImageParam imageReq);

    /**
     * 移出镜像
     * @param images
     * @return
     * @throws IllegalAccessException
     */
    String removeImagesBatch(List<Images> images) throws IllegalAccessException;

    /**
     * 镜像列表
     * @param page
     * @param req
     * @return
     */
    Page<PageSelectImageDTO> selectImagesPage(IPage<PageSelectImageDTO> page, SelectPageImageParam req);

    /**
     * 上传镜像
     * @param file
     * @param project
     * @return
     * @throws IllegalAccessException
     * @throws IOException
     */
    ImagesInfoDTO uploadImages(File file, String project) throws IllegalAccessException, IOException;

    /**
     * 提取镜像名称和版本
     * @param file
     * @return
     * @throws IOException
     */
    String extractRepoTags(File file) throws IOException;

    /**
     * 移出镜像
     * @param project
     * @param imageName
     * @throws IllegalAccessException
     */
    void removeImages(String project, String imageName) throws IllegalAccessException;
}
