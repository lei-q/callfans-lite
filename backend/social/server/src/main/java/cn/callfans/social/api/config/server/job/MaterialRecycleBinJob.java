package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import cn.callfans.social.api.config.server.mapper.MaterialLibraryMapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.gy.oss.OssUtil;
import com.gy.oss.config.OssConfig;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @描述：删除素材库30天文件
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月04日 11:28
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Component
@DS(DB.CS)
public class MaterialRecycleBinJob {

    @Resource
    private MaterialLibraryMapper materialMapper;
    @Resource
    private OssUtil ossUtil;
    @Resource
    private OssConfig ossConfig;

    @XxlJob(value = "deleteMaterial")
    public void deleteMaterial() {
        log.info("开始清空素材文件");
        List<MaterialLibrary> materialLibraries = materialMapper.selectRecycleBinLibs();
        log.info("待删除素材数量：【{}】, 详情：{}", materialLibraries.size(), JSONUtil.toJsonStr(materialLibraries));
        List<MaterialLibrary> deleteMaterialList = materialLibraries.stream().filter(item ->
                item.getUpdateTime().plusDays(30L).isBefore(LocalDateTime.now())).toList();
        try {
            ossUtil.removeFiles(ossConfig.getBucketName(), deleteMaterialList.stream().map(MaterialLibrary::getFileName)
                    .filter(StrUtil::isNotBlank).toList());
        } catch (Exception e) {
            log.error("这里报错了 {}" ,e.getMessage());
        }
        if (CollUtil.isNotEmpty(deleteMaterialList)) {
            log.info("开始删除记录");
            materialMapper.deleteBatchByIds(deleteMaterialList.stream().map(MaterialLibrary::getId).toList());
        }
        log.info("清空素材文件完成");
    }
}
