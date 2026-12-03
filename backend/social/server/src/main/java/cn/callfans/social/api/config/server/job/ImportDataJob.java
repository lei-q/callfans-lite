package cn.callfans.social.api.config.server.job;


import cn.callfans.social.api.config.api.entities.ImportDataTask;
import cn.callfans.social.api.config.api.enums.BusinessTypeEnum;
import cn.callfans.social.api.config.api.enums.ImportDataTaskEnum;
import cn.callfans.social.api.config.api.repository.ImportDataTaskRepository;
import cn.callfans.social.api.config.server.impl.network.NetworkServiceImpl;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 网络配置导入定时任务
 */
@Slf4j
@Component
public class ImportDataJob {

    @Resource
    private ImportDataTaskRepository importDataTaskRepository;

    @Resource
    private NetworkServiceImpl networkService;

    /**
     * 每30秒扫描一次待处理的导入任务
     */
    @Scheduled(cron = "0/10 * * * * ?")
    public void processImportTasks() {
        log.info("开始扫描网络配置导入任务");

        try {
            // 查询是否有处理中的任务
            long processingCount = importDataTaskRepository.getService().count(
                    new LambdaQueryWrapper<ImportDataTask>()
                            .eq(ImportDataTask::getStatus, ImportDataTaskEnum.PROCESSING)
            );

            if (processingCount > 0) {
                log.info("存在处理中的任务，跳过本次扫描");
                return;
            }

            // 查询待处理的任务，按创建时间排序
            List<ImportDataTask> pendingTasks = importDataTaskRepository.getService().list(
                    new LambdaQueryWrapper<ImportDataTask>()
                            .eq(ImportDataTask::getStatus, ImportDataTaskEnum.PENDING)
                            .orderByAsc(ImportDataTask::getCreateTime)
                            .last("LIMIT 1")
            );

            if (pendingTasks.isEmpty()) {
                log.info("没有待处理的导入任务");
                return;
            }

            ImportDataTask task = pendingTasks.get(0);
            log.info("开始处理导入任务: {}", task.getId());
            
            // 处理任务
            if (BusinessTypeEnum.NETWORK_IMPORT.equals(task.getBusinessType())){
                networkService.processImportTask(String.valueOf(task.getId()));
            }else if (BusinessTypeEnum.ACCOUNT_IMPORT.equals(task.getBusinessType())){
                //TODO
            }


        } catch (Exception e) {
            log.error("扫描导入任务异常", e);
        }
    }
}
