package cn.callfans.social.api.config.server.impl.material;

import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.material.library.*;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.material.MaterialService;
import cn.callfans.social.api.config.api.vo.material.library.MaterialLibraryBasicVO;
import cn.callfans.social.api.config.api.vo.material.library.MaterialLibraryInfoVO;
import cn.callfans.social.api.config.api.vo.material.library.MaterialNumVO;
import cn.callfans.social.api.config.api.vo.material.library.materialTotalVO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.*;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gy.oss.OssUtil;
import com.gy.oss.config.OssConfig;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
//import org.bytedeco.ffmpeg.avcodec.AVCodecParameters;
//import org.bytedeco.ffmpeg.avformat.AVFormatContext;
//import org.bytedeco.ffmpeg.avutil.AVDictionary;
//import org.bytedeco.ffmpeg.avutil.AVDictionaryEntry;
//import org.bytedeco.ffmpeg.global.avformat;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;


//import static org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_VIDEO;
//import static org.bytedeco.ffmpeg.global.avutil.av_dict_get;

@Service
@DS(DB.CS)

@Slf4j
public class MaterialServiceImpl implements MaterialService {

    @Resource
    private OssUtil ossUtil;

    @Resource
    private OssConfig ossConfig;

    private static final String BUCKET_NAME = "social/oss/view/";

    @Resource
    private MaterialLibraryRepository materialLibraryRepository;

    @Resource
    private MaterialLibraryFolderOrgRepository materialLibraryFolderOrgRepository;

    @Resource
    private MaterialFolderRepository materialFolderRepository;

    @Resource
    private MaterialLabelRepository materialLabelRepository;

    @Resource
    private MaterialLabelOrgRepository materialLabelOrgRepository;

    /**
     * /**
     * 根据分类查询素材库
     *
     * @param materialLibraryFindDTO 查询条件
     * @return 结果
     */
    @Override
    public IPage<MaterialLibraryBasicVO> pageMaterialLibrary(MaterialLibraryPageDTO pageDto) {
        Page<MaterialLibraryBasicVO> objectPage = new Page<>(pageDto.getCurrent(), pageDto.getSize());

        // 递归包含子文件夹
        if (StrUtil.isNotBlank(pageDto.getFolderId()) && CollUtil.isEmpty(pageDto.getOnlyFolderIds())) {
            // 获取该文件夹及其所有子文件夹的 ID
            List<String> allFolderIds = getAllFolderIds(pageDto.getFolderId());
            pageDto.setOnlyFolderIds(allFolderIds);
        }

        // 根据传递的枚举值查询素材
        IPage<MaterialLibrary> materialLibraries = materialLibraryRepository.pageMaterialLibrary(pageDto);
        if (EmptyUtil.isNotNullOrEmpty(materialLibraries)) {
            IPage<MaterialLibraryBasicVO> returnPage = new Page<>(materialLibraries.getCurrent(), materialLibraries.getSize(), materialLibraries.getTotal());
            List<MaterialLibraryBasicVO> materialLibraryBasicVOS = BeanUtil.copyToList(materialLibraries.getRecords().stream().distinct().toList(), MaterialLibraryBasicVO.class);
            findFolderInfoAndLabelInfo(materialLibraries.getRecords(), materialLibraryBasicVOS);
            returnPage.setRecords(materialLibraryBasicVOS);
            return returnPage;
        }

        return objectPage;
    }

    /**
     * 获取指定文件夹及其所有子文件夹的 ID
     *
     * @param folderIds 文件夹 IDs
     * @return 文件夹 ID 列表
     */
    private List<String> getAllFolderIds(List<String> folderIds) {
        List<String> allFolderIds = new ArrayList<>();
        for (String folderId : folderIds) {
            allFolderIds.add(folderId);
            // 递归查找子文件夹
            findSubFolderIds(folderId, allFolderIds);
        }
        return new ArrayList<>(new LinkedHashSet<>(allFolderIds));
    }

    /**
     * 获取指定文件夹及其所有子文件夹的 ID
     *
     * @param folderId 文件夹 ID
     * @return 文件夹 ID 列表
     */
    private List<String> getAllFolderIds(String folderId) {
        List<String> allFolderIds = new ArrayList<>();
        allFolderIds.add(folderId);

        // 递归查找子文件夹
        findSubFolderIds(folderId, allFolderIds);

        return allFolderIds;
    }

