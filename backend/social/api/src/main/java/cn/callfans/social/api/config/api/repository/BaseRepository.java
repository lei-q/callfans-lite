package cn.callfans.social.api.config.api.repository;


import cn.callfans.social.api.config.api.dataobject.Page;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
import com.baomidou.mybatisplus.extension.service.IService;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/**
 * @author lay
 */
public interface BaseRepository<Entity> {

    BaseMapper<Entity> getMapper();
    IService<Entity> getService();



    /**
     *
     * @param entity
     */
    int save(Entity entity);

    boolean saveOrUpdate(Entity entity);

    int updateById(Entity entity);

    <VO> VO getById(Serializable postSpreadId, Function<Entity, VO> convert);
    Entity getById(Serializable postSpreadId);

    int delById(Serializable id);

    <VO, Query extends Page<Entity>> IPage<VO> pageList(Query query, Function<Entity, VO> convert);

    <VO, Query extends Page<Entity>> IPage<VO> pageList(Query query, Wrapper<Entity> wrapper, Function<Entity, VO> convert);

    int update(LambdaUpdateChainWrapper<Entity> updateWrapper);

    boolean saveBatch(List<Entity> entities);

    List<Entity> list();
    List<Entity> list(Wrapper<Entity> lambdaQuery);

    Entity getOne(LambdaQueryWrapper<Entity> wrapper);

    boolean delBatch(Wrapper<Entity> wrapper);

    boolean delBatchByIds(List<?> ids);

    boolean updateBatch(Collection<Entity> items);
}
