package cn.callfans.admin.social.controller.admin.upload;

import cn.callfans.admin.social.controller.admin.upload.upload.req.DownLoadReq;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.event.AnalysisEventListener;
import com.gy.oss.OssUtil;
import com.gy.oss.config.OssConfig;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.poi.ss.usermodel.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpRange;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 普通文件上传 前端控制器
 */
@Slf4j
@RestController
@RequestMapping("/social/oss")
public class UploadFile {

    @Resource
    private OssUtil ossUtil;
    @Resource
    private OssConfig ossConfig;
    @Resource
    private VideoCoverService videoCoverService;

    @Value("${guyuan.view_url:https://10.0.3.223:8045/social/oss/view/}")
    private String view_url;
    /**
     * 任务截图、视频等附件所在的桶
     */
    @Value("${rpa.task.bucket:task-screenshot-bucket}")
    private String screenshotBucketName;
    /**
     * RPA 任务过程文档（RPA_DOC_*）所在的桶
     */
    @Value("${rpa.task.document.bucket:task-documents-bucket}")
    private String documentBucketName;
    private static final String BUCKET_NAME = "social/oss/view/";
    
    @Resource
    private MessageSource messageSource;

    /**
     * 普通上传图片或视频
     *
     * @param file 图片或者视频
     */
    @PostMapping("/upload")
    public AjaxResult<Map<String, String>> upload(@RequestParam MultipartFile file) throws Exception {

        if (file.isEmpty()) {
            String message = messageSource.getMessage("please.select.file.to.upload",
                    null, "请选择一个文件进行上传", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 生成唯一文件名
        String originalFilename = file.getOriginalFilename();
        String extension = FilenameUtils.getExtension(originalFilename);
        String uniqueName = System.currentTimeMillis() + RandomUtil.randomString(5) + "." + extension;

        // 上传文件并获取URL
        ossUtil.uploadFile(ossConfig.getBucketName(), uniqueName, file.getInputStream());

        Map<String, String> result = new HashMap<>(2);
        result.put("fileUrl", BUCKET_NAME + uniqueName);
        result.put("fileName", originalFilename);

        // 返回文件地址和源文件名称
        return AjaxResult.success(result);
    }

    /**
     * 预览图片
     *
     * @param imgName 图片或者视频
     */
    /** 缺失图片的占位图：中性灰底的圆角方块加一个简单的图片图标。 */
    private static final String PLACEHOLDER_SVG = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 64 64'>"
            + "<rect width='64' height='64' rx='14' fill='#e8ebf2'/><rect x='17' y='19' width='30' height='26' rx='4' fill='none' stroke='#a3aabd' stroke-width='3'/>"
            + "<circle cx='26' cy='28' r='3' fill='#a3aabd'/><path d='M19 42l9-9 6 6 5-5 6 8' fill='none' stroke='#a3aabd' stroke-width='3' stroke-linejoin='round'/></svg>";

    @GetMapping({"/view/{imgName}"})
    public void view(@PathVariable String imgName, HttpServletRequest request, HttpServletResponse response) throws Exception {
        StoredObject object;
        try {
            object = findObject(imgName);
        } catch (Exception e) {
            writePreviewError(imgName, response, e);
            return;
        }
        if (object == null) {
            if (imgName.matches("(?i).+\\.(png|jpe?g|gif|webp|svg)$")) {
                // 文件不存在（例如导入的应用图标没有随数据带过来）：图片类请求返回占位图，而不是 JSON 错误导致页面里出现一排破图
                byte[] svg = PLACEHOLDER_SVG.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                response.setContentType("image/svg+xml");
                response.setHeader("Cache-Control", "no-store");
                response.getOutputStream().write(svg);
                return;
            }
            writePreviewError(imgName, response, null);
            return;
        }
        if ("cover".equals(request.getParameter("preview"))) {
            writeVideoCover(imgName, object, response);
            return;
        }
        long total = object.size();
        long start = 0;
        long end = total - 1;
        boolean partial = false;

        String range = request.getHeader("Range");
        if (range != null && range.startsWith("bytes=")) {
            try {
                List<HttpRange> ranges = HttpRange.parseRanges(range);
                if (ranges.size() == 1) {
                    start = ranges.get(0).getRangeStart(total);
                    end = ranges.get(0).getRangeEnd(total);
                    if (start < 0 || start > end || start >= total) {
                        throw new IllegalArgumentException("Range exceeds object size");
                    }
                    partial = true;
                }
            } catch (IllegalArgumentException e) {
                response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
                response.setHeader("Content-Range", "bytes */" + total);
                return;
            }
        }

        InputStream stream;
        try {
            stream = partial ? ossUtil.getObject(object.bucket(), imgName, start, end - start + 1)
                    : ossUtil.getObject(object.bucket(), imgName);
        } catch (Exception e) {
            writePreviewError(imgName, response, e);
            return;
        }
        try (InputStream fileInputStream = stream) {
            response.setContentType(resolveContentType(imgName));
            response.setCharacterEncoding("UTF-8");
            // 预览：内联展示，不触发浏览器下载
            response.setHeader("Content-Disposition", "inline");
            response.setHeader("Accept-Ranges", "bytes");
            response.setContentLengthLong(partial ? end - start + 1 : total);
            if (partial) {
                response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
                response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + total);
            }
            IOUtils.copy(fileInputStream, response.getOutputStream());
        }
    }

    private void writeVideoCover(String name, StoredObject object, HttpServletResponse response) throws IOException {
        String format = switch (FilenameUtils.getExtension(name).toLowerCase(Locale.ROOT)) {
            case "avi" -> "avi";
            case "wmv" -> "asf";
            default -> null;
        };
        if (format == null) {
            response.setStatus(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE);
            return;
        }
        byte[] cover;
        try {
            cover = videoCoverService.getCover(object.bucket(), name, object.etag(), format);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            writePreviewError(name, response, e);
            return;
        }
        response.setContentType(MediaType.IMAGE_JPEG_VALUE);
        response.setContentLength(cover.length);
        response.getOutputStream().write(cover);
    }

    private void writePreviewError(String objectName, HttpServletResponse response, Exception error) {
        response.setHeader("Cache-Control", "no-store");
        if (error == null) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        } else {
            log.warn("素材预览读取 OSS 失败，object={}", objectName, error);
            response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
        }
    }