    /**
     * 递归查找子文件夹的 ID
     *
     * @param parentFolderId 父文件夹 ID
     * @param allFolderIds   存储所有文件夹 ID 的列表
     */
    private void findSubFolderIds(String parentFolderId, List<String> allFolderIds) {
        List<MaterialFolder> subFolders = materialFolderRepository.list(new LambdaQueryWrapper<MaterialFolder>().eq(MaterialFolder::getParentId, parentFolderId));
        if (EmptyUtil.isNotNullOrEmpty(subFolders)) {
            for (MaterialFolder subFolder : subFolders) {
                String subFolderId = subFolder.getId().toString();
                allFolderIds.add(subFolderId);
                findSubFolderIds(subFolderId, allFolderIds);
            }
        }
    }


    /**
     * 查询文件夹和标签信息
     *
     * @param materialLibraries       素材集合
     * @param materialLibraryBasicVOS 返回结果
     */
    private void findFolderInfoAndLabelInfo(List<MaterialLibrary> materialLibraries, List<MaterialLibraryBasicVO> materialLibraryBasicVOS) {
        // 查询文件夹信息
        if (EmptyUtil.isNotNullOrEmpty(materialLibraries)) {
            List<MaterialLibraryFolderOrg> materialLibraryFolderOrgs = materialLibraryFolderOrgRepository.list(
                    new LambdaQueryWrapper<MaterialLibraryFolderOrg>()
                            .in(MaterialLibraryFolderOrg::getMaterialLibraryId, materialLibraries.stream().map(MaterialLibrary::getId).toList())
            );

            if (EmptyUtil.isNotNullOrEmpty(materialLibraryFolderOrgs)) {
                List<MaterialFolder> materialFolders = materialFolderRepository.getService().listByIds(
                        materialLibraryFolderOrgs.stream().map(MaterialLibraryFolderOrg::getMaterialFolderId).toList()
                );

                List<FolderInfo> folderInfos = materialFolders.stream()
                        .map(folder -> new FolderInfo(folder.getId().toString(), folder.getFolderName()))
                        .toList();

                materialLibraryBasicVOS.forEach(materialLibraryBasicVO -> {
                    List<FolderInfo> matchedFolderInfos = materialLibraryFolderOrgs.stream()
                            .filter(materialLibraryFolderOrg -> materialLibraryBasicVO.getId().equals(materialLibraryFolderOrg.getMaterialLibraryId()))
                            .map(materialLibraryFolderOrg -> folderInfos.stream()
                                    .filter(folderInfo -> folderInfo.getId().equals(materialLibraryFolderOrg.getMaterialFolderId()))
                                    .findAny()
                                    .orElse(null))
                            .filter(Objects::nonNull)
                            .toList();

                    materialLibraryBasicVO.setFolderInfos(matchedFolderInfos.isEmpty() ? Collections.emptyList() : matchedFolderInfos
                            .stream().distinct().toList());
                });
            } else {
                materialLibraryBasicVOS.forEach(materialLibraryBasicVO -> {
                    materialLibraryBasicVO.setFolderInfos(Collections.emptyList());
                });
            }

            // 查询标签信息
            List<MaterialLabelOrg> materialLabelOrgs = materialLabelOrgRepository.list(
                    new LambdaQueryWrapper<MaterialLabelOrg>()
                            .in(MaterialLabelOrg::getMaterialLibraryId, materialLibraries.stream().map(MaterialLibrary::getId).toList())
            );

            if (EmptyUtil.isNotNullOrEmpty(materialLabelOrgs)) {
                List<MaterialLabel> materialLabels = materialLabelRepository.getService().listByIds(
                        materialLabelOrgs.stream().map(MaterialLabelOrg::getMaterialLabelId).toList()
                );

                List<LabelInfo> labelInfos = materialLabels.stream()
                        .map(label -> new LabelInfo(label.getId().toString(), label.getLabelName()))
                        .toList();

                materialLibraryBasicVOS.forEach(materialLibraryBasicVO -> {
                    List<LabelInfo> matchedLabelInfos = materialLabelOrgs.stream()
                            .filter(materialLabelOrg -> materialLibraryBasicVO.getId().equals(materialLabelOrg.getMaterialLibraryId().toString()))
                            .map(materialLabelOrg -> labelInfos.stream()
                                    .filter(labelInfo -> labelInfo.getId().equals(materialLabelOrg.getMaterialLabelId().toString()))
                                    .findAny()
                                    .orElse(null))
                            .filter(Objects::nonNull)
                            .toList();

                    materialLibraryBasicVO.setLabelInfos(matchedLabelInfos.isEmpty() ? Collections.emptyList() : matchedLabelInfos);
                });
            } else {
                materialLibraryBasicVOS.forEach(materialLibraryBasicVO -> {
                    materialLibraryBasicVO.setLabelInfos(Collections.emptyList());
                });
            }
        }
    }


