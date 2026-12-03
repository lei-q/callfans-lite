package cn.callfans.admin.social.controller.admin.sms;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.sms.SmsQueryDTO;
import cn.callfans.social.api.config.server.listener.excel.utils.ExcelContextUtil;
import cn.callfans.social.api.config.server.listener.excel.utils.RequestContextUtil;
import cn.callfans.social.api.config.api.repository.SmsRepository;
import cn.callfans.social.api.config.api.vo.sms.SmsVO;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.entities.SystemNotify;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.support.ExcelTypeEnum;
import com.alibaba.excel.util.StringUtils;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;

/**
 * 消息队列管理
 *
 * @author Harman/Kardon
 * @since 2024-05-17
 */
@RestController
@RequestMapping("/social/sms")
public class SmsController {

    private static final Logger logger = LoggerFactory.getLogger(SmsController.class);

    @Value("${callfans.error.file_path}")
    private String errorFilePath;
    @Resource
    private SmsRepository smsRepository;

    /**
     * 获取当前用户未读消息（分页）
     *
     * @param queryDTO 消息查询参数
     * @return 消息分页结果
     */
//    @DataScope
    @PreAuthorize("@ss.hasPermi('sms:page')")
    @GetMapping("/page")
    public AjaxResult<IPage<SmsVO>> page(SmsQueryDTO queryDTO) {
        IPage<SmsVO> smsPageByNotifyUser = smsRepository.getSmsPageByNotifyUser(queryDTO);
        return AjaxResult.success(smsPageByNotifyUser);
    }

    /**
     * 清除某用户下全部未读消息
     *
     * @return 操作结果
     */
    @PreAuthorize("@ss.hasPermi('sms:read:all')")
    @PutMapping("read/all")
    public AjaxResult readAll() {
        Long userId = SecurityUtils.getLoginUser().getUserId();
        logger.info("清除用户：{}下未读消息", userId);
        smsRepository.readAllSms(userId.toString());
        return AjaxResult.success();
    }

    /**
     * 单条消息已读（标记为已读，若消息携带失败文件则一并下载）
     *
     * @param smsId 消息id
     * @return 操作结果
     */
    @PreAuthorize("@ss.hasPermi('sms:read')")
    @GetMapping("/read/{smsId}")
    public AjaxResult read(@PathVariable String smsId) {
        SystemNotify byId = smsRepository.getService().getById(smsId);
        if (null != byId) {
            smsRepository.readSms(smsId);
            if(StringUtils.isNotBlank(byId.getFailedFile())) {
                HttpServletResponse response = RequestContextUtil.getResponse();
                try {
                    ExcelContextUtil.setDownloadHeader(response, byId.getFailedFile());
                    EasyExcel.write(response.getOutputStream())
                            .autoCloseStream(true)
                            .withTemplate(new File(errorFilePath.concat(byId.getFailedFile())))
                            .excelType(ExcelTypeEnum.XLSX)
                            .needHead(false)
                            .sheet()
                            .doWrite(new ArrayList<>());
                } catch (IOException e) {
                    logger.error("文件下载发生异常，e:{}", e.getMessage());
                }
                logger.info("文件下载结束");
            }
        }
        return AjaxResult.success();
    }
}
