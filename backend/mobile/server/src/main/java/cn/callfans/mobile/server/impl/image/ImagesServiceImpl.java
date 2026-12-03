package cn.callfans.mobile.server.impl.image;


import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.bean.BeanUtils;
import cn.callfans.mobile.api.service.image.ImagesService;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.mobile.api.service.image.dto.ImagesInfoDTO;
import cn.callfans.mobile.api.service.image.dto.PageSelectImageDTO;
import cn.callfans.mobile.api.service.image.param.AddOrUpdateImageParam;
import cn.callfans.mobile.api.service.image.param.SelectPageImageParam;
import cn.callfans.mobile.server.impl.forest.HarborClient;
import cn.callfans.mobile.server.impl.forest.rlt.ArtifactInfoRlt;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.dtflys.forest.http.ForestResponse;
import com.google.common.io.BaseEncoding;
import cn.callfans.mobile.api.entities.Images;
import cn.callfans.mobile.server.impl.image.mapper.ImagesMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Objects;

import static cn.callfans.commons.constants.GlobalErrorCodeConstants.SUCCESS;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-03-01
 */
@Slf4j
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class ImagesServiceImpl extends ServiceImpl<ImagesMapper, Images> implements ImagesService {


//    @Resource
//    private DockerRemote dockerRemote;


    @Resource
    private HarborClient harborClient;

    @Override
    public String addOrModifyImages(AddOrUpdateImageParam imageReq) {
        log.info("服务层开始更新镜像信息");
        Images imageDb = new Images();
        BeanUtils.copyProperties(imageReq, imageDb);
        this.saveOrUpdate(imageDb);
        log.info("服务层更新镜像信息完成：{}", imageDb.getImgId());
        return imageDb.getImgId();
    }


    @Override
    public String removeImagesBatch(List<Images> images) throws IllegalAccessException {
        log.info("开始处理镜像删除任务");
        if (null != images && !images.isEmpty()) {
            for (Images image : images) {
                // 删除本地数据库及私服镜像信息
                this.removeById(image.getImgId());
                removeImages(image.getImgProject(), image.getImgName());
            }
            log.info("镜像删除任务完成");
            return SUCCESS.getMsg();
        }
        return I18nUtils.getMessage("error.operation.failed.contact.admin");
    }


    @Override
    public Page<PageSelectImageDTO> selectImagesPage(IPage<PageSelectImageDTO> page, SelectPageImageParam param) {

        return baseMapper.selectPage(page, param);
    }




    /**
     * @param file    镜像文件
     * @param project 项目名称 默认传library
     * @return 摘要
     */
    @Override
    public ImagesInfoDTO uploadImages(File file, String project) throws IllegalAccessException, IOException {

        String repoTags = extractRepoTags(file);

        /**
         * push to harbor
         */
//        dockerRemote.uploadImage(file, project, repoTags);

        /**
         * 查询push信息 返回摘要作为镜像的唯一识别码
         */
        List<String> imagetag = StrUtil.split(repoTags, StrUtil.COLON);
        ArtifactInfoRlt artifact = harborClient.getArtifact(RandomUtil.randomString(11), project, imagetag.get(0), imagetag.get(1));

        if (Objects.isNull(artifact)) {
            log.error("远程仓库中未找到镜像文件：projcet->{}, repoTags->{}", project, repoTags);
            throw new BusinessException(I18nUtils.getMessage("error.image.not.found.in.registry"));
        }

        ImagesInfoDTO imagesInfoDTO = new ImagesInfoDTO(artifact.getDigest(), imagetag.get(0), imagetag.get(1));
        return imagesInfoDTO;
    }

    /**
     * 提取镜像名称和版本
     *
     * @param file
     * @return
     * @throws IOException
     */
    @Override
    public String extractRepoTags(File file) throws IOException {

        TarArchiveInputStream tarArchiveInputStream = new TarArchiveInputStream(Files.newInputStream(file.toPath()));
        TarArchiveEntry entry;
        while ((entry = tarArchiveInputStream.getNextTarEntry()) != null) {
            String name = entry.getName();
            if ("manifest.json".equals(name)) {
                byte[] content = new byte[(int) entry.getSize()];
                int a = tarArchiveInputStream.read(content, 0, content.length);
                String jsonContent = new String(content);
                log.info("manifest.json内容: {}", jsonContent);

                // manifest.json是一个数组，默认取第一个
                JSONObject entries = JSONUtil.parseArray(jsonContent).getJSONObject(0);

                return entries.get("RepoTags", JSONArray.class).getStr(0);
            }
        }
        throw new BusinessException(I18nUtils.getMessage("error.invalid.docker.image.file"));

    }

    /**
     * 移除镜像
     *
     * @param project
     * @param imageName
     * @throws IllegalAccessException
     */
    @Override
    public void removeImages(String project, String imageName) throws IllegalAccessException {


        ForestResponse<Object> response = harborClient.deletedImage(RandomUtil.randomString(11), project, imageName);
        if (response.isError()) {
            log.error("移除镜像失败：{}", JSONUtil.toJsonStr(response.getResult()));
            if (response.status_4xx()) {
                throw new BusinessException(I18nUtils.getMessage("error.image.removed.from.registry"));
            }
            throw new IllegalAccessException(I18nUtils.getMessage("error.image.remove.failed"));
        }
    }

    /**
     * 编码字符串
     *
     * @param str
     * @return
     */
    public static String encodeStr(String str) {

        return BaseEncoding.base64Url().encode(str.getBytes(StandardCharsets.UTF_8));

    }
}