    /**
     * 更新素材库分值
     *
     * @param materialLibraryUpdateDTO 更新条件
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateMaterialScore(MaterialLibraryUpdateDTO materialLibraryUpdateDTO) {
        // 分值校验
        if (materialLibraryUpdateDTO.getFileScore() > 5) {
            materialLibraryUpdateDTO.setFileScore(5);
        } else if (materialLibraryUpdateDTO.getFileScore() < 0) {
            materialLibraryUpdateDTO.setFileScore(0);
        }
        // 查询素材
        List<MaterialLibrary> materialLibraries = materialLibraryRepository.getService().listByIds(materialLibraryUpdateDTO.getMaterialIds());
        if (EmptyUtil.isNullOrEmpty(materialLibraries)) {
            throw new BusinessException("素材不存在");
        }
        materialLibraries.forEach(materialLibrary -> {
            materialLibrary.setFileScore(materialLibraryUpdateDTO.getFileScore());
        });
        boolean result = materialLibraryRepository.getService().updateBatchById(materialLibraries);
        if (!result) {
            throw new BusinessException("更新素材库分值失败");
        }

        materialLibraries.forEach(materialLibrary -> {
            if (EmptyUtil.isNullOrEmpty(materialLibrary.getAddDate())) {
                // 设置添加时间
                materialLibrary.setAddDate(LocalDateTime.now());
            }
        });

        // 批量更新
        boolean res = materialLibraryRepository.getService().saveOrUpdateBatch(materialLibraries);
        if (!res) {
            throw new BusinessException("更新素材库添加时间失败");
        }

    }

    /**
     * 根据id查询素材详情
     *
     * @param id id
     * @return 结果
     */
    @Override
    public MaterialLibraryInfoVO findMaterialLibraryById(String id) {
        MaterialLibrary materialLibrary = materialLibraryRepository.getById(id);
        if (EmptyUtil.isNullOrEmpty(materialLibrary)) {
            throw new BusinessException("素材不存在");
        }
        return MaterialLibraryInfoVO.builder()
                .id(materialLibrary.getId().toString())
                .fileName(materialLibrary.getFileName())
                .fileDimension(materialLibrary.getFileDimension())
                .fileSize(materialLibrary.getFileSize())
                .fileType(materialLibrary.getFileType())
                .addDate(materialLibrary.getAddDate())
                .updateTime(materialLibrary.getUpdateTime())
                .build();
    }

