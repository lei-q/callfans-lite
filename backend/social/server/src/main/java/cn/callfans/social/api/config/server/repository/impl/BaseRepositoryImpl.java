package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.repository.BaseRepository;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/**
 * @author lay
 */
@Service
@DS(DB.CS)
public abstract class BaseRepositoryImpl<Entity> implements BaseRepository<Entity> {

    public BaseMapper<Entity> buildMapper(Class<Entity> entity) {
        String name = entity.getSimpleName();
        return SpringUtil.getBean(StrUtil.lowerFirst(name) + "Mapper");
    }
    public IService<Entity> buildService(Class<Entity> entity) {
        String name = entity.getSimpleName();
        return SpringUtil.getBean(StrUtil.lowerFirst(name) + "ServiceImpl");
    }

    @Override
    public int save(Entity entity) {
        return getMapper().insert(entity);
    }

    @Override
    public boolean saveOrUpdate(Entity entity) {
        return getService().saveOrUpdate(entity);
    }

    @Override
    public int updateById(Entity entity) {
        return getMapper().updateById(entity);
    }

    @Override
    public <VO, Query extends Page<Entity>> IPage<VO> pageList(Query query, Function<Entity, VO> convert) {
        Entity account = query.toEntity();
        LambdaQueryWrapper<Entity> wrapper = Wrappers.lambdaQuery(account);
        return pageList(query, wrapper, convert);
    }

    @Override
    public <VO, Query extends Page<Entity>> IPage<VO> pageList(Query query, Wrapper<Entity> wrapper, Function<Entity, VO> convert) {
        IPage<Entity> entityIPage = getMapper().selectPage((IPage<Entity>) query, wrapper);
        return entityIPage.convert(convert);
    }

    @Override
    public int update(LambdaUpdateChainWrapper<Entity> updateWrapper) {
        return getMapper().update(updateWrapper);
    }

    @Override
    public boolean saveBatch(List<Entity> entities) {
        return getService().saveBatch(entities);
    }

    @Override
    public List<Entity> list() {
        return list(Wrappers.emptyWrapper());
    }

    @Override
    public List<Entity> list(Wrapper<Entity> lambdaQuery) {

        return getService().list(lambdaQuery);
    }

    @Override
    public Entity getOne(LambdaQueryWrapper<Entity> wrapper) {
        return getService().getOne(wrapper.last("limit 1"));
    }

    @Override
    public boolean delBatch(Wrapper<Entity> wrapper) {
        return getService().remove(wrapper);
    }

    @Override
    public boolean delBatchByIds(List<?> ids) {
        return getService().removeBatchByIds(ids);
    }

    @Override
    public boolean updateBatch(Collection<Entity> items) {
        return getService().updateBatchById(items);
    }

    @Override
    public <VO> VO getById(Serializable postSpreadId, Function<Entity, VO> convert) {
        Entity byId = getService().getById(postSpreadId);
        return convert.apply(byId);
    }

    @Override
    public Entity getById(Serializable postSpreadId) {

        return getService().getById(postSpreadId);
    }

    @Override
    public int delById(Serializable id) {
        return getMapper().deleteById(id);
    }

}
