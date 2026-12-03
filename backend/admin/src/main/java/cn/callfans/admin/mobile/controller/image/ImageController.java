package cn.callfans.admin.mobile.controller.image;

import cn.callfans.admin.mobile.controller.image.util.FileUtils;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.mobile.api.entities.Images;
import cn.callfans.mobile.api.service.image.ImagesService;
import cn.callfans.mobile.api.service.image.dto.ImagesInfoDTO;
import cn.callfans.mobile.api.service.image.dto.PageSelectImageDTO;
import cn.callfans.mobile.api.service.image.param.AddOrUpdateImageParam;
import cn.callfans.mobile.api.service.image.param.SelectPageImageParam;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.admin.mobile.controller.image.req.AddOrUpdateImageReq;
import cn.callfans.admin.mobile.controller.image.req.DelImgReq;
import cn.callfans.admin.mobile.controller.image.req.GetImagePageReq;
import cn.callfans.admin.mobile.controller.image.resp.GetImageDetailResp;
import cn.callfans.admin.mobile.controller.image.resp.GetImagePageResp;
import cn.callfans.admin.mobile.controller.image.resp.ImagesUpdateResp;
import cn.hutool.core.bean.BeanUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.Valid;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

import static cn.callfans.commons.core.domain.AjaxResult.error;
import static cn.callfans.commons.core.domain.AjaxResult.success;

/**
 *  镜像管理前端控制器
 */
@Slf4j
@RestController
@RequestMapping("/mcc/api/image")
public class ImageController {

    @Resource
    private ImagesService imagesService;

    /**
     * 镜像信息列表查询
     *
     * @param req 镜像分页查询请求参数
     * @param result 绑定校验结果
     * @return 镜像分页结果
     */
    @GetMapping(value = {"/page", "/page/"})
    public AjaxResult<Page<GetImagePageResp>> page(@Valid GetImagePageReq req, BindingResult result) {
        log.info("开始查询镜像列表数据：【{}】", JSON.toJSONString(req));
        SelectPageImageParam copy = BeanUtil.copyProperties(req, SelectPageImageParam.class);
        Page<PageSelectImageDTO> page = new Page<>(req.getPageNum(), req.getPageSize());
        Page<PageSelectImageDTO> pageSelectImageDTOPage = imagesService.selectImagesPage(page, copy);
        Page<GetImagePageResp> pageResp = PropertyUtils.toBean(pageSelectImageDTOPage, GetImagePageResp.class);
        log.info("设备列表分页查询结束");
        return success(pageResp);

    }

    /**
     * 镜像信息删除
     *
     * @param delImgReq 镜像删除请求参数
     * @return 删除结果
     */
    @PostMapping({"/del", "/del/"})
    public AjaxResult del(@Valid @RequestBody DelImgReq delImgReq) throws IllegalAccessException {
        log.info("开始批量删除docker镜像数据：【{}】", delImgReq);
        List<Images> list = imagesService.list(new LambdaQueryWrapper<Images>().in(Images::getImgId, delImgReq.getImgIds()));
        if (null == list || list.isEmpty()) {
            log.error("根据镜像ID查询无果");
            return error(I18nUtils.getMessage("error.image.delete.failed"));
        }
//        List<String> collect = list.stream().map(Images::getImgId).collect(Collectors.toList());
        String objectServiceResponse = imagesService.removeImagesBatch(list);
        return error(objectServiceResponse);
//        log.info("删除docker镜像数据完成");
//        return success(objectServiceResponse.getData());
    }