    /**
     * 上传素材
     *
     * @param files 文件
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void uploadFile(List<MultipartFile> files, String folderName) {
        if (EmptyUtil.isNullOrEmpty(files)) {
            throw new BusinessException("上传文件不能为空");
        }

        Map<Long, ArrayList<MaterialLibrary>> orgs = new HashMap<>();
        files.forEach(file -> {
            Path tempFile = null;
            try {
                // 创建临时文件
                tempFile = Files.createTempFile("upload-", file.getName());
                file.transferTo(tempFile);
                String url = handleFileUpload(file);
                Long folderId = createFolderOrUploadFile(file);
                // 获取文件尺寸
                String fileDimension = null;
                try {
                    // 先尝试作为图片读取
                    BufferedImage image = ImageIO.read(file.getInputStream());
                    if (image != null) {
                        fileDimension = simplifyDimension(image.getWidth(), image.getHeight());
                    } else {
                        // 如果是视频，使用JavaCV解析
                        fileDimension = getVideoDimension(tempFile.toString());
                    }
                } catch (IOException e) {
                    log.error("获取文件尺寸失败", e);
                }
                String fileName = StrUtil.subAfter(file.getOriginalFilename(), StrUtil.SLASH, true);
                MaterialLibrary build = MaterialLibrary.builder()
                        .fileName(StrUtil.isBlank(fileName)?file.getOriginalFilename():fileName)
                        .id(IdUtil.getSnowflakeNextId())
                        .fileUrl(url)
                        .fileDimension(fileDimension)
                        .fileSize(String.format("%.2f MB", (double) file.getSize() / (1024 * 1024)))
                        .fileType(url.substring(url.lastIndexOf(".") + 1))
                        .build();
                // 处理文件夹与文件之间临时Map信息
                if (orgs.containsKey(folderId)) {
                    orgs.get(folderId).add(build);
                } else {
                    ArrayList<MaterialLibrary> add = new ArrayList<>();
                    add.add(build);
                    orgs.put(folderId, add);
                }
            } catch (Exception e) {
                log.error("文件上传失败", e);
                throw new BusinessException("文件上传失败");
            } finally {
                // 删除临时文件
                if (tempFile != null) {
                    try {
                        Files.deleteIfExists(tempFile);
                    } catch (IOException e) {
                        log.warn("临时文件删除失败: {}", tempFile, e);
                    }
                }
            }
        });

        // 处理文件夹关联关系逻辑
        if (!orgs.isEmpty()) {
            orgs.forEach((key, value) -> {
                materialLibraryRepository.saveBatch(value);
                List<MaterialLibraryFolderOrg> folderOrgs = new ArrayList<>();
                value.forEach(materialLibrary -> {
                    if (0L != key) {
                        folderOrgs.add(MaterialLibraryFolderOrg.builder()
                                .materialLibraryId(String.valueOf(materialLibrary.getId()))
                                .materialFolderId(String.valueOf(key))
                                .build());
                    }
                });
            materialLibraryFolderOrgRepository.saveBatch(folderOrgs);
        });
//        if (StrUtil.isNotEmpty(folderName)) {
//            MaterialFolder materialFolder = materialFolderRepository.getOne(new LambdaQueryWrapper<MaterialFolder>()
//                    .eq(MaterialFolder::getFolderName, folderName));
//
//            if (EmptyUtil.isNullOrEmpty(materialFolder)) {
//                // 创建文件夹
//                materialFolder = MaterialFolder.builder()
//                        .folderName(folderName)
//                        .parentId(0L)
//                        .folderNum(0)
//                        .folderSize(0)
//                        .folderFileNum(0)
//                        .build();
//                materialFolderRepository.save(materialFolder);
//
//                // 绑定文件和文件夹
//                MaterialFolder finalMaterialFolder = materialFolder;
//                List<MaterialLibraryFolderOrg> orgList = materialLibraries.stream()
//                        .map(materialLibrary -> MaterialLibraryFolderOrg.builder()
//                                .materialLibraryId(String.valueOf(materialLibrary.getId()))
//                                .materialFolderId(String.valueOf(finalMaterialFolder.getId()))
//                                .build())
//                        .toList();
//
//                materialLibraryFolderOrgRepository.saveBatch(orgList);
//            } else {
//                // 存在文件夹，直接绑定
//                MaterialFolder finalMaterialFolder1 = materialFolder;
//                materialLibraries.forEach(materialLibrary -> {
//                    MaterialLibraryFolderOrg org = MaterialLibraryFolderOrg.builder()
//                            .materialLibraryId(String.valueOf(materialLibrary.getId()))
//                            .materialFolderId(String.valueOf(finalMaterialFolder1.getId()))
//                            .build();
//                    materialLibraryFolderOrgRepository.save(org);
//                });
//            }
        }

    }


    /**
     * 简化尺寸
     *
     * @param width  宽度
     * @param height 高度
     * @return 结果
     */
    private String simplifyDimension(int width, int height) {
        int gcd = gcd(width, height);
        return (width / gcd) + ":" + (height / gcd);
    }

    private int gcd(int a, int b) {
        while (b != 0) {
            int temp = b;
            b = a % b;
            a = temp;
        }
        return a;
    }


    /**
     * 文件上传
     *
     * @param file 文件
     * @return 文件名称
     * @throws IOException IO异常
     */
    private String handleFileUpload(MultipartFile file) throws IOException {
        String originalFilename = file.getOriginalFilename();
        if (EmptyUtil.isNullOrEmpty(originalFilename)) {
            throw new BusinessException("文件名为空");
        }

        // 获取文件扩展名
        String extension = StrUtil.subAfter(originalFilename, StrUtil.DOT, true);
        String name = System.currentTimeMillis() + RandomUtil.randomString(5) + "." + extension;
        name = StrUtil.replace(name, " ", "");

        ossUtil.uploadFile(ossConfig.getBucketName(), name, file.getInputStream());

        return BUCKET_NAME.concat(name);
    }

