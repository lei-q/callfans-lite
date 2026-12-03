package cn.callfans.social.api.config.server.utils;

import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.gy.oss.OssUtil;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * 任务动态数据读取与解析组件。
 * <p>
 * 供两个入口复用：
 * <ul>
 *   <li>数据汇总「直接导出」：{@link #writeCsv} 读取 task_documents 保持原有 CSV 流式输出行为不变</li>
 *   <li>数据汇总「导出到飞书文档」：{@link #parse} 读取 {@code task_json_contents} 解析为动态表头 + 数据行</li>
 * </ul>
 */
@Component
@Slf4j
public class TaskDocumentCsvReader {

    /**
     * taskDocuments 专用 OSS bucket，与 SystemTaskLogRepositoryImpl#updateTaskScreenshotDocs 上传时一致
     */
    @Value("${rpa.task.document.bucket:task-documents-bucket}")
    private String documentBucketName;

    private final OssUtil ossUtil;

    public TaskDocumentCsvReader(OssUtil ossUtil) {
        this.ossUtil = ossUtil;
    }

    /**
     * 汇总多个任务日志中的 taskDocuments，按原有逻辑写入 CSV：
     * 首份文档表头作为输出表头，其余文档跳过表头追加数据行。
     *
     * @param writer CSV 输出流（BOM 由调用方写入）
     * @param logs   任务日志列表
     */
    public void writeCsv(BufferedWriter writer, List<SystemTaskLog> logs) {
        boolean headerWritten = false;
        for (SystemTaskLog taskLog : logs) {
            List<UploadDevicePicBO.UploadTaskDocument> docs = readTaskDocuments(taskLog);
            if (CollUtil.isEmpty(docs)) {
                continue;
            }
            for (UploadDevicePicBO.UploadTaskDocument doc : docs) {
                boolean isFirstDoc = !headerWritten;
                appendCsvFromOss(writer, doc, taskLog.getId(), isFirstDoc);
                headerWritten = true;
            }
        }
    }

    /**
     * 解析多个任务日志中的 {@code task_json_contents} 为结构化数据。
     * <p>
     * 内容为 JSON 字符串：{@code {"fields":[{name,order}],"records":[{...}]}}。
     * 多条任务日志可能使用不同的动态表头配置：这里按字段名合并，冲突时取更小的 order，
     * 最终按 order 升序（同序按首次出现顺序）输出，保证所有字段完整且顺序稳定。
     *
     * @param logs 任务日志列表
     * @return 解析结果
     */
    public CsvParseResult parse(List<SystemTaskLog> logs) {
        // 字段名 -> 合并后的字段（保留首次出现顺序，用于同 order 的稳定排序）
        Map<String, DynamicField> mergedFields = new LinkedHashMap<>();
        List<ParsedRow> rows = new ArrayList<>();
        int failedFiles = 0;
        if (CollUtil.isEmpty(logs)) {
            return new CsvParseResult(new ArrayList<>(), rows, 0);
        }
        int seq = 0;
        for (SystemTaskLog taskLog : logs) {
            String jsonContent = taskLog.getTaskJsonContents();
            if (StrUtil.isBlank(jsonContent)) {
                continue;
            }
            ParsedDocument parsed;
            try {
                parsed = parseJsonContent(jsonContent);
            } catch (Exception e) {
                failedFiles++;
                log.warn("解析 taskJsonContents 失败,已跳过: taskLogId={}", taskLog.getId(), e);
                continue;
            }
            if (parsed == null) {
                failedFiles++;
                continue;
            }
            for (DynamicField field : parsed.fields) {
                String fieldKey = StrUtil.blankToDefault(field.getKey(), field.getName());
                DynamicField existing = mergedFields.get(fieldKey);
                if (existing == null) {
                    mergedFields.put(fieldKey,
                            new DynamicField(field.getName(), fieldKey, field.getOrder(), seq++));
                } else if (field.getOrder() < existing.getOrder()) {
                    // 同一字段不同配置：以更小的 order 为准
                    existing.setOrder(field.getOrder());
                }
            }
            for (Map<String, String> record : parsed.records) {
                rows.add(new ParsedRow(taskLog, record));
            }
        }
        List<DynamicField> fields = new ArrayList<>(mergedFields.values());
        fields.sort(Comparator.comparingInt(DynamicField::getOrder)
                .thenComparingInt(DynamicField::getSeq));
        return new CsvParseResult(fields, rows, failedFiles);
    }

    /**
     * 从 SystemTaskLog.taskDocuments 安全读取 List&lt;UploadTaskDocument&gt;。
     * <p>
     * MyBatis-Plus 的 JacksonTypeHandler 反序列化泛型时元素可能退化为 Map，这里做兼容转换。
     */
    public List<UploadDevicePicBO.UploadTaskDocument> readTaskDocuments(SystemTaskLog taskLog) {
        Object raw = taskLog.getTaskDocuments();
        if (!(raw instanceof List)) {
            return Collections.emptyList();
        }
        List<UploadDevicePicBO.UploadTaskDocument> result = new ArrayList<>();
        for (Object item : (List<?>) raw) {
            if (item instanceof UploadDevicePicBO.UploadTaskDocument) {
                result.add((UploadDevicePicBO.UploadTaskDocument) item);
            } else if (item instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) item;
                result.add(BeanUtil.toBean(map, UploadDevicePicBO.UploadTaskDocument.class));
            }
        }
        return result;
    }

    /**
     * 构造 OSS key 候选列表（去重 + 去空），按命中优先级排序：
     * fileName → fileOriginalName → file（剥掉 social/oss/view/ 前缀）。
     */
    public List<String> buildOssKeyCandidates(UploadDevicePicBO.UploadTaskDocument doc) {
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        if (StrUtil.isNotBlank(doc.getFileName())) {
            candidates.add(doc.getFileName());
        }
        if (StrUtil.isNotBlank(doc.getFileOriginalName())) {
            candidates.add(doc.getFileOriginalName());
        }
        if (StrUtil.isNotBlank(doc.getFile())) {
            // 有的环境直接把完整 file 路径作为 OSS key，这里一并尝试
            candidates.add(doc.getFile());
            String viewPath = "social/oss/view/";
            if (doc.getFile().startsWith(viewPath)) {
                candidates.add(doc.getFile().substring(viewPath.length()));
            }
        }
        return new ArrayList<>(candidates);
    }

    /**
     * 解析 task_json_contents 动态表头 JSON：{@code {"fields":[{name,order}],"records":[{...}]}}
     *
     * @param text JSON 内容
     * @return 解析结果；内容为空或非法 JSON 时返回 null
     */
    private ParsedDocument parseJsonContent(String text) {
        if (StrUtil.isBlank(text)) {
            return null;
        }
        JSONObject json;
        try {
            json = JSONUtil.parseObj(text);
        } catch (Exception e) {
            log.warn("taskJsonContents 不是合法 JSON,已跳过: {}", e.getMessage());
            return null;
        }
        ParsedDocument result = new ParsedDocument();
        JSONArray fields = json.getJSONArray("fields");
        if (fields != null) {
            for (int i = 0; i < fields.size(); i++) {
                Object item = fields.get(i);
                String name;
                String valueKey;
                int order = i;
                if (item instanceof JSONObject) {
                    JSONObject field = (JSONObject) item;
                    // 表头优先用 label；取值键优先用 key（records 的键）
                    name = firstNonBlank(field.getStr("label"), field.getStr("name"),
                            field.getStr("field"), field.getStr("key"));
                    valueKey = firstNonBlank(field.getStr("key"), field.getStr("name"),
                            field.getStr("field"), field.getStr("label"));
                    Integer orderValue = field.getInt("order");
                    if (orderValue != null) {
                        order = orderValue;
                    }
                } else {
                    name = item == null ? null : String.valueOf(item);
                    valueKey = name;
                }
                if (StrUtil.isBlank(name)) {
                    name = "列" + (i + 1);
                }
                if (StrUtil.isBlank(valueKey)) {
                    valueKey = name;
                }
                result.fields.add(new DynamicField(name.trim(), valueKey.trim(), order, i));
            }
        }
        JSONArray records = json.getJSONArray("records");
        if (records != null) {
            for (int i = 0; i < records.size(); i++) {
                JSONObject record = records.getJSONObject(i);
                if (record == null) {
                    continue;
                }
                Map<String, String> values = new LinkedHashMap<>();
                for (String key : record.keySet()) {
                    values.put(key, toCellText(record.get(key)));
                }
                result.records.add(values);
            }
        }
        // JSON 没给 fields 时，用首条记录的键兜底
        if (result.fields.isEmpty() && !result.records.isEmpty()) {
            int index = 0;
            for (String key : result.records.get(0).keySet()) {
                result.fields.add(new DynamicField(key, key, index, index));
                index++;
            }
        }
        // 记录里出现但 fields 未声明的键：追加到末尾，保证数据不丢
        Set<String> declared = new LinkedHashSet<>();
        for (DynamicField field : result.fields) {
            declared.add(field.getName());
        }
        Set<String> extras = new LinkedHashSet<>();
        for (Map<String, String> record : result.records) {
            for (String key : record.keySet()) {
                if (!declared.contains(key)) {
                    extras.add(key);
                }
            }
        }
        int extraOrder = result.fields.size();
        int extraSeq = extraOrder;
        for (String extra : extras) {
            result.fields.add(new DynamicField(extra, extra, extraOrder++, extraSeq++));
        }
        return result;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (StrUtil.isNotBlank(value)) {
                return value;
            }
        }
        return null;
    }

    private String toCellText(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof CharSequence || value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        return JSONUtil.toJsonStr(value);
    }

    /**
     * 原逻辑：从 OSS 读取单个 taskDocument 并追加到 writer（首个文档写表头，其余跳过表头）
     */
    private void appendCsvFromOss(BufferedWriter writer,
                                  UploadDevicePicBO.UploadTaskDocument doc,
                                  String taskLogId,
                                  boolean firstDoc) {
        try {
            InputStream is = null;
            String usedKey = null;
            for (String candidate : buildOssKeyCandidates(doc)) {
                try {
                    is = ossUtil.getObject(documentBucketName, candidate);
                    if (is != null) {
                        usedKey = candidate;
                        break;
                    }
                } catch (Exception e) {
                    log.debug("OSS key {} 拉取失败: {}", candidate, e.getMessage());
                }
            }
            if (is == null) {
                log.error("taskDocuments OSS 对象不存在,已跳过: taskLogId={}, bucket={}, fileName={}, fileOriginalName={}, file={}",
                        taskLogId, documentBucketName, doc.getFileName(), doc.getFileOriginalName(), doc.getFile());
                return;
            }
            log.debug("taskDocument OSS 命中: taskLogId={}, key={}", taskLogId, usedKey);
            BufferedInputStream peekable = new BufferedInputStream(is, 8192);
            try {
                peekable.mark(8);
                byte[] head = new byte[8];
                int headRead = 0;
                while (headRead < 8) {
                    int n = peekable.read(head, headRead, 8 - headRead);
                    if (n < 0) {
                        break;
                    }
                    headRead += n;
                }
                peekable.reset();

                if (isOle2OrZip(head, headRead)) {
                    appendExcelAsCsv(writer, peekable, taskLogId, usedKey, firstDoc);
                } else {
                    try (BufferedReader reader = openCsvReader(peekable)) {
                        String line;
                        boolean firstLine = true;
                        while ((line = reader.readLine()) != null) {
                            if (firstLine) {
                                firstLine = false;
                                if (firstDoc && !line.isEmpty() && line.charAt(0) == '\uFEFF') {
                                    line = line.substring(1);
                                }
                                if (!firstDoc) {
                                    continue;
                                }
                            }
                            writer.write(line);
                            writer.newLine();
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("下载 taskDocuments 失败,已跳过: taskLogId={}, fileOriginalName={}",
                        taskLogId, doc.getFileOriginalName(), e);
            } finally {
                try {
                    peekable.close();
                } catch (IOException ignored) {
                    // 关闭流失败无需处理
                }
            }
        } catch (Exception e) {
            log.warn("下载 taskDocuments 失败,已跳过: taskLogId={}, fileOriginalName={}",
                    taskLogId, doc.getFileOriginalName(), e);
        }
    }

    /**
     * 判断是否为 OLE2(.xls) 或 ZIP/OOXML(.xlsx) 格式
     */
    private boolean isOle2OrZip(byte[] head, int read) {
        if (read >= 8
                && (head[0] & 0xFF) == 0xD0 && (head[1] & 0xFF) == 0xCF
                && (head[2] & 0xFF) == 0x11 && (head[3] & 0xFF) == 0xE0
                && (head[4] & 0xFF) == 0xA1 && (head[5] & 0xFF) == 0xB1
                && (head[6] & 0xFF) == 0x1A && (head[7] & 0xFF) == 0xE1) {
            return true;
        }
        return read >= 4
                && (head[0] & 0xFF) == 0x50 && (head[1] & 0xFF) == 0x4B
                && ((head[2] & 0xFF) == 0x03 || (head[2] & 0xFF) == 0x05 || (head[2] & 0xFF) == 0x07)
                && ((head[3] & 0xFF) == 0x04 || (head[3] & 0xFF) == 0x06 || (head[3] & 0xFF) == 0x08);
    }

    /**
     * 用 POI 解析 Excel 并以 CSV 形式追加到 writer（保持原导出行为）
     */
    private void appendExcelAsCsv(BufferedWriter writer,
                                  InputStream is,
                                  String taskLogId,
                                  String key,
                                  boolean firstDoc) {
        try (Workbook wb = WorkbookFactory.create(is)) {
            int sheetCount = wb.getNumberOfSheets();
            for (int s = 0; s < sheetCount; s++) {
                Sheet sheet = wb.getSheetAt(s);
                if (sheet == null) {
                    continue;
                }
                boolean firstRow = true;
                for (Row row : sheet) {
                    if (firstRow) {
                        firstRow = false;
                        if (!firstDoc) {
                            continue;
                        }
                    }
                    StringJoiner joiner = new StringJoiner(",");
                    short lastCellNum = row.getLastCellNum();
                    for (int c = 0; c < lastCellNum; c++) {
                        Cell cell = row.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                        joiner.add(csvEscape(getCellAsString(cell)));
                    }
                    writer.write(joiner.toString());
                    writer.newLine();
                }
            }
        } catch (Exception e) {
            log.warn("POI 解析 Excel 失败,已跳过: taskLogId={}, key={}", taskLogId, key, e);
        }
    }

    /**
     * 将 POI Cell 转为字符串（去公式，整数数值不带小数点）
     */
    private String getCellAsString(Cell cell) {
        if (cell == null) {
            return "";
        }
        CellType type = cell.getCellType();
        if (type == CellType.FORMULA) {
            try {
                type = cell.getCachedFormulaResultType();
            } catch (Exception e) {
                return "";
            }
        }
        return switch (type) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> {
                double v = cell.getNumericCellValue();
                if (Double.isFinite(v) && v == Math.floor(v) && Math.abs(v) < 1e15) {
                    yield String.valueOf((long) v);
                }
                yield String.valueOf(v);
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            default -> "";
        };
    }

    /**
     * RFC 4180 风格的 CSV 字段转义
     */
    private String csvEscape(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    /**
     * 智能识别 OSS CSV 流字符集并返回 Reader（识别 UTF-8 BOM）
     */
    private BufferedReader openCsvReader(InputStream is) {
        PushbackInputStream pb = new PushbackInputStream(is, 3);
        try {
            byte[] head = new byte[3];
            int n = pb.read(head);
            if (n >= 3 && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB && (head[2] & 0xFF) == 0xBF) {
                return new BufferedReader(new InputStreamReader(pb, StandardCharsets.UTF_8));
            }
            if (n > 0) {
                pb.unread(head, 0, n);
            }
        } catch (IOException e) {
            return new BufferedReader(new InputStreamReader(pb, StandardCharsets.UTF_8));
        }
        return new BufferedReader(new InputStreamReader(pb, StandardCharsets.UTF_8));
    }

    /**
     * 解析结果：合并后的动态字段 + 数据行 + 失败数
     */
    @Data
    @AllArgsConstructor
    public static class CsvParseResult {
        private List<DynamicField> fields;
        private List<ParsedRow> rows;
        private int failedFiles;
    }

    /**
     * 动态表头字段：name 为展示表头，key 为记录取值键，order 决定最终顺序，seq 用于同 order 时保持首次出现顺序
     */
    @Data
    @AllArgsConstructor
    public static class DynamicField {
        private String name;
        private String key;
        private int order;
        private int seq;
    }

    /**
     * 单行数据：来源任务日志 + 字段名到值的映射
     */
    @Data
    @AllArgsConstructor
    public static class ParsedRow {
        private SystemTaskLog taskLog;
        private Map<String, String> values;
    }

    /**
     * 单份文档（或 Excel 单个 sheet）解析结果：字段定义 + 记录
     */
    private static class ParsedDocument {
        private final List<DynamicField> fields = new ArrayList<>();
        private final List<Map<String, String>> records = new ArrayList<>();
    }
}