    /**
     * 镜像信息新增或编辑
     *
     * @param imageReq 镜像新增或编辑请求参数
     * @return 操作结果
     */
    @PostMapping({"/update", "/update/"})
    public AjaxResult update(AddOrUpdateImageReq imageReq) throws IOException, IllegalAccessException {
        log.info("开始更新镜像信息");
        // 校验镜像信息
        List<Images> list = imagesService.list(new LambdaQueryWrapper<Images>().eq(Images::getImgName, imageReq.getImgName()).eq(Images::getImgVersion, imageReq.getImgVersion()));
        if (null != list && !list.isEmpty()) {
            if (!list.get(0).getImgId().equals(imageReq.getImgId())) {
                log.error("镜像信息重复：名称：【{}】，版本【{}】", imageReq.getImgName(), imageReq.getImgVersion());
                return error(I18nUtils.getMessage("error.image.name.version.duplicate"));
            } else return success();
        }
        AddOrUpdateImageParam copy = BeanUtil.copyProperties(imageReq, AddOrUpdateImageParam.class);

        if (StrUtil.isNotBlank(imageReq.getFilePath())) {
            File file = new File(imageReq.getFilePath());
            copy.setFileName(file.getName());
            ImagesInfoDTO imagesInfoDTO = imagesService.uploadImages(Objects.requireNonNull(file),"library");
            copy.setImgName(imagesInfoDTO.getImgName());
            copy.setImgVersion(imagesInfoDTO.getImgVersion());
        } else if (null != imageReq.getFile()) {
            copy.setFileName(imageReq.getFile().getOriginalFilename());
            ImagesInfoDTO imagesInfoDTO = imagesService.uploadImages(Objects.requireNonNull(FileUtils.multiPartFileToFile(imageReq.getFile())),
                    "library");
            copy.setImgName(imagesInfoDTO.getImgName());
            copy.setImgVersion(imagesInfoDTO.getImgVersion());
        }

        String serviceResponse = imagesService.addOrModifyImages(copy);
//        if (serviceResponse.isError()) {
//            log.error("更新镜像信息失败，失败原因：【{}】", serviceResponse.getMsg());
//            return error(serviceResponse.getMsg());
//        }
        log.info("更新镜像信息完成：【{}】", JSON.toJSONString(serviceResponse));
        return success(serviceResponse);
    }

    /**
     * 镜像详情信息
     *
     * @param imgId 镜像ID
     * @return 镜像详情
     */
    @GetMapping({"/detail/{imgId}", "/detail/{imgId}/"})
    public AjaxResult<GetImageDetailResp> detail(@PathVariable String imgId) {
        log.info("开始获取镜像详情: [{}]", imgId);
        Images byId = imagesService.getById(imgId);
        if (Objects.isNull(byId)) {
            log.error("镜像详情查询无果");
            throw new BusinessException(I18nUtils.getMessage("error.image.detail.not.found"));
        }
        GetImageDetailResp copy = BeanUtil.copyProperties(byId, GetImageDetailResp.class);
        log.info("获取镜像详情结束");
        return success(copy);
    }

    /**
     * 上传镜像
     *
     * @param file 镜像文件
     * @return 上传结果（包含文件名、镜像名、版本）
     * @throws IOException IO异常
     */
    @PostMapping({"/uploadImages", "/uploadImages/"})
    public AjaxResult uploadImages(MultipartFile file) throws IOException {

        File tempFile = FileUtils.multiPartFileToFile(file);
        Assert.notNull(tempFile, I18nUtils.getMessage("error.file.unrecognized"));
        String repoTags = imagesService.extractRepoTags(tempFile);
        String[] imagesTag = repoTags.split(StrUtil.COLON);
        return success(new ImagesUpdateResp(Objects.requireNonNull(tempFile).getPath(), imagesTag[0], imagesTag[1]));
    }

    /**
     * 删除镜像
     *
     * @param project 项目名（默认 library）
     * @param imageName 镜像名
     * @return 删除结果
     * @throws IllegalAccessException 访问异常
     */
    @DeleteMapping({"/remove/{imageName}", "/remove/{imageName}/"})
    public AjaxResult removeImages(@RequestParam(defaultValue = "library", required = false) String project,
                                     String imageName) throws IllegalAccessException {
        imagesService.removeImages(project, imageName);
        return success();
    }


}