    /**
     * 检查文件夹是否存在，存在则返回文件夹ID不存在则创建文件夹
     * @param file 文件信息
     * @return 返回文件夹编号
     */
    private Long createFolderOrUploadFile(MultipartFile file) {
        // 文件路径不为空且包含 "/"
        String originalFilename = file.getOriginalFilename();
        Long folderId = 0L;
        if (StrUtil.isNotBlank(originalFilename) && originalFilename.contains(StrUtil.SLASH)) {
            String[] split = originalFilename.split(StrUtil.SLASH);
            if (split.length > 1) {
                for (int i = 0; i < split.length; i++) {
                    if (i == split.length - 1) {
                        // 文件则跳过
                    } else {
                        // 文件夹
                        LambdaQueryWrapper<MaterialFolder> eq = Wrappers.lambdaQuery(MaterialFolder.class)
                                .eq(MaterialFolder::getFolderName, split[i])
                                .eq(MaterialFolder::getParentId, folderId);
                        boolean exists = materialFolderRepository.getService().exists(eq);
                        if (exists) {
                            folderId = materialFolderRepository.getService().getOne(eq).getId();
                        } else {
                            MaterialFolder build = MaterialFolder.builder()
                                    .folderName(split[i])
                                    .parentId(folderId)
                                    .build();
                            materialFolderRepository.getService().save(build);
                            folderId = build.getId();
                        }
                    }
                }
            }
        }
        return folderId;
    }

    /**
     * 使用JavaCV获取视频尺寸
     */
    private String getVideoDimension(String filePath) {
        // TODO
        /*AVFormatContext formatContext = null;
        try {
            formatContext = avformat.avformat_alloc_context();
            int ret = avformat.avformat_open_input(formatContext, filePath, null, null);
            if (ret < 0) {
                log.error("打开视频文件失败: {}", ret);
                return null;
            }

            if (avformat.avformat_find_stream_info(formatContext, (AVDictionary) null) < 0) {
                log.error("获取视频流信息失败");
                return null;
            }

            // 查找视频流
            int videoStreamIndex = -1;
            for (int i = 0; i < formatContext.nb_streams(); i++) {
                if (formatContext.streams(i).codecpar().codec_type() == AVMEDIA_TYPE_VIDEO) {
                    videoStreamIndex = i;
                    break;
                }
            }

            if (videoStreamIndex == -1) {
                log.error("未找到视频流");
                return null;
            }

//            AVCodecParameters codecParams = formatContext.streams(videoStreamIndex).codecpar();
            int width = 1;//codecParams.width();
            int height = 2;//codecParams.height();
//
//            // 处理旋转问题
//            AVDictionaryEntry rotateEntry = av_dict_get(
//                    formatContext.streams(videoStreamIndex).metadata(),
//                    "rotate",
//                    null,
//                    0
//            );

            if (rotateEntry != null) {
                int rotation = Integer.parseInt(String.valueOf(rotateEntry.value()));
                if (rotation == 90 || rotation == 270) {
                    // 交换宽高
                    int temp = width;
                    width = height;
                    height = temp;
                }
            }

            return simplifyDimension(width, height);
        } finally {
            if (formatContext != null) {
                avformat.avformat_close_input(formatContext);
                avformat.avformat_free_context(formatContext);
            }
        }*/
        return null;
    }

    /**
     * 更新素材
     *
     * @param materialUpdateDTO 更新条件
     */
    @Override
    public void updateMaterialLibrary(MaterialUpdateDTO materialUpdateDTO) {
        MaterialLibrary materialLibrary = materialLibraryRepository.getById(materialUpdateDTO.getId());
        if (EmptyUtil.isNullOrEmpty(materialLibrary)) {
            throw new BusinessException("素材不存在");
        }
        MaterialLibrary bean = BeanUtil.toBean(materialUpdateDTO, MaterialLibrary.class);
        if (EmptyUtil.isNullOrEmpty(materialUpdateDTO.getRemarks())) {
            bean.setRemarks("");
        }
        if (EmptyUtil.isNotNullOrEmpty(materialUpdateDTO.getFileName())) {
            bean.setFileName(materialUpdateDTO.getFileName());
        }
        materialLibraryRepository.updateById(bean);
    }

