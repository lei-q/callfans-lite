package cn.callfans.admin.social.controller.admin.text;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.text.*;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import cn.callfans.social.api.config.api.vo.text.TextLibDetailVo;
import cn.callfans.social.api.config.api.vo.text.TextLibFieldDetailVo;
import cn.callfans.social.api.config.api.vo.text.TextPageVo;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static cn.callfans.commons.constants.ServiceStatus.SUCCESS;

/**
 * 文本库 前端控制器
 *
 * @author Harman/Kardon
 * @since 2025-05-07
 */
@RestController
@RequestMapping("/social/text-library")
public class TextLibraryController {

    @Resource
    private TextLibraryRepository textRepository;

    @Resource
    MessageSource messageSource;

    /**
     * 更新文本库
     *
     * @param textLibUpdDTO 文本库参数
     * @return 文本库ID
     */
    @PostMapping("/update")
    public AjaxResult<String> update(@RequestBody TextLibUpdDTO textLibUpdDTO) {
        validateRowContent(textLibUpdDTO);
        return AjaxResult.success(SUCCESS, textRepository.addOrUpdateTextLibrary(textLibUpdDTO));
    }

    /**
     * 批量更新文本库
     *
     * @param textLibUpdDTOs 批量文本库参数
     * @return 批量更新结果
     */
    @PostMapping("/batch/update")
    public AjaxResult batchUpdate(@RequestBody TextLibBatchUpdDTO textLibUpdDTOs) {
        textLibUpdDTOs.getBatchDtos().forEach(this::validateRowContent);
        textLibUpdDTOs.getBatchDtos().forEach(textLibUpdDTO -> textRepository.addOrUpdateTextLibrary(textLibUpdDTO));
        return AjaxResult.success();
    }

    private void validateRowContent(TextLibUpdDTO row) {
        boolean hasContent = Stream.of(row.getTopic(), row.getTitle(), row.getHashTags(),
                row.getMainTextRef(), row.getMainText(), row.getKeyWords(), row.getCoverText(),
                row.getTaskRef(), row.getAigcId()).anyMatch(StrUtil::isNotBlank);
        if (hasContent) {
            return;
        }
        List<Map<String, Object>> components = row.getComponentParam();
        if (components == null && StrUtil.isNotBlank(row.getTextId())) {
            // 未传组件参数时，数据库更新会保留原组件配置。
            TextLibrary existing = textRepository.getById(row.getTextId());
            if (existing != null) {
                components = existing.getComponentParam();
            }
        }
        if (components != null && components.stream().anyMatch(component -> component != null && !component.isEmpty())) {
            return;
        }
        throw new BusinessException(messageSource.getMessage("text.library.new.row.empty", null,
                "请先填写文案或关联素材、AIGC 后再保存", LocaleContextHolder.getLocale()));
    }

    /**
     * 分页查询
     *
     * @param textLibPageDTO 分页参数
     * @return 文本库分页结果
     */
    @PostMapping("/page")
    public AjaxResult<IPage<TextPageVo>> page(@RequestBody TextLibPageDTO textLibPageDTO) {
        IPage<TextPageVo> textPageVoPage = textRepository.pageTextLibrary(textLibPageDTO);
        return AjaxResult.success(textPageVoPage);
    }

    /**
     * 删除文本库信息(支持批量)
     *
     * @param textLibDelDTO 删除参数
     * @return 删除结果
     */
    @DeleteMapping("/del")
    public AjaxResult delete(@RequestBody TextLibIdsDTO textLibDelDTO) {
        return AjaxResult.success(textRepository.deleteTextLibraryByIds(textLibDelDTO.getTextIds()));
    }

    /**
     * 启用或禁用文本库 (支持批量)
     *
     * @param stateDTO 启停状态参数
     * @return 修改结果
     */
    @PutMapping("/modify")
    public AjaxResult modify(@RequestBody TextLibUpdStateDTO stateDTO) {
        return AjaxResult.success(textRepository.modifyTextLibraryState(stateDTO.getLibState(), stateDTO.getTextIds()));
    }

