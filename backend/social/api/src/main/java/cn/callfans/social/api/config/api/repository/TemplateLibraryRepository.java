package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.TemplateLibrary;

import java.util.List;

public interface TemplateLibraryRepository extends BaseRepository<TemplateLibrary>{


    List<TemplateLibrary> selectProductTemplate();

    /**
     * 开始执行任务
     * @param startCacheKey
     */
    void sendStartMsg(String startCacheKey);

    /**
     * 同步任务
     * @param startCacheKey
     * @param componentId
     */
    void sendSyncMsg(String startCacheKey, String componentId) throws InterruptedException;

    /**
     * 根据任务ID取消任务执行
     * @param taskId
     */
    void cancelTask(String taskId);
}
