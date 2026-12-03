package cn.callfans.social.api.config.server.impl.task;



import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.PostOrderEnum;
import cn.callfans.social.api.config.api.enums.BatchTimeModeEnum;
import cn.callfans.social.api.config.api.enums.ScheduleBatchFailCode;
import cn.callfans.social.api.config.api.enums.TaskCategory;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBoardLoadDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBatchOperateDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBatchUpdDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBatchUpdateTimeDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleDetachCancelDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleDetachDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleIntervalRangeDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleSaveBatchDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleUpdDTO;
import cn.callfans.social.api.config.api.enums.PlanAccountState;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.DynamicFormRepository;
import cn.callfans.social.api.config.api.repository.SystemPlanRelRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import cn.callfans.social.api.config.api.service.task.ComplexStringSorter;
import cn.callfans.social.api.config.api.service.task.SystemTaskScheduleAdminService;
import cn.callfans.social.api.config.api.utils.ScheduleDetachUtils;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.CronUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.SystemPlanRel;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBatchUpdateTimeVO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBoardLoadVO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBoardSlotVO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleAccDbVo;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleIntervalRangeVO;
import cn.callfans.social.api.config.server.mapper.SystemTaskScheduleMapper;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.hutool.core.date.LocalDateTimeUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.xxl.job.core.biz.model.ReturnT;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
@DS(DB.CS)

@Slf4j
public class SystemTaskScheduleAdminServiceImpl implements SystemTaskScheduleAdminService {

    /**
     * 最小间隔（分钟）。与参数校验口径一致，间隔至少 5 分钟。
     * <p>注：原实现会把发布时间向上取整到 5 分钟整（{@code roundUpTime}），
     * 该取整已按业务要求停用（间隔是多少就加多少，不再吸附到 5 分钟刻度），
     * 这里的 5 分钟只是产品口径上的下限。
     */
    private static final int MIN_INTERVAL = 5;

    /**
     * 未传间隔时沿用的历史随机区间（5-20 分钟）。
     */
    private static final int LEGACY_MIN_INTERVAL = 5;
    private static final int LEGACY_MAX_INTERVAL = 20;

    /**
     * 单块芯片板卡在同一时间段内允许的最大日程任务数（看板格子颜色上限）。
     */
    private static final int BOARD_TASK_LIMIT = 5;

    /**
     * 时间格默认粒度（分钟），前端未传 slotMinutes 时按 10 分钟一个时间格返回，
     * 保证看板格子能精确落到具体时间范围。
     */
    private static final int DEFAULT_SLOT_MINUTES = 10;

    /**
     * MINUTE 类型循环日程未配置间隔时的兜底间隔（分钟），与历史默认值一致。
     */
    private static final int DEFAULT_REPEAT_INTERVAL = 5;

    /**
     * 单个日程在统计窗口内最多展开的期次数（防御异常数据导致死循环）。
     */
    private static final int MAX_OCCURRENCES_PER_TASK = 20_000;

    /**
     * 单个任务期次最多占用的时间格数（防御异常时长导致死循环）。
     */
    private static final int MAX_SLOTS_PER_TASK = 20_000;

    /**
     * 批量修改日程时不允许修改的字段：执行时间/调度设置与任务身份。
     * <p>
     * 批量修改只改任务参数（task_data / title / schedule_name）与执行延后时间（delayTimeRange），
     * 其它时间相关字段即使前端传了也直接丢弃。延后时间变化后的 cron/next_time 由
     * {@code updateScheduleParams} 重算，因此 cronExpr 始终不允许前端直传。
     */
    private static final Set<String> BATCH_UPDATE_IGNORED_KEYS = Set.of(
            "id", "scheduleId", "planId", "templateId", "taskId", "jobId",
            "executionTime", "endTime", "nextTime", "scheduleType", "repeatInterval",
            "durationTime", "isActive", "cronExpr",
            "programId", "appId", "taskType", "taskCategory", "taskColour", "sourceScheduleId");

    @Resource
    private SystemTaskScheduleRepository scheduleRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private DynamicFormRepository dynamicFormRepository;

    @Resource
    private SystemPlanRelRepository planRelRepository;

    @Resource
    private SystemTaskScheduleMapper scheduleMapper;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private IArmServerService armServerService;

    @Resource
    private CallfansJobService callfansJobService;

    @Value("${callfans.job.groupId}")
    private Integer jobGroup;

    @Resource
    private MessageSource messageSource;


    @Override
    public void saveBatchSchedule(ScheduleSaveBatchDTO schedules) {
        List<Account> accounts = accountRepository.listAccounts(Arrays.asList(schedules.getAccountId()));

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        int putCount = schedules.getPutCount();
        if (putCount <= 0) {
            throw new BusinessException("放入数量必须大于0");
        }
        if (schedules.getIntervalTime() < 0) {
            throw new BusinessException("间隔时间必须大于0");
        }
        // 获取作品描述和素材
        DynamicForm dynamicForm = dynamicFormRepository.getById(schedules.getProgramId());
        List<Map<String, Object>> form = dynamicForm.getForm();

        Map<String, Object> formData = form.stream()
                .map(item -> new JSONObject(item))
                .collect(
                        HashMap::new,
                        (map, jsonObject) -> {
                            String prop = jsonObject.getStr("prop");
                            List<String> mulLineText = new ArrayList<>();

                            if ("text".equals(prop)) {
                                Object text = schedules.get("text");
                                if (Objects.isNull(text) || StrUtil.isBlank(text.toString())) {
                                    throw new BusinessException("作品描述不能为空");
                                }
                                mulLineText = StrUtil.split((String) text, StrUtil.LF);
                                map.put(prop, mulLineText);
                            }
                            else if ("file".equals(prop)) {
                                PostOrderEnum postOrderEnum = schedules.getPostOrderEnum();
                                JSONArray fileUrlsJsonArray = JSONUtil.parseArray(schedules.get("file"));

                                if (fileUrlsJsonArray.isEmpty()) {
                                    throw new BusinessException("素材不能为空");
                                }
                                if (fileUrlsJsonArray.size() < putCount * mulLineText.size()) {
                                    throw new BusinessException("素材数量必须大于等于放入数量乘以描述数量");
                                }

                                List<JSONObject> sortedFiles = fileUrlsJsonArray.stream()
                                        .map(fileUrl -> (JSONObject) fileUrl)
                                        .sorted(Comparator.comparing(
                                                o -> o.getStr("fileName"),
                                                postOrderEnum.equals(PostOrderEnum.NAME_DESC) ?
                                                        ComplexStringSorter.customReverseComparator :
                                                        ComplexStringSorter.customComparator
                                        ))
                                        .toList();
                                map.put(prop, sortedFiles);
                            }
                            else if ("folder".equals(prop)) {
                                if (EmptyUtil.isNullOrEmpty(schedules)) {
                                    throw new BusinessException("schedules 对象不能为空");
                                }
                                schedules.put("folder", "folder");
                                map.put(prop, schedules.get(prop));
                            }
                            else {
                                Object value = schedules.get(prop);
                                map.put(prop, value);
                            }
                        },
                        HashMap::putAll
                );


        // 获取分发策略参数
        int putNumber = schedules.getPutCount();

        // 验证放入数量合法性
        List<?> materials = (List<?>) formData.get("file");
        List<Object> mutableMaterials = new ArrayList<>(materials);// 可变素材列表
        List<?> postNames = (List<?>) formData.get("text");
        if (putNumber < 1 || putNumber > mutableMaterials.size() / postNames.size()) {
            throw new BusinessException("放入数量超出合法范围，最大允许值：" + mutableMaterials.size() / postNames.size());
        }

        // 新增发布策略实现
        // 获取发布策略参数
        int dailyCount = schedules.getPublishCount();        // 每天发布数量
        int interval = schedules.getIntervalTime();           // 间隔时间（分钟）
        int randomOffset = schedules.getOffsetTime();   // 随机偏移量（分钟）
        LocalTime windowStart = schedules.getWindowStartTime();  // 发布窗口开始时间
        LocalTime windowEnd = schedules.getWindowEndTime();      // 发布窗口结束时间
        LocalDate startDate = schedules.getStartDate();          // 日程开始日期
        String timeZone = schedules.getTimeZone();               // 时区
        String accountId = schedules.getAccountId();             // 账号id

        // 参数校验
        validatePublishParams(dailyCount, interval, randomOffset, windowStart, windowEnd);

        // 计算时间计划
        List<LocalDateTime> publishTimes = calculatePublishTimes(
                postNames.size(),
                dailyCount,
                interval,
                randomOffset,
                windowStart,
                windowEnd,
                startDate,
                timeZone,
                accountId
        );

        // 保存最终结果
        for (int i = 0; i < postNames.size(); i++) {
            ScheduleUpdDTO scheduleUpdDTO = new ScheduleUpdDTO();
            String postName = postNames.get(i).toString();

            // 生成文件夹名称
            String folderName = generateFolderName(postNames, accounts, publishTimes).get(i);

            // 自动偏移至可用时间（每次+5分钟，避免冲突）
            LocalDateTime publishTime = findNextAvailableTime(accountId, publishTimes.get(i));
            // 时区感知：即便起点通过 assertWindowNotPast，间隔累加后也可能落到当前时间之前
            assertPublishTimeNotPast(timeZone, publishTime, i);
            publishTimes.set(i, publishTime);

            PlanUpdDTO.UpTaskSchedule upTaskSchedule = new PlanUpdDTO.UpTaskSchedule();
            // 将表单字段直接放入 upTaskSchedule 顶层
            for (Map.Entry<String, Object> entry : formData.entrySet()) {
                upTaskSchedule.put(entry.getKey(), entry.getValue());
            }
            // 覆盖当前日程特有的值
            upTaskSchedule.put("text", postName);
            JSONArray material = new JSONArray();
            while (material.size() < putNumber && !mutableMaterials.isEmpty()) {
                material.add(mutableMaterials.remove(0));
            }
            upTaskSchedule.put("file", material);
            upTaskSchedule.put("folder", folderName);
            upTaskSchedule.put("title", folderName);
            upTaskSchedule.put("executionTime", publishTime.format(formatter));
            upTaskSchedule.put("scheduleType", ScheduleType.SINGLE);
            upTaskSchedule.put("durationTime", 5L);
            upTaskSchedule.put("appId", schedules.getAppId());
            upTaskSchedule.put("programId", schedules.getProgramId());
            upTaskSchedule.put("taskColour", selectColors());
            if (ObjectUtil.isNotEmpty(schedules.getTagId())) {
                upTaskSchedule.put("tagId", schedules.getTagId());
            }
            // 延后执行时间范围（分钟）—— 从 ScheduleSaveBatchDTO 桥接到 UpTaskSchedule；
            // 前端漏传时 getDelayTimeRange() 兜底返回 0
            upTaskSchedule.put("delayTimeRange", schedules.getDelayTimeRange());
            scheduleUpdDTO.setTaskSchedule(upTaskSchedule);
            scheduleUpdDTO.setAccountId(schedules.getAccountId());
            scheduleUpdDTO.setAccIds(Collections.singletonList(schedules.getAccountId()));
            scheduleRepository.updateScheduleAccounts(scheduleUpdDTO, accounts);
        }
    }

    //jesus2_0409_0409_04_04
    //jesus2_0409 是账号名+当天日期
    //_0409_ 第二段是这个任务将会发布的日期
    //_04_这个是只当日一共会发几条
    //_04  ，最后的04是指当日发的第几条
    private List<String> generateFolderName(List<?> postNames, List<Account> accounts, List<LocalDateTime> publishTimes) {
        // 处理空账号列表
        if (accounts == null || accounts.isEmpty()) {
            return null;
        }

        // 获取第一个账号名称
        String accountName = accounts.get(0).getAppAccount();

        // 处理空post列表
        if (postNames == null || postNames.isEmpty()) {
            return Collections.emptyList();
        }

        // 计算总条数（两位数格式）
        int totalCount = postNames.size();
        String formattedTotal = String.format("%02d", totalCount);

        // 生成文件夹名称列表
        List<String> folderNames = new ArrayList<>();
        for (int i = 0; i < totalCount; i++) {
            // 计算当前序号（从1开始，两位数格式）
            String formattedIndex = String.format("%02d", i + 1);

            String todayDate = publishTimes.get(i).format(DateTimeFormatter.ofPattern("MMddHHmmss"));

            // 构建完整文件夹名称
            String folderName = String.format("%s_%s_%s_%s",
                    accountName,
                    todayDate,
                    formattedTotal,
                    formattedIndex);

            folderNames.add(folderName);
        }

        return folderNames;
    }