    /**
     * 立即执行
     *
     * @param idsDTO 文本库ID集合
     * @return 执行结果
     */
    @PutMapping("/start")
    public AjaxResult start(@RequestBody TextLibIdsDTO idsDTO) {
        if (textRepository.startTextLibraryByIds(idsDTO.getTextIds())) {
            String ignoredDisabledText = messageSource.getMessage(
                    "text.library.ignored.disabled",
                    null,
                    "已忽略禁用的文案",
                    LocaleContextHolder.getLocale()
            );
            return AjaxResult.success(ignoredDisabledText, null);
        }

        String operationSuccess = messageSource.getMessage(
                "operation.success",
                null,
                "操作成功",
                LocaleContextHolder.getLocale()
        );
        return AjaxResult.success(operationSuccess, null);
    }


    /**
     * 取消执行(支持批量)
     *
     * @param idsDTO 文本库ID集合
     * @return 取消结果
     */
    @PutMapping("/cancel")
    public AjaxResult cancel(@RequestBody TextLibIdsDTO idsDTO) {
        return AjaxResult.success(textRepository.cancelTextLibraryByIds(idsDTO.getTextIds()));
    }

    /**
     * 获取文本库详情
     *
     * @param id 文本库ID
     * @return 文本库详情
     */
    @GetMapping("/detail/{id}")
    public AjaxResult<TextLibDetailVo> detail(@PathVariable("id") String id) {
        return AjaxResult.success(textRepository.detailTextLibraryById(id));
    }

    /**
     * 获取文本库列表详情
     *
     * @param id 文本库ID
     * @return 文本库详情列表
     */
    @GetMapping("/list/{id}")
    public AjaxResult<List<TextLibDetailVo>> detailList(@PathVariable("id") String id) {
        return AjaxResult.success(textRepository.detailListById(id));
    }

    /**
     * 文本库批量关联
     *
     * @param textLibBatchDTO 批量关联参数
     * @return 关联结果
     */
    @PostMapping("/batch")
    public AjaxResult batch(@RequestBody TextLibBatchDTO textLibBatchDTO) {
        textRepository.batchUpdateTextLibrary(textLibBatchDTO);
        return AjaxResult.success();
    }

    /**
     * 获取文本库字段信息
     *
     * @return 字段信息列表
     */
    @GetMapping("/field")
    public AjaxResult<List<TextLibFieldDetailVo>> field() {
        String mainTextCh = messageSource.getMessage("text.field.mainText.ch", null, "主文案", LocaleContextHolder.getLocale());
        String topicCh = messageSource.getMessage("text.field.topic.ch", null, "主题", LocaleContextHolder.getLocale());
        String titleCh = messageSource.getMessage("text.field.title.ch", null, "发布文案", LocaleContextHolder.getLocale());
        String hashTagsCh = messageSource.getMessage("text.field.hashTags.ch", null, "标签", LocaleContextHolder.getLocale());
        String mainTextRefCh = messageSource.getMessage("text.field.mainTextRef.ch", null, "主文案参照", LocaleContextHolder.getLocale());
        String keyWordsCh = messageSource.getMessage("text.field.keyWords.ch", null, "关键字", LocaleContextHolder.getLocale());
        String coverTextCh = messageSource.getMessage("text.field.coverText.ch", null, "封面文案", LocaleContextHolder.getLocale());

        List<TextLibFieldDetailVo> builders = new ArrayList<>(List.of(
                TextLibFieldDetailVo.builder()
                        .fieldCh("mainText").fieldEn(mainTextCh).build(),
                TextLibFieldDetailVo.builder()
                        .fieldCh("topic").fieldEn(topicCh).build(),
                TextLibFieldDetailVo.builder()
                        .fieldCh("title").fieldEn(titleCh).build(),
                TextLibFieldDetailVo.builder()
                        .fieldCh("hashTags").fieldEn(hashTagsCh).build(),
                TextLibFieldDetailVo.builder()
                        .fieldCh("mainTextRef").fieldEn(mainTextRefCh).build(),
                TextLibFieldDetailVo.builder()
                        .fieldCh("keyWords").fieldEn(keyWordsCh).build(),
                TextLibFieldDetailVo.builder()
                        .fieldCh("coverText").fieldEn(coverTextCh).build()
        ));
        return AjaxResult.success(builders);
    }
}