    /**
     * 按「业务桶 → 截图桶 → 任务文档桶」的顺序查找对象。
     * 截图/视频存在 task-screenshot-bucket，任务过程文档存在 task-documents-bucket，
     * 预览与下载需要同时兼容，否则文档会因桶不一致报 NoSuchKey。
     */
    private StoredObject findObject(String objectName) throws Exception {
        // RPA_DOC_* 是任务过程文档，优先查文档桶，避免每次预览都先打两次空请求
        String[] buckets = objectName.startsWith("RPA_DOC_")
                ? new String[]{documentBucketName, ossConfig.getBucketName(), screenshotBucketName}
                : new String[]{ossConfig.getBucketName(), screenshotBucketName, documentBucketName};
        for (String bucket : new LinkedHashSet<>(Arrays.asList(buckets))) {
            if (StrUtil.isBlank(bucket)) continue;
            OssUtil.ObjectStat stat = ossUtil.statObject(bucket, objectName);
            if (stat != null) return new StoredObject(bucket, stat.size(), stat.etag());
        }
        return null;
    }

    private InputStream openObject(String objectName) throws Exception {
        StoredObject object = findObject(objectName);
        if (object == null) throw new BusinessException("文件不存在或已被清理: " + objectName);
        return ossUtil.getObject(object.bucket(), objectName);
    }

    private record StoredObject(String bucket, long size, String etag) {}

    private String resolveContentType(String fileName) {
        fileName = fileName.toLowerCase(Locale.ROOT);
        if (fileName.endsWith(".jpg") || fileName.endsWith(".jpeg")) {
            return MediaType.IMAGE_JPEG_VALUE;
        } else if (fileName.endsWith(".png")) {
            return MediaType.IMAGE_PNG_VALUE;
        } else if (fileName.endsWith(".gif")) {
            return MediaType.IMAGE_GIF_VALUE;
        } else if (fileName.endsWith(".webp")) {
            return "image/webp";
        } else if (fileName.endsWith(".avif")) {
            return "image/avif";
        } else if (fileName.endsWith(".bmp")) {
            return "image/bmp";
        } else if (fileName.endsWith(".mp4")) {
            return "video/mp4";
        } else if (fileName.endsWith(".webm")) {
            return "video/webm";
        } else if (fileName.endsWith(".mov")) {
            return "video/mov";
        } else if (fileName.endsWith(".avi")) {
            return "video/avi";
        } else if (fileName.endsWith(".wmv")) {
            return "video/wmv";
        } else if (fileName.endsWith(".flv")) {
            return "video/flv";
        } else if (fileName.endsWith(".mkv")) {
            return "video/mkv";
        } else if (fileName.endsWith(".md") || fileName.endsWith(".markdown")) {
            return "text/markdown;charset=UTF-8";
        } else if (fileName.endsWith(".txt") || fileName.endsWith(".log") || fileName.endsWith(".json")) {
            return "text/plain;charset=UTF-8";
        } else if (fileName.endsWith(".csv")) {
            return "text/csv;charset=UTF-8";
        }
        return MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }

