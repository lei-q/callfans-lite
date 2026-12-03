package cn.callfans.admin.social.controller.admin.cache;

import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.CacheTask;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 任务缓存列表前端控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/cache")
public class TaskCacheController {

    @Resource
    private RedisUtil redisUtil;
    @Resource
    private RedisTemplate<String, CacheTask> redisTemplate;

    @Resource
    private MessageSource messageSource; // 添加国际化消息源

    /**
     * 查询缓存列表
     *
     * @return 缓存任务列表（当前已注释实现，返回null）
     */
    @GetMapping("query")
    public AjaxResult<List<CacheTask>> query() {
//        String cacheKey = RedisKeyUtils.generateCacheKey();
//        List<CacheTask> cacheTaskList = redisTemplate.opsForList().range(cacheKey, 0, -1);
//        // 根据 localDateTime 字段倒序排序
//        Collections.sort(cacheTaskList, new Comparator<CacheTask>() {
//            @Override
//            public int compare(CacheTask t1, CacheTask t2) {
//                return t2.getLocalDateTime().compareTo(t1.getLocalDateTime());
//            }
//        });
//        for (CacheTask cacheTask : cacheTaskList) {
//            if (cacheTask.getTaskStatus().equals(TaskStatusEnum.SUCCESS.toString())) {
//                cacheTask.setTaskStatus(TaskStatusEnum.SUCCESS.getContent());
//            } else if (cacheTask.getTaskStatus().equals(TaskStatusEnum.FAIL.toString())) {
//                cacheTask.setTaskStatus(TaskStatusEnum.FAIL.getContent());
//            } else if (cacheTask.getTaskStatus().equals(TaskStatusEnum.BE_EXECUTED.toString())) {
//                cacheTask.setTaskStatus(TaskStatusEnum.BE_EXECUTED.getContent());
//            } else if (cacheTask.getTaskStatus().equals(TaskStatusEnum.IN_EXECUTION.toString())) {
//                cacheTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION.getContent());
//            } else if (cacheTask.getTaskStatus().equals(TaskStatusEnum.CANCEL.toString())) {
//                cacheTask.setTaskStatus(TaskStatusEnum.CANCEL.getContent());
//            }else if (cacheTask.getTaskStatus().equals(TaskStatusEnum.IN_QUEUE.toString())) {
//                cacheTask.setTaskStatus(TaskStatusEnum.IN_QUEUE.getContent());
//            }
//        }
        return AjaxResult.success(/*cacheTaskList*/);
    }

    /**
     * 清空缓存列表（不允许存在正在执行中的任务）
     *
     * @return 操作结果
     */
    @DeleteMapping("/clear")
    public AjaxResult<?> clearListCache() {
        // 获取缓存列表的长度
        long size = redisUtil.lGetListSize(RedisKeyUtils.generateCacheKey());
        // 获取redis集合列表
        List<CacheTask> cacheTaskList = redisTemplate.opsForList().range(RedisKeyUtils.generateCacheKey(), 0, -1);
        // 遍历集合，删除集合中的元素
        for (CacheTask cacheTask : cacheTaskList) {
            if (cacheTask.getTaskStatus().equals(TaskStatusEnum.IN_EXECUTION.getContent())){
                String message = messageSource.getMessage("task.in.execution",
                        null, "有任务正在执行中，请稍后再试", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            redisUtil.lRemove(RedisKeyUtils.generateCacheKey(), size, cacheTask);
        }
        return AjaxResult.success();
    }

}