    /**
     * 新的生成文件夹名称
     * @param publishCount 发布数量
     * @param account 账号
     * @param publishTimes 发布时间
     * @return 文件夹名称列表
     */
    private List<String> newGenerateFolderName(Integer publishCount, Account account, List<LocalDateTime> publishTimes) {
        // 处理空账号列表
        if (account == null) {
            return Collections.emptyList();
        }

        // 获取第一个账号名称
        String accountName = account.getAppAccount();

        // 处理空post列表
        if (publishCount == null || publishCount < 1) {
            return Collections.emptyList();
        }

        // 计算总条数（两位数格式）
        String formattedTotal = String.format("%02d", publishCount);

        // 生成文件夹名称列表
        List<String> folderNames = new ArrayList<>();
        for (int i = 0; i < publishCount; i++) {
            // 计算当前序号（从1开始，两位数格式）
            String formattedIndex = String.format("%02d", i + 1);

            String todayDate = publishTimes.get(i).format(DateTimeFormatter.ofPattern("MMddHHmmss"));

            // 构建完整文件夹名称
            String folderName = String.format("%s_%s_%s_%s",
                    accountName,
                    todayDate,
                    formattedTotal,
                    formattedIndex);

            folderNames.add(folderName);
        }

        return folderNames;
    }


    /**
     * 日程随机选择颜色
     *
     * @return 颜色
     */
    private String selectColors() {
        List<String> colors = new ArrayList<>(Arrays.asList(
                "#02AD82", "#2FDFB3", "#0676D2", "#219AFE", "#DDBB99",
                "#F47B8E", "#FFCC4A", "#FEAD1F", "#FD8C31", "#E36101",
                "#7F53F4", "#A988FF", "#4A4B9C", "#2C2D70", "#206864",
                "#648576", "#9BBBAC"
        ));
        Random random = new Random();
        return colors.get(random.nextInt(colors.size()));
    }

    /**
     * 校验发布参数
     *
     * @param dailyCount   每天发布数量
     * @param interval     间隔时间（分钟）
     * @param randomOffset 随机偏移量（分钟）
     * @param start        开始时间
     * @param end          结束时间
     */
    private void validatePublishParams(int dailyCount, int interval,
                                       int randomOffset, LocalTime start, LocalTime end) {
        if (dailyCount <= 0) {
            throw new BusinessException("每天发布数量必须大于0");
        }
        // 计算窗口总分钟数
        long windowMinutes = calcWindowMinutes(start, end);
        int maxInterval = (int) (windowMinutes / dailyCount);

        if (interval < MIN_INTERVAL || interval > maxInterval) {
            throw new BusinessException("间隔时间应介于" + MIN_INTERVAL + "-" + maxInterval + "分钟");
        }

        if (randomOffset >= interval) {
            throw new BusinessException("随机偏移量必须小于间隔时间");
        }
    }

    /**
     * 计算发布窗口的总分钟数。
     * <p>
     * 结束时间为 24:00（{@link LocalTime#MAX}）时表示「一直持续到当天结束」，
     * 因此比普通区间多算 1 分钟。
     *
     * @param start 开始时间
     * @param end   结束时间
     * @return 窗口总分钟数
     */
    private long calcWindowMinutes(LocalTime start, LocalTime end) {
        if (end.equals(LocalTime.MAX)) {
            return Duration.between(start, end).toMinutes() + 1;
        }
        return Duration.between(start, end).toMinutes();
    }

    /**
     * 取本次日程使用的间隔时间（分钟）。
     * <p>
     * 间隔直接使用调用方传入的 {@code interval}，服务端不再随机取值。
     * 未传时为兼容旧调用方，仍按历史行为在 5-20 分钟内随机。
     * <p>
     * 注意：最终落点走 {@link #calculatePublishTimes} 里的冲突规避逻辑，
     * 5 分钟取整（{@code roundUpTime}）已停用，本方法不改那套口径。
     *
     * @param dto 批量操作日程入参（携带 interval）
     * @return 本次使用的间隔（分钟）
     */
    private int resolveIntervalMinutes(ScheduleBatchOperateDTO dto) {
        Integer interval = dto.getInterval();
        if (interval == null) {
            // 未传间隔:保持历史行为
            return LEGACY_MIN_INTERVAL + new Random().nextInt(LEGACY_MAX_INTERVAL - LEGACY_MIN_INTERVAL + 1);
        }
        if (interval < MIN_INTERVAL) {
            throw new BusinessException("间隔时间不能小于" + MIN_INTERVAL + "分钟");
        }
        return interval;
    }

    /**
     * 计算发布时间
     *
     * @param totalWorks   总作品数量
     * @param dailyCount   每天发布数量
     * @param interval     间隔时间（分钟）
     * @param randomOffset 随机偏移量（分钟）
     * @param windowStart  发布窗口开始时间
     * @param windowEnd    发布窗口结束时间
     * @param startDate    开始日期
     * @return 发布时间列表
     */
    public List<LocalDateTime> calculatePublishTimes(int totalWorks, int dailyCount, int interval,
                                                     int randomOffset, LocalTime windowStart,
                                                     LocalTime windowEnd, LocalDate startDate, String timeZone, String accountId) {

        // 非法时区提前抛 BusinessException，避免 ZoneRulesException 直接打到 Controller
        ZoneId accountZoneId;
        try {
            accountZoneId = ZoneId.of(timeZone);
        } catch (DateTimeException e) {
            throw new BusinessException("不支持的时区: " + timeZone);
        }

        //将时间转成对应的时区时间
        ZonedDateTime zonedStartDateTime = LocalDateTime.of(startDate, windowStart).atZone(accountZoneId);
        ZonedDateTime zonedDateTime = LocalDateTime.of(startDate, windowEnd).atZone(accountZoneId);

        Random random = new Random();
        // 需要的时间集合
        Map<LocalDateTime, LocalDateTime> result = new TreeMap<>();
        // 最后计算的时间集合
        List<LocalDateTime> publishTimes = new ArrayList<>();

        // 根据时区转换为本地时间
        ZoneId zoneId = ZoneId.of("Asia/Shanghai");
        LocalDateTime startDateTime = zonedStartDateTime.withZoneSameInstant(zoneId).toLocalDateTime();
        LocalDateTime endDateTime = zonedDateTime.withZoneSameInstant(zoneId).toLocalDateTime();

        // 发布的次数(总作品数量/每天发布数量)，如果有余数则加一
        int totalDays = totalWorks / dailyCount;
        if (totalWorks % dailyCount != 0) {
            totalDays += 1;
        }

        // 根据开始时间和结束时间，和发布的次数，计算出每个时间段的开始时间和结束时间
        for (int i = 0; i < totalDays; i++) {
            LocalDateTime dayStart = startDateTime.plusDays(i);
            LocalDateTime dayEnd = endDateTime.plusDays(i);
            // 合并两个时间段到集合
            result.put(dayStart, dayEnd);
        }

        int num = 0;
        for (Map.Entry<LocalDateTime, LocalDateTime> entry : result.entrySet()) {
            // 计算第一个时间点  发布窗口开始时间 + 发布窗口总占用分钟数/(每天发布数量+1)
            LocalDateTime firstTime = entry.getKey().plusMinutes((Duration.between(entry.getKey(), entry.getValue()).toMinutes() / (dailyCount + 1)));
            publishTimes.add(firstTime);
            num++;
            int times = dailyCount - 1;
            if (num == result.size()) {
                times = totalWorks % dailyCount == 0 ? times : totalWorks % dailyCount - 1;
            }

            for (int i = 0; i < times; i++) {
                LocalDateTime nextTime = firstTime.plusMinutes((long) interval * (i + 1));
                publishTimes.add(nextTime);
            }
        }

        // 根据时间顺序进行排序
        publishTimes.sort(Comparator.naturalOrder());

        // 最后统一添加随机偏移量
        for (int i = 0; i < publishTimes.size(); i++) {
            int offset = random.nextInt(randomOffset * 2 + 1) - randomOffset;
            LocalDateTime adjustedTime = publishTimes.get(i).plusMinutes(offset);

            // 原逻辑：向上取整到 5 分钟整。已按业务要求停用 —— 间隔是多少就加多少，
            // 时间点不再吸附到 5 分钟刻度（否则 6 分钟间隔会被拆成 5/5/5/10 这样不均匀的间隔）。
            // adjustedTime = roundUpTime(adjustedTime);
            adjustedTime = resolveTimeConflict(adjustedTime, accountId);
            publishTimes.set(i, adjustedTime);
        }

        // 新增：后处理阶段，解决所有相邻冲突
        boolean hasConflict;
        do {
            hasConflict = false;
            for (int i = 0; i < publishTimes.size() - 1; i++) {
                LocalDateTime current = publishTimes.get(i);
                LocalDateTime next = publishTimes.get(i + 1);

                if (current.equals(next)) {
                    // 确保下一个时间点比当前时间不冲突
                    LocalDateTime adjustedNext = next.plusMinutes(interval);
                    // adjustedNext = roundUpTime(adjustedNext);  // 5 分钟取整已停用
                    adjustedNext = resolveTimeConflict(adjustedNext, accountId);

                    // 保证时间顺序
                    if (adjustedNext.isBefore(current.plusMinutes(1))) {
                        adjustedNext = current.plusMinutes(interval);
                        // adjustedNext = roundUpTime(adjustedNext);  // 5 分钟取整已停用
                        adjustedNext = resolveTimeConflict(adjustedNext, accountId);
                    }

                    publishTimes.set(i + 1, adjustedNext);
                    hasConflict = true; // 需要再次检查
                }
            }
        } while (hasConflict);

        return publishTimes;
    }


    /**
     * 时间向上取整（到 5 分钟整）。
     * <p><b>已停用</b>：调用点全部注释掉了，间隔改为"是多少就加多少"，
     * 时间点不再吸附到 5 分钟刻度。方法体保留，便于业务上需要时快速回滚。
     *
     * @param time 时间
     * @return 处理后的时间
     */
    @SuppressWarnings("unused")
    private LocalDateTime roundUpTime(LocalDateTime time) {
        int minute = time.getMinute();
        int roundedMinute = ((minute + 4) / 5) * 5;  // 向上取整到最近的5分钟

        if (roundedMinute >= 60) {
            // 处理小时进位（如 13:58 -> 14:00）
            time = time.plusHours(1).withMinute(0);
        } else if (roundedMinute != minute) {
            // 仅当分钟数需要调整时才修改时间
            time = time.withMinute(roundedMinute);
        }
        return time;
    }


