package cn.callfans.admin.social.controller.admin.account;

import cn.callfans.admin.social.controller.admin.account.valid.UploadValidateAbstract;
import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.account.*;
import cn.callfans.social.api.config.api.repository.AccountPostTaskRepository;
import cn.callfans.social.api.config.api.service.account.AccountPostTaskAdminService;
import cn.callfans.social.api.config.api.vo.post.AccountPostTaskDetVO;
import cn.callfans.social.api.config.api.vo.post.AccountPostTaskUploadVO;
import cn.callfans.social.api.config.api.vo.post.AccountPostTaskVO;
import cn.callfans.framework.aspectj.DataScopeAspect;
import cn.callfans.social.api.config.api.entities.AccountPostTask;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gy.oss.OssUtil;
import com.gy.oss.config.OssConfig;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 发帖任务管理
 *
 * @author lay
 * @since 2024-05-12
 */
@RestController
@RequestMapping("/social/postTask")
public class AccountPostTaskController {

    @Resource
    private OssUtil ossUtil;
    @Resource
    private OssConfig ossConfig;

    /**
     * 文件桶
     */
    private static final String bucket = "social-media";

    @Resource
    private AccountPostTaskAdminService accountPostTaskAdminService;

    @Resource
    private AccountPostTaskRepository accountPostTaskRepository;

    @Value("${guyuan.view_url:https://10.0.3.223:8045/social/oss/view/}")
    private String view_url;

    /**
     * 发帖任务详情
     *
     * @param postTaskId 发帖任务 id
     * @return
     */
    @GetMapping("/{postTaskId}")
    public AjaxResult<AccountPostTaskVO> info(@PathVariable String postTaskId) {
        AccountPostTaskVO accountPostTaskVO = accountPostTaskAdminService.detail(postTaskId);
        return AjaxResult.success(accountPostTaskVO);
    }

    /**
     * 发帖任务列表
     *
     * @param accountPostTaskQueryDTO 查询参数
     * @return
     */
    @DataScope
    @PostMapping("/list")
    public AjaxResult<IPage<AccountPostTaskVO>> pageList(@RequestBody AccountPostTaskQueryDTO accountPostTaskQueryDTO) {

        Map<String, String> params = (Map<String, String>) ReflectUtil.getFieldValue(accountPostTaskQueryDTO, DataScopeAspect.PARAMS);
        if(CollUtil.isEmpty(params)){
            params = new HashMap<>();
        }

        LambdaQueryWrapper<AccountPostTask> queryWrapper = Wrappers.lambdaQuery(AccountPostTask.class)
                .eq(StrUtil.isNotBlank(accountPostTaskQueryDTO.getAppName()), AccountPostTask::getAppName, accountPostTaskQueryDTO.getAppName())
                .like(StrUtil.isNotBlank(accountPostTaskQueryDTO.getJobName()), AccountPostTask::getJobName, accountPostTaskQueryDTO.getJobName())
                .like(StrUtil.isNotBlank(accountPostTaskQueryDTO.getHeadline()), AccountPostTask::getHeadline, accountPostTaskQueryDTO.getHeadline())
                .eq(Objects.nonNull(accountPostTaskQueryDTO.getIntervalDuration()), AccountPostTask::getIntervalDuration, accountPostTaskQueryDTO.getIntervalDuration())
                .in(CollUtil.isNotEmpty(accountPostTaskQueryDTO.getStatus()), AccountPostTask::getStatus, accountPostTaskQueryDTO.getStatus())
                .eq(Objects.nonNull(accountPostTaskQueryDTO.getStartTime()), AccountPostTask::getStartTime, accountPostTaskQueryDTO.getStartTime())
                .and(StrUtil.isNotBlank(accountPostTaskQueryDTO.getKeywords()), wrapper -> wrapper.like(AccountPostTask::getJobName, accountPostTaskQueryDTO.getKeywords())
                        .or()
                        .like(AccountPostTask::getHeadline, accountPostTaskQueryDTO.getKeywords())
                )
                .apply(CollUtil.isNotEmpty(params), params.get(DataScopeAspect.DATA_SCOPE));
        IPage<AccountPostTaskVO> postTaskVOIPage = accountPostTaskRepository.pageList(accountPostTaskQueryDTO,
                queryWrapper,
                accountPostTask -> AccountPostTaskVO.convert2Dto(accountPostTask, AccountPostTaskVO.class));

        // 计算明细个数，即为账号个数
        List<Long> masterIds = postTaskVOIPage.getRecords().stream().map(AccountPostTaskVO::getId).collect(Collectors.toList());
        if (CollUtil.isNotEmpty(masterIds)) {
            Map<Long, Long> accountCount = accountPostTaskAdminService.getDetCountByMasterIds(masterIds);
            if (CollUtil.isNotEmpty(accountCount)) {
                for (AccountPostTaskVO record : postTaskVOIPage.getRecords()) {
                    record.setAccountCount(accountCount.get(record.getId()));
                }
            }
        }


        return AjaxResult.success(postTaskVOIPage);
    }


