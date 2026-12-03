package cn.callfans.admin.social.controller.admin.upload;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.script.ScriptCreateDTO;
import cn.callfans.social.api.config.api.vo.ScriptCreateVo;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.ApplicationScript;
import cn.callfans.social.api.config.api.service.IApplicationScriptService;
import com.gy.oss.OssUtil;
import com.gy.oss.config.OssConfig;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.Objects;

/**
 * 应用话术前端控制器
 *
 * @author Harman/Kardon
 * @since 2024-07-31
 */
@RestController
@RequestMapping("/social/script")
public class ScriptController {

    private static final Logger log = LoggerFactory.getLogger(ScriptController.class);

    @Resource
    private IApplicationScriptService applicationScriptService;
    @Resource
    private OssUtil minioClient;
    @Resource
    private OssConfig minioConfig;
    @Value("${guyuan.view_url:https://10.0.3.223:8045/social/oss/view/}")
    private String view_url;

    @Resource
    private MessageSource messageSource;
    /**
     * 话术导入
     *
     * @param dto 话术导入参数（包含文件和应用类型）
     * @return 导入结果（含文件信息）
     * @throws Exception IO或业务异常
     */
    @PostMapping("/import")
    public AjaxResult<ScriptCreateVo> accountUploadForExcel(ScriptCreateDTO dto) throws Exception {
        log.info("开始导入话术信息");
        String originalFilename = dto.getFile().getOriginalFilename();
        assert originalFilename != null;
        if (originalFilename.indexOf(".") > 0) {
            String[] originalFilenameEnd = originalFilename.split("\\.");
            if (!Objects.requireNonNull(originalFilenameEnd[originalFilenameEnd.length-1].toLowerCase(Locale.ROOT)).endsWith("txt")) {
                log.info("上传文件格式错误");
                String message = messageSource.getMessage("script.import.file.format.error",
                        null, "上传文件格式错误，只允许.txt文件", LocaleContextHolder.getLocale());
                return AjaxResult.error(message);
            }
        }
        byte[] content = dto.getFile().getBytes();
        String fileContent = new String(content);
        if (fileContent.length() > 1500) {
            String message = messageSource.getMessage("script.import.content.too.long",
                    null, "文件资源字符不可超过1500位", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        minioClient.uploadFile(minioConfig.getBucketName(), originalFilename, dto.getFile().getInputStream());
//        String s2 = minioClient.uploadObject("social-media", originalFilename, dto.getFile().getInputStream(), dto.getFile().getSize());

        ApplicationScript txt = ApplicationScript.builder().scriptFrom("TXT").fileName(originalFilename).filePath(view_url.concat(originalFilename))
                .scriptType(dto.getAppType()).content(fileContent).build();
        applicationScriptService.save(txt);

        return AjaxResult.success(ScriptCreateVo.builder().id(txt.getId().toString()).content(fileContent)
                        .fileUrl(view_url.concat(originalFilename)).fileName(originalFilename).scriptType(dto.getAppType())
                .build());
    }
}