    /**
     * 处理冲突
     *
     * @param plannedTime 计划时间
     * @return 处理后的时间
     */
    public LocalDateTime resolveTimeConflict(LocalDateTime plannedTime, String accountId) {
        // 查询1：直接时间重叠的现有日程
        List<SystemTaskSchedule> scheduleTimes = scheduleRepository.list(new LambdaQueryWrapper<SystemTaskSchedule>()
                .eq(SystemTaskSchedule::getAccountId, accountId)
                .lt(SystemTaskSchedule::getExecutionTime, plannedTime.plusMinutes(5))
                .apply("date_add(execution_time, INTERVAL duration_time minute) > {0}", plannedTime));

        // 查询2：循环日程（DAY/WEEK/MONTH/MINUTE）在plannedTime日期上的虚拟occurrence
        LocalDateTime finalPlannedTime = plannedTime;
        List<SystemTaskSchedule> recurringSchedules = scheduleRepository.list(new LambdaQueryWrapper<SystemTaskSchedule>()
                .eq(SystemTaskSchedule::getAccountId, accountId)
                .in(SystemTaskSchedule::getScheduleType, "DAY", "WEEK", "MONTH", "MINUTE")
                .lt(SystemTaskSchedule::getExecutionTime, plannedTime.plusMinutes(5).plusDays(1))
                .and(w -> w
                        .isNull(SystemTaskSchedule::getEndTime)
                        .or().ge(SystemTaskSchedule::getEndTime, finalPlannedTime.toLocalDate().atStartOfDay())
                ));

        if (EmptyUtil.isNotNullOrEmpty(scheduleTimes)) {
            for (SystemTaskSchedule schedule : scheduleTimes) {
                if (plannedTime.isBefore(schedule.getExecutionTime().plusMinutes(schedule.getDurationTime()))) {
                    plannedTime = schedule.getExecutionTime().plusMinutes(schedule.getDurationTime());
                    plannedTime = resolveTimeConflict(plannedTime, accountId);
                }
            }
        }

        if (EmptyUtil.isNotNullOrEmpty(recurringSchedules)) {
            for (SystemTaskSchedule schedule : recurringSchedules) {
                LocalDateTime existingStart = schedule.getExecutionTime();
                if (existingStart == null) continue;
                int dur = schedule.getDurationTime() != null ? schedule.getDurationTime() : 0;
                String scheduleType = schedule.getScheduleType();
                LocalDateTime scheduleEnd = schedule.getEndTime();

                if ("MINUTE".equals(scheduleType)) {
                    Integer repeatInterval = schedule.getRepeatInterval();
                    if (repeatInterval == null || repeatInterval <= 0) continue;
                    long minutesSinceStart = Duration.between(existingStart, plannedTime).toMinutes();
                    if (minutesSinceStart < 0) continue;
                    long occurrenceIndex = minutesSinceStart / repeatInterval;
                    LocalDateTime nearestOcc = existingStart.plusMinutes(occurrenceIndex * repeatInterval);
                    if (plannedTime.isBefore(nearestOcc.plusMinutes(dur))
                            && plannedTime.plusMinutes(5).isAfter(nearestOcc)) {
                        plannedTime = nearestOcc.plusMinutes(dur);
                        plannedTime = resolveTimeConflict(plannedTime, accountId);
                        continue;
                    }
                    LocalDateTime nextOcc = existingStart.plusMinutes((occurrenceIndex + 1) * repeatInterval);
                    if (plannedTime.isBefore(nextOcc.plusMinutes(dur))
                            && plannedTime.plusMinutes(5).isAfter(nextOcc)) {
                        plannedTime = nextOcc.plusMinutes(dur);
                        plannedTime = resolveTimeConflict(plannedTime, accountId);
                    }
                    continue;
                }

                LocalDateTime occurrenceOnDate = LocalDateTime.of(
                        plannedTime.toLocalDate(),
                        existingStart.toLocalTime()
                );

                if (occurrenceOnDate.isBefore(existingStart)) continue;
                if (scheduleEnd != null && occurrenceOnDate.isAfter(scheduleEnd)) continue;

                boolean matches = switch (scheduleType) {
                    case "WEEK" -> occurrenceOnDate.getDayOfWeek() == existingStart.getDayOfWeek();
                    case "MONTH" -> occurrenceOnDate.getDayOfMonth() == existingStart.getDayOfMonth();
                    default -> true;
                };

                if (matches && plannedTime.isBefore(occurrenceOnDate.plusMinutes(dur))
                        && plannedTime.plusMinutes(5).isAfter(occurrenceOnDate)) {
                    plannedTime = occurrenceOnDate.plusMinutes(dur);
                    plannedTime = resolveTimeConflict(plannedTime, accountId);
                }
            }
        }

        return plannedTime;
    }


