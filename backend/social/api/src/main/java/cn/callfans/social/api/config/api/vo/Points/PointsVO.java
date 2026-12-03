package cn.callfans.social.api.config.api.vo.Points;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


@Builder
@AllArgsConstructor
@NoArgsConstructor
@Data
public class PointsVO {

    /**
     * 账号信息
     */
    private BaseDataVO accountPoints;

    /**
     * 基础数据
     */
    private BaseDataVO baseDataPoints;

    /**
     * 互动数据
     */
    private BaseDataVO interactionDataPoints;

    /**
     * 推荐数据
     */
    private BaseDataVO recommendDataPoints;

    /**
     * 平台数据
     */
    private BaseDataVO platformDataPoints;

    /**
     * 作品数据
     */
    private BaseDataVO workDataPoints;
    /**
     * 社群数据
     */
    private BaseDataVO associationDataPoints;

    /**
     * 舆情数据
     */
    private BaseDataVO publicSentimentDataPoints;
}

