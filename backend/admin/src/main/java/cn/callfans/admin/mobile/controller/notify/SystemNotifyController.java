package cn.callfans.admin.mobile.controller.notify;

import cn.callfans.admin.mobile.controller.notify.req.GetSystemNotifyReq;
import cn.callfans.admin.mobile.controller.notify.resp.GetSystemNotifyResp;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.enums.MessageState;
import cn.callfans.mobile.api.service.notify.ISystemNotifyService;
import cn.callfans.mobile.api.service.notify.param.SelectUserMsgParam;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.hutool.core.bean.BeanUtil;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;

import static cn.callfans.commons.core.domain.AjaxResult.success;
import static cn.callfans.commons.utils.SecurityUtils.getLoginUser;

/**
 * 云手机消息通知表 前端控制器
 *
 * @author zhuyakang
 * @since 2024-04-22
 */
@RestController
@RequestMapping("/mcc/api/notify")
public class SystemNotifyController {

    private static final Logger logger = LoggerFactory.getLogger(SystemNotifyController.class);

    @Resource
    private ISystemNotifyService systemNotifyService;

    /**
     * 获取系统消息通知信息
     *
     * @param notifyReq 消息查询请求参数
     * @return 消息通知列表
     */
    @GetMapping(value = {"/get", "/get/"})
    public AjaxResult<List<GetSystemNotifyResp>> getMessage(@RequestBody GetSystemNotifyReq notifyReq) {
        logger.info("开始获取用户下可读消息，req：[{}]", JSON.toJSONString(notifyReq));
        SelectUserMsgParam copy = BeanUtil.copyProperties(notifyReq, SelectUserMsgParam.class);
        copy.setOperatorUserId(Objects.requireNonNull(getLoginUser()).getUserId().toString());
        List<SystemNotify> serviceResponse = systemNotifyService.selectNotifyMsgByUserId(copy);
        if (!serviceResponse.isEmpty()) {
            logger.info("获取个人消息通知结束");
            List<GetSystemNotifyResp> copyList = PropertyUtils.toBean(serviceResponse, GetSystemNotifyResp.class);
            return success(copyList);
        }
        return success();
    }

    /**
     * 消息已读
     *
     * @param notifyId 消息主键
     * @return 操作结果
     */
    @PutMapping({"/modify/{notifyId}", "/modify/{notifyId}/"})
    public AjaxResult modify(@PathVariable("notifyId") String notifyId) {
        SystemNotify byId = systemNotifyService.getById(notifyId);
        if (Objects.isNull(byId)) {
            logger.error("查询：{}结果为空", notifyId);
        }
        byId.setMessageState(MessageState.READ);
        systemNotifyService.updateById(byId);
        return success();
    }

    /**
     * 获取某条消息详情
     *
     * @param notifyId 消息主键
     * @return 消息详情
     */
    @GetMapping({"/detail/{notifyId}", "/detail/{notifyId}/"})
    public AjaxResult<SystemNotify> getMessageDetail(@PathVariable("notifyId") String notifyId) {
        SystemNotify byId = systemNotifyService.getById(notifyId);
        if (Objects.isNull(byId)) {
            logger.error("查询：{}结果为空", notifyId);
        }
        byId.setMessageState(MessageState.READ);
        systemNotifyService.updateById(byId);
        return success(byId);
    }

    /**
     * 一键清除：物理删除当前登录用户的全部通知消息（已读+未读）。
     * <p>
     * 删除目标限定为当前登录用户（防越权），同时清理列表 Redis 缓存；
     * 前端刷新页面/重连 WS 后不再收到历史消息。
     *
     * @return 删除条数
     */
    @DeleteMapping({"/clear-all", "/clear-all/"})
    public AjaxResult<Integer> clearAll() {
        String userId = Objects.requireNonNull(getLoginUser()).getUserId().toString();
        logger.info("一键清除通知消息开始, userId：{}", userId);
        int count = systemNotifyService.clearAll(userId);
        logger.info("一键清除通知消息结束, userId：{}, 删除条数：{}", userId, count);
        return success(count);
    }
}