    /**
     * 获取素材总数
     *
     * @return 结果
     */
    @Override
    public MaterialNumVO getTotalMaterialCount() {
        MaterialNumVO materialNumVO = new MaterialNumVO();
        List<MaterialLibrary> materialLibraries = materialLibraryRepository.list();
        if (EmptyUtil.isNotNullOrEmpty(materialLibraries)) {
            // 未标签的数量
            List<MaterialLabelOrg> materialLabelOrgs = materialLabelOrgRepository.list();
            if (EmptyUtil.isNotNullOrEmpty(materialLabelOrgs)) {
                // 过滤出未标签的素材
                List<MaterialLibrary> unLabeledLibraries = materialLibraries.stream().filter(materialLibrary -> materialLabelOrgs.stream().noneMatch(materialLabelOrg -> materialLabelOrg.getMaterialLibraryId().equals(materialLibrary.getId()))).toList();
                materialNumVO.setUnlabeled(String.valueOf(unLabeledLibraries.size()));
            }
            // 未评分的数量
            List<MaterialLibrary> unSoreLibraries = materialLibraries.stream().filter(materialLibrary -> materialLibrary.getFileScore() == 0).toList();
            if (EmptyUtil.isNotNullOrEmpty(unSoreLibraries)) {
                materialNumVO.setUnscored(String.valueOf(unSoreLibraries.size()));
            }
            // 未分类的数量
            List<MaterialLibraryFolderOrg> materialLibraryFolderOrgs = materialLibraryFolderOrgRepository.list(
                    Wrappers.lambdaQuery(MaterialLibraryFolderOrg.class).ne(MaterialLibraryFolderOrg::getMaterialFolderId, 0)
            );
            if (EmptyUtil.isNotNullOrEmpty(materialLibraryFolderOrgs)) {
                // 过滤出未分类的素材
                List<MaterialLibrary> unClassifiedLibraries = materialLibraries.stream().filter(materialLibrary ->
                        materialLibraryFolderOrgs.stream().noneMatch(materialLibraryFolderOrg ->
                                materialLibraryFolderOrg.getMaterialLibraryId().equals(materialLibrary.getId().toString()))).toList();
                materialNumVO.setUnclassified(String.valueOf(unClassifiedLibraries.size()));
            } else {
                materialNumVO.setUnclassified(String.valueOf(materialLibraries.size()));
            }
            // 全部的数量
            materialNumVO.setAll(String.valueOf(materialLibraries.size()));
        }
        return materialNumVO;
    }