    /**
     * 批量操作日程
     *
     * @param dto 日程信息
     */
    @Override
    public void batchOperateSchedules(ScheduleBatchOperateDTO dto) {

        // 时区感知：把"账号时区下的 startDate + windowStart"换算到服务端 Shanghai，
        // 再和服务器当前时间比。否则伦敦/纽约用户选"今天"时，
        // 服务器本地仍是"昨天"，旧的 LocalDate.now() 校验会漏判。
        assertWindowNotPast(dto.getTimeZone(), dto.getStartDate(),
                dto.getWindowStartTime(), dto.getWindowEndTime());

        DynamicForm dynamicForm = dynamicFormRepository.getById(dto.getProgramId());
        if (ObjectUtil.isEmpty(dynamicForm)){
            throw new BusinessException("请先选择任务");
        }
        List<Map<String, Object>> form = dynamicForm.getForm();

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        // 检查scheduleParams是否为空
        if (ObjectUtil.isEmpty(dto.getScheduleParams())) {
            // 当scheduleParams为空时，为每个账号创建相同的日程
            createSchedulesForAccounts(dto, form, formatter);
        } else {
            // 遍历每个账号的调度参数
            for (Object scheduleObj : dto.getScheduleParams()) {
                ScheduleBatchOperateDTO.AccountScheduleDTO schedule;

                // 检查对象类型并进行适当转换
                if (scheduleObj instanceof ScheduleBatchOperateDTO.AccountScheduleDTO) {
                    schedule = (ScheduleBatchOperateDTO.AccountScheduleDTO) scheduleObj;
                } else if (scheduleObj instanceof Map) {
                    // 如果是Map类型，手动转换为AccountScheduleDTO
                    schedule = convertMapToAccountScheduleDTO((Map<String, Object>) scheduleObj);
                } else {
                    log.warn("未知的schedule参数类型: {}", scheduleObj.getClass().getName());
                    continue;
                }

                // 检查账号ID是否为空
                if (schedule.getAccountId() == null || schedule.getAccountId().isEmpty()) {
                    log.warn("账号ID不能为空，跳过处理");
                    continue;
                }

                // 获取items数组
                List<Map<String, Object>> items = schedule.getItems();

                if (items != null && !items.isEmpty()) {
                    // 间隔时间:直接使用调用方传入的值
                    int intervalTime = resolveIntervalMinutes(dto);
                    log.info("间隔时间: {}", intervalTime);

                    // 确保executeCount不为null且大于0
                    int executeCount = schedule.getExecuteCount() != null ? schedule.getExecuteCount() : items.size();
                    if (executeCount <= 0) {
                        executeCount = items.size();
                    }

                    // 为整个账号计算所有发布时间，而不是为每个item单独计算
                    List<LocalDateTime> publishTimes = calculatePublishTimes(
                            executeCount,
                            executeCount,
                            intervalTime,
                            0,
                            dto.getWindowStartTime(),
                            dto.getWindowEndTime(),
                            dto.getStartDate(),
                            dto.getTimeZone(),
                            schedule.getAccountId()
                    );

                    Account account = accountRepository.getById(schedule.getAccountId());

                    // 确保账号信息不为null
                    if (ObjectUtil.isEmpty(account)) {
                        log.warn("账号不存在，accountId: {}", schedule.getAccountId());
                        continue;
                    }

                    String accountName = account.getAppAccount();
                    if (StrUtil.isBlank(accountName)) {
                        accountName = "unknown_account_" + schedule.getAccountId();
                    }

                    // 为每个item生成独立的日程
                    for (int i = 0; i < items.size(); i++) {
                        Map<String, Object> item = items.get(i);

                        ScheduleUpdDTO scheduleUpdDTO = new ScheduleUpdDTO();
                        PlanUpdDTO.UpTaskSchedule upTaskSchedule = new PlanUpdDTO.UpTaskSchedule();
//                        Map<String, Object> taskData = new LinkedHashMap<>();

                        for (Map<String, Object> field : form) {
                            String fieldName = (String) field.get("prop");
                            if (fieldName != null) {
                                JSONObject fieldConfig = new JSONObject(field);
                                String fieldType = fieldConfig.getStr("type");

                                // 优先从item中获取值
                                Object fieldValue = item.get(fieldName);

                                // 如果item中没有该字段，则从dto中获取（dto本身就是Map）
                                if (fieldValue == null) {
                                    fieldValue = dto.get(fieldName);
                                }

                                // 处理可变数值类型
                                if ("variableNumber".equals(fieldType)) {
                                    fieldValue = processVariableNumber(fieldConfig, item, fieldName, dto);

                                    // 关键：需要把 mode、min、max 等配置参数也保存到 upTaskSchedule
                                    // 这样 handleTemplateTaskDate 才能正确保存这些配置
                                    String mode = String.valueOf(dto.getOrDefault(fieldName + "_mode", fieldConfig.getStr("mode")));
                                    if (StrUtil.isNotBlank(mode) && !"null".equals(mode) && !"fixed".equals(mode)) {
                                        upTaskSchedule.put(fieldName + "_mode", mode);

                                        if ("range".equals(mode)) {
                                            Object min = dto.get(fieldName + "_min");
                                            Object max = dto.get(fieldName + "_max");
                                            if (min != null) upTaskSchedule.put(fieldName + "_min", min);
                                            if (max != null) upTaskSchedule.put(fieldName + "_max", max);
                                        } else if ("increment".equals(mode)) {
                                            Object initial = dto.get(fieldName + "_initial");
                                            Object step = dto.get(fieldName + "_step");
                                            if (initial != null) upTaskSchedule.put(fieldName + "_initial", initial);
                                            if (step != null) upTaskSchedule.put(fieldName + "_step", step);
                                        }
                                    }
                                }

//                                taskData.put(fieldName, fieldValue);
                                upTaskSchedule.put(fieldName, fieldValue);
                            }
                        }

                        // 添加账号特定字段
//                        taskData.put("accountId", schedule.getAccountId());
                        upTaskSchedule.put("accountId", schedule.getAccountId());
                        LocalDateTime publishTime ;
                        if (Objects.nonNull(item.get("executionTime")) && null != item.get("executionTime")) {
                            // 优先选择配置的执行时间
                            publishTime = LocalDateTimeUtil.parse(item.get("executionTime").toString(), formatter);
                            //将时间转成对应的时区时间
                            ZoneId itemAccountZone;
                            try {
                                itemAccountZone = ZoneId.of(dto.getTimeZone());
                            } catch (DateTimeException e) {
                                throw new BusinessException("不支持的时区: " + dto.getTimeZone());
                            }
                            ZonedDateTime zonedStartDateTime = publishTime.atZone(itemAccountZone);
                            // 根据时区转换为本地时间
                            ZoneId zoneId = ZoneId.of("Asia/Shanghai");
                            publishTime = zonedStartDateTime.withZoneSameInstant(zoneId).toLocalDateTime();
                        } else {
                            // 确保发布时间列表中有足够的时间点
                            publishTime = publishTimes.size() > i ? publishTimes.get(i) :
                                    publishTimes.get(publishTimes.size()-1).plusMinutes(intervalTime * (i - publishTimes.size() + 1));
                        }
                        // 自动偏移至可用时间（每次+5分钟，避免冲突）
                        publishTime = findNextAvailableTime(schedule.getAccountId(), publishTime);
                        // 时区感知：避开冲突后再次确认这条时刻没落到过去
                        assertPublishTimeNotPast(dto.getTimeZone(), publishTime, i);
                        upTaskSchedule.put("executionTime", publishTime);
                        if (MobileTaskCategory.FT.equals(dynamicForm.getProgramCategory())) {
                            // 生成文件夹名称
                            List<String> folderNames = newGenerateFolderName(executeCount, account, publishTimes);

                            // 处理文件夹名称
                            String folderName = "default_folder_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"));
                            if (!folderNames.isEmpty() && i < folderNames.size()) {
                                folderName = folderNames.get(i);
                            }

                            upTaskSchedule.put("folder", folderName);
//                            taskData.put("image_num", items.size());
                            upTaskSchedule.setScheduleName(folderName);
                        }

                        // 任务名称:前端显式传则用前端,否则回退自动拼接(账号名+功能名+时间戳)
                        String customTitle = dto.getTitle();
                        upTaskSchedule.put("title", StrUtil.isNotBlank(customTitle) ? customTitle
                                : accountName + dynamicForm.getProgramName() + publishTime.format(DateTimeFormatter.ofPattern("MMddHHmmss")));
                        upTaskSchedule.put("executionTime", publishTime.format(formatter));
                        upTaskSchedule.put("scheduleType", ScheduleType.SINGLE);
                        upTaskSchedule.put("durationTime", 5L);
                        upTaskSchedule.put("appId", dto.getAppId());
                        upTaskSchedule.put("programId", dto.getProgramId());
                        upTaskSchedule.put("taskColour", selectColors());
//                        upTaskSchedule.put("taskData", taskData);

                        if (dto.getTagId() != null) {
                            upTaskSchedule.put("tagId", dto.getTagId());
                        }
                        // 延后执行时间范围（分钟）—— 从 ScheduleBatchOperateDTO 桥接
                        upTaskSchedule.put("delayTimeRange", dto.getDelayTimeRange());
                        scheduleUpdDTO.setTaskSchedule(upTaskSchedule);
                        scheduleUpdDTO.setAccountId(schedule.getAccountId());
                        scheduleUpdDTO.setAccIds(Collections.singletonList(schedule.getAccountId()));

                        // 为每个账号单独保存日程
                        scheduleRepository.updateScheduleAccounts(scheduleUpdDTO, Collections.singletonList(account));
                    }
                }
            }
        }
    }


    /**
     * 计算日程的间隔上下限（最小/最大间隔，单位分钟）。
     * <p>
     * 计算口径与 {@link #validatePublishParams}（批量保存日程时的参数校验）保持一致：
     * <ul>
     *     <li>窗口总分钟数：结束时间为 24:00 时按「开始时间到当天结束」计算，其余按 结束-开始</li>
     *     <li>最小间隔：固定 5 分钟</li>
     *     <li>最大间隔：窗口总分钟数 / 执行次数（向下取整）</li>
     * </ul>
     * 注意：批量操作日程（{@link #batchOperateSchedules}）内部用的是 1-20 分钟随机间隔，
     * 并不会走上面的上限校验，本接口给出的是「可手工设置间隔」的合法范围。
     *
     * @param dto 窗口起止时间 + 执行次数
     * @return 间隔上下限
     */
    @Override
    public ScheduleIntervalRangeVO calcIntervalRange(ScheduleIntervalRangeDTO dto) {
        LocalTime start = dto.getWindowStartTime();
        LocalTime end = dto.getWindowEndTime();
        int executeCount = dto.getExecuteCount() == null ? 0 : dto.getExecuteCount();
        if (executeCount <= 0) {
            throw new BusinessException("执行次数必须大于0");
        }
        if (start == null || end == null) {
            throw new BusinessException("窗口开始时间和结束时间不能为空");
        }
        long windowMinutes = calcWindowMinutes(start, end);
        if (windowMinutes <= 0) {
            throw new BusinessException("窗口结束时间必须晚于开始时间");
        }
        int maxInterval = (int) (windowMinutes / executeCount);

        ScheduleIntervalRangeVO vo = new ScheduleIntervalRangeVO();
        vo.setWindowMinutes(windowMinutes);
        vo.setExecuteCount(executeCount);
        vo.setMinInterval(MIN_INTERVAL);
        vo.setMaxInterval(maxInterval);
        return vo;
    }


    /**
     * 批量修改日程执行时间（REQ-2609-113）。
     * <p>
     * SHIFT：新时间 = 原时间 + deltaMinutes（保持任务块相对间隔，重复日程 endTime 同步平移）；<br>
     * SET：新时间 = targetExecutionTime（重复日程保持原持续时长）。<br>
     * 采用部分成功策略：不存在/执行中/时间已过/冲突/调度器失败逐条记入 failures，不阻断其他日程。
     */
    @Override
    public ScheduleBatchUpdateTimeVO batchUpdateExecutionTime(ScheduleBatchUpdateTimeDTO dto) {
        // 1. 参数互斥校验
        validateBatchUpdateParam(dto);

        List<String> scheduleIds = dto.getScheduleIds().stream().distinct().collect(Collectors.toList());
        ScheduleBatchUpdateTimeVO result = new ScheduleBatchUpdateTimeVO(scheduleIds.size());

        // 2. 一次 IN 查询全部日程（禁止循环查库）
        List<SystemTaskSchedule> schedules = scheduleRepository.getService().list(
                new LambdaQueryWrapper<SystemTaskSchedule>()
                        .in(SystemTaskSchedule::getId, scheduleIds));
        Map<Long, SystemTaskSchedule> scheduleMap = schedules.stream()
                .collect(Collectors.toMap(SystemTaskSchedule::getId, s -> s, (a, b) -> a));

        // 3. 执行中/排队中日程批量预检
        Set<Long> executingIds = scheduleRepository.findExecutingScheduleIds(scheduleIds);

        LocalDateTime now = LocalDateTime.now();
        for (String idStr : scheduleIds) {
            Long id = parseScheduleId(idStr, result);
            if (id == null) {
                continue;
            }
            SystemTaskSchedule org = scheduleMap.get(id);
            if (org == null) {
                result.addFailure(idStr, ScheduleBatchFailCode.NOT_FOUND, "日程不存在或已被删除");
                continue;
            }
            if (executingIds.contains(id)) {
                result.addFailure(idStr, ScheduleBatchFailCode.IN_EXECUTION, "执行中/排队中的日程不能修改时间");
                continue;
            }

            // 4. 计算新执行时间/截止时间（设备重启任务按非单次处理，与 Repository 原子方法口径一致）
            ScheduleType scheduleType = TaskCategory.DEVICE_RESTART.equals(org.getTaskCategory())
                    ? ScheduleType.WEEK : ScheduleType.convert(org.getScheduleType());
            boolean single = ScheduleType.SINGLE == scheduleType;
            LocalDateTime newExecutionTime = calcNewExecutionTime(dto, org);
            LocalDateTime newEndTime = calcNewEndTime(dto, org, newExecutionTime, single);

            // 5. 过去时间拦截（拖拽落入过去基本是误操作）
            if (!newExecutionTime.isAfter(now)) {
                result.addFailure(idStr, ScheduleBatchFailCode.TIME_PAST, "新执行时间不能早于当前时间");
                continue;
            }

            // 6. 逐条更新，业务冲突/系统异常隔离（前一条已落库，后一条 conflict 天然检测批量内部冲突）
            try {
                scheduleRepository.updateSingleScheduleTime(org, newExecutionTime, newEndTime);
                result.addSuccess();
            } catch (BusinessException e) {
                log.warn("批量改时间业务失败, scheduleId={}, msg={}", id, e.getMessage());
                result.addFailure(idStr, ScheduleBatchFailCode.CONFLICT, e.getMessage());
            } catch (Exception e) {
                log.error("批量改时间系统异常, scheduleId={}", id, e);
                result.addFailure(idStr, ScheduleBatchFailCode.JOB_UPDATE_FAILED, "调度器更新失败，请稍后重试或联系管理员");
            }
        }
        log.info("批量修改日程时间完成, mode={}, total={}, success={}, fail={}",
                dto.getMode(), result.getTotal(), result.getSuccessCount(), result.getFailures().size());
        return result;
    }

    /**
     * 批量改时间入参互斥校验：SHIFT 必须传非 0 偏移量；SET 必须传目标时间。
     */
    private void validateBatchUpdateParam(ScheduleBatchUpdateTimeDTO dto) {
        if (dto.getMode() == BatchTimeModeEnum.SHIFT) {
            if (dto.getDeltaMinutes() == null || dto.getDeltaMinutes() == 0L) {
                throw new BusinessException("平移模式必须传非0的偏移分钟数 deltaMinutes");
            }
        } else if (dto.getMode() == BatchTimeModeEnum.SET) {
            if (dto.getTargetExecutionTime() == null) {
                throw new BusinessException("设定模式必须传目标执行时间 targetExecutionTime");
            }
        } else {
            throw new BusinessException("不支持的日程时间修改模式");
        }
    }

    /**
     * 解析日程 ID，非法格式直接记 NOT_FOUND
     */
    private Long parseScheduleId(String idStr, ScheduleBatchUpdateTimeVO result) {
        try {
            return Long.parseLong(idStr);
        } catch (NumberFormatException e) {
            result.addFailure(idStr, ScheduleBatchFailCode.NOT_FOUND, "日程ID格式非法");
            return null;
        }
    }

    /**
     * 按模式计算新执行时间
     */
    private LocalDateTime calcNewExecutionTime(ScheduleBatchUpdateTimeDTO dto, SystemTaskSchedule org) {
        if (dto.getMode() == BatchTimeModeEnum.SHIFT) {
            return org.getExecutionTime().plusMinutes(dto.getDeltaMinutes());
        }
        return dto.getTargetExecutionTime();
    }

    /**
     * 按模式计算新截止时间：SINGLE 恒为 null；SHIFT 同步平移；SET 保持原持续时长。
     */
    private LocalDateTime calcNewEndTime(ScheduleBatchUpdateTimeDTO dto, SystemTaskSchedule org,
                                         LocalDateTime newExecutionTime, boolean single) {
        if (single || org.getEndTime() == null) {
            return null;
        }
        if (dto.getMode() == BatchTimeModeEnum.SHIFT) {
            return org.getEndTime().plusMinutes(dto.getDeltaMinutes());
        }
        long durationMinutes = Duration.between(org.getExecutionTime(), org.getEndTime()).toMinutes();
        return newExecutionTime.plusMinutes(durationMinutes);
    }


    /**
     * 处理可变数值参数（Map 版本）
     *
     * @param entries 字段配置信息
     * @param itemData item 数据
     * @param prop 字段名
     * @param dto DTO 对象（用于 fallback）
     * @return 处理后的数值字符串
     */
    private Object processVariableNumber(JSONObject entries, Map<String, Object> itemData, String prop, ScheduleBatchOperateDTO dto) {
        try {
            // 构建临时的 taskDTO Map，包含 item 和 dto 的数据
            Map<String, Object> tempTaskDTO = new HashMap<>();
            if (itemData != null) {
                tempTaskDTO.putAll(itemData);
            }
            if (dto != null) {
                // dto 本身就是 HashMap，可以直接使用
                tempTaskDTO.putAll(dto);
            }

            String mode = String.valueOf(tempTaskDTO.getOrDefault(prop + "_mode", entries.getStr("mode")));
            Integer precision = entries.getInt("precision", 2);

            if (StrUtil.isBlank(mode) || "null".equals(mode)) {
                mode = "fixed";
            }

            return switch (mode) {
                case "range" -> {
                    Double min = tempTaskDTO.containsKey(prop + "_min") ? Double.parseDouble(String.valueOf(tempTaskDTO.get(prop + "_min"))) : entries.getDouble("min", 0.0);
                    Double max = tempTaskDTO.containsKey(prop + "_max") ? Double.parseDouble(String.valueOf(tempTaskDTO.get(prop + "_max"))) : entries.getDouble("max", 100.0);
                    double randomValue = min + (Math.random() * (max - min));
                    yield String.format("%." + precision + "f", randomValue);
                }
                case "increment" -> {
                    Double initialValue = tempTaskDTO.containsKey(prop + "_initial") ? Double.parseDouble(String.valueOf(tempTaskDTO.get(prop + "_initial"))) : entries.getDouble("initialValue", entries.getDouble("min", 0.0));
                    Double step = tempTaskDTO.containsKey(prop + "_step") ? Double.parseDouble(String.valueOf(tempTaskDTO.get(prop + "_step"))) : entries.getDouble("step", 1.0);
                    yield String.format("%." + precision + "f", initialValue + step);
                }
                default -> {
                    Object value = tempTaskDTO.get(prop);
                    if (value != null) {
                        Double fixedValue = Double.parseDouble(String.valueOf(value));
                        yield String.format("%." + precision + "f", fixedValue);
                    }
                    Double defaultValue = entries.getDouble("defaultValue", 0.0);
                    yield String.format("%." + precision + "f", defaultValue);
                }
            };
        } catch (Exception e) {
            log.warn("处理可变数值参数失败，prop: {}, 使用默认值", prop, e);
            Object value = itemData != null ? itemData.get(prop) : (dto != null ? dto.get(prop) : null);
            return value != null ? String.valueOf(value) : entries.getStr("defaultValue", "0");
        }
    }

    /**
     * 将Map转换为AccountScheduleDTO对象
     * @param map Map对象
     * @return AccountScheduleDTO对象
     */
    private ScheduleBatchOperateDTO.AccountScheduleDTO convertMapToAccountScheduleDTO(Map<String, Object> map) {
        ScheduleBatchOperateDTO.AccountScheduleDTO dto = new ScheduleBatchOperateDTO.AccountScheduleDTO();

        if (map.containsKey("accountId")) {
            dto.setAccountId((String) map.get("accountId"));
        }

        if (map.containsKey("executeCount")) {
            Object executeCount = map.get("executeCount");
            if (executeCount instanceof Integer) {
                dto.setExecuteCount((Integer) executeCount);
            } else if (executeCount instanceof String) {
                try {
                    dto.setExecuteCount(Integer.valueOf((String) executeCount));
                } catch (NumberFormatException e) {
                    log.warn("无法转换executeCount为整数: {}", executeCount);
                }
            }
        }

        if (map.containsKey("items")) {
            Object items = map.get("items");
            if (items instanceof List) {
                dto.setItems((List<Map<String, Object>>) items);
            }
        }

        return dto;
    }


    /**
     * 为账号列表中的每个账号创建相同的日程
     *
     * @param dto DTO对象
     * @param form 表单字段
     * @param formatter 时间格式化器
     */
    private void createSchedulesForAccounts(ScheduleBatchOperateDTO dto, List<Map<String, Object>> form, DateTimeFormatter formatter) {
        for (String accountId : dto.getAccountIds()) {
            ScheduleBatchOperateDTO.AccountScheduleDTO schedule = new ScheduleBatchOperateDTO.AccountScheduleDTO();
            schedule.setAccountId(accountId);
            schedule.setExecuteCount(dto.getGlobalExecuteCount());
            createScheduleForAccount(dto, schedule, form, formatter);
        }
    }

    /**
     * 为单个账号创建日程
     *
     * @param dto DTO对象
     * @param accountSchedule 账号调度参数
     * @param form 表单字段
     * @param formatter 时间格式化器
     */
    private void createScheduleForAccount(ScheduleBatchOperateDTO dto, ScheduleBatchOperateDTO.AccountScheduleDTO accountSchedule,
                                          List<Map<String, Object>> form,  DateTimeFormatter formatter) {
        ScheduleUpdDTO scheduleUpdDTO = new ScheduleUpdDTO();
        PlanUpdDTO.UpTaskSchedule upTaskSchedule = new PlanUpdDTO.UpTaskSchedule();
        Map<String, Object> taskData = new LinkedHashMap<>();

        // 添加表单字段（使用空值）
        for (Map<String, Object> field : form) {
            String fieldName = (String) field.get("prop");
            Object fieldValue = dto.get(fieldName);
            taskData.put(fieldName, fieldValue);
        }

        // 添加账号特定字段
        taskData.put("accountId", accountSchedule.getAccountId());

        // 间隔时间:直接使用调用方传入的值
        int intervalTime = resolveIntervalMinutes(dto);
        log.info("间隔时间: {}", intervalTime);

        // 确保executeCount不为null且大于0
        int executeCount = accountSchedule.getExecuteCount() != null ? accountSchedule.getExecuteCount() : 1;
        if (executeCount <= 0) {
            executeCount = 1;
        }

        // 计算发布时间
        List<LocalDateTime> publishTimes = calculatePublishTimes(
                executeCount,
                executeCount,
                intervalTime,
                0,
                dto.getWindowStartTime(),
                dto.getWindowEndTime(),
                dto.getStartDate(),
                dto.getTimeZone(),
                accountSchedule.getAccountId()
        );
        // 自动偏移至可用时间（每次+5分钟，避免冲突）
        if (!publishTimes.isEmpty()) {
            publishTimes.set(0, findNextAvailableTime(accountSchedule.getAccountId(), publishTimes.get(0)));
            // 时区感知：起点 OK 后再确认这一条没落到过去
            assertPublishTimeNotPast(dto.getTimeZone(), publishTimes.get(0), 0);
        }

        Account account = accountRepository.getById(accountSchedule.getAccountId());

        // 确保账号信息不为null
        if (ObjectUtil.isEmpty(account)) {
            log.warn("账号不存在，accountId: {}", accountSchedule.getAccountId());
            return;
        }

        String accountName = account.getAppAccount();
        if (StrUtil.isBlank(accountName)) {
            accountName = "unknown_account_" + accountSchedule.getAccountId();
        }

        DynamicForm dynamicForm = dynamicFormRepository.getById(dto.getProgramId());
        if (MobileTaskCategory.FT.equals(dynamicForm.getProgramCategory())) {
            // 生成文件夹名称
            List<String> folderNames = newGenerateFolderName(executeCount, account, publishTimes);

            // 处理文件夹名称
            String folderName = "default_folder_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"));
            if (!folderNames.isEmpty()) {
                folderName = folderNames.get(0);
            }

            taskData.put("folder", folderName);
            upTaskSchedule.setScheduleName(folderName);
        }

        // 任务名称:前端显式传则用前端,否则回退自动拼接(账号名+功能名+时间戳)
        String customTitle = dto.getTitle();
        upTaskSchedule.put("title", StrUtil.isNotBlank(customTitle) ? customTitle
                : accountName + dynamicForm.getProgramName() + publishTimes.get(0).format(DateTimeFormatter.ofPattern("MMddHHmmss")));
        upTaskSchedule.put("executionTime", publishTimes.get(0).format(formatter));
        upTaskSchedule.put("scheduleType", ScheduleType.SINGLE);
        upTaskSchedule.put("durationTime", 5L);
        upTaskSchedule.put("appId", dto.getAppId());
        upTaskSchedule.put("programId", dto.getProgramId());
        upTaskSchedule.put("taskColour", selectColors());
        upTaskSchedule.put("taskData", taskData);
        // 延后执行时间范围（分钟）—— 从 ScheduleBatchOperateDTO 桥接
        upTaskSchedule.put("delayTimeRange", dto.getDelayTimeRange());

        scheduleUpdDTO.setTaskSchedule(upTaskSchedule);
        scheduleUpdDTO.setAccountId(accountSchedule.getAccountId());
        scheduleUpdDTO.setAccIds(Collections.singletonList(accountSchedule.getAccountId()));

        // 为每个账号单独保存日程
        scheduleRepository.updateScheduleAccounts(scheduleUpdDTO, Collections.singletonList(account));
    }

    /**
     * 把"账号时区下的 startDate + windowStart/End"换算到服务端 Asia/Shanghai，
     * 任一端点 ≤ 当前时间就抛 BusinessException，提示用户重新调整。
     * <p>
     * 旧逻辑只用 {@code LocalDate.now()} 和 {@code dto.getStartDate()} 比，没过 timezone，
     * 跨时区账号（伦敦 / 纽约）选"今天"就会被误放行，结果计算出的 publishTime 落到过去。
     */
    private void assertWindowNotPast(String timeZone, LocalDate startDate,
                                     LocalTime windowStart, LocalTime windowEnd) {
        ZoneId accountZone = ZoneId.of(timeZone);
        ZoneId serverZone = ZoneId.of("Asia/Shanghai");
        LocalDateTime startShanghai = LocalDateTime.of(startDate, windowStart)
                .atZone(accountZone)
                .withZoneSameInstant(serverZone)
                .toLocalDateTime();
        LocalDateTime endShanghai = LocalDateTime.of(startDate, windowEnd)
                .atZone(accountZone)
                .withZoneSameInstant(serverZone)
                .toLocalDateTime();
        LocalDateTime now = LocalDateTime.now(serverZone);
        if (!startShanghai.isAfter(now) || !endShanghai.isAfter(now)) {
            throw new BusinessException(
                    "账号时区(" + timeZone + ")下设置的开窗时间 ["
                            + windowStart + "~" + windowEnd + "] 已早于服务器当前时间("
                            + now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                            + ")，请调整开始日期或开窗时间");
        }
    }

    /**
     * 单条 publishTime（已折算到 Asia/Shanghai 的本地时刻）若 ≤ 当前时间就整批拒绝。
     * 给前端明确文案："第几条在账号时区下已过期"。
     */
    private void assertPublishTimeNotPast(String timeZone, LocalDateTime publishTimeShanghai, int index) {
        ZoneId serverZone = ZoneId.of("Asia/Shanghai");
        LocalDateTime now = LocalDateTime.now(serverZone);
        if (!publishTimeShanghai.isAfter(now)) {
            String accountLocal = publishTimeShanghai
                    .atZone(serverZone)
                    .withZoneSameInstant(ZoneId.of(timeZone))
                    .toLocalDateTime()
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            throw new BusinessException(
                    "第 " + (index + 1) + " 条计算出的发布时间(" + accountLocal + " " + timeZone
                            + ")已早于或等于当前服务器时间，请调整开始日期、开窗时间或减少作品数量");
        }
    }

    /**
     * 自动查找下一个可用时间（每次+5分钟），避免进入冲突区
     */
    private LocalDateTime findNextAvailableTime(String accountIdStr, LocalDateTime executionTime) {
        int maxAttempts = 20;
        LocalDateTime candidate = executionTime;

        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            if (!isTimeConflict(accountIdStr, candidate)) {
                if (attempt > 0) {
                    log.info("账号 {} 时间偏移 {} 分钟至 {} 可用", accountIdStr, attempt * 5, candidate);
                }
                return candidate;
            }
            candidate = candidate.plusMinutes(5);
        }

        log.warn("账号 {} 在时间 {} 附近 {} 次尝试均无可用的时间", accountIdStr, executionTime, maxAttempts);
        return executionTime;
    }

    /**
     * 检查指定账号在指定时间是否存在日程冲突（含循环日程）
     */
    private boolean isTimeConflict(String accountIdStr, LocalDateTime executionTime) {
        Long accountId = Long.valueOf(accountIdStr);
        Long duration = 5L;
        LocalDateTime execEndTime = executionTime.plusMinutes(duration);

        // 查询1：直接时间重叠的日程（单次执行）
        List<SystemTaskSchedule> existingSchedules = scheduleRepository.list(
                new LambdaQueryWrapper<SystemTaskSchedule>()
                        .eq(SystemTaskSchedule::getAccountId, accountId)
                        .lt(SystemTaskSchedule::getExecutionTime, execEndTime)
                        .apply("date_add(execution_time, INTERVAL COALESCE(duration_time, 0) minute) > {0}", executionTime)
        );

        for (SystemTaskSchedule existing : existingSchedules) {
            if (isOverlap(existing, executionTime, execEndTime)) {
                return true;
            }
        }

        // 查询2：循环日程（DAY/WEEK/MONTH/MINUTE）在candidate日期上可能有虚拟occurrence
        List<SystemTaskSchedule> recurringSchedules = scheduleRepository.list(
                new LambdaQueryWrapper<SystemTaskSchedule>()
                        .eq(SystemTaskSchedule::getAccountId, accountId)
                        .in(SystemTaskSchedule::getScheduleType, "DAY", "WEEK", "MONTH", "MINUTE")
                        .lt(SystemTaskSchedule::getExecutionTime, execEndTime.plusDays(1))
                        .and(w -> w
                                .isNull(SystemTaskSchedule::getEndTime)
                                .or().ge(SystemTaskSchedule::getEndTime, executionTime.toLocalDate().atStartOfDay())
                        )
        );

        for (SystemTaskSchedule recurring : recurringSchedules) {
            if (isRecurringOverlap(recurring, executionTime, execEndTime)) {
                return true;
            }
        }

        return false;
    }

    private boolean isOverlap(SystemTaskSchedule schedule, LocalDateTime execTime, LocalDateTime execEndTime) {
        LocalDateTime existingStart = schedule.getExecutionTime();
        if (existingStart == null) return false;
        LocalDateTime existingEnd = existingStart.plusMinutes(
                schedule.getDurationTime() != null ? schedule.getDurationTime() : 0
        );
        return execTime.isBefore(existingEnd) && execEndTime.isAfter(existingStart);
    }

    private boolean isRecurringOverlap(SystemTaskSchedule schedule, LocalDateTime candidate, LocalDateTime candEnd) {
        LocalDateTime existingStart = schedule.getExecutionTime();
        if (existingStart == null) return false;

        int dur = schedule.getDurationTime() != null ? schedule.getDurationTime() : 0;
        String scheduleType = schedule.getScheduleType();
        LocalDateTime scheduleEnd = schedule.getEndTime();

        if ("MINUTE".equals(scheduleType)) {
            Integer repeatInterval = schedule.getRepeatInterval();
            if (repeatInterval == null || repeatInterval <= 0) return false;
            long minutesSinceStart = Duration.between(existingStart, candidate).toMinutes();
            if (minutesSinceStart < 0) return false;
            long occurrenceIndex = minutesSinceStart / repeatInterval;
            LocalDateTime nearestOcc = existingStart.plusMinutes(occurrenceIndex * repeatInterval);
            if (candidate.isBefore(nearestOcc.plusMinutes(dur)) && candEnd.isAfter(nearestOcc)) {
                return true;
            }
            LocalDateTime nextOcc = existingStart.plusMinutes((occurrenceIndex + 1) * repeatInterval);
            return candidate.isBefore(nextOcc.plusMinutes(dur)) && candEnd.isAfter(nextOcc);
        }

        LocalDateTime occurrenceOnDate = LocalDateTime.of(
                candidate.toLocalDate(),
                existingStart.toLocalTime()
        );

        if (occurrenceOnDate.isBefore(existingStart)) return false;
        if (scheduleEnd != null && occurrenceOnDate.isAfter(scheduleEnd)) return false;

        switch (scheduleType) {
            case "WEEK":
                if (occurrenceOnDate.getDayOfWeek() != existingStart.getDayOfWeek()) return false;
                break;
            case "MONTH":
                if (occurrenceOnDate.getDayOfMonth() != existingStart.getDayOfMonth()) return false;
                break;
        }

        LocalDateTime occEnd = occurrenceOnDate.plusMinutes(dur);
        return candidate.isBefore(occEnd) && candEnd.isAfter(occurrenceOnDate);
    }

    /**
     * 脱离循环日程的某一期：把该期克隆成一条单次日程并接管执行，源头循环日程在该期跳过。
     *
     * @param dto 脱离入参
     * @return 脱离生成的单次日程ID
     */
    @Override
    public Long detachSchedule(ScheduleDetachDTO dto) {
        Long sourceId = parseScheduleId(dto.getScheduleId());
        SystemTaskSchedule source = scheduleRepository.getById(sourceId);
        if (source == null) {
            throw new BusinessException("源日程不存在或已被删除");
        }
        if (source.getSourceScheduleId() != null) {
            throw new BusinessException("脱离生成的日程不支持再次脱离");
        }
        if (TaskCategory.DEVICE_RESTART.equals(source.getTaskCategory())) {
            throw new BusinessException("设备重启任务不支持脱离");
        }
        if (source.getIsActive() != null && source.getIsActive() == 1) {
            throw new BusinessException("源日程已停止，不支持脱离");
        }
        ScheduleType type = ScheduleType.convert(source.getScheduleType());
        if (!ScheduleDetachUtils.isDetachable(type)) {
            throw new BusinessException(type == ScheduleType.MINUTE
                    ? "分钟循环日程暂不支持脱离" : "单次日程不支持脱离");
        }
        if (source.getExecutionTime() == null) {
            throw new BusinessException("源日程缺少执行时间，不支持脱离");
        }
        LocalDateTime occurrence = dto.getOccurrenceTime();
        if (occurrence == null || !occurrence.isAfter(LocalDateTime.now())) {
            throw new BusinessException("脱离期次必须晚于当前时间");
        }
        if (source.getEndTime() != null && occurrence.isAfter(source.getEndTime())) {
            throw new BusinessException("脱离期次超出源日程截止时间");
        }
        if (!ScheduleDetachUtils.isOnSequence(type, source.getExecutionTime(), occurrence)) {
            throw new BusinessException("脱离期次不在源日程的循环序列上");
        }
        Long accountId = source.getAccountId();
        if (accountId == null || accountId <= 0) {
            throw new BusinessException("日程未绑定账号，不支持脱离");
        }
        if (scheduleRepository.findExecutingScheduleIds(Collections.singletonList(String.valueOf(sourceId))).contains(sourceId)) {
            throw new BusinessException("源日程正在执行中，请稍后再试");
        }

        String occurrenceKey = ScheduleDetachUtils.occurrenceKey(type, occurrence);
        // 脱离项即 source_schedule_id 非空的单次日程；逻辑删除即视为已取消，故只需比对未删除的脱离项
        List<SystemTaskSchedule> detachedSchedules = scheduleRepository.getService().list(
                Wrappers.lambdaQuery(SystemTaskSchedule.class)
                        .eq(SystemTaskSchedule::getSourceScheduleId, sourceId));
        for (SystemTaskSchedule item : detachedSchedules) {
            if (item.getExecutionTime() != null
                    && occurrenceKey.equals(ScheduleDetachUtils.occurrenceKey(type, item.getExecutionTime()))) {
                throw new BusinessException("该期次已脱离，请刷新后重试");
            }
        }

        int delayRange = dto.getDelayTimeRange() == null ? 0 : Math.max(0, dto.getDelayTimeRange());
        // 冲突检测：排除源日程自身，校验该期次是否与账号下其它日程重叠
        scheduleRepository.checkConflict(String.valueOf(accountId),
                buildDetachConflictDTO(source, occurrence, delayRange));

        int delayMinutes = delayRange > 0 ? ThreadLocalRandom.current().nextInt(1, delayRange + 1) : 0;
        String cron = CronUtils.toCronExpression(occurrence, ScheduleType.SINGLE, source.getRepeatInterval(),
                source.getDurationTime() == null ? 0 : source.getDurationTime(), delayMinutes);

        SystemTaskSchedule detached = PropertyUtils.copy(source, SystemTaskSchedule.class);
        detached.setId(null);
        detached.setPlanId(0L);
        detached.setSourceScheduleId(sourceId);
        detached.setScheduleType(ScheduleType.SINGLE.name());
        detached.setExecutionTime(occurrence);
        detached.setEndTime(null);
        detached.setNextTime(null);
        detached.setIsActive(0);
        detached.setJobId(null);
        detached.setCronExpr(cron);
        detached.setDelayTimeRange(delayRange);
        detached.setDeleted(false);
        detached.setVersion(null);
        detached.setCreatorId(null);
        detached.setUpdatorId(null);
        detached.setCreateTime(null);
        detached.setUpdateTime(null);
        String title = StrUtil.isNotBlank(dto.getTitle()) ? dto.getTitle()
                : StrUtil.isNotBlank(source.getTitle()) ? source.getTitle() : source.getScheduleName();
        detached.setTitle(title);
        detached.setScheduleName(title);
        if (StrUtil.isNotBlank(dto.getTaskColour())) {
            detached.setTaskColour(dto.getTaskColour());
        }

        scheduleRepository.getService().save(detached);
        Long detachedId = detached.getId();
        if (detachedId == null) {
            throw new BusinessException("脱离日程创建失败，请稍后重试");
        }

        Integer jobId = null;
        try {
            JobInfo jobInfo = JobInfo.builder().author(resolveOperatorName()).jobGroup(jobGroup).jobDesc(title)
                    .scheduleType("CRON").scheduleConf(cron).glueType("BEAN").executorHandler("taskServiceJob")
                    .executorRouteStrategy("FIRST").misfireStrategy("DO_NOTHING")
                    .executorBlockStrategy("SERIAL_EXECUTION").glueRemark("GLUE代码初始化")
                    .executorParam(String.valueOf(detachedId)).build();
            ReturnT<String> add = callfansJobService.add(jobInfo);
            if (add == null || ReturnT.SUCCESS_CODE != add.getCode()) {
                throw new BusinessException("调度器创建失败，请稍后重试");
            }
            jobId = Integer.valueOf(add.getContent());
            detached.setJobId(jobId);
            scheduleRepository.updateById(detached);
            callfansJobService.start(jobId);

            Account account = accountRepository.getById(accountId);
            String targetValue = account == null ? String.valueOf(accountId)
                    : StrUtil.blankToDefault(account.getAppAccount(), "") + "/" + StrUtil.blankToDefault(account.getDeviceIp(), "");
            planRelRepository.save(SystemPlanRel.builder()
                    .planId(0L)
                    .scheduleId(detachedId)
                    .targetId(accountId)
                    .targetValue(targetValue)
                    .state(PlanAccountState.ENABLE)
                    .build());
        } catch (Exception e) {
            log.warn("脱离日程后置处理失败，开始回滚。sourceId={}, detachedId={}", sourceId, detachedId, e);
            if (jobId != null) {
                try {
                    callfansJobService.stop(jobId);
                    callfansJobService.remove(jobId);
                } catch (Exception ignore) {
                    log.warn("回滚调度任务失败，jobId={}", jobId);
                }
            }
            planRelRepository.getService().remove(Wrappers.lambdaQuery(SystemPlanRel.class)
                    .eq(SystemPlanRel::getScheduleId, detachedId));
            scheduleRepository.getService().removeById(detachedId);
            if (e instanceof BusinessException be) {
                throw be;
            }
            throw new BusinessException("脱离失败：" + e.getMessage());
        }
        return detachedId;
    }

    /**
     * 取消脱离：停止并清理脱离生成的单次日程，恢复源循环日程在该期次的执行。
     *
     * @param dto 取消入参
     */
    @Override
    public void cancelDetachSchedule(ScheduleDetachCancelDTO dto) {
        Long detachedId = parseScheduleId(dto.getDetachedScheduleId());
        SystemTaskSchedule detached = scheduleRepository.getById(detachedId);
        if (detached == null || detached.getSourceScheduleId() == null) {
            throw new BusinessException("脱离记录不存在或已取消");
        }
        if (scheduleRepository.findExecutingScheduleIds(Collections.singletonList(String.valueOf(detachedId))).contains(detachedId)) {
            throw new BusinessException("脱离日程正在执行中，请稍后再试");
        }
        if (detached.getJobId() != null && detached.getJobId() > 0) {
            try {
                callfansJobService.stop(detached.getJobId());
                callfansJobService.remove(detached.getJobId());
            } catch (Exception e) {
                log.warn("停止脱离日程调度任务失败，jobId={}", detached.getJobId(), e);
            }
        }
        // 逻辑删除脱离项后，源循环日程自然恢复执行该期
        scheduleRepository.getService().removeById(detachedId);
        planRelRepository.getService().remove(Wrappers.lambdaQuery(SystemPlanRel.class)
                .eq(SystemPlanRel::getScheduleId, detachedId));
    }

    /**
     * 构造脱离期次的冲突检测入参：以源日程ID作为排除项，时间/时长取脱离期次。
     */
    private ScheduleUpdDTO buildDetachConflictDTO(SystemTaskSchedule source, LocalDateTime occurrence, int delayRange) {
        PlanUpdDTO.UpTaskSchedule ts = new PlanUpdDTO.UpTaskSchedule();
        ts.setScheduleId(String.valueOf(source.getId()));
        ts.put("executionTime", occurrence.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        ts.put("scheduleType", ScheduleType.SINGLE.name());
        ts.put("durationTime", source.getDurationTime() == null ? 0 : source.getDurationTime());
        ts.put("repeatInterval", source.getRepeatInterval());
        ts.put("delayTimeRange", delayRange);
        return ScheduleUpdDTO.builder()
                .accountId(String.valueOf(source.getAccountId()))
                .taskSchedule(ts)
                .build();
    }

    private Long parseScheduleId(String scheduleId) {
        try {
            return Long.valueOf(scheduleId);
        } catch (Exception e) {
            throw new BusinessException("日程ID格式非法");
        }
    }

    private String resolveOperatorName() {
        try {
            if (SecurityUtils.getLoginUser() != null && SecurityUtils.getLoginUser().getUser() != null) {
                String nickName = SecurityUtils.getLoginUser().getUser().getNickName();
                if (StrUtil.isNotBlank(nickName)) {
                    return nickName;
                }
            }
        } catch (Exception ignore) {
            // 定时任务/内部调用无登录态时回退默认值
        }
        return "管理员";
    }

    @Override
    public List<ScheduleBoardLoadVO> getBoardTaskLoad(ScheduleBoardLoadDTO dto) {
        long startMillis = dto.getStartTime().getTime();
        long endMillis = dto.getEndTime().getTime();
        if (endMillis <= startMillis) {
            return new ArrayList<>();
        }
        int slotMinutes = dto.getSlotMinutes() == null || dto.getSlotMinutes() <= 0
                ? DEFAULT_SLOT_MINUTES : dto.getSlotMinutes();
        long slotMillis = slotMinutes * 60_000L;

        // 1. 请求账号 -> 绑定设备 -> 板卡。板卡是物理资源（5 台并发由整块板卡共享），
        //    所以负载必须按整块板卡统计：只算请求里的账号会漏掉同板卡其它账号占用的槽位，
        //    前端据此放行新建会导致超排。
        Map<String, String> requestAccountDeviceMap = loadAccountDeviceMap(dto.getAccountIds());
        if (requestAccountDeviceMap.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> requestDeviceIds = requestAccountDeviceMap.values().stream()
                .map(SystemTaskScheduleAdminServiceImpl::parseDeviceId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        // 2. 扩展为"同一块板卡上的全部设备"，再取回这些设备上的全部账号
        Map<Long, MobileDevice> deviceMap = loadBoardDevices(loadDevices(requestDeviceIds).values());
        Map<String, String> boardKeyByDeviceId = new HashMap<>();
        deviceMap.forEach((deviceId, device) -> {
            String boardKey = buildBoardKey(device);
            if (boardKey != null) {
                boardKeyByDeviceId.put(String.valueOf(deviceId), boardKey);
            }
        });
        if (boardKeyByDeviceId.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> boardDeviceIds = new ArrayList<>(boardKeyByDeviceId.keySet());
        Map<String, String> accountDeviceMap = loadAccountDeviceMapByDeviceIds(boardDeviceIds);

        // 3. 账号日程：与账号视图 acc/schedule 相同的计划关联口径（账号集合扩到整块板卡）
        List<String> statisticsAccountIds = new ArrayList<>(accountDeviceMap.keySet());
        List<Long> planIds = new ArrayList<>();
        if (!statisticsAccountIds.isEmpty()) {
            List<SystemPlanRel> rels = planRelRepository.getService().list(Wrappers.lambdaQuery(SystemPlanRel.class)
                    .in(SystemPlanRel::getTargetId, statisticsAccountIds)
                    .ne(SystemPlanRel::getPlanId, 0L));
            if (rels != null && !rels.isEmpty()) {
                planIds.addAll(rels.stream().map(SystemPlanRel::getPlanId)
                        .filter(Objects::nonNull).distinct().collect(Collectors.toList()));
            }
        }
        List<ScheduleAccDbVo> accountRows = statisticsAccountIds.isEmpty() ? new ArrayList<>()
                : scheduleMapper.listSchedule(statisticsAccountIds, planIds, dto.getStartTime(), dto.getEndTime());

        // 4. 按设备归集：任务条数（期次数，去重）+ 每个时间格的占用量（跨格任务逐格计）
        //    设备级日程（如设备重启）同时挂着 device_id 和 account_id，可能与账号日程查出同一条，
        //    这里按「日程 + 设备」去重，避免同一任务被算两次
        Map<String, Integer> countByDeviceId = new HashMap<>();
        Map<String, Map<Long, Integer>> slotCountByDeviceId = new HashMap<>();
        Set<String> countedKeys = new HashSet<>();
        if (accountRows != null) {
            for (ScheduleAccDbVo row : accountRows) {
                String deviceId = accountDeviceMap.get(row.getAccountId());
                if (mergeDeviceTask(countByDeviceId, slotCountByDeviceId,
                        deviceId, row, startMillis, endMillis, slotMillis)
                        && StrUtil.isNotBlank(row.getScheduleId())) {
                    countedKeys.add(scheduleDeviceKey(row.getScheduleId(), deviceId));
                }
            }
        }
        List<ScheduleAccDbVo> deviceRows = scheduleMapper.selectDeviceJobByIds(boardDeviceIds,
                dto.getStartTime(), dto.getEndTime());
        if (deviceRows != null) {
            for (ScheduleAccDbVo row : deviceRows) {
                if (row.getDeviceId() == null) {
                    continue;
                }
                // 只有能确定日程主键时才去重，避免把"未带主键"的历史数据误判成重复
                if (StrUtil.isNotBlank(row.getScheduleId())
                        && countedKeys.contains(scheduleDeviceKey(row.getScheduleId(), row.getDeviceId()))) {
                    continue;
                }
                mergeDeviceTask(countByDeviceId, slotCountByDeviceId, row.getDeviceId(), row,
                        startMillis, endMillis, slotMillis);
            }
        }
        if (countByDeviceId.isEmpty()) {
            return new ArrayList<>();
        }

        // 5. 设备 -> 芯片板卡：优先按板卡主键 armId 归组，armId 缺失时才退化为 nodeIp；
        //    账号绑定的设备全部参与映射，保证无任务的账号也能对上芯片
        Map<String, Integer> countByBoard = new HashMap<>();
        Map<String, MobileDevice> sampleDeviceByBoard = new HashMap<>();
        Map<String, Map<Long, Integer>> slotCountByBoard = new HashMap<>();
        countByDeviceId.forEach((deviceId, count) -> {
            String boardKey = boardKeyByDeviceId.get(deviceId);
            if (boardKey == null) {
                return;
            }
            countByBoard.merge(boardKey, count, Integer::sum);
            sampleDeviceByBoard.putIfAbsent(boardKey, deviceMap.get(parseDeviceId(deviceId)));
            Map<Long, Integer> boardSlots = slotCountByBoard.computeIfAbsent(boardKey, key -> new TreeMap<>());
            slotCountByDeviceId.getOrDefault(deviceId, Collections.emptyMap())
                    .forEach((slotStart, slotTaskCount) -> boardSlots.merge(slotStart, slotTaskCount, Integer::sum));
        });

        // 6. 账号 -> 板卡映射：同板卡的账号全部带出，前端据此严格按芯片/板卡上色
        Map<String, List<String>> accountIdsByBoard = new HashMap<>();
        accountDeviceMap.forEach((accountId, deviceId) -> {
            String boardKey = boardKeyByDeviceId.get(deviceId);
            if (boardKey != null) {
                accountIdsByBoard.computeIfAbsent(boardKey, key -> new ArrayList<>()).add(accountId);
            }
        });

        // 7. 组装结果：板卡信息 + 任务数 + 峰值 + 时间格明细 + 颜色等级（0～5）+ 超限标记
        Map<Long, ArmServer> armMap = loadArmServers(sampleDeviceByBoard.values().stream()
                .map(MobileDevice::getArmId).filter(Objects::nonNull).collect(Collectors.toList()));
        List<ScheduleBoardLoadVO> result = new ArrayList<>(countByBoard.size());
        for (Map.Entry<String, Integer> entry : countByBoard.entrySet()) {
            MobileDevice device = sampleDeviceByBoard.get(entry.getKey());
            ArmServer arm = device == null || device.getArmId() == null ? null : armMap.get(device.getArmId());
            int taskCount = entry.getValue();
            Map<Long, Integer> boardSlots = slotCountByBoard.get(entry.getKey());
            // 满载/超限是"同一时段"的概念，按最忙的那个时间格判断，避免"一天总共排了 6 条但互不重叠"被误判超限
            int peakTaskCount = boardSlots == null || boardSlots.isEmpty() ? 0
                    : Collections.max(boardSlots.values());
            ScheduleBoardLoadVO vo = new ScheduleBoardLoadVO();
            vo.setArmId(device == null ? null : device.getArmId());
            vo.setArmName(arm == null ? null : arm.getArmName());
            vo.setChipCode(arm == null || arm.getChipCode() == null ? null : arm.getChipCode().name());
            vo.setNodeIp(device == null ? null : device.getNodeIp());
            vo.setTaskCount(taskCount);
            vo.setPeakTaskCount(peakTaskCount);
            vo.setLimit(BOARD_TASK_LIMIT);
            vo.setLevel(Math.min(peakTaskCount, BOARD_TASK_LIMIT));
            vo.setExceeded(peakTaskCount > BOARD_TASK_LIMIT);
            vo.setAccountIds(accountIdsByBoard.getOrDefault(entry.getKey(), new ArrayList<>()));
            vo.setSlots(buildSlots(boardSlots, slotMillis));
            result.add(vo);
        }
        result.sort(Comparator.comparing(ScheduleBoardLoadVO::getTaskCount).reversed());
        log.info("[schedule-board-load] 板卡负载统计完成, accountSize={}, startTime={}, endTime={}, slotMinutes={}, boardSize={}",
                dto.getAccountIds().size(), dto.getStartTime(), dto.getEndTime(), slotMinutes, result.size());
        return result;
    }

    /**
     * 累加设备任务：{@code countByDeviceId} 记录窗口内任务期次数（跨格不重复计），
     * {@code slotCountByDeviceId} 记录每个时间格被占用的任务数（跨格任务逐格计）。
     */
    private static boolean mergeDeviceTask(Map<String, Integer> countByDeviceId,
                                           Map<String, Map<Long, Integer>> slotCountByDeviceId,
                                           String deviceId, ScheduleAccDbVo row,
                                           long windowStart, long windowEnd, long slotMillis) {
        if (StrUtil.isBlank(deviceId) || row == null) {
            return false;
        }
        List<long[]> occurrences = expandOccurrences(row, windowStart, windowEnd);
        if (occurrences.isEmpty()) {
            return false;
        }
        Map<Long, Integer> slotCounts = slotCountByDeviceId.computeIfAbsent(deviceId, key -> new TreeMap<>());
        int taskCount = 0;
        for (long[] occurrence : occurrences) {
            taskCount++;
            occupySlots(slotCounts, occurrence[0], occurrence[1], slotMillis, windowStart, windowEnd);
        }
        countByDeviceId.merge(deviceId, taskCount, Integer::sum);
        return true;
    }

    /**
     * 去重键：同一条日程在不同设备上执行属于不同任务，因此带上设备号。
     */
    private static String scheduleDeviceKey(String scheduleId, String deviceId) {
        return (scheduleId == null ? "" : scheduleId) + "@" + (deviceId == null ? "" : deviceId);
    }

    /**
     * 账号 -> 设备映射（只保留已绑定设备的账号，device_id 为空或 "-" 的账号不参与板卡统计）。
     */
    private Map<String, String> loadAccountDeviceMap(List<String> accountIds) {
        return toAccountDeviceMap(accountRepository.listAccounts(accountIds));
    }

    /**
     * 设备 -> 账号映射：板卡级统计需要把整块板卡上所有设备的账号都纳入。
     */
    private Map<String, String> loadAccountDeviceMapByDeviceIds(List<String> deviceIds) {
        return toAccountDeviceMap(accountRepository.listAccountsByDeviceIds(deviceIds));
    }

    private static Map<String, String> toAccountDeviceMap(List<Account> accounts) {
        Map<String, String> accountDeviceMap = new HashMap<>();
        if (accounts == null) {
            return accountDeviceMap;
        }
        accounts.forEach(account -> {
            if (account != null && account.getId() != null
                    && StrUtil.isNotBlank(account.getDeviceId()) && !"-".equals(account.getDeviceId())) {
                accountDeviceMap.put(String.valueOf(account.getId()), account.getDeviceId());
            }
        });
        return accountDeviceMap;
    }

    /**
     * 把给定设备扩展成"同一块板卡上的全部设备"：板卡优先按 {@code armId} 归组，没有 armId 时才按 {@code nodeIp} 归组。
     * <p>板卡是物理资源，同板卡其它设备/账号的任务也占槽位，统计不能只看请求里的账号。
     */
    private Map<Long, MobileDevice> loadBoardDevices(Collection<MobileDevice> devices) {
        Map<Long, MobileDevice> deviceMap = new LinkedHashMap<>();
        if (devices == null || devices.isEmpty()) {
            return deviceMap;
        }
        Set<Long> armIds = new LinkedHashSet<>();
        Set<String> nodeIps = new LinkedHashSet<>();
        devices.forEach(device -> {
            if (device == null || device.getId() == null) {
                return;
            }
            deviceMap.put(device.getId(), device);
            if (device.getArmId() != null) {
                armIds.add(device.getArmId());
            } else if (StrUtil.isNotBlank(device.getNodeIp())) {
                nodeIps.add(device.getNodeIp());
            }
        });
        if (armIds.isEmpty() && nodeIps.isEmpty()) {
            return deviceMap;
        }
        try {
            LambdaQueryWrapper<MobileDevice> wrapper = Wrappers.lambdaQuery(MobileDevice.class);
            if (armIds.isEmpty()) {
                wrapper.in(MobileDevice::getNodeIp, nodeIps);
            } else if (nodeIps.isEmpty()) {
                wrapper.in(MobileDevice::getArmId, armIds);
            } else {
                wrapper.and(w -> w.in(MobileDevice::getArmId, armIds).or().in(MobileDevice::getNodeIp, nodeIps));
            }
            List<MobileDevice> boardDevices = mobileDeviceService.list(wrapper);
            if (boardDevices != null) {
                boardDevices.forEach(device -> {
                    if (device != null && device.getId() != null) {
                        deviceMap.putIfAbsent(device.getId(), device);
                    }
                });
            }
        } catch (Exception e) {
            log.warn("查询同板卡设备失败(退化为仅统计请求账号所在设备), deviceSize={}", devices.size(), e);
        }
        return deviceMap;
    }

    /**
     * 展开日程在统计窗口内实际发生的每一次执行。
     * <p>口径与冲突检测/调度侧一致：{@code executionTime} 是首期执行时间，{@code endTime} 是循环终止时间
     * （有效期次为 {@code executionTime <= 期次 <= endTime}，与 {@code TaskServiceJob} 中
     * {@code nextTime.isAfter(endTime)} 才停止一致），{@code repeatInterval} 只对 MINUTE 类型生效。
     * <p>历史实现直接拿首期 executionTime 当窗口内的执行时间，导致循环日程（DAY/WEEK）的格子日期与看板日期对不上。
     *
     * @return 每次执行的 {@code [开始, 结束)} 毫秒时间戳；无有效期次时返回空列表
     */
    private static List<long[]> expandOccurrences(ScheduleAccDbVo row, long windowStart, long windowEnd) {
        List<long[]> occurrences = new ArrayList<>();
        Date executionTime = row.getExecutionTime();
        if (executionTime == null) {
            return occurrences;
        }
        ZoneId zone = ZoneId.systemDefault();
        ScheduleType scheduleType = row.getScheduleType() == null ? ScheduleType.SINGLE : row.getScheduleType();
        int durationMinutes = row.getDurationTime() == null || row.getDurationTime() < 0
                ? 0 : row.getDurationTime();
        int repeatInterval = row.getRepeatInterval() == null || row.getRepeatInterval() <= 0
                ? DEFAULT_REPEAT_INTERVAL : row.getRepeatInterval();
        int stepMinutes = Math.max(repeatInterval, 1) + durationMinutes;

        LocalDateTime first = LocalDateTime.ofInstant(executionTime.toInstant(), zone);
        LocalDateTime windowStartTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(windowStart), zone);
        LocalDateTime windowEndTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(windowEnd), zone);
        LocalDateTime cycleEnd = row.getEndTime() == null ? null
                : LocalDateTime.ofInstant(row.getEndTime().toInstant(), zone);

        // 单次日程只发生一次，endTime 对它没有"循环终止"含义，不与 cycleEnd 比较
        if (scheduleType == ScheduleType.SINGLE) {
            if (!first.isBefore(windowStartTime) && first.isBefore(windowEndTime)) {
                occurrences.add(toInterval(first, first.plusMinutes(durationMinutes), zone));
            }
            return occurrences;
        }

        // MONTH 的 plusMonths 会因月末截断产生漂移，只能逐月递推；其余类型可直接快进到窗口附近
        LocalDateTime occurrence = scheduleType == ScheduleType.MONTH
                ? first : firstOccurrenceAtOrAfter(scheduleType, first, windowStartTime, stepMinutes);
        int guard = 0;
        while (guard++ < MAX_OCCURRENCES_PER_TASK) {
            // 与调度侧一致：nextTime 晚于 endTime 才停止（等于 endTime 的那一期仍会执行）
            if (!occurrence.isBefore(windowEndTime) || (cycleEnd != null && occurrence.isAfter(cycleEnd))) {
                break;
            }
            if (!occurrence.isBefore(windowStartTime)) {
                occurrences.add(toInterval(occurrence, occurrence.plusMinutes(durationMinutes), zone));
            }
            occurrence = nextOccurrence(scheduleType, occurrence, stepMinutes);
        }
        return occurrences;
    }

    /**
     * 快进到统计窗口附近的第一个期次（可能略微早于窗口，交给循环内跳过），避免从几年前开始逐日递推。
     */
    private static LocalDateTime firstOccurrenceAtOrAfter(ScheduleType scheduleType, LocalDateTime first,
                                                          LocalDateTime windowStart, int stepMinutes) {
        if (!first.isBefore(windowStart)) {
            return first;
        }
        return switch (scheduleType) {
            case DAY -> first.plusDays(ChronoUnit.DAYS.between(first, windowStart));
            case WEEK -> first.plusWeeks(
                    ChronoUnit.DAYS.between(first.toLocalDate(), windowStart.toLocalDate()) / 7);
            default -> {
                int step = Math.max(stepMinutes, 1);
                long minutes = ChronoUnit.MINUTES.between(first, windowStart);
                yield first.plusMinutes(minutes / step * step);
            }
        };
    }

    private static LocalDateTime nextOccurrence(ScheduleType scheduleType, LocalDateTime occurrence, int stepMinutes) {
        return switch (scheduleType) {
            case DAY -> occurrence.plusDays(1);
            case WEEK -> occurrence.plusWeeks(1);
            case MONTH -> occurrence.plusMonths(1);
            default -> occurrence.plusMinutes(Math.max(stepMinutes, 1));
        };
    }

    private static long[] toInterval(LocalDateTime start, LocalDateTime end, ZoneId zone) {
        return new long[]{
                start.atZone(zone).toInstant().toEpochMilli(),
                end.atZone(zone).toInstant().toEpochMilli()};
    }

    /**
     * 把一个任务期次落到它覆盖的时间格上（半开区间 {@code [start, end)}）：
     * 从开始时间所在格一直占到结束时间前一格，恰好结束在格边界时不会多占下一格；
     * 持续时间小于等于 0 的任务只占起始格。
     */
    private static void occupySlots(Map<Long, Integer> slotCounts, long taskStart, long taskEnd,
                                    long slotMillis, long windowStart, long windowEnd) {
        long effectiveEnd = taskEnd > taskStart ? taskEnd : taskStart + 1;
        long slotStart = floorToSlot(Math.max(taskStart, windowStart), slotMillis);
        while (slotStart < windowStart) {
            slotStart += slotMillis;
        }
        int guard = 0;
        for (long cursor = slotStart; cursor < effectiveEnd && cursor < windowEnd
                && guard++ < MAX_SLOTS_PER_TASK; cursor += slotMillis) {
            slotCounts.merge(cursor, 1, Integer::sum);
        }
    }

    private static long floorToSlot(long millis, long slotMillis) {
        return Math.floorDiv(millis, slotMillis) * slotMillis;
    }

    private Map<Long, MobileDevice> loadDevices(Collection<Long> deviceIds) {
        Map<Long, MobileDevice> deviceMap = new HashMap<>();
        if (deviceIds == null || deviceIds.isEmpty()) {
            return deviceMap;
        }
        List<MobileDevice> devices = mobileDeviceService.listByIds(new ArrayList<>(deviceIds));
        if (devices != null) {
            devices.forEach(device -> deviceMap.put(device.getId(), device));
        }
        return deviceMap;
    }

    /**
     * 把"时间格 -> 任务数"转成前端可直接定位的时间格明细，按时间升序。
     */
    private static List<ScheduleBoardSlotVO> buildSlots(Map<Long, Integer> slotCounts, long slotMillis) {
        List<ScheduleBoardSlotVO> slots = new ArrayList<>();
        if (slotCounts == null || slotCounts.isEmpty()) {
            return slots;
        }
        slotCounts.forEach((slotStartMillis, count) -> {
            ScheduleBoardSlotVO slot = new ScheduleBoardSlotVO();
            slot.setSlotStart(new Date(slotStartMillis));
            slot.setSlotEnd(new Date(slotStartMillis + slotMillis));
            slot.setTaskCount(count);
            slot.setLevel(Math.min(count, BOARD_TASK_LIMIT));
            slot.setExceeded(count > BOARD_TASK_LIMIT);
            slots.add(slot);
        });
        return slots;
    }

    /**
     * 板卡分组键：板卡主键优先，避免同 IP 集群/云机场景把不同板卡混在一起；
     * 仅当设备未绑定 armId（如部分云机）时才用 nodeIp 兜底。
     */
    private static String buildBoardKey(MobileDevice device) {
        if (device == null) {
            return null;
        }
        if (device.getArmId() != null) {
            return "arm:" + device.getArmId();
        }
        return StrUtil.isNotBlank(device.getNodeIp()) ? "node:" + device.getNodeIp() : null;
    }

    /**
     * 批量取板卡信息：板卡查询异常不影响任务数统计，取不到时返回空 Map。
     */
    private Map<Long, ArmServer> loadArmServers(Collection<Long> armIds) {
        Map<Long, ArmServer> armMap = new HashMap<>();
        List<Long> ids = armIds == null ? new ArrayList<>()
                : armIds.stream().filter(Objects::nonNull).distinct().collect(Collectors.toList());
        if (ids.isEmpty()) {
            return armMap;
        }
        try {
            List<ArmServer> arms = armServerService.listByIds(ids);
            if (arms != null) {
                arms.forEach(arm -> armMap.put(arm.getId(), arm));
            }
        } catch (Exception e) {
            log.warn("查询板卡信息失败(不影响任务数统计), armIds={}", ids, e);
        }
        return armMap;
    }

    private static Long parseDeviceId(String deviceId) {
        if (StrUtil.isBlank(deviceId)) {
            return null;
        }
        try {
            return Long.valueOf(deviceId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ==================== 批量修改日程 ====================

    /**
     * 批量修改日程的任务参数（同一任务类型）。
     * <p>
     * <b>只改任务参数与延后时间，不改执行时间</b>：执行时间/截止时间/重复类型/持续时间等调度字段
     * 一律忽略；落库只更新 {@code task_data}（按应用功能表单重建）、
     * {@code title}/{@code schedule_name} 与 {@code delay_time_range}（执行延后时间范围）。
     * 延后时间确实变化时，会按新范围重算下一次触发时间并同步 XXL-Job 的 cron，保证 job 平台与库里一致。
     * <p>
     * 校验顺序：参数完整性 → 日程存在性 → 任务类型一致性 → 执行中/排队中预检；
     * 全部通过后才开始修改，任一条失败整批回滚，避免出现一半改完的状态。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchUpdateSchedules(ScheduleBatchUpdDTO dto) {
        // 1. 参数完整性
        if (dto == null || dto.getScheduleIds() == null || dto.getScheduleIds().isEmpty()) {
            throw scheduleBizException("schedule.batch.update.ids.required", "请选择要修改的日程");
        }
        List<String> scheduleIds = dto.getScheduleIds().stream()
                .filter(StrUtil::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        if (scheduleIds.isEmpty()) {
            throw scheduleBizException("schedule.batch.update.ids.required", "请选择要修改的日程");
        }
        if (scheduleIds.size() > ScheduleBatchUpdDTO.MAX_BATCH_SIZE) {
            throw scheduleBizException("schedule.batch.update.size.exceeded",
                    "单次最多修改" + ScheduleBatchUpdDTO.MAX_BATCH_SIZE + "条日程");
        }
        PlanUpdDTO.UpTaskSchedule payload = dto.getTaskSchedule();
        if (payload == null || payload.isEmpty() || payload.entrySet().stream()
                .noneMatch(e -> e.getValue() != null && !BATCH_UPDATE_IGNORED_KEYS.contains(e.getKey()))) {
            throw scheduleBizException("schedule.batch.update.content.required",
                    "请至少提交一项要修改的任务参数");
        }

        // 2. 一次 IN 查询全部日程（禁止循环查库），并校验全部存在
        List<SystemTaskSchedule> schedules = scheduleRepository.getService().list(
                new LambdaQueryWrapper<SystemTaskSchedule>()
                        .in(SystemTaskSchedule::getId, scheduleIds));
        Map<Long, SystemTaskSchedule> scheduleMap = schedules.stream()
                .collect(Collectors.toMap(SystemTaskSchedule::getId, s -> s, (a, b) -> a));
        List<Long> ids = new ArrayList<>(scheduleIds.size());
        for (String idStr : scheduleIds) {
            Long id = parseLongQuietly(idStr);
            if (id == null || !scheduleMap.containsKey(id)) {
                throw scheduleBizException("schedule.batch.update.not.found",
                        "部分日程不存在或已被删除，请刷新后重试");
            }
            ids.add(id);
        }

        // 3. 任务类型一致性：同一批只允许同一任务类型（programId 优先，空/0 退化为 taskType）
        String firstTypeKey = null;
        for (Long id : ids) {
            String typeKey = resolveScheduleTypeKey(scheduleMap.get(id));
            if (firstTypeKey == null) {
                firstTypeKey = typeKey;
            } else if (!firstTypeKey.equals(typeKey)) {
                log.warn("批量修改日程任务类型不一致, firstTypeKey={}, currentTypeKey={}, scheduleId={}",
                        firstTypeKey, typeKey, id);
                throw scheduleBizException("schedule.batch.update.task.type.mismatch",
                        "所选日程的任务类型不一致，请选择相同任务类型的日程");
            }
        }

        // 4. 执行中/排队中整批预检，避免改到一半才失败
        Set<Long> executingIds = scheduleRepository.findExecutingScheduleIds(scheduleIds);
        if (!executingIds.isEmpty()) {
            throw scheduleBizException("in.execution.schedule.cannot.delete", "执行中的日程不能被删除/修改");
        }

        // 5. 逐条修改任务参数（时间相关字段不参与）
        for (Long id : ids) {
            SystemTaskSchedule org = scheduleMap.get(id);
            scheduleRepository.updateScheduleParams(org, buildBatchUpdateParams(org, payload));
        }
        log.info("批量修改日程参数完成, count={}", ids.size());
    }

    /**
     * 任务类型口径键：taskCategory + programId；programId 为空/0 时退化为 taskType。
     */
    private String resolveScheduleTypeKey(SystemTaskSchedule schedule) {
        String category = schedule.getTaskCategory() == null ? "" : schedule.getTaskCategory().name();
        if (schedule.getProgramId() != null && schedule.getProgramId() != 0L) {
            return category + "|P|" + schedule.getProgramId();
        }
        return category + "|T|" + StrUtil.nullToEmpty(schedule.getTaskType());
    }

    /**
     * 过滤批量修改入参：去掉时间/调度设置与任务身份字段，只保留任务参数。
     * <p>
     * programId / appId 按日程自身回填，任务参数始终按日程所属应用功能的表单解析，
     * 避免同一批里串用别的任务类型。
     */
    private PlanUpdDTO.UpTaskSchedule buildBatchUpdateParams(SystemTaskSchedule org,
                                                            PlanUpdDTO.UpTaskSchedule payload) {
        PlanUpdDTO.UpTaskSchedule params = new PlanUpdDTO.UpTaskSchedule();
        params.putAll(payload);
        BATCH_UPDATE_IGNORED_KEYS.forEach(params::remove);
        params.put("programId", org.getProgramId() == null ? 0L : org.getProgramId());
        if (org.getAppId() != null) {
            params.put("appId", org.getAppId());
        }
        return params;
    }

    private Long parseLongQuietly(String idStr) {
        try {
            return Long.parseLong(idStr);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 取国际化文案并包装成业务异常。
     */
    private BusinessException scheduleBizException(String key, String defaultMessage) {
        String message = messageSource.getMessage(key, null, defaultMessage, LocaleContextHolder.getLocale());
        return new BusinessException(message);
    }
}