    /**
     * 发帖任务明细列表
     *
     * @param postTaskId 发帖任务id
     * @param accountPostTaskDetQueryDTO 明细查询条件
     * @return 发帖任务明细分页数据
     */
    @PostMapping("/{postTaskId}/det/list")
    public AjaxResult<IPage<AccountPostTaskDetVO>> pageDetList(@PathVariable String postTaskId, @RequestBody AccountPostTaskDetQueryDTO accountPostTaskDetQueryDTO) {

        accountPostTaskDetQueryDTO.setPostTaskId(postTaskId);

        IPage<AccountPostTaskDetVO> postTaskVOIPage = accountPostTaskAdminService.pageDetList(accountPostTaskDetQueryDTO);

        return AjaxResult.success(postTaskVOIPage);
    }


    /**
     * 发帖任务上传图片或者视频
     *
     * @param files   图片或者视频，支持上传多个
     * @param appName app名称 例如 facebook twitter youtube
     * @return 如果是多个文件同时上传，返回的多个 url 以逗号分隔
     */
    @PostMapping("/upload/{appName}")
    public AjaxResult<AccountPostTaskUploadVO> upload(@RequestParam List<MultipartFile> files, @PathVariable String appName) throws Exception {

        if (CollUtil.isEmpty(files)) {
            return AjaxResult.error("请至少选择一个文件");
        }

        Set<String> urls = new HashSet<>();
        for (MultipartFile file : files) {

            UploadValidateAbstract.validater(appName).valid(file);

            // 获取文件扩展名
            String originalFilename = file.getOriginalFilename();
            String name = StrUtil.replace(originalFilename, StrUtil.subBefore(originalFilename, StrUtil.DOT, true), System.currentTimeMillis() + RandomUtil.randomString(5));

            name = StrUtil.replace(name, " ", "");
            ossUtil.uploadFile(ossConfig.getBucketName(), name, file.getInputStream());
            urls.add(view_url.concat(name));
        }

        AccountPostTaskUploadVO accountPostTaskUploadVO = new AccountPostTaskUploadVO(StrUtil.join(StrUtil.COMMA, urls));

        return AjaxResult.success(accountPostTaskUploadVO);

    }

    /**
     * 判断是否是图片
     *
     * @param file
     * @return
     */
    private boolean validateImg(MultipartFile file) {
        return StrUtil.endWith(file.getOriginalFilename(), "png")
                || StrUtil.endWith(file.getOriginalFilename(), "jpg")
                || StrUtil.endWith(file.getOriginalFilename(), "jpeg");
    }

    /**
     * 发帖任务保存
     *
     * @param accountPostTaskDTO {@link AccountPostTaskDTO} 保存参数
     * @return
     * @summary 涉及图片或者视频，需要先调用 {@link #upload(List, String)} 上传接口，得到文件的网络地址，再发起保存请求
     */
    @PostMapping("/save")
    public AjaxResult<?> save(@RequestBody AccountPostTaskSaveDTO accountPostTaskDTO) {

        accountPostTaskAdminService.savePostTask(accountPostTaskDTO);


        return AjaxResult.success();
    }

    /**
     * 发帖任务取消
     *
     * @param cancelDTO {@link AccountPostTaskCancelDTO} 取消参数
     * @return
     */
    @PostMapping("/cancel")
    public AjaxResult<?> cancel(@RequestBody AccountPostTaskCancelDTO cancelDTO) {

        Boolean s = accountPostTaskAdminService.cancel(cancelDTO);

        return AjaxResult.success();
    }

    /**
     * 发帖任务 - 发布
     *
     * @param publishDTO {@link AccountPostTaskPublishDTO} 发布参数
     * @return
     */
    @PostMapping("/publish")
    public AjaxResult<?> publish(@RequestBody AccountPostTaskSaveDTO publishDTO) {

        Boolean s = accountPostTaskAdminService.publish(publishDTO);

        return AjaxResult.success();
    }

    /**
     * 发帖任务 - 重新运行
     *
     * @param rerunDTO {@link AccountPostTaskPublishDTO} 取消参数
     * @return
     */
    @PostMapping("/rerun")
    public AjaxResult<?> rerun(@RequestBody AccountPostTaskPublishDTO rerunDTO) throws IOException {

        Boolean s = accountPostTaskAdminService.rePublish(rerunDTO);

        return AjaxResult.success();
    }

    /**
     * 发帖任务 - 删除
     *
     * @param accountPostTaskDeleteDTO {@link AccountPostTaskDeleteDTO} 取消参数
     * @return
     */
    @PostMapping("/deleteBatch")
    public AjaxResult<?> deleteBatch(@RequestBody AccountPostTaskDeleteDTO accountPostTaskDeleteDTO) {

        Boolean s = accountPostTaskAdminService.deleteBatch(accountPostTaskDeleteDTO);

        return AjaxResult.success();
    }

}