    /**
     * 下载
     *
     * @param fileName 文件
     */
    @GetMapping("/download/{fileName}")
    public void download(@PathVariable String fileName, HttpServletResponse response) throws Exception {
        try (InputStream fileInputStream = openObject(fileName)) {
            response.setHeader("Content-Disposition",
                    ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString());
            response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
            response.setCharacterEncoding("UTF-8");
            IOUtils.copy(fileInputStream, response.getOutputStream());
        }
    }

    /**
     * 下载
     *
     * @param downLoadReq 文件
     */
    @GetMapping("/download")
    public void downloadMinio(DownLoadReq downLoadReq, HttpServletResponse response) throws Exception {

        String decode = URLDecoder.decode(downLoadReq.getFileName(), StandardCharsets.UTF_8);
        try (InputStream fileInputStream = openObject(decode)) {
            response.setHeader("Content-Disposition",
                    ContentDisposition.attachment().filename(decode, StandardCharsets.UTF_8).build().toString());
            response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
            response.setCharacterEncoding("UTF-8");
            IOUtils.copy(fileInputStream, response.getOutputStream());
        }
    }

    /**
     * 上传文本或csv文件
     *
     * @param file 文件
     * @return 结果
     */
    @PostMapping("/upload/file")
    public AjaxResult<String> handleFileUpload(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            String message = messageSource.getMessage("please.select.file.to.upload.file",
                    null, "请选择要上传的文件", LocaleContextHolder.getLocale());
            return AjaxResult.error(message);
        }

