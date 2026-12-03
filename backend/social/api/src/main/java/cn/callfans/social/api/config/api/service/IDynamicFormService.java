package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.appllication.ApplicationDTO;
import cn.callfans.social.api.config.api.dto.appllication.DynamicFormDTO;
import cn.callfans.social.api.config.api.dto.appllication.DynamicFormPageDTO;
import cn.callfans.social.api.config.api.vo.app.ApplicationTypeVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormAddVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormColumnVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormVO;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;
import java.util.Map;

public interface IDynamicFormService extends IService<DynamicForm> {
    /**
     * 保存表单
     *
     * @param dynamicFormDTO 表单数据
     */
    DynamicFormAddVO saveDynamicForm(DynamicFormDTO dynamicFormDTO);

    /**
     * 查询表单分页
     *
     * @param dynamicFormPageDTO 分页参数
     * @return 结果
     */
    Page<JSONObject> queryDynamicForm(DynamicFormPageDTO dynamicFormPageDTO);

    /**
     * 查询表单字段
     *
     * @param dynamicFormPageDTO 查询参数
     * @return 结果
     */
    List<Map<String, Object>> queryDynamicFormColumn(DynamicFormPageDTO dynamicFormPageDTO);

    /**
     * 查询表单字段
     *
     * @return 结果
     */
    List<DynamicFormColumnVO> queryDynamicFormTable();

    /**
     * 根据id查询表单字段
     * @param id id
     * @return 结果
     */
    DynamicFormVO queryDynamicFormById(String id);

    List<ApplicationTypeVO> queryDynamicFormApplicationType(ApplicationDTO applicationDTO);
}
