package cn.callfans.social.api.config.api.service.measure;

import cn.callfans.social.api.config.api.dto.datacenter.PointsFindDTO;
import cn.callfans.social.api.config.api.dto.datacenter.PointsSaveDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointDataDTO;
import cn.callfans.social.api.config.api.dto.maesure.MeasurePointHotPostDTO;
import cn.callfans.social.api.config.api.vo.Points.PointsVO;
import cn.callfans.social.api.config.api.vo.account.AccountDataInfoVO;
import cn.callfans.social.api.config.api.vo.account.AccountHotPostVO;
import cn.callfans.social.api.config.api.vo.measure.MeasurePointVO;
import cn.callfans.commons.aspectj.DataScopeParams;

import java.util.Map;

public interface PointService {
    /**
     * 查询测点
     *
     * @return 结果
     */
    MeasurePointVO findMeasurePoint(String appId);

    /**
     * 查询账号信息
     *
     * @return 结果
     */
    AccountDataInfoVO findAccountInfo(String appId, DataScopeParams dsp);

    /**
     * 查询账号年月日概览信息
     *
     * @param measurePointDataDTO 查询条件
     * @param asp
     * @return 结果
     */
    Map<String, Map<String, Integer>> findAccountOverViewInfo(MeasurePointDataDTO measurePointDataDTO, DataScopeParams asp);

    /**
     * 账号年月日数据统计
     *
     * @param measurePointDTO 查询条件
     * @return 结果
     */
    Map<String, Map<String, Integer>> findAccountOverView(MeasurePointDTO measurePointDTO);

    /**
     * 查询账号热帖
     *
     * @param measurePointHotPostDTO 查询条件
     * @return 结果
     */
    AccountHotPostVO findAccountHotPost(MeasurePointHotPostDTO measurePointHotPostDTO);

    /**
     * 查询测点
     *
     * @param pointsFindDTO 查询条件
     * @return 结果
     */
    PointsVO findPoints(PointsFindDTO pointsFindDTO);

    /**
     * 保存测点
     *
     * @param pointsSaveDTO 保存条件
     */
    void savePoints(PointsSaveDTO pointsSaveDTO);

    /**
     * 查询自定义测点
     *
     * @return 结果
     */
    PointsVO customPoints(PointsFindDTO dto);
}
