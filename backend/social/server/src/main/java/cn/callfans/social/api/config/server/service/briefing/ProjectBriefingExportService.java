package cn.callfans.social.api.config.server.service.briefing;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.dispatch.InteractionAggregate;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.IDispatchJobTaskInteractionService;
import cn.callfans.social.api.config.api.vo.dispatch.briefing.BriefingClueLiveCommentVO;
import cn.callfans.social.api.config.api.vo.dispatch.briefing.BriefingClueOnlineUserVO;
import cn.callfans.social.api.config.api.vo.dispatch.briefing.BriefingMatrixCommentVO;
import cn.callfans.social.api.config.api.vo.dispatch.briefing.BriefingMatrixOnlineVO;
import cn.callfans.social.api.config.server.service.clue.CluePersistenceService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 项目执行简报导出服务 —— 按项目维度导出 5-sheet xlsx 文件流。
 * <p>
 * 模板结构（参考 {@code XXX项目简报_20280807.xlsx}）：
 * <ol>
 *     <li>项目总览（KV 行：项目名/业务/平台/链接/服务时间/执行时长/设备/账号/地区/进场模式/互动数/话题数/评论数/线索数）</li>
 *     <li>矩阵在线时长（按账号入场/退场 + 在线时长）</li>
 *     <li>矩阵评论明细（评论派单记录 — {@code social_dispatch_comment_record}）</li>
 *     <li>线索-直播观众（Redis Set channel=online_user 按 unique_id 聚合查询次数）</li>
 *     <li>线索-互动观众（Redis Set channel=live_comment）</li>
 * </ol>
 * <p>
 * 复用 EasyExcel 多 sheet 写出（仓库首个多 sheet 写出样例），不基于模板 fill
 * （参考模板是"已填样本值"，非占位模板）。
 * <p>
 * 口碑维护（{@code WORD_OF_MOUTH_MAINTENANCE}）业务使用另一套 2-sheet 版式
 * （项目总览 + 账号有效性监测），数据源为 Redis
 * {@code dispatch:clue:convert:xhs_article:{projectId}}，同样由代码直接生成，
 * 不依赖模板文件。
 *
 * @author lay
 */
@Slf4j
@Service
@DS(DB.CS)
public class ProjectBriefingExportService {

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private DispatchCommentRecordRepository dispatchCommentRecordRepository;

    /**
     * 水位配置主表仓库 —— 替代旧 water_level_log 读"进场模式 entryMode"等当前生效配置。
     */
    @Resource
    private DispatchWaterLevelConfigRepository dispatchWaterLevelConfigRepository;

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    @Resource
    private DispatchTopicRepository dispatchTopicRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private AccountTagOrgRepository accountTagOrgRepository;

    @Resource
    private MessageSource messageSource;

    /**
     * 设备信息补全（口碑维护明细：账号表缺少设备信息时，按 account.deviceId 反查设备表）。
     */
    @Resource
    private IMobileDeviceService mobileDeviceService;

    /**
     * 线索转化持久化服务 —— 提供读穿透（Redis miss 时自动回查 DB 并回填 Redis）。
     */
    @Resource
    private CluePersistenceService cluePersistenceService;

    /**
     * JobTask 互动指标 Service —— 读穿透 {@code social_dispatch_job_task_interaction} 表，
     * 项目级聚合 {@code Σ like_total + Σ comment_count}，作为"总计完成互动"的真实数据源。
     */
    @Resource
    private IDispatchJobTaskInteractionService jobTaskInteractionService;

    private static final DateTimeFormatter DATE_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-M-d HH:mm");

    /**
     * 主入口：按项目业务类型选择导出内容。
     * <ul>
     *     <li>{@link ProjectBusinessEnum#WORD_OF_MOUTH_MAINTENANCE}：口碑维护专用
     *         （项目总览 + 账号有效性监测）</li>
     *     <li>其它业务（直播间运营等）：原有 5-sheet 结构</li>
     * </ul>
     *
     * @param projectId 项目 ID
     * @return xlsx 字节流
     */
    public byte[] export(Long projectId) {
        if (projectId == null) {
            throw new IllegalArgumentException("projectId 不能为空");
        }
        DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
        if (project != null && ProjectBusinessEnum.WORD_OF_MOUTH_MAINTENANCE == project.getBusiness()) {
            return exportWordOfMouthBriefing(project);
        }
        return exportLiveRoomBriefing(projectId);
    }

