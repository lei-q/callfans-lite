package cn.callfans.admin.social.controller.admin.material.library;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.StringUtils;
import cn.callfans.social.api.config.api.dto.material.library.*;
import cn.callfans.social.api.config.api.service.material.MaterialService;
import cn.callfans.social.api.config.api.vo.material.library.MaterialLibraryBasicVO;
import cn.callfans.social.api.config.api.vo.material.library.MaterialLibraryInfoVO;
import cn.callfans.social.api.config.api.vo.material.library.MaterialNumVO;
import cn.callfans.social.api.config.api.vo.material.library.materialTotalVO;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import cn.hutool.core.date.DateUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 素材库前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/material")
@Slf4j
public class MaterialLibraryController {

    @Resource
    private MaterialService materialService;

    /**
     * 回收站素材还原
     *
     * @param dto
     * @return 结果
     */
    @PutMapping("/callback")
    public AjaxResult callback(@Validated @RequestBody MaterialDownloadOrDeleteDTO dto) {
        materialService.callbackLibByIds(dto);
        return AjaxResult.success();
    }


    /**
     * 分页查询素材信息
     *
     * @param pageDTO 查询条件
     * @return 结果
     */
//    @DataScope
    @PostMapping("/list")
    public AjaxResult<IPage<MaterialLibraryBasicVO>> findMaterialLibraryByClassify(@RequestBody MaterialLibraryPageDTO pageDTO) {
        IPage<MaterialLibraryBasicVO> materialLibraryBasicVOS = materialService.pageMaterialLibrary(pageDTO);
        return AjaxResult.success(materialLibraryBasicVOS);
    }

    /**
     * 更新素材评分
     *
     * @param materialLibraryUpdateDTO 更新条件
     * @return 结果
     */
    @PutMapping("/score")
    public AjaxResult<?> updateMaterialScore(@RequestBody MaterialLibraryUpdateDTO materialLibraryUpdateDTO) {
        materialService.updateMaterialScore(materialLibraryUpdateDTO);
        return AjaxResult.success();
    }

    /**
     * 根据id查询素材库素材详情信息
     *
     * @param id id
     * @return 结果
     */
    @GetMapping("/{id}")
    public AjaxResult<MaterialLibraryInfoVO> findMaterialLibraryById(@PathVariable("id") String id) {
        MaterialLibraryInfoVO materialLibraryInfoVO = materialService.findMaterialLibraryById(id);
        return AjaxResult.success(materialLibraryInfoVO);
    }

    /**
     * 素材库导入素材
     *
     * @param files 上传文件列表
     * @param folderName 文件夹名称（可选）
     * @return 上传结果
     */
    @PostMapping("/upload")
    public AjaxResult<?> uploadFile(@RequestParam List<MultipartFile> files, @RequestParam(required = false) String folderName) {
        materialService.uploadFile(files, folderName);
        return AjaxResult.success();
    }

    /**
     * 更新素材信息
     *
     * @param materialUpdateDTO 更新条件
     * @return 结果
     */
    @PostMapping("/update")
    public AjaxResult<?> updateMaterialLibrary(@RequestBody MaterialUpdateDTO materialUpdateDTO) {
        materialService.updateMaterialLibrary(materialUpdateDTO);
        return AjaxResult.success();
    }

    /**
     * 获取素材分类数量
     *
     * @return 结果
     */
    @GetMapping("/total")
    public AjaxResult<MaterialNumVO> getTotalMaterialCount() {
        MaterialNumVO materialNumVO = materialService.getTotalMaterialCount();
        return AjaxResult.success(materialNumVO);
    }

    /**
     * 查询素材分类总数
     *
     * @return 结果
     */
    @PostMapping("/totalNum")
    public AjaxResult<materialTotalVO> findLibraryTotalNum(@RequestBody MaterialLibraryFindDTO materialLibraryFindDTO) {
        materialTotalVO materialTotalVO = materialService.findLibraryTotalNum(materialLibraryFindDTO);
        return AjaxResult.success(materialTotalVO);
    }

    /**
     * 批量删除素材
     *
     * @param dto 素材id列表
     * @return 删除结果
     */
    @DeleteMapping("/batch/delete")
    public AjaxResult<?> deleteBatchMaterial(@RequestBody MaterialDownloadOrDeleteDTO dto) {
        materialService.deleteBatchMaterial(dto.getIds());
        return AjaxResult.success();
    }