    /**
     * 获取素材库总数量
     *
     * @return 结果
     */
    @Override
    public materialTotalVO findLibraryTotalNum(MaterialLibraryFindDTO materialLibraryFindDTO) {
        materialTotalVO materialTotalVO = new materialTotalVO();
        if (EmptyUtil.isNotNullOrEmpty(materialLibraryFindDTO.getMaterialClassify())) {
            List<MaterialLibrary> libraries = materialLibraryRepository.list();
            if (EmptyUtil.isNotNullOrEmpty(libraries)) {
                switch (materialLibraryFindDTO.getMaterialClassify()) {
                    case ALL:
                        materialTotalVO.setTotalFileNum(String.valueOf(libraries.size()));
                        double allTotalSize = getTotalSize(libraries);
                        materialTotalVO.setTotalFileSize(String.format("%.2f MB", allTotalSize));
                        break;
                    case UNCLASSIFIED:
                        // 查询中间表
                        List<MaterialLibraryFolderOrg> materialLibraryFolderOrgs = materialLibraryFolderOrgRepository.list();
                        if (EmptyUtil.isNotNullOrEmpty(materialLibraryFolderOrgs)) {
                            // 过滤出未分类的素材
                            List<MaterialLibrary> unClassifiedLibraries = libraries.stream().filter(materialLibrary -> materialLibraryFolderOrgs.stream().noneMatch(materialLibraryFolderOrg -> materialLibraryFolderOrg.getMaterialLibraryId().equals(materialLibrary.getId().toString()))).toList();
                            if (EmptyUtil.isNotNullOrEmpty(unClassifiedLibraries)) {
                                materialTotalVO.setTotalFileNum(String.valueOf(unClassifiedLibraries.size()));
                                double unClassifiedTotalSize = getTotalSize(unClassifiedLibraries);
                                materialTotalVO.setTotalFileSize(String.format("%.2f MB", unClassifiedTotalSize));
                            }
                        } else {
                            materialTotalVO.setTotalFileNum(String.valueOf(libraries.size()));
                            double totalSize = getTotalSize(libraries);
                            materialTotalVO.setTotalFileSize(String.format("%.2f MB", totalSize));
                        }
                        break;
                    case UNLABELED:
                        List<MaterialLabelOrg> materialLabelOrgs = materialLabelOrgRepository.list();
                        if (EmptyUtil.isNotNullOrEmpty(materialLabelOrgs)) {
                            // 过滤出未标签的素材
                            List<MaterialLibrary> unLabeledLibraries = libraries.stream().filter(materialLibrary -> materialLabelOrgs.stream().noneMatch(materialLabelOrg -> materialLabelOrg.getMaterialLibraryId().equals(materialLibrary.getId()))).toList();
                            if (EmptyUtil.isNotNullOrEmpty(unLabeledLibraries)) {
                                materialTotalVO.setTotalFileNum(String.valueOf(unLabeledLibraries.size()));
                                double unLabeledTotalSize = getTotalSize(unLabeledLibraries);
                                materialTotalVO.setTotalFileSize(String.format("%.2f MB", unLabeledTotalSize));
                            } else {
                                materialTotalVO.setTotalFileNum("0");
                                materialTotalVO.setTotalFileSize("0 MB");
                            }
                        }
                        break;
                    case UNSCORED:
                        List<MaterialLibrary> unScoredLibraries = libraries.stream().filter(materialLibrary -> materialLibrary.getFileScore() == 0).toList();
                        if (EmptyUtil.isNotNullOrEmpty(unScoredLibraries)) {
                            materialTotalVO.setTotalFileNum(String.valueOf(unScoredLibraries.size()));
                            double unScoredTotalSize = getTotalSize(unScoredLibraries);
                            materialTotalVO.setTotalFileSize(String.format("%.2f MB", unScoredTotalSize));
                        }
                    case RECYCLE_BIN:
                        List<MaterialLibrary> recycleBinLibs = materialLibraryRepository.getRecycleBinLibs();
                        if (EmptyUtil.isNotNullOrEmpty(recycleBinLibs)) {
                            materialTotalVO.setTotalFileNum(String.valueOf(recycleBinLibs.size()));
                            double unScoredTotalSize = getTotalSize(recycleBinLibs);
                            materialTotalVO.setTotalFileSize(String.format("%.2f MB", unScoredTotalSize));
                            materialTotalVO.setTotalFolderNum("0");
                        }
                }
            }
        }
        // 文件夹统计
        if (EmptyUtil.isNotNullOrEmpty(materialLibraryFindDTO.getFolderId())) {
            // 获取该文件夹及其所有子文件夹的 ID
            List<String> allFolderIds = getAllFolderIds(materialLibraryFindDTO.getFolderId());
            if (EmptyUtil.isNotNullOrEmpty(allFolderIds)) {
                List<MaterialLibraryFolderOrg> libraryFolderOrgs = materialLibraryFolderOrgRepository.list(new LambdaQueryWrapper<MaterialLibraryFolderOrg>().in(MaterialLibraryFolderOrg::getMaterialFolderId, allFolderIds));
                if (EmptyUtil.isNotNullOrEmpty(libraryFolderOrgs)) {
                    List<MaterialLibrary> libraries = materialLibraryRepository.list(new LambdaQueryWrapper<MaterialLibrary>().in(MaterialLibrary::getId, libraryFolderOrgs.stream().map(MaterialLibraryFolderOrg::getMaterialLibraryId).toList()));
                    if (EmptyUtil.isNotNullOrEmpty(libraries)) {
                        materialTotalVO.setTotalFileNum(String.valueOf(libraries.size()));
                        double totalSize = getTotalSize(libraries);
                        materialTotalVO.setTotalFileSize(String.format("%.2f MB", totalSize));
                        materialTotalVO.setTotalFolderNum(String.valueOf(allFolderIds.size()));
                    }
                } else {
                    materialTotalVO.setTotalFileNum("0");
                    materialTotalVO.setTotalFileSize("0 MB");
                    materialTotalVO.setTotalFolderNum(String.valueOf(allFolderIds.size()));
                }
            }
        }
        return materialTotalVO;
    }