    /**
     * 直播间运营等原有业务的 5-sheet 简报导出。
     *
     * @param projectId 项目 ID
     * @return xlsx 字节流
     */
    private byte[] exportLiveRoomBriefing(Long projectId) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ExcelWriter writer = EasyExcel.write(baos)
                     .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                     .build()) {
            fillOverviewSheet(writer, projectId);
            fillMatrixOnlineSheet(writer, projectId);
            fillMatrixCommentSheet(writer, projectId);
            fillClueOnlineUserSheet(writer, projectId);
            fillClueLiveCommentSheet(writer, projectId);
            writer.finish();
            return baos.toByteArray();
        } catch (Exception e) {
            log.error("导出项目简报异常, projectId={}", projectId, e);
            throw new BusinessException(I18nUtils.getMessage("error.export.failed"));
        }
    }

    // ============================================================
    // 口碑维护：代码直接生成 xlsx（与项目其它导出一致，不依赖模板文件）
    // ============================================================

    /**
     * 口碑维护项目简报：项目总览 + 账号有效性监测，两个 sheet 全部由代码生成。
     * <p>
     * 数据源统一为 Redis {@code dispatch:clue:convert:xhs_article:{projectId}}：
     * 一次读取后同时供总览指标与明细聚合使用，避免重复读 Redis。
     */
    private byte[] exportWordOfMouthBriefing(DispatchProject project) {
        try {
            List<CluePersistenceService.XhsArticleEntry> entries = loadWomEntries(project.getId());
            return buildWomWorkbook(buildWomOverview(project, entries),
                    buildWomValidityRows(entries));
        } catch (Exception e) {
            log.error("导出口碑维护项目简报异常, projectId={}", project.getId(), e);
            throw new BusinessException(I18nUtils.getMessage("error.export.failed"));
        }
    }

    /**
     * 组装口碑维护简报工作簿。包内可见，便于单测直接校验版式与数据。
     */
    static byte[] buildWomWorkbook(Map<String, Object> overview, List<Map<String, Object>> rows) {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {

            CellStyle headerStyle = buildCellStyle(workbook, true, HorizontalAlignment.CENTER, false);
            CellStyle labelStyle = buildCellStyle(workbook, false, HorizontalAlignment.LEFT, false);
            CellStyle valueStyle = buildCellStyle(workbook, false, HorizontalAlignment.LEFT, true);
            CellStyle centerStyle = buildCellStyle(workbook, false, HorizontalAlignment.CENTER, true);

            // ---------- sheet 1: 项目总览 ----------
            Sheet overviewSheet = workbook.createSheet("项目总览");
            overviewSheet.setColumnWidth(1, 18 * 256);
            overviewSheet.setColumnWidth(2, 46 * 256);

            Row overviewHead = overviewSheet.createRow(2);
            overviewHead.setHeightInPoints(28);
            writeCell(overviewHead, 1, "项目", headerStyle);
            writeCell(overviewHead, 2, "数据", headerStyle);

            String[][] overviewFields = {
                    {"项目名称", "projectName"},
                    {"核心业务场景", "business"},
                    {"目标平台", "platform"},
                    {"服务时间", "serviceTime"},
                    {"执行时长", "executedTime"},
                    {"投入设备/账号数", "deviceCount"},
                    {"进场模式", "entryMode"},
                    {"总计完成互动", "interactionCount"},
                    {"互动评论/条", "commentCount"}
            };
            int rowIndex = 3;
            for (String[] field : overviewFields) {
                Row row = overviewSheet.createRow(rowIndex++);
                row.setHeightInPoints(24);
                writeCell(row, 1, field[0], labelStyle);
                writeCell(row, 2, overview.get(field[1]), valueStyle);
            }
            overviewSheet.createFreezePane(0, 3);

            // ---------- sheet 2: 账号有效性监测 ----------
            Sheet detailSheet = workbook.createSheet("账号有效性监测");
            int[] widths = {0, 6, 16, 16, 22, 28, 18, 21, 10, 8, 8, 26, 8, 18};
            for (int i = 1; i < widths.length; i++) {
                detailSheet.setColumnWidth(i, widths[i] * 256);
            }

            String[] headers = {"序号", "设备IP", "用户昵称", "用户账号", "文章标题", "目标账号",
                    "互动时间", "操作类型", "点赞", "评论", "评论内容", "收藏", "账号健康度判断"};
            String[] keys = {"index", "deviceIp", "nickName", "appAccount", "articleTitle", "authorUserId",
                    "interactionTime", "actionType", "likeCount", "commentCount", "commentContent",
                    "collectCount", "healthStatus"};

            Row detailHead = detailSheet.createRow(1);
            detailHead.setHeightInPoints(34);
            for (int i = 0; i < headers.length; i++) {
                writeCell(detailHead, i + 1, headers[i], headerStyle);
            }

            int detailRowIndex = 2;
            for (Map<String, Object> data : rows) {
                Row row = detailSheet.createRow(detailRowIndex++);
                row.setHeightInPoints(56);
                for (int i = 0; i < keys.length; i++) {
                    boolean leftAlign = i == 4 || i == 10;
                    writeCell(row, i + 1, data.get(keys[i]), leftAlign ? valueStyle : centerStyle);
                }
            }
            detailSheet.createFreezePane(0, 2);

            workbook.write(baos);
            return baos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("生成口碑维护项目简报失败: " + e.getMessage(), e);
        }
    }

    /**
     * 统一单元格样式：细边框 + 垂直居中；表头加粗并填充浅灰底。
     */
    private static CellStyle buildCellStyle(Workbook workbook, boolean header,
                                            HorizontalAlignment alignment, boolean wrapText) {
        CellStyle style = workbook.createCellStyle();
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        short borderColor = IndexedColors.GREY_25_PERCENT.getIndex();
        style.setTopBorderColor(borderColor);
        style.setBottomBorderColor(borderColor);
        style.setLeftBorderColor(borderColor);
        style.setRightBorderColor(borderColor);
        style.setAlignment(alignment);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setWrapText(wrapText);

        Font font = workbook.createFont();
        font.setFontName("宋体");
        font.setFontHeightInPoints((short) 11);
        if (header) {
            font.setBold(true);
            style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        }
        style.setFont(font);
        return style;
    }

    /**
     * 写单元格：数字按数值写入（避免 Excel 的"文本型数字"绿三角），其它按文本写入。
     */
    private static void writeCell(Row row, int column, Object value, CellStyle style) {
        Cell cell = row.createCell(column);
        if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
        } else {
            cell.setCellValue(value == null ? "" : String.valueOf(value));
        }
        cell.setCellStyle(style);
    }

    /**
     * 项目总览页填充值。
     * <p>
     * 口碑维护的互动指标（总计完成互动 / 互动评论）取自 Redis xhs_article：
     * 按文章标题分组后，每组取"组内最新一条"的 like_count / comment_count 求和；
     * 总计 = Σlike_count + Σcomment_count（收藏仅在明细中单列，不参与总览）。
     */
    private Map<String, Object> buildWomOverview(DispatchProject project,
                                                 List<CluePersistenceService.XhsArticleEntry> entries) {
        Long projectId = project.getId();
        long deviceCount = dispatchDevicePoolRepository.getService().count(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId));

        // 明细按文章标题分组，每组固定返回"组内最新一条"的点赞/评论/收藏统计；
        // 总览 = 各分组最新统计之和（收藏不参与总览，与既有口径一致）。
        long likeTotal = 0L;
        long commentTotal = 0L;
        for (List<CluePersistenceService.XhsArticleEntry> group : groupWomEntriesByTitle(entries)) {
            CluePersistenceService.XhsArticleEntry latest = group.get(group.size() - 1);
            likeTotal += latest.likeCount;
            commentTotal += latest.commentCount;
        }

        String entryModeText = "—";
        try {
            DispatchWaterLevelConfig latestConfig = dispatchWaterLevelConfigRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                            .eq(DispatchWaterLevelConfig::getProjectId, projectId)
                            .last("LIMIT 1"));
            if (latestConfig != null && latestConfig.getEntryMode() != null) {
                entryModeText = i18nEnum(latestConfig.getEntryMode());
            }
        } catch (Exception e) {
            log.warn("读水位配置异常, projectId={}", projectId, e);
        }

        String serviceTime = "—";
        if (project.getStartTime() != null && project.getEndTime() != null) {
            serviceTime = project.getStartTime().format(DATE_FMT) + " ~ "
                    + project.getEndTime().format(DATE_FMT);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectName", StrUtil.nullToEmpty(project.getProjectName()));
        data.put("business", i18nEnum(project.getBusiness()));
        data.put("platform", StrUtil.nullToEmpty(project.getAppName()));
        data.put("serviceTime", serviceTime);
        data.put("executedTime", formatSeconds(project.getExecutedSeconds()));
        data.put("deviceCount", deviceCount);
        data.put("entryMode", entryModeText);
        data.put("interactionCount", likeTotal + commentTotal);
        data.put("commentCount", commentTotal);
        return data;
    }

    /**
     * 账号有效性监测页数据：数据源为 Redis
     * {@code dispatch:clue:convert:xhs_article:{projectId}}。
     * <p>
     * 一条 Redis 记录输出一行；点赞/评论/收藏三列取本行记录的原始计数。
     * <p>
     * Redis 未返回的字段做反查补全：
     * <ul>
     *     <li>文章标题 / 目标账号 / 评论内容：取 Redis 记录的 article_title / author_user_id / comment；</li>
     *     <li>账号信息：account_id 匹配 {@code social_account.app_account}，未命中再按 device_ip 匹配；</li>
     *     <li>设备信息：账号表 deviceId 反查设备表，仅在 IP 缺失时使用。</li>
     * </ul>
     * 分组：全部记录按文章标题分组，组内按互动时间升序。
     * <p>
     * 有效性判定（逐行独立，用下一条验证本行）：
     * <ul>
     *     <li>第 i 条：取第 i+1 条中与该条 action 对应的计数，严格大于本行才视为"有效"；</li>
     *     <li>下一条相等或变小，说明本次操作未生效，记"无效"；</li>
     *     <li>组内最后一条没有下一条，无法判断，记"待验证"；</li>
     *     <li>action 未知记"无效"。</li>
     * </ul>
     * <p>
     * 输出顺序：分组按组内最早互动时间升序，组内按互动时间升序。
     */
    private List<Map<String, Object>> buildWomValidityRows(
            List<CluePersistenceService.XhsArticleEntry> entries) {
        if (entries.isEmpty()) {
            return Collections.singletonList(emptyValidityRow());
        }

        // 1) 批量补全账号信息：先按 app_account，未命中的再按 device_ip
        Set<String> accountIds = new HashSet<>();
        for (CluePersistenceService.XhsArticleEntry entry : entries) {
            if (StrUtil.isNotBlank(entry.accountId)) {
                accountIds.add(entry.accountId);
            }
        }
        Map<String, Account> accountByAppAccount = new HashMap<>();
        if (CollUtil.isNotEmpty(accountIds)) {
            List<Account> accounts = accountRepository.getService().list(
                    new LambdaQueryWrapper<Account>().in(Account::getAppAccount, accountIds));
            for (Account a : accounts) {
                if (StrUtil.isNotBlank(a.getAppAccount())) {
                    accountByAppAccount.putIfAbsent(a.getAppAccount(), a);
                }
            }
        }
        Set<String> unmatchedIps = new HashSet<>();
        for (CluePersistenceService.XhsArticleEntry entry : entries) {
            if (!accountByAppAccount.containsKey(StrUtil.nullToEmpty(entry.accountId))
                    && StrUtil.isNotBlank(entry.deviceIp)) {
                unmatchedIps.add(entry.deviceIp);
            }
        }
        Map<String, Account> accountByDeviceIp = new HashMap<>();
        if (CollUtil.isNotEmpty(unmatchedIps)) {
            List<Account> accounts = accountRepository.getService().list(
                    new LambdaQueryWrapper<Account>().in(Account::getDeviceIp, unmatchedIps));
            for (Account a : accounts) {
                if (StrUtil.isNotBlank(a.getDeviceIp())) {
                    accountByDeviceIp.putIfAbsent(a.getDeviceIp(), a);
                }
            }
        }

        // 2) 账号表 deviceId -> 设备表，补全设备 IP 等缺失信息
        Set<String> deviceIds = new HashSet<>();
        for (Account a : accountByAppAccount.values()) {
            if (StrUtil.isNotBlank(a.getDeviceId())) {
                deviceIds.add(a.getDeviceId());
            }
        }
        for (Account a : accountByDeviceIp.values()) {
            if (StrUtil.isNotBlank(a.getDeviceId())) {
                deviceIds.add(a.getDeviceId());
            }
        }
        Map<String, MobileDevice> deviceById = new HashMap<>();
        if (CollUtil.isNotEmpty(deviceIds)) {
            try {
                List<MobileDevice> devices = mobileDeviceService.listByDeviceIds(new ArrayList<>(deviceIds));
                for (MobileDevice d : devices) {
                    if (d.getId() != null) {
                        deviceById.put(String.valueOf(d.getId()), d);
                    }
                }
            } catch (Exception e) {
                log.warn("口碑维护明细反查设备信息异常, deviceIds={}", deviceIds, e);
            }
        }

        // 3) 一条记录一行：按文章标题分组，组内时间升序；行内展示组级统计与有效性
        List<WomValidityItem> items = computeWomValidity(entries);

        List<Map<String, Object>> rows = new ArrayList<>();
        int idx = 1;
        for (WomValidityItem item : items) {
            CluePersistenceService.XhsArticleEntry entry = item.entry;
            Account account = accountByAppAccount.get(StrUtil.nullToEmpty(entry.accountId));
            if (account == null) {
                account = accountByDeviceIp.get(StrUtil.nullToEmpty(entry.deviceIp));
            }
            MobileDevice device = account != null && StrUtil.isNotBlank(account.getDeviceId())
                    ? deviceById.get(account.getDeviceId()) : null;

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("index", idx++);
            row.put("deviceIp", resolveWomDeviceIp(entry, account, device));
            row.put("nickName", account != null ? StrUtil.nullToEmpty(account.getNickName()) : "");
            row.put("appAccount", resolveWomAppAccount(entry, account));
            row.put("articleTitle", StrUtil.nullToEmpty(entry.articleTitle));
            row.put("authorUserId", StrUtil.nullToEmpty(entry.authorUserId));
            row.put("interactionTime", entry.timestamp != null
                    ? entry.timestamp.format(DATE_TIME_FMT) : "—");
            row.put("actionType", womActionText(entry.action));
            row.put("likeCount", item.likeCount);
            row.put("commentCount", item.commentCount);
            row.put("commentContent", StrUtil.nullToEmpty(entry.comment));
            row.put("collectCount", item.collectCount);
            row.put("healthStatus", item.healthStatus);
            rows.add(row);
        }
        return rows;
    }

    /**
     * 明细行中间对象：Redis 元素 + 所在分组的固定统计与组级有效性，用于按组排序输出。
     */
    static class WomValidityItem {
        final CluePersistenceService.XhsArticleEntry entry;
        final String healthStatus;
        final long likeCount;
        final long commentCount;
        final long collectCount;

        WomValidityItem(CluePersistenceService.XhsArticleEntry entry, String healthStatus,
                        long likeCount, long commentCount, long collectCount) {
            this.entry = entry;
            this.healthStatus = healthStatus;
            this.likeCount = likeCount;
            this.commentCount = commentCount;
            this.collectCount = collectCount;
        }
    }

    /**
     * 设备 IP 优先取 Redis 原值，缺失时依次回退账号表、设备表。
     */
    private static String resolveWomDeviceIp(CluePersistenceService.XhsArticleEntry entry,
                                             Account account, MobileDevice device) {
        if (StrUtil.isNotBlank(entry.deviceIp)) {
            return entry.deviceIp;
        }
        if (account != null && StrUtil.isNotBlank(account.getDeviceIp())) {
            return account.getDeviceIp();
        }
        return device != null ? StrUtil.nullToEmpty(device.getDeviceIp()) : "";
    }

    /**
     * 用户账号优先取 Redis 原值，缺失时回退账号表 app_account。
     */
    private static String resolveWomAppAccount(CluePersistenceService.XhsArticleEntry entry, Account account) {
        if (StrUtil.isNotBlank(entry.accountId)) {
            return entry.accountId;
        }
        return account != null ? StrUtil.nullToEmpty(account.getAppAccount()) : "";
    }

    /**
     * 操作类型展示文案：like/comment/collect → 点赞/评论/收藏；缺失显示 "—"。
     */
    private static String womActionText(String action) {
        String normalized = StrUtil.nullToEmpty(action).toLowerCase();
        if ("like".equals(normalized)) {
            return "点赞";
        }
        if ("comment".equals(normalized)) {
            return "评论";
        }
        if ("collect".equals(normalized)) {
            return "收藏";
        }
        return StrUtil.isBlank(action) ? "—" : action;
    }

    /**
     * 按文章标题分组：组内按互动时间升序；分组之间按"组内最早互动时间"升序、标题升序。
     * <p>
     * 标题为空的记录统一归入"未知文章"组，保证每条记录有且仅有一个分组。
     */
    static List<List<CluePersistenceService.XhsArticleEntry>> groupWomEntriesByTitle(
            List<CluePersistenceService.XhsArticleEntry> entries) {
        Map<String, List<CluePersistenceService.XhsArticleEntry>> grouped = new LinkedHashMap<>();
        for (CluePersistenceService.XhsArticleEntry entry : entries) {
            grouped.computeIfAbsent(womTitleKey(entry), k -> new ArrayList<>()).add(entry);
        }
        List<List<CluePersistenceService.XhsArticleEntry>> groups = new ArrayList<>(grouped.values());
        Comparator<CluePersistenceService.XhsArticleEntry> byTime =
                Comparator.comparing(
                        (CluePersistenceService.XhsArticleEntry e) -> e.timestamp,
                        Comparator.nullsLast(Comparator.<LocalDateTime>naturalOrder()));
        for (List<CluePersistenceService.XhsArticleEntry> group : groups) {
            group.sort(byTime);
        }
        groups.sort((a, b) -> {
            int compare = byTime.compare(a.get(0), b.get(0));
            return compare != 0 ? compare : womTitleKey(a.get(0)).compareTo(womTitleKey(b.get(0)));
        });
        return groups;
    }

    /**
     * 分组键：文章标题（去首尾空白）；空标题统一归入"未知文章"组。
     */
    static String womTitleKey(CluePersistenceService.XhsArticleEntry entry) {
        String title = StrUtil.nullToEmpty(entry.articleTitle).trim();
        return title.isEmpty() ? "未知文章" : title;
    }

    /**
     * 生成明细行中间对象：每行携带本行原始的三项统计与"本行"的有效性。
     * <p>
     * 有效性逐行独立判定：用下一条的同类型计数验证本行，严格 &gt; 才有效；
     * 最后一条没有下一条，记"待验证"。
     * <p>
     * 输出顺序：分组按组内最早互动时间升序，组内按互动时间升序。
     */
    static List<WomValidityItem> computeWomValidity(
            List<CluePersistenceService.XhsArticleEntry> entries) {
        List<WomValidityItem> items = new ArrayList<>();
        for (List<CluePersistenceService.XhsArticleEntry> group : groupWomEntriesByTitle(entries)) {
            for (int i = 0; i < group.size(); i++) {
                CluePersistenceService.XhsArticleEntry entry = group.get(i);
                CluePersistenceService.XhsArticleEntry next =
                        i + 1 < group.size() ? group.get(i + 1) : null;
                items.add(new WomValidityItem(entry, evaluateWomHealth(entry, next),
                        entry.likeCount, entry.commentCount, entry.collectCount));
            }
        }
        return items;
    }

    /**
     * 单行有效性：用下一条记录中与"本行 action"对应的计数验证本行。
     * <ul>
     *     <li>下一条的同类型计数严格大于本行 → "有效"（本次操作确实生效）；</li>
     *     <li>相等或变小 → "无效"（本次操作未生效）；</li>
     *     <li>没有下一条（文章分组内最后一条）→ 默认"有效"；</li>
     *     <li>action 未知 → "无效"。</li>
     * </ul>
     *
     * @param current 当前行记录
     * @param next    同组更晚一条记录，可为 null（组内最后一条）
     */
    static String evaluateWomHealth(CluePersistenceService.XhsArticleEntry current,
                                    CluePersistenceService.XhsArticleEntry next) {
        if (current == null) {
            return "无效";
        }
        String action = StrUtil.nullToEmpty(current.action).toLowerCase();
        Long currentCount = womActionCount(current, action);
        if (currentCount == null) {
            return "无效";
        }
        if (next == null) {
            return "有效";
        }
        Long nextCount = womActionCount(next, action);
        if (nextCount == null) {
            return "无效";
        }
        return nextCount > currentCount ? "有效" : "无效";
    }

    /**
     * 按操作类型取对应计数；action 未知返回 null。
     */
    private static Long womActionCount(CluePersistenceService.XhsArticleEntry entry, String action) {
        if ("like".equals(action)) {
            return entry.likeCount;
        }
        if ("comment".equals(action)) {
            return entry.commentCount;
        }
        if ("collect".equals(action)) {
            return entry.collectCount;
        }
        return null;
    }

    /**
     * 读取口碑维护的 Redis 线索；异常降级为空列表，不阻断导出。
     */
    private List<CluePersistenceService.XhsArticleEntry> loadWomEntries(Long projectId) {
        try {
            return cluePersistenceService.loadXhsArticleEntries(projectId);
        } catch (Exception e) {
            log.warn("读口碑维护线索（Redis xhs_article）异常, projectId={}", projectId, e);
            return Collections.emptyList();
        }
    }

    /**
     * 无任何互动数据时输出一行空值，避免模板占位符 {.xxx} 原样留在导出文件里。
     */
    private Map<String, Object> emptyValidityRow() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("index", "");
        row.put("deviceIp", "");
        row.put("nickName", "");
        row.put("appAccount", "");
        row.put("articleTitle", "");
        row.put("authorUserId", "");
        row.put("interactionTime", "");
        row.put("actionType", "");
        row.put("likeCount", "");
        row.put("commentCount", "");
        row.put("commentContent", "");
        row.put("collectCount", "");
        row.put("healthStatus", "");
        return row;
    }

    // ============================================================
    // sheet 1: 项目总览（KV 行）
    // ============================================================

    private void fillOverviewSheet(ExcelWriter writer, Long projectId) {
        DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
        if (project == null) {
            // 项目不存在：写一行提示
            WriteSheet sheet = EasyExcel.writerSheet(0, "项目总览").head(
                    new ArrayList<List<String>>() {{
                        add(Arrays.asList("项目不存在"));
                        add(Arrays.asList("projectId = " + projectId));
                    }}).build();
            writer.write(new ArrayList<>(), sheet);
            return;
        }

        // 投入设备/账号数 = dispatch_device_pool 中该 project 下的设备数
        long deviceCount = dispatchDevicePoolRepository.getService().count(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId));

        // ★ P0 修复：总计完成互动 + 互动评论数 = social_dispatch_job_task_interaction 表的
        //   项目级聚合（Σ like_total + Σ comment_count），而非 dispatch_job_task 的 SUCCESS
        //   任务数 / dispatch_comment_record 的行数。
        //   原实现把"派单任务数"当作"互动数"，把"评论派单记录行数"当作"评论数"，
        //   但一个 SUCCESS 任务可能贡献 0~N 次点赞，评论记录的写入状态维度（SUCCESS/FAIL/CANCEL）
        //   也不是用户要看的"实际评论数"。
        //   job_task_interaction 表通过 accumulateOnSuccess 在同一 SQL UPSERT 里原子累加两列，
        //   项目级 SUM 是真实的"点赞数 + 评论数" —— interactionCount = likeTotal + commentCount，
        //   commentCount 单取 commentCount 一列即可。
        //   异常兜底：与同方法 clueCount 处理一致，warn + 降级为 0，不阻断导出。
        InteractionAggregate interaction = InteractionAggregate.empty();
        try {
            InteractionAggregate agg = jobTaskInteractionService.getProjectInteraction(projectId);
            if (agg != null) interaction = agg;
        } catch (Exception e) {
            log.warn("读 JobTask 互动指标异常, projectId={}", projectId, e);
        }
        long interactionCount = interaction.total();
        long commentCount = interaction.commentCount();

        // 收集线索量 = online_user 去重数 + live_comment 数（来自 Redis Set，本身已去重）。
        // 两个 channel 是不同维度的线索，独立计数，不按 uniqueId 做并集：
        //   · online_user 在 Redis 里是 List —— loadOnlineUserClues 已按 uniqueId 去重入
        //     UserCounterMap（keyed），其 size 即去重后的线索用户数
        //   · live_comment 在 Redis 里是 Set —— loadLiveCommentClues 返回的 List 元素已唯一，
        //     其 size 即线索数
        Long clueCount = null;
        try {
            CluePersistenceService.UserCounterMap onlineUsers =
                    cluePersistenceService.loadOnlineUserClues(projectId);
            List<CluePersistenceService.LiveCommentEntry> liveComments =
                    cluePersistenceService.loadLiveCommentClues(projectId);
            clueCount = (long) onlineUsers.size() + liveComments.size();
        } catch (Exception e) {
            log.warn("读线索（读穿透）异常, projectId={}", projectId, e);
        }

        // 话题数量池 = 该项目下事件对应的 topic 数（distinct topicId）
        List<DispatchEvent> events = dispatchEventRepository.getService().list(
                new LambdaQueryWrapper<DispatchEvent>()
                        .eq(DispatchEvent::getProjectId, projectId));
        long topicCount = 0;
        if (CollUtil.isNotEmpty(events)) {
            List<Long> eventIds = events.stream().map(DispatchEvent::getId).collect(Collectors.toList());
            topicCount = dispatchTopicRepository.getService().count(
                    new LambdaQueryWrapper<DispatchTopic>()
                            .in(DispatchTopic::getEventId, eventIds));
        }

        // 进场模式 = social_dispatch_water_level_config 当前项目的 entry_mode（主表一项目一行，语义干净）
        String entryModeText = "—";
        try {
            DispatchWaterLevelConfig latestConfig = dispatchWaterLevelConfigRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                            .eq(DispatchWaterLevelConfig::getProjectId, projectId)
                            .last("LIMIT 1"));
            if (latestConfig != null && latestConfig.getEntryMode() != null) {
                entryModeText = i18nEnum(latestConfig.getEntryMode());
            }
        } catch (Exception e) {
            log.warn("读水位配置异常, projectId={}", projectId, e);
        }

        // 账号地区分布 = 拿一个 device pool → phoneIp → social_mobile_network_association →
        //   network.networkLink → 走代理 curl ipinfo.io → country
        String regionText = resolveRegion(projectId);

        // 服务时间 = startTime ~ endTime（管理员配置的服务窗口）
        String serviceTime = "—";
        if (project.getStartTime() != null && project.getEndTime() != null) {
            serviceTime = project.getStartTime().format(DATE_FMT) + " ~ "
                    + project.getEndTime().format(DATE_FMT);
        }

        // 执行时长 = executedSeconds → "X小时Y分"
        String executedTime = formatSeconds(project.getExecutedSeconds());

        // 直播间用户名 = anchorName 优先，fallback anchorId
        String anchor = StrUtil.isNotBlank(project.getAnchorName())
                ? project.getAnchorName()
                : (project.getAnchorId() != null ? String.valueOf(project.getAnchorId()) : "—");

        // 核心业务场景 i18n
        String businessText = project.getBusiness() != null
                ? i18nEnum(project.getBusiness())
                : "—";

        // KV 行
        List<List<String>> kvRows = new ArrayList<>();
        kvRows.add(row("项目名称", StrUtil.nullToEmpty(project.getProjectName())));
        kvRows.add(row("核心业务场景", businessText));
        kvRows.add(row("目标平台", StrUtil.nullToEmpty(project.getAppName())));
        kvRows.add(row("目标链接", StrUtil.nullToEmpty(project.getTargetUrl())));
        kvRows.add(row("直播间用户名", anchor));
        kvRows.add(row("服务时间", serviceTime));
        kvRows.add(row("执行时长", executedTime));
        kvRows.add(row("投入设备/账号数", String.valueOf(deviceCount)));
        kvRows.add(row("账号地区分布", regionText));
        kvRows.add(row("进场模式", entryModeText));
        kvRows.add(row("总计完成互动", String.valueOf(interactionCount)));
        kvRows.add(row("话题数量池", String.valueOf(topicCount)));
        kvRows.add(row("互动评论/条", String.valueOf(commentCount)));
        kvRows.add(row("收集线索量/条", String.valueOf(clueCount != null ? clueCount : 0)));

        WriteSheet sheet = EasyExcel.writerSheet(0, "项目总览").head(
                new ArrayList<List<String>>() {{
                    add(Arrays.asList("项目"));
                    add(Arrays.asList("数据"));
                }}).build();
        writer.write(kvRows, sheet);
    }

    private static List<String> row(String key, String value) {
        return Arrays.asList(key, value);
    }

    private static String formatSeconds(Long seconds) {
        if (seconds == null || seconds <= 0) {
            return "0分";
        }
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        if (h > 0) {
            return h + "小时" + m + "分";
        }
        return m + "分";
    }

    private String i18nEnum(Enum<?> e) {
        if (e == null) return "—";
        try {
            // 约定：BaseEnum.getContent() 返回 i18n message key（见 EntryModeEnum:39）
            String key = ((cn.callfans.commons.config.BaseEnum<?>) e).getContent();
            return messageSource.getMessage(key, null, LocaleContextHolder.getLocale());
        } catch (Exception ex) {
            // 兜底：直接 toString
            return e.name();
        }
    }

    /**
     * 账号地区分布：拿一条 device pool → 查 mobile_network_association → 查 mobile_network.networkLink →
     * 解析 proxy 走代理 curl ipinfo.io → country 字段。
     * <p>
     * 失败兜底：填 "未知地区"，不阻断导出。
     */
    private String resolveRegion(Long projectId) {
        try {
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, projectId)
                            .isNotNull(DispatchDevicePool::getDeviceIp)
                            .ne(DispatchDevicePool::getDeviceIp, ""));
            if (CollUtil.isEmpty(pools)) {
                return "—";
            }
            Set<String> areas = new HashSet<>();
            for (DispatchDevicePool pool : pools) {
                // mobile_network_association 按 phoneIp → networkId
                String phoneIp = pool.getDeviceIp();
                MobileNetworkAssociation ass = mobileNetworkAssRepository.getService().getOne(
                        new LambdaQueryWrapper<MobileNetworkAssociation>()
                                .eq(MobileNetworkAssociation::getPhoneIp, phoneIp)
                                .last("LIMIT 1"));
                if (ass == null || ass.getNetworkId() == null) {
                    continue;
                }
                MobileNetwork network = mobileNetworkRepository.getService().getById(ass.getNetworkId());
                if (network == null || StrUtil.isBlank(network.getNetworkLink())) {
                    continue;
                }
                areas.add(network.getArea());
            }
            if (CollUtil.isEmpty(areas)) {
                return "-";
            }
            return String.join(",", areas);

        } catch (Exception e) {
            log.warn("解析账号地区失败, projectId={}", projectId, e);
            return "未知地区";
        }
    }

    // mobile_network_association / mobile_network repos 注入（用于账号地区分布解析）
    @Resource
    private cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository mobileNetworkAssRepository;

    @Resource
    private cn.callfans.social.api.config.api.repository.MobileNetworkRepository mobileNetworkRepository;

    /**
     * 通过代理 curl ipinfo.io 获取 country 字段。失败兜底返回 "未知地区"。
     * <p>
     * 注：本方法使用 JDK HttpClient + 简易 SOCKS/HTTP proxy 解析（仅示例）；
     * 如项目已有 forest-client / RpaClient 走代理可替换。
     */
    private String lookupIpInfoCountry(String networkLink) {
        // 解析 networkLink 格式：proxy://user:pass@host:port  或  host:port:user:pass
        // 这里走最简实现：用 java.net.URI + URL，HTTP 代理不支持 https target → 兜底简单直连仅返回"未知地区"
        // 避免引入额外依赖，复杂场景交由后续 PR 加 forest-client 集成
        return "未知地区（解析待完善）";
    }

    // ============================================================
    // sheet 2: 矩阵在线时长（按账号入场/退场 + 在线时长）
    // ============================================================

    private void fillMatrixOnlineSheet(ExcelWriter writer, Long projectId) {
        // 1) 项目下所有 dispatch_job_task（含 SUCCESS 入场/离场）
        List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.SUCCESS));

        // 2) 按 deviceId 分组（设备 = 账号维度）
        Map<Long, List<DispatchJobTask>> tasksByDevice = tasks.stream()
                .filter(t -> t.getDeviceId() != null)
                .collect(Collectors.groupingBy(DispatchJobTask::getDeviceId));

        if (tasksByDevice.isEmpty()) {
            writeEmptyWithHeader(writer, "矩阵在线时长", BriefingMatrixOnlineVO.class);
            return;
        }

        // 3) 收集 deviceIds → 查 social_account（取 appAccount / nickName）
        Set<Long> deviceIds = tasksByDevice.keySet();
        List<Account> accounts = accountRepository.getService().list(
                new LambdaQueryWrapper<Account>().in(Account::getDeviceId, deviceIds));
        Map<String, Account> accountByDeviceId = accounts.stream()
                .filter(a -> StrUtil.isNotBlank(a.getDeviceId()))
                .collect(Collectors.toMap(Account::getDeviceId, a -> a, (a, b) -> a));

        // 4) 收集 accountIds → 查 social_account_tag_org（按 accountId 拼 tagName）
        Set<Long> accountIds = accounts.stream().map(Account::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> tagByAccountId = new HashMap<>();
        if (CollUtil.isNotEmpty(accountIds)) {
            List<AccountTagOrg> tagOrgs = accountTagOrgRepository.getService().list(
                    new LambdaQueryWrapper<AccountTagOrg>().in(AccountTagOrg::getAccountId, accountIds));
            for (AccountTagOrg t : tagOrgs) {
                if (t.getAccountId() == null || StrUtil.isBlank(t.getTagName())) continue;
                tagByAccountId.merge(t.getAccountId(), t.getTagName(),
                        (oldVal, newVal) -> oldVal + "," + newVal);
            }
        }

        // 5) 行构建：每设备 = 1 行（入场时间 = 首条 taskName LIKE '%入场%' 的 finishTime；
        //                    退场时间 = 末条 taskName LIKE '%离场%' 的 finishTime）
        List<BriefingMatrixOnlineVO> rows = new ArrayList<>();
        int idx = 1;
        for (Map.Entry<Long, List<DispatchJobTask>> e : tasksByDevice.entrySet()) {
            Long deviceId = e.getKey();
            List<DispatchJobTask> deviceTasks = e.getValue();
            // 入场：首条 SUCCESS taskName LIKE '%入场%'（按 finishTime 升序取第一条）
            LocalDateTime entryTime = deviceTasks.stream()
                    .filter(t -> t.getTaskName() != null && t.getTaskName().contains("入场"))
                    .filter(t -> t.getFinishTime() != null)
                    .map(DispatchJobTask::getFinishTime)
                    .min(LocalDateTime::compareTo)
                    .orElse(null);
            // 退场：末条 SUCCESS taskName LIKE '%离场%'（按 finishTime 降序取第一条）
            LocalDateTime exitTime = deviceTasks.stream()
                    .filter(t -> t.getTaskName() != null && t.getTaskName().contains("离场"))
                    .filter(t -> t.getFinishTime() != null)
                    .map(DispatchJobTask::getFinishTime)
                    .max(LocalDateTime::compareTo)
                    .orElse(null);

            // 跳过完全没有入场/离场标记的设备（避免无关行）
            if (entryTime == null && exitTime == null) {
                continue;
            }

            Account account = accountByDeviceId.get(String.valueOf(deviceId));
            String accountName = account != null
                    ? (StrUtil.isNotBlank(account.getAppAccount())
                    ? account.getAppAccount() : account.getNickName())
                    : "device-" + deviceId;
            String personTag = account != null && account.getId() != null
                    ? tagByAccountId.getOrDefault(account.getId(), "—") : "—";
            String onlineMinutes = "—";
            if (entryTime != null && exitTime != null) {
                long minutes = Duration.between(entryTime, exitTime).toMinutes();
                onlineMinutes = String.format("%.1f", minutes / 1.0);
            }

            BriefingMatrixOnlineVO vo = new BriefingMatrixOnlineVO();
            vo.setIndex(idx++);
            vo.setAccountName(accountName);
            vo.setPersonTag(personTag);
            vo.setEntryTime(entryTime != null ? entryTime.format(DATE_TIME_FMT) : "—");
            vo.setExitTime(exitTime != null ? exitTime.format(DATE_TIME_FMT) : "—");
            vo.setOnlineMinutes(onlineMinutes);
            rows.add(vo);
        }

        WriteSheet sheet = EasyExcel.writerSheet(1, "矩阵在线时长")
                .head(BriefingMatrixOnlineVO.class).build();
        writer.write(rows, sheet);
    }

    // ============================================================
    // sheet 3: 矩阵评论明细（social_dispatch_comment_record）
    // ============================================================

    private void fillMatrixCommentSheet(ExcelWriter writer, Long projectId) {
        List<DispatchCommentRecord> records = dispatchCommentRecordRepository.getService().list(
                new LambdaQueryWrapper<DispatchCommentRecord>()
                        .eq(DispatchCommentRecord::getProjectId, projectId)
                        .orderByAsc(DispatchCommentRecord::getTriggerTime));
        if (CollUtil.isEmpty(records)) {
            writeEmptyWithHeader(writer, "矩阵评论明细", BriefingMatrixCommentVO.class);
            return;
        }
        List<BriefingMatrixCommentVO> rows = new ArrayList<>();
        int idx = 1;
        for (DispatchCommentRecord r : records) {
            BriefingMatrixCommentVO vo = new BriefingMatrixCommentVO();
            vo.setIndex(idx++);
            vo.setTriggerTime(r.getTriggerTime() != null
                    ? r.getTriggerTime().format(DATE_TIME_FMT) : "—");
            vo.setDeviceIp(StrUtil.nullToEmpty(r.getDeviceIp()));
            vo.setAccountName(StrUtil.nullToEmpty(r.getAccountName()));
            vo.setCommentContent(StrUtil.nullToEmpty(r.getCommentContent()));
            vo.setTopicName(StrUtil.nullToEmpty(r.getTopicName()));
            rows.add(vo);
        }
        WriteSheet sheet = EasyExcel.writerSheet(2, "矩阵评论明细")
                .head(BriefingMatrixCommentVO.class).build();
        writer.write(rows, sheet);
    }

    // ============================================================
    // sheet 4: 线索-直播观众（Redis List CLUE_CONVERT_ONLINE_USER:{projectId} 按 unique_id 聚合）
    // ============================================================

    private void fillClueOnlineUserSheet(ExcelWriter writer, Long projectId) {
        CluePersistenceService.UserCounterMap aggregate =
                cluePersistenceService.loadOnlineUserClues(projectId);
        if (aggregate.isEmpty()) {
            writeEmptyWithHeader(writer, "线索-直播观众", BriefingClueOnlineUserVO.class);
            return;
        }
        List<BriefingClueOnlineUserVO> rows = new ArrayList<>();
        int idx = 1;
        // 按查询次数降序展示
        List<CluePersistenceService.UserCounter> sorted = aggregate.values().stream()
                .sorted(Comparator.comparingLong((CluePersistenceService.UserCounter u) -> u.count).reversed())
                .collect(Collectors.toList());
        for (CluePersistenceService.UserCounter u : sorted) {
            BriefingClueOnlineUserVO vo = new BriefingClueOnlineUserVO();
            vo.setIndex(idx++);
            vo.setUserName(StrUtil.nullToEmpty(u.displayName));
            vo.setUniqueId(StrUtil.nullToEmpty(u.uniqueId));
            vo.setQueryCount(u.count);
            rows.add(vo);
        }
        WriteSheet sheet = EasyExcel.writerSheet(3, "线索-直播观众")
                .head(BriefingClueOnlineUserVO.class).build();
        writer.write(rows, sheet);
    }

    // ============================================================
    // sheet 5: 线索-互动观众（Redis Set CLUE_CONVERT_LIVE_COMMENT:{projectId}）
    // ============================================================

    /**
     * 互动观众线索按评论时间降序排列的 Comparator；null 时间戳排到末尾。
     * <p>
     * 防御说明：{@link CluePersistenceService#parseLiveCommentSet} 在 Redis 元素
     * {@code timestamp} 缺失/为 0 时会把 entry.timestamp 设为 null；若用
     * {@code Comparator.comparing(...).reversed()} 会在 {@code List<>.sort()} 内部
     * 抛 NullPointerException（无 message），被外层 catch 包装成
     * "导出项目简报失败: null" 这种模糊报错。{@code nullsLast} 把 null 兜底到底部，
     * 排序本身就安全。
     * <p>
     * 抽成 static 是为了让单测能直接断言 null 元素不抛 NPE。
     */
    static final Comparator<CluePersistenceService.LiveCommentEntry> LIVE_COMMENT_DESC_BY_TIME =
            Comparator.comparing(
                    CluePersistenceService.LiveCommentEntry::getTimestamp,
                    Comparator.nullsLast(Comparator.reverseOrder()));

    private void fillClueLiveCommentSheet(ExcelWriter writer, Long projectId) {
        List<CluePersistenceService.LiveCommentEntry> entries =
                cluePersistenceService.loadLiveCommentClues(projectId);
        if (entries.isEmpty()) {
            writeEmptyWithHeader(writer, "线索-互动观众", BriefingClueLiveCommentVO.class);
            return;
        }
        // 按评论时间降序；null 时间戳的元素排到末尾（见 LIVE_COMMENT_DESC_BY_TIME 注释）
        entries.sort(LIVE_COMMENT_DESC_BY_TIME);
        List<BriefingClueLiveCommentVO> rows = new ArrayList<>();
        int idx = 1;
        for (CluePersistenceService.LiveCommentEntry e : entries) {
            BriefingClueLiveCommentVO vo = new BriefingClueLiveCommentVO();
            vo.setIndex(idx++);
            vo.setUserName(StrUtil.nullToEmpty(e.displayName));
            vo.setUniqueId(StrUtil.nullToEmpty(e.uniqueId));
            vo.setComment(StrUtil.nullToEmpty(e.comment));
            rows.add(vo);
        }
        WriteSheet sheet = EasyExcel.writerSheet(4, "线索-互动观众")
                .head(BriefingClueLiveCommentVO.class).build();
        writer.write(rows, sheet);
    }

    // ============================================================
    // 公共辅助
    // ============================================================

    /**
     * 写一个只有表头的 sheet（数据为空时使用），避免空表头误以为接口失败。
     */
    private void writeEmptyWithHeader(ExcelWriter writer, String sheetName, Class<?> headClass) {
        WriteSheet sheet = EasyExcel.writerSheet(sheetName).head(headClass).build();
        writer.write(Collections.emptyList(), sheet);
    }
}