    /**
     * 批量下载素材
     *
     * @param response HTTP响应
     * @param dto 素材id列表
     */
    @PostMapping("/batch/download")
    public void downloadBatchMaterial(HttpServletResponse response, @RequestBody MaterialDownloadOrDeleteDTO dto) {
        try {
            List<MaterialLibrary> materialLibraries = materialService.downloadBatchMaterial(dto.getIds());

            if (materialLibraries.isEmpty()) {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "无素材可下载");
                return;
            }

            // 如果只有一个文件，直接下载
//            if (materialLibraries.size() == 1) {
//                MaterialLibrary material = materialLibraries.get(0);
//                downloadSingleFile(response, material);
//            } else {
//
//            }
            // 多个文件打包下载
            downloadMultipleFiles(response, materialLibraries);
        } catch (Exception e) {
            log.error("下载素材失败", e);
            try {
                response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "下载失败: " + e.getMessage());
            } catch (IOException ioException) {
                log.error("发送错误响应失败", ioException);
            }
        }
    }

    private void downloadSingleFile(HttpServletResponse response, MaterialLibrary material) throws IOException {
        // 设置响应头
        String contentType = StringUtils.isNotBlank(material.getFileType()) ?
                material.getFileType() : "application/octet-stream";
        response.setContentType(contentType);
        response.setHeader("Content-Disposition", "attachment; filename=\"" + material.getFileName() + "\"");

        // 设置缓存控制头，避免浏览器缓存导致的问题
        response.setHeader("Cache-Control", "no-cache, no-store, must-revalidate");
        response.setHeader("Pragma", "no-cache");
        response.setDateHeader("Expires", 0);

        // 从 MinIO 下载文件并写入响应流
        try (InputStream inputStream = materialService.getFileInputStream(material.getFileUrl());
             OutputStream outputStream = response.getOutputStream()) {
                inputStream.transferTo(outputStream);
        } catch (Exception e) {
            log.error("下载单个文件失败: {}", material.getFileName(), e);
            throw new IOException("文件下载失败", e);
        }
    }

    private void downloadMultipleFiles(HttpServletResponse response, List<MaterialLibrary> materialLibraries, String folderName) throws IOException {
        response.setContentType("application/zip");
        // 使用文件夹名称作为ZIP文件名
        String zipFileName = "materials-" + DateUtil.format(new Date(), "yyyyMMdd").concat("-" + DateUtil.format(new Date(), "hhmmSS")) +".zip";
        if (folderName != null && !folderName.isEmpty()) {
            // 对文件名进行编码处理，避免中文乱码
            zipFileName = new String(folderName.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1)
                    + DateUtil.format(new Date(), "SSsss") + ".zip";
        }
        response.setHeader("Content-Disposition", "attachment; filename=" + zipFileName);
        response.setHeader("Cache-Control", "no-cache, no-store, must-revalidate");

        try (ZipOutputStream zipOut = new ZipOutputStream(response.getOutputStream())) {
            boolean hasFiles = false;

            for (MaterialLibrary materialLibrary : materialLibraries) {
                try (InputStream inputStream = materialService.getFileInputStream(materialLibrary.getFileUrl())) {
                    if (inputStream == null) {
                        log.warn("文件输入流为空，文件ID: {}", materialLibrary.getId());
                        continue;
                    }

                    ZipEntry zipEntry = new ZipEntry(DateUtil.format(new Date(), "hhmmSS") + "-" + materialLibrary.getFileName());
                    zipOut.putNextEntry(zipEntry);

                    // 使用 transferTo 方法高效复制流
                    inputStream.transferTo(zipOut);

                    zipOut.closeEntry();
                    hasFiles = true;
                } catch (Exception e) {
                    log.error("处理文件时出错，文件ID: {}", materialLibrary.getId(), e);
                }
            }

            if (!hasFiles) {
                ZipEntry infoEntry = new ZipEntry("README.txt");
                zipOut.putNextEntry(infoEntry);
                zipOut.write("没有找到有效的文件可下载".getBytes(StandardCharsets.UTF_8));
                zipOut.closeEntry();
            }

            zipOut.finish();
        }
    }

    private void downloadMultipleFiles(HttpServletResponse response, List<MaterialLibrary> materialLibraries) throws IOException {
        downloadMultipleFiles(response, materialLibraries, null);
    }


    /**
     * 下载文件夹下的所有素材
     *
     * @param response HTTP响应
     * @param dto 文件夹ID参数
     */
    @PostMapping("/folder/download")
    public void downloadFolderMaterials(HttpServletResponse response, @RequestBody MaterialDownloadFolderDTO dto) {
        try {
            // 根据文件夹ID查询素材
            List<MaterialLibrary> materialLibraries = materialService.downloadFolderMaterial(dto.getFolderId());

            // 获取文件夹名称
            String folderName = materialService.getFolderNameById(dto.getFolderId());

            if (materialLibraries.isEmpty()) {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "该文件夹下无素材可下载");
                return;
            }

            downloadMultipleFiles(response, materialLibraries, folderName);

        } catch (Exception e) {
            log.error("下载文件夹素材失败, 文件夹ID: {}", dto.getFolderId(), e);
            try {
                response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "下载失败: " + e.getMessage());
            } catch (IOException ioException) {
                log.error("发送错误响应失败", ioException);
            }
        }
    }

}