        try {
            String contentType = file.getContentType();
            String fileName = file.getOriginalFilename();

            if (contentType == null) {
                String message = messageSource.getMessage("cannot.recognize.file.type",
                        null, "无法识别文件类型", LocaleContextHolder.getLocale());
                return AjaxResult.error(message);
            }

            String data;

            if (contentType.startsWith("text/") || fileName.endsWith(".csv")) {
                // 处理文本文件
                data = readFileContent(file);
            } else if (fileName.endsWith(".xls") || fileName.endsWith(".xlsx")) {
                // 处理Excel文件
                data = readExcelFile(file);
            } else {
                String message = messageSource.getMessage("unsupported.file.format",
                        null, "不支持的文件格式", LocaleContextHolder.getLocale());
                return AjaxResult.error(message);
            }

            return AjaxResult.success(null,data);

        } catch (Exception e) {
            String message = messageSource.getMessage("file.processing.failed",
                    new Object[]{e.getMessage()}, "文件处理失败: " + e.getMessage(), LocaleContextHolder.getLocale());
            return AjaxResult.error(message);
        }
    }

    private String readFileContent(MultipartFile file) throws IOException {
        // 使用字节数组读取文件内容
        byte[] fileBytes = file.getBytes();

        // 自动检测文件编码
        Charset detectedCharset = detectCharset(fileBytes);

        // 使用检测到的编码读取文件
        List<String> lines = new ArrayList<>();
        try (InputStream inputStream = new ByteArrayInputStream(fileBytes)) {
            EasyExcel.read(inputStream, new AnalysisEventListener<Map<Integer, String>>() {
                        @Override
                        public void invoke(Map<Integer, String> dataMap, AnalysisContext context) {
                            if (dataMap == null || dataMap.isEmpty()) {
                                return; // 跳过空行
                            }

                            String connect = safeGetString(dataMap, 0);
                            String tag = safeGetString(dataMap, 1);

                            // 根据规则构建一行数据
                            if (!connect.isEmpty() && !tag.isEmpty()) {
                                lines.add(connect + tag);
                            } else if (!connect.isEmpty()) {
                                lines.add(connect);
                            } else if (!tag.isEmpty()) {
                                lines.add(tag);
                            }
                        }

                        @Override
                        public void doAfterAllAnalysed(AnalysisContext context) {}
                    })
                    .charset(detectedCharset)
                    .sheet()
                    .doRead();
        }

        // 拼接结果，最后一行不加换行符
        StringBuilder data = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            data.append(lines.get(i));
            if (i != lines.size() - 1) {
                data.append("\n");
            }
        }

        return data.toString();
    }

    // 安全获取并 trim 字符串的方法
    private String safeGetString(Map<Integer, String> map, int key) {
        String value = map.get(key);
        return value == null ? "" : value.trim();
    }



    private Charset detectCharset(byte[] bytes) {
        // UTF-8 BOM检测
        if (bytes.length >= 3 &&
                bytes[0] == (byte)0xEF &&
                bytes[1] == (byte)0xBB &&
                bytes[2] == (byte)0xBF) {
            return StandardCharsets.UTF_8;
        }

        // GBK BOM检测 (Little Endian)
        if (bytes.length >= 2 &&
                bytes[0] == (byte)0xFF &&
                bytes[1] == (byte)0xFE) {
            return Charset.forName("GBK");
        }

        // UTF-16 BE BOM检测
        if (bytes.length >= 2 &&
                bytes[0] == (byte)0xFE &&
                bytes[1] == (byte)0xFF) {
            return StandardCharsets.UTF_16BE;
        }

        // 尝试通过字符有效性检测编码
        if (isValidUTF8(bytes)) {
            return StandardCharsets.UTF_8;
        }

        if (isValidGBK(bytes)) {
            return Charset.forName("GBK");
        }

        // 默认使用UTF-8 (现代文本文件更常用)
        return StandardCharsets.UTF_8;
    }

    // 检查是否为有效的UTF-8编码
    private boolean isValidUTF8(byte[] bytes) {
        try {
            String str = new String(bytes, StandardCharsets.UTF_8);
            byte[] reencoded = str.getBytes(StandardCharsets.UTF_8);
            return Arrays.equals(bytes, reencoded);
        } catch (Exception e) {
            return false;
        }
    }

    // 检查是否为有效的GBK编码
    private boolean isValidGBK(byte[] bytes) {
        try {
            String str = new String(bytes, "GBK");
            byte[] reencoded = str.getBytes("GBK");
            return Arrays.equals(bytes, reencoded);
        } catch (Exception e) {
            return false;
        }
    }



    private String readExcelFile(MultipartFile file) throws IOException {
        List<String> dataList = new ArrayList<>();

        Workbook workbook = WorkbookFactory.create(file.getInputStream());
        Sheet sheet = workbook.getSheetAt(0);

        for (int i = 1; i <= sheet.getLastRowNum(); i++) {
            Row row = sheet.getRow(i);

            // 新增空行判断：跳过不存在的行或空行
            if (row == null || isEmptyRow(row)) {
                continue;
            }

            Cell connectCell = row.getCell(0, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
            Cell tagCell = row.getCell(1, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);

            String connect = getCellValueAsString(connectCell).trim();
            String tag = getCellValueAsString(tagCell).trim();

            // 忽略内容完全为空的行
            if (!connect.isEmpty() || !tag.isEmpty()) {
                if (tag.isEmpty()) {
                    dataList.add(connect);
                } else {
                    dataList.add(connect + tag);
                }
            }
        }

        workbook.close();

        // 拼接结果，最后一行不加换行符
        StringBuilder data = new StringBuilder();
        for (int i = 0; i < dataList.size(); i++) {
            data.append(dataList.get(i));
            if (i != dataList.size() - 1) {
                data.append("\n");
            }
        }

        return data.toString();
    }


    // 辅助方法：判断整行是否为空
    private boolean isEmptyRow(Row row) {
        for (int i = 0; i < row.getLastCellNum(); i++) {
            Cell cell = row.getCell(i, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
            String value = getCellValueAsString(cell).trim();
            if (!value.isEmpty()) {
                return false;
            }
        }
        return true;
    }



    private String getCellValueAsString(Cell cell) {
        if (cell == null) return "";

        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case NUMERIC:
                return String.valueOf(cell.getNumericCellValue());
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                return cell.getCellFormula();
            default:
                return "";
        }
    }



}
