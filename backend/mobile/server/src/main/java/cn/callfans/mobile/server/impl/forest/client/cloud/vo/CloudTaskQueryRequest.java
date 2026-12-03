package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 任务滚动查询请求（OpenAPI schema: TaskQueryRequest）。
 * <p>
 * 查询当前 AK 所属租户的任务；scroller 必填，筛选条件可省略或为 null，多个条件取交集，接口不自动限制日期。
 * 不支持 tenantId、objectCodes、createdFrom、createdTo 等额外字段；云机编号筛选及结果字段统一使用 phoneCode。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudTaskQueryRequest {

    /**
     * 本次查询的滚动窗口，必填；按任务 ID 降序读取，首次查询游标为 null
     */
    private CloudScroller scroller;

    /**
     * 板卡编号，精确匹配；包含该板卡的云机任务，空串和空白非法。
     * 总长 2～64 位，以 B 开头，后续仅允许大写字母、数字、下划线和连字符；省略或 null 不筛选。
     * 不能与服务器任务对象或服务器任务类型组合
     */
    private String boardCode;

    /**
     * 云机编号，精确匹配；与板卡编号分别筛选，空串和空白非法。
     * 总长 2～64 位，以 P 开头，后续仅允许大写字母、数字、下划线和连字符；省略或 null 不筛选。
     * 指定云机编号时 taskTarget 只能为 3，taskType 只能选云手机类型
     */
    private String phoneCode;

    /**
     * 任务 ID，精确匹配；必须是 1～9223372036854775807 的正整数十进制字符串，不接受前导零；省略或 null 不筛选
     */
    private String taskId;

    /**
     * 任务对象：1 服务器，2 板卡，3 云手机；云机编号只能与云手机任务对象组合。
     * 仅接受 JSON 整数字面量，不接受字符串、小数、科学计数法或布尔值；省略或 null 不筛选
     */
    private Integer taskTarget;

    /**
     * 任务类型编码，须与任务对象一致；仅接受 JSON 整数字面量，省略或 null 不筛选。
     * 11001=板卡注册；21001=板卡硬件重启；21002=板卡断电；21003=板卡供电；22001=板卡服务重启；22002=板卡重置；
     * 22003=移除镜像；22004=镜像预热；22005=KMOD 修改；32001=创建云机；32002=启动云机；32003=停止云机；
     * 32004=重启云机；32005=重置云机；32006=删除云机；32007=更换品牌机型；32008=更换云机镜像；32009=安装应用；
     * 32010=卸载应用；32011=推送文件；32012=一键新机；32013=云机备份；32014=云机还原；32015=启动代理；
     * 32016=关闭代理；32017=云机截图；32018=云机出口 IP（PHONE_EGRESS_IP）；32019=文档未给出名称说明
     */
    private Integer taskType;

    /**
     * 任务状态：0 = 排队中；1 = 待执行；2 = 执行中；6 = 执行成功；-1 = 执行失败；-2 = 执行前取消；-3 = 执行超时。
     * 仅接受 JSON 整数字面量，省略或 null 不筛选
     */
    private Integer status;

    /**
     * 创建人包含匹配，首尾空白去除，空串不筛选；百分号和下划线按普通字符匹配。
     * 仅接受字符串，省略、null 或仅空白不筛选
     */
    private String createdBy;

    /**
     * 创建时间闭合区间；包含 from 和 to，允许相等，开始不能晚于结束；
     * 两端可分别省略或为 null，空字符串非法
     */
    private CloudInstantRange createdAt;
}
