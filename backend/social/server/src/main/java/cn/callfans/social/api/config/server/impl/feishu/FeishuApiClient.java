package cn.callfans.social.api.config.server.impl.feishu;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAppConfig;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.Method;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 飞书开放平台 HTTP 客户端。
 * <p>
 * 统一处理：Authorization 头、飞书业务错误码、限流指数退避重试。
 * token 失效由上层捕获 {@link FeishuApiException#isTokenInvalid()} 后刷新重试。
 */
@Component
@Slf4j
public class FeishuApiClient {

    /**
     * 普通请求超时（毫秒）
     */
    private static final int TIMEOUT_MILLIS = 30_000;

    /**
     * 文件上传请求超时（毫秒）
     */
    private static final int UPLOAD_TIMEOUT_MILLIS = 180_000;

    /**
     * 飞书限流时最大重试次数
     */
    private static final int MAX_RATE_LIMIT_RETRY = 3;

    /**
     * 小于等于该体积使用一次性上传（飞书 upload_all 上限 20MB）
     */
    private static final long UPLOAD_ALL_MAX_SIZE = 20L * 1024 * 1024;

    /**
     * 用授权码换取 user_access_token
     *
     * @param config      飞书应用配置
     * @param code        授权码
     * @param redirectUri 回调地址（必须与换取授权码时一致）
     * @return 飞书原始响应
     */
    public JSONObject exchangeUserToken(FeishuAppConfig config, String code, String redirectUri) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("grant_type", "authorization_code");
        body.put("client_id", config.getAppId());
        body.put("client_secret", config.getAppSecret());
        body.put("code", code);
        body.put("redirect_uri", redirectUri);
        return postJson(config.getTokenUrl(), null, body);
    }

    /**
     * 刷新 user_access_token
     *
     * @param config       飞书应用配置
     * @param refreshToken 刷新令牌
     * @return 飞书原始响应
     */
    public JSONObject refreshUserToken(FeishuAppConfig config, String refreshToken) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("grant_type", "refresh_token");
        body.put("client_id", config.getAppId());
        body.put("client_secret", config.getAppSecret());
        body.put("refresh_token", refreshToken);
        return postJson(config.getTokenUrl(), null, body);
    }

    /**
     * 获取当前授权用户信息
     *
     * @param config 飞书应用配置
     * @param token  user_access_token
     * @return 飞书原始响应
     */
    public JSONObject getUserInfo(FeishuAppConfig config, String token) {
        return getJson(config.getApiBaseUrl() + "/authen/v1/user_info", token);
    }

    /**
     * 创建多维表格（归属当前授权用户的个人空间）
     *
     * @param config 飞书应用配置
     * @param token  user_access_token
     * @param name   多维表格名称
     * @return 飞书原始响应
     */
    public JSONObject createBitable(FeishuAppConfig config, String token, String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        return postJson(config.getApiBaseUrl() + "/bitable/v1/apps", token, body);
    }

    /**
     * 在多维表格中创建数据表
     *
     * @param config    飞书应用配置
     * @param token     user_access_token
     * @param appToken  多维表格 app_token
     * @param tableName 数据表名称
     * @param fields    字段定义
     * @return 飞书原始响应
     */
    public JSONObject createTable(FeishuAppConfig config, String token, String appToken,
                                  String tableName, List<Map<String, Object>> fields) {
        Map<String, Object> table = new LinkedHashMap<>();
        table.put("name", tableName);
        table.put("default_view_name", "表格");
        table.put("fields", fields);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("table", table);
        String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables";
        return postJson(url, token, body);
    }

    /**
     * 查询多维表格信息（用于校验缓存的多维表格是否仍可访问）
     */
    public JSONObject getBitable(FeishuAppConfig config, String token, String appToken) {
        return getJson(config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken, token);
    }

    /**
     * 查询数据表字段列表（自动翻页）
     */
    public List<JSONObject> listFields(FeishuAppConfig config, String token, String appToken, String tableId) {
        List<JSONObject> fields = new ArrayList<>();
        String pageToken = null;
        do {
            String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId
                    + "/fields?page_size=100"
                    + (StrUtil.isBlank(pageToken) ? "" : "&page_token=" + pageToken);
            JSONObject data = extractData(getJson(url, token));
            JSONArray items = data.getJSONArray("items");
            if (items != null) {
                for (int i = 0; i < items.size(); i++) {
                    fields.add(items.getJSONObject(i));
                }
            }
            pageToken = data.getStr("page_token");
            if (!Boolean.TRUE.equals(data.getBool("has_more"))) {
                break;
            }
        } while (StrUtil.isNotBlank(pageToken));
        return fields;
    }

    /**
     * 新增字段
     */
    public void createField(FeishuAppConfig config, String token, String appToken, String tableId,
                            Map<String, Object> fieldDefinition) {
        String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId + "/fields";
        postJson(url, token, fieldDefinition);
    }

    /**
     * 更新字段（用于把历史主字段重命名为当前固定列名）
     */
    public void updateField(FeishuAppConfig config, String token, String appToken, String tableId,
                            String fieldId, Map<String, Object> fieldDefinition) {
        String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId
                + "/fields/" + fieldId;
        execute("PUT", url, token, fieldDefinition, null, null, null, null, TIMEOUT_MILLIS);
    }

    /**
     * 删除字段（主字段不支持删除）
     */
    public void deleteField(FeishuAppConfig config, String token, String appToken, String tableId, String fieldId) {
        String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId
                + "/fields/" + fieldId;
        execute("DELETE", url, token, null, null, null, null, null, TIMEOUT_MILLIS);
    }

    /**
     * 查询数据表记录（自动翻页，返回 record_id 与 fields 原文，用于原地更新）
     */
    public List<JSONObject> listRecords(FeishuAppConfig config, String token, String appToken, String tableId) {
        List<JSONObject> records = new ArrayList<>();
        String pageToken = null;
        do {
            String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId
                    + "/records?page_size=500"
                    + (StrUtil.isBlank(pageToken) ? "" : "&page_token=" + pageToken);
            JSONObject data = extractData(getJson(url, token));
            JSONArray items = data.getJSONArray("items");
            if (items != null) {
                for (int i = 0; i < items.size(); i++) {
                    records.add(items.getJSONObject(i));
                }
            }
            pageToken = data.getStr("page_token");
            if (!Boolean.TRUE.equals(data.getBool("has_more"))) {
                break;
            }
        } while (StrUtil.isNotBlank(pageToken));
        return records;
    }

    /**
     * 批量删除记录（单次最多 500 条）
     */
    public void batchDeleteRecords(FeishuAppConfig config, String token, String appToken, String tableId,
                                   List<String> recordIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("records", recordIds);
        String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId
                + "/records/batch_delete";
        postJson(url, token, body);
    }

    /**
     * 删除数据表（用于清理新建多维表格自带的默认空表、覆盖上次导出数据）
     *
     * @param config   飞书应用配置
     * @param token    user_access_token
     * @param appToken 多维表格 app_token
     * @param tableId  数据表 id
     */
    public void deleteTable(FeishuAppConfig config, String token, String appToken, String tableId) {
        String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId;
        execute("DELETE", url, token, null, null, null, null, null, TIMEOUT_MILLIS);
    }

    /**
     * 批量新增数据记录
     *
     * @param config      飞书应用配置
     * @param token       user_access_token
     * @param appToken    多维表格 app_token
     * @param tableId     数据表 id
     * @param records     记录列表（每项形如 {"fields": {...}}）
     */
    public void batchCreateRecords(FeishuAppConfig config, String token, String appToken,
                                   String tableId, List<Map<String, Object>> records) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("records", records);
        String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId + "/records/batch_create";
        postJson(url, token, body);
    }

    /**
     * 批量更新数据记录（单次最多 500 条），保留原记录 id
     *
     * @param config   飞书应用配置
     * @param token    user_access_token
     * @param appToken 多维表格 app_token
     * @param tableId  数据表 id
     * @param records  记录列表（每项形如 {"record_id": "...", "fields": {...}}）
     */
    public void batchUpdateRecords(FeishuAppConfig config, String token, String appToken,
                                   String tableId, List<Map<String, Object>> records) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("records", records);
        String url = config.getApiBaseUrl() + "/bitable/v1/apps/" + appToken + "/tables/" + tableId + "/records/batch_update";
        postJson(url, token, body);
    }

    /**
     * 上传图片素材（用于多维表格图片/附件字段）。
     * <p>
     * 飞书要求图片单元格使用 parent_type=bitable_image 上传后拿到 file_token。
     */
    public String uploadImage(FeishuAppConfig config, String token, String appToken, File file, String fileName) {
        return uploadMedia(config, token, appToken, file, fileName, "bitable_image");
    }

    private String uploadMedia(FeishuAppConfig config, String token, String appToken,
                               File file, String fileName, String parentType) {
        long size = file.length();
        String base = config.getApiBaseUrl();
        if (size <= UPLOAD_ALL_MAX_SIZE) {
            Map<String, Object> form = new LinkedHashMap<>();
            form.put("file_name", fileName);
            form.put("parent_type", parentType);
            form.put("parent_node", appToken);
            form.put("size", size);
            JSONObject resp = postMultipart(base + "/drive/v1/medias/upload_all", token, form, file, null, fileName);
            return extractFileToken(resp);
        }
        return uploadMediaByChunks(config, token, appToken, file, fileName, size, parentType);
    }

    /**
     * 分片上传大文件
     */
    private String uploadMediaByChunks(FeishuAppConfig config, String token, String appToken,
                                       File file, String fileName, long size, String parentType) {
        String base = config.getApiBaseUrl();
        Map<String, Object> prepareBody = new LinkedHashMap<>();
        prepareBody.put("file_name", fileName);
        prepareBody.put("parent_type", parentType);
        prepareBody.put("parent_node", appToken);
        prepareBody.put("size", size);
        JSONObject prepareResp = postJson(base + "/drive/v1/medias/upload_prepare", token, prepareBody);
        JSONObject data = extractData(prepareResp);
        String uploadId = data.getStr("upload_id");
        Long blockSizeValue = data.getLong("block_size");
        Integer blockNumValue = data.getInt("block_num");
        long blockSize = blockSizeValue == null ? 0 : blockSizeValue;
        int blockNum = blockNumValue == null ? 0 : blockNumValue;
        if (StrUtil.isBlank(uploadId) || blockSize <= 0 || blockNum <= 0) {
            throw new BusinessException("飞书分片上传初始化失败: 返回参数不完整");
        }
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            for (int seq = 0; seq < blockNum; seq++) {
                long offset = seq * blockSize;
                int len = (int) Math.min(blockSize, size - offset);
                byte[] chunk = new byte[len];
                raf.seek(offset);
                raf.readFully(chunk);
                Map<String, Object> partForm = new LinkedHashMap<>();
                partForm.put("upload_id", uploadId);
                partForm.put("seq", seq);
                partForm.put("size", len);
                postMultipart(base + "/drive/v1/medias/upload_part", token, partForm, null, chunk, fileName);
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("飞书分片上传失败: " + e.getMessage());
        }
        Map<String, Object> finishBody = new LinkedHashMap<>();
        finishBody.put("upload_id", uploadId);
        finishBody.put("block_num", blockNum);
        JSONObject finishResp = postJson(base + "/drive/v1/medias/upload_finish", token, finishBody);
        return extractFileToken(finishResp);
    }

    /**
     * 从响应中取 data 节点；部分接口（如 v2 token）没有 data 包裹，直接返回原响应。
     */
    public JSONObject extractData(JSONObject resp) {
        JSONObject data = resp.getJSONObject("data");
        return data == null ? resp : data;
    }

    private String extractFileToken(JSONObject resp) {
        String fileToken = extractData(resp).getStr("file_token");
        if (StrUtil.isBlank(fileToken)) {
            throw new BusinessException("飞书素材上传失败: 未返回 file_token");
        }
        return fileToken;
    }

    /**
     * 发送 GET 请求
     */
    private JSONObject getJson(String url, String token) {
        return execute("GET", url, token, null, null, null, null, null, TIMEOUT_MILLIS);
    }

    /**
     * 发送 JSON POST 请求
     */
    private JSONObject postJson(String url, String token, Object body) {
        return execute("POST", url, token, body, null, null, null, null, TIMEOUT_MILLIS);
    }

    /**
     * 发送 multipart/form-data 请求（file 与 bytes 二选一）
     */
    private JSONObject postMultipart(String url, String token, Map<String, Object> form,
                                     File file, byte[] bytes, String fileName) {
        return execute("POST", url, token, null, form, file, bytes, fileName, UPLOAD_TIMEOUT_MILLIS);
    }

    /**
     * 统一执行请求并解析飞书响应，限流时按 1s/2s/4s 指数退避重试。
     */
    private JSONObject execute(String method, String url, String token, Object jsonBody,
                               Map<String, Object> form, File file, byte[] bytes,
                               String fileName, int timeoutMillis) {
        int attempt = 0;
        while (true) {
            try {
                HttpRequest request = HttpRequest.of(url).timeout(timeoutMillis).method(toHttpMethod(method));
                if (StrUtil.isNotBlank(token)) {
                    request.header("Authorization", "Bearer " + token);
                }
                if (jsonBody != null) {
                    request.header("Content-Type", "application/json; charset=UTF-8");
                    request.body(JSONUtil.toJsonStr(jsonBody));
                }
                if (form != null) {
                    form.forEach(request::form);
                    if (file != null) {
                        request.form("file", file, fileName);
                    } else if (bytes != null) {
                        request.form("file", bytes, fileName);
                    }
                }
                HttpResponse response = request.execute();
                int httpStatus = response.getStatus();
                String responseBody = response.body();
                JSONObject json = StrUtil.isBlank(responseBody) ? new JSONObject() : JSONUtil.parseObj(responseBody);
                if (json.containsKey("code")) {
                    int code = json.getInt("code", 0);
                    if (code != 0) {
                        String message = firstNotBlank(json.getStr("msg"), json.getStr("error_description"),
                                json.getStr("error"), "飞书接口返回错误");
                        FeishuApiException ex = new FeishuApiException(code, message, httpStatus);
                        if (ex.isRateLimited() && attempt < MAX_RATE_LIMIT_RETRY) {
                            attempt++;
                            Thread.sleep(1000L << (attempt - 1));
                            continue;
                        }
                        throw ex;
                    }
                } else if (httpStatus >= 400) {
                    throw new FeishuApiException(httpStatus, "飞书接口 HTTP " + httpStatus, httpStatus);
                }
                return json;
            } catch (FeishuApiException e) {
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new BusinessException("飞书接口调用被中断");
            } catch (Exception e) {
                log.warn("飞书接口调用失败: url={}, error={}", url, e.getMessage());
                throw new BusinessException("飞书接口调用失败: " + e.getMessage());
            }
        }
    }

    private String firstNotBlank(String... values) {
        for (String value : values) {
            if (StrUtil.isNotBlank(value)) {
                return value;
            }
        }
        return null;
    }

    /**
     * 字符串方法名转 Hutool HTTP Method
     */
    private Method toHttpMethod(String method) {
        if ("GET".equalsIgnoreCase(method)) {
            return Method.GET;
        }
        if ("DELETE".equalsIgnoreCase(method)) {
            return Method.DELETE;
        }
        if ("PUT".equalsIgnoreCase(method)) {
            return Method.PUT;
        }
        return Method.POST;
    }
}