    /**
     * 计算文件总大小
     *
     * @param libraries 文件集合
     */
    private static double getTotalSize(List<MaterialLibrary> libraries) {
        double totalSize = 0;
        // 计算文件总大小
        for (MaterialLibrary library : libraries) {
            String fileSizeStr = library.getFileSize();
            if (StrUtil.isNotEmpty(fileSizeStr) && !"0MB".equals(fileSizeStr)) {
                // 去除 "MB" 后缀并转换为 double 类型
                double size = Double.parseDouble(fileSizeStr.replace(" MB", ""));
                totalSize += size;
            }
        }
        return totalSize;
    }

    /**
     * 批量删除素材
     *
     * @param ids 素材id列表
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteBatchMaterial(List<String> ids) {
        List<MaterialLibrary> materialLibraries = materialLibraryRepository.getService().listByIds(ids);
        if (EmptyUtil.isNullOrEmpty(materialLibraries)) {
            throw new BusinessException("素材不存在,请重新选择");
        }
        materialLibraryRepository.getService().removeByIds(ids);
        materialLibraryFolderOrgRepository.getService().remove(Wrappers.lambdaQuery(MaterialLibraryFolderOrg.class)
                .in(MaterialLibraryFolderOrg::getMaterialLibraryId, ids));
        materialLabelOrgRepository.getService().remove(Wrappers.lambdaQuery(MaterialLabelOrg.class)
                .in(MaterialLabelOrg::getMaterialLibraryId, ids));
    }

    /**
     * 批量下载素材
     *
     * @param ids 素材id列表
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<MaterialLibrary> downloadBatchMaterial(List<String> ids) {
        List<MaterialLibrary> materialLibraries = materialLibraryRepository.getService().listByIds(ids);
        if (EmptyUtil.isNullOrEmpty(materialLibraries)) {
            throw new BusinessException("素材不存在,请重新选择");
        }
        return BeanUtil.copyToList(materialLibraries, MaterialLibrary.class);
    }

    @Transactional(rollbackFor = Exception.class)
    public InputStream getFileInputStream(String fileUrl) {
        return ossUtil.getObject(ossConfig.getBucketName(), StrUtil.subAfter(fileUrl, StrUtil.SLASH, true));
//        try {
//
//            // 先检查对象是否存在
//            minioClient.statObject(StatObjectArgs.builder()
//                    .bucket(ossConfig.getBucketName())
//                    .object(fileUrl)
//                    .build());
//
//            // 如果存在则获取对象
//            return minioClient.getObject(GetObjectArgs.builder()
//                    .bucket(ossConfig.getBucketName())
//                    .object(fileUrl)
//                    .build());
//        } catch (ErrorResponseException e) {
//            if (e.errorResponse().code().equals("NoSuchKey")) {
//                log.error("文件不存在: bucket={}, object={}", ossConfig.getBucketName(), fileUrl);
//                throw new BusinessException("文件不存在");
//            }
//            log.error("获取文件输入流失败,文件url:{}", fileUrl, e);
//            throw new BusinessException("获取文件输入流失败");
//        } catch (Exception e) {
//            log.error("获取文件输入流失败,文件url:{}", fileUrl, e);
//            throw new BusinessException("获取文件输入流失败");
//        }
    }

    /**
     * 下载文件夹下的素材
     *
     * @param folderId 文件夹id
     * @return 素材列表
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<MaterialLibrary> downloadFolderMaterial(String folderId) {
        List<MaterialLibraryFolderOrg> libraryFolderOrgs = materialLibraryFolderOrgRepository.getService().list(new LambdaQueryWrapper<MaterialLibraryFolderOrg>().eq(MaterialLibraryFolderOrg::getMaterialFolderId, folderId));
        if (EmptyUtil.isNullOrEmpty(libraryFolderOrgs)) {
            throw new BusinessException("文件夹不存在,请重新选择");
        }
        return materialLibraryRepository.getService().listByIds(libraryFolderOrgs.stream().map(MaterialLibraryFolderOrg::getMaterialLibraryId).toList());
    }

    /**
     * 根据文件夹id获取文件夹名称
     *
     * @param folderId 文件夹id
     * @return 文件夹名称
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public String getFolderNameById(String folderId) {
        MaterialFolder folder = materialFolderRepository.getService().getById(folderId);
        if (EmptyUtil.isNullOrEmpty(folder)) {
            throw new BusinessException("文件夹不存在,请重新选择");
        }
        return folder.getFolderName();
    }

    @Override
    public void callbackLibByIds(MaterialDownloadOrDeleteDTO dto) {
        materialLibraryRepository.putRecycleBinLibs(dto);
    }
}
