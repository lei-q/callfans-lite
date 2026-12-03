#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
REQ-001 平台侧 Mock 服务（供设备端联调）
=======================================

契约版本：HTTP 接口契约 v0.2
- 设备侧全部接口免 token 校验，仅以 X-Device-Id 识别设备
- register 仍签发 deviceToken，但服务端不校验（二期开关预留）
- 支持 5 个业务端点 + /_mock/* 故障注入控制面

仅依赖 Python 标准库（3.8+），直接运行：
    python mock/app.py --host 0.0.0.0 --port 8080

业务端点：
    POST /v1/device/register        设备注册（建档 + 签发 token）
    POST /v1/notify/events          通知事件微批上送
    GET  /v1/config                 配置下发（支持 ETag / 304）
    POST /v1/device/heartbeat       心跳（204）
    POST /v1/diagnostics/samples    诊断样本（202）

控制面：
    GET  /_mock/health                      健康检查
    GET  /_mock/state                       当前内存状态
    POST /_mock/reset                       清空设备/事件/批次/故障
    POST /_mock/fault                       设置故障（latency_ms/error_rate/force_status/drop_rate）
    POST /_mock/device/status               改设备状态（ACTIVE / DISABLED）
    GET  /_mock/events                      查看已受理事件（断言用）

约定：所有请求、每条事件的受理/拒绝结果都会打印到控制台。
"""

import argparse
import gzip
import hashlib
import json
import random
import re
import secrets
import sys
import threading
import time
import traceback
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

# ---------------------------------------------------------------------------
# 契约常量
# ---------------------------------------------------------------------------

SCHEMA_VERSION = 1
SUPPORTED_SCHEMA_VERSIONS = (1,)

MAX_BATCH_BYTES = 256 * 1024          # 单请求(压缩后)上限 256KB
MAX_DECOMPRESSED_BYTES = 1024 * 1024  # 解压后上限 1MB
MAX_COMPRESSION_RATIO = 50            # 压缩比上限
MAX_BATCH_EVENTS = 50
MAX_DIAG_SAMPLES = 20
TTL_DAYS = 7
TTL_MS = TTL_DAYS * 24 * 3600 * 1000
TOKEN_TTL_SECONDS = 90 * 24 * 3600
CONFIG_VERSION = 42
HEARTBEAT_MIN_INTERVAL_MS = 5 * 60 * 1000

DEVICE_ID_RE = re.compile(r"^[0-9a-f]{32}$")
EVENT_ID_RE = re.compile(r"^[0-9a-f]{64}$")

SENSITIVE_KEYWORDS = ("验证码", "银行卡", "密码", "password", "otp")

CONFIG_DOC = {
    "configVersion": CONFIG_VERSION,
    "effectiveAt": 1761600000000,
    "collection": {
        "enabled": True,
        "grayPercent": 100,
        "excludedPackages": ["com.example.app"],
        "noisePackages": ["com.android.systemui"],
        "systemPackages": ["android", "com.android.settings"],
    },
    "upload": {
        "windowMs": 300,
        "batchSize": MAX_BATCH_EVENTS,
        "maxBatchBytes": MAX_BATCH_BYTES,
        "maxRetry": 6,
        "ttlDays": TTL_DAYS,
        "urgentPackages": ["com.example.im"],
    },
    "sensitive": {
        "keywords": list(SENSITIVE_KEYWORDS),
        "regex": [r"\b\d{6}\b"],
        "categories": ["finance", "medical", "government"],
        "action": "DROP",
    },
    "categoryMap": {
        "com.example.chat": "im",
        "com.example.shop": "ecommerce",
    },
    "categoryDefault": "other",
    "diagnostics": {
        "sampleRate": 0.01,
        "enabled": True,
    },
}

# ---------------------------------------------------------------------------
# 内存状态
# ---------------------------------------------------------------------------

STATE_LOCK = threading.RLock()
DEVICES = {}   # deviceId -> dict
BATCHES = {}   # batchId  -> dict
EVENTS = {}    # eventId  -> dict
SAMPLES = []   # 诊断样本计数明细

FAULTS = {
    "latency_ms": 0,     # 全局人为延迟
    "error_rate": 0.0,   # 随机 503 概率
    "force_status": 0,   # 强制状态码，0 表示不启用
    "force_code": "",    # 强制业务码
    "drop_rate": 0.0,    # 直接断开连接概率（模拟弱网）
}

LOG_LOCK = threading.Lock()
VERBOSE = True


def log(level, message):
    with LOG_LOCK:
        print("[%s] %-5s %s" % (time.strftime("%Y-%m-%d %H:%M:%S"), level, message), flush=True)


def now_ms():
    return int(time.time() * 1000)


def sha256_hex(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def json_bytes(obj):
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")


def mask_device(device_id):
    if not device_id:
        return "-"
    return device_id[:8] + "..."


# ---------------------------------------------------------------------------
# 异常定义
# ---------------------------------------------------------------------------


class ApiError(Exception):
    """业务错误，带 HTTP 状态与契约业务码。"""

    def __init__(self, status, code, message, retryable=False, retry_after_ms=0, headers=None):
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message
        self.retryable = retryable
        self.retry_after_ms = retry_after_ms
        self.headers = headers or {}

    def payload(self):
        return {
            "code": self.code,
            "message": self.message,
            "serverTime": now_ms(),
            "retryable": self.retryable,
            "retryAfterMs": self.retry_after_ms,
        }


class DropConnection(Exception):
    """故障注入：直接断开连接，客户端会看到无响应。"""


# ---------------------------------------------------------------------------
# HTTP 处理
# ---------------------------------------------------------------------------


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "REQ001-Mock/0.2"

    # -- 基础设施 ---------------------------------------------------------

    def log_message(self, fmt, *args):
        # 屏蔽 BaseHTTPRequestHandler 默认日志，统一走 log()
        pass

    def do_GET(self):
        self._dispatch("GET")

    def do_POST(self):
        self._dispatch("POST")

    def do_PUT(self):
        self._dispatch("PUT")

    def do_DELETE(self):
        self._dispatch("DELETE")

    def _dispatch(self, method):
        started = time.time()
        self._body_cache = None
        self._status = 0
        parsed = urlparse(self.path)
        path = parsed.path
        device_id = (self.headers.get("X-Device-Id") or "").strip()

        try:
            if path.startswith("/_mock"):
                self._handle_mock(method, path, parsed)
            elif path.startswith("/v1/"):
                self._apply_faults()
                self._handle_v1(method, path, parsed)
            elif path == "/" and method == "GET":
                self._send_text(200, HELP_TEXT)
            elif path == "/favicon.ico":
                self._send_empty(204)
            else:
                raise ApiError(404, "NOT_FOUND", "endpoint not found: %s" % path)
        except DropConnection:
            log("WARN", "DROP %s %s device=%s（故障注入主动断开）" % (method, path, mask_device(device_id)))
            self.close_connection = True
            return
        except ApiError as exc:
            self._send_json(exc.status, exc.payload(), exc.headers)
        except (BrokenPipeError, ConnectionResetError):
            log("WARN", "客户端提前断开 %s %s device=%s" % (method, path, mask_device(device_id)))
            self.close_connection = True
            return
        except Exception:
            log("ERROR", "未捕获异常 %s %s\n%s" % (method, path, traceback.format_exc()))
            self._send_json(500, {
                "code": "INTERNAL_ERROR",
                "message": "mock internal error",
                "serverTime": now_ms(),
                "retryable": True,
                "retryAfterMs": 0,
            })
        finally:
            cost_ms = (time.time() - started) * 1000
            log("INFO", "%s %s -> %s device=%s ip=%s cost=%.1fms" % (
                method, path, self._status or "-", mask_device(device_id),
                self.client_address[0] if self.client_address else "-", cost_ms))

    # -- 响应 -------------------------------------------------------------

    def _send_json(self, status, payload, extra_headers=None):
        body = json_bytes(payload)
        self._status = status
        self.send_response(status)
        self.send_header("Content-Type", "application/json;charset=UTF-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Mock-Contract", "REQ-001-API-v0.2")
        for key, value in (extra_headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        if status != 304:
            self.wfile.write(body)

    def _send_text(self, status, text):
        body = text.encode("utf-8")
        self._status = status
        self.send_response(status)
        self.send_header("Content-Type", "text/plain;charset=UTF-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _send_empty(self, status, extra_headers=None):
        self._status = status
        self.send_response(status)
        self.send_header("Content-Length", "0")
        for key, value in (extra_headers or {}).items():
            self.send_header(key, value)
        self.end_headers()

    # -- 请求体 -----------------------------------------------------------

    def _read_body(self):
        if self._body_cache is not None:
            return self._body_cache

        raw_len = int(self.headers.get("Content-Length") or 0)
        if raw_len > MAX_BATCH_BYTES:
            raise ApiError(413, "BATCH_TOO_LARGE",
                           "request body %d bytes exceeds %d" % (raw_len, MAX_BATCH_BYTES))
        raw = self.rfile.read(raw_len) if raw_len > 0 else b""
        encoding = (self.headers.get("Content-Encoding") or "").strip().lower()

        if encoding in ("", "identity"):
            plain = raw
        elif encoding == "gzip":
            try:
                plain = gzip.decompress(raw)
            except OSError:
                raise ApiError(400, "INVALID_PAYLOAD", "invalid gzip body")
            if len(plain) > MAX_DECOMPRESSED_BYTES:
                raise ApiError(413, "BATCH_TOO_LARGE",
                               "decompressed body %d exceeds %d" % (len(plain), MAX_DECOMPRESSED_BYTES))
            if raw and len(plain) / float(len(raw)) > MAX_COMPRESSION_RATIO:
                raise ApiError(413, "BATCH_TOO_LARGE", "compression ratio too high")
        else:
            raise ApiError(400, "INVALID_PAYLOAD", "unsupported Content-Encoding: %s" % encoding)

        self._body_cache = plain
        return plain

    def _json_body(self):
        plain = self._read_body()
        if not plain:
            raise ApiError(400, "INVALID_PAYLOAD", "empty request body")
        try:
            obj = json.loads(plain.decode("utf-8"))
        except (ValueError, UnicodeDecodeError) as exc:
            raise ApiError(400, "INVALID_PAYLOAD", "invalid json: %s" % exc)
        if not isinstance(obj, dict):
            raise ApiError(400, "INVALID_PAYLOAD", "request body must be a json object")
        return obj

    # -- 故障注入 ---------------------------------------------------------

    def _apply_faults(self):
        if FAULTS["latency_ms"] > 0:
            time.sleep(FAULTS["latency_ms"] / 1000.0)
        if FAULTS["drop_rate"] > 0 and random.random() < FAULTS["drop_rate"]:
            raise DropConnection()
        if FAULTS["force_status"]:
            status = int(FAULTS["force_status"])
            code = FAULTS["force_code"] or {
                400: "INVALID_PAYLOAD",
                401: "TOKEN_INVALID",
                403: "DEVICE_DISABLED",
                413: "BATCH_TOO_LARGE",
                429: "RATE_LIMITED",
                500: "INTERNAL_ERROR",
                503: "SERVICE_UNAVAILABLE",
            }.get(status, "MOCK_FORCED")
            retryable = status in (429, 500, 502, 503, 504)
            headers = {"Retry-After": "1"} if status == 429 else None
            raise ApiError(status, code, "mock forced %d" % status,
                           retryable=retryable, retry_after_ms=1000 if status == 429 else 0,
                           headers=headers)
        if FAULTS["error_rate"] > 0 and random.random() < FAULTS["error_rate"]:
            raise ApiError(503, "SERVICE_UNAVAILABLE", "mock random failure", retryable=True)

    # -- 设备校验 ---------------------------------------------------------

    def _device_id(self):
        device_id = (self.headers.get("X-Device-Id") or "").strip()
        if not DEVICE_ID_RE.match(device_id):
            raise ApiError(400, "INVALID_PAYLOAD",
                           "missing or invalid X-Device-Id (expect 32 lowercase hex)")
        return device_id

    def _require_active_device(self):
        device_id = self._device_id()
        with STATE_LOCK:
            device = DEVICES.get(device_id)
        if not device:
            raise ApiError(403, "DEVICE_NOT_REGISTERED", "device not registered: %s" % mask_device(device_id))
        if device["status"] != "ACTIVE":
            raise ApiError(403, "DEVICE_DISABLED", "device disabled: %s" % mask_device(device_id))
        return device

    # -- 路由 -------------------------------------------------------------

    def _handle_v1(self, method, path, parsed):
        routes = {
            ("POST", "/v1/device/register"): self._register,
            ("POST", "/v1/notify/events"): self._notify_events,
            ("GET", "/v1/config"): lambda: self._config(parsed),
            ("POST", "/v1/device/heartbeat"): self._heartbeat,
            ("POST", "/v1/diagnostics/samples"): self._diagnostics,
        }
        handler = routes.get((method, path))
        if not handler:
            raise ApiError(404, "NOT_FOUND", "endpoint not found: %s %s" % (method, path))
        handler()

    # -- 3. 设备注册 -------------------------------------------------------

    def _register(self):
        device_id = self._device_id()
        body = self._json_body()

        if body.get("deviceId") != device_id:
            raise ApiError(400, "INVALID_PAYLOAD", "body.deviceId must equal X-Device-Id")
        for field in ("clientVersion", "schemaVersion", "androidSdk"):
            if field not in body:
                raise ApiError(400, "INVALID_PAYLOAD", "missing field: %s" % field)
        if body.get("schemaVersion") not in SUPPORTED_SCHEMA_VERSIONS:
            raise ApiError(400, "SCHEMA_UNSUPPORTED", "unsupported schemaVersion")

        token = "mock_" + secrets.token_urlsafe(32)
        ts = now_ms()
        with STATE_LOCK:
            device = DEVICES.get(device_id)
            if device and device["status"] != "ACTIVE":
                raise ApiError(403, "DEVICE_DISABLED", "device disabled: %s" % mask_device(device_id))
            if not device:
                device = {
                    "deviceId": device_id,
                    "status": "ACTIVE",
                    "registeredAt": ts,
                    "firstIp": self.client_address[0] if self.client_address else "-",
                    "ua": self.headers.get("User-Agent") or "-",
                    "registerCount": 0,
                }
                DEVICES[device_id] = device
                log("INFO", "新建设备档案 device=%s ip=%s ua=%s" % (
                    mask_device(device_id), device["firstIp"], device["ua"]))
            device["clientVersion"] = body.get("clientVersion")
            device["androidSdk"] = body.get("androidSdk")
            device["token"] = token
            device["tokenIssuedAt"] = ts
            device["registerCount"] += 1
            register_count = device["registerCount"]

        log("INFO", "注册成功 device=%s token=%s... 第%d次注册（token 仅签发，不校验）" % (
            mask_device(device_id), token[:12], register_count))

        self._send_json(200, {
            "code": "OK",
            "deviceToken": token,
            "expiresIn": TOKEN_TTL_SECONDS,
            "serverTime": ts,
            "configVersion": CONFIG_VERSION,
        })

    # -- 4. 事件上送 -------------------------------------------------------

    def _notify_events(self):
        device = self._require_active_device()
        device_id = device["deviceId"]
        body = self._json_body()

        if body.get("deviceId") != device_id:
            raise ApiError(400, "INVALID_PAYLOAD", "body.deviceId must equal X-Device-Id")
        schema_version = body.get("schemaVersion")
        if schema_version not in SUPPORTED_SCHEMA_VERSIONS:
            raise ApiError(400, "SCHEMA_UNSUPPORTED", "unsupported schemaVersion: %s" % schema_version)
        batch_id = body.get("batchId")
        if not isinstance(batch_id, str) or not batch_id:
            raise ApiError(400, "INVALID_PAYLOAD", "missing batchId")
        events = body.get("events")
        if not isinstance(events, list) or not (1 <= len(events) <= MAX_BATCH_EVENTS):
            raise ApiError(400, "INVALID_PAYLOAD",
                           "events must be an array of 1..%d" % MAX_BATCH_EVENTS)

        event_ids = []
        for event in events:
            if isinstance(event, dict) and isinstance(event.get("eventId"), str):
                event_ids.append(event["eventId"])
            else:
                event_ids.append("")
        fingerprint = sha256_hex(",".join(sorted(event_ids)))

        log("INFO", "收到批次 device=%s batch=%s events=%d fingerprint=%s" % (
            mask_device(device_id), batch_id, len(events), fingerprint[:16]))

        with STATE_LOCK:
            cached = BATCHES.get(batch_id)
            if cached:
                if cached["fingerprint"] == fingerprint and cached["deviceId"] == device_id:
                    log("INFO", "批次幂等重放 batch=%s accepted=%d duplicates=%d" % (
                        batch_id, cached["response"]["accepted"], cached["response"]["duplicates"]))
                    self._send_json(202, cached["response"], {"X-Mock-Replayed": "1"})
                    return
                log("WARN", "同 batchId 异指纹 batch=%s old=%s new=%s" % (
                    batch_id, cached["fingerprint"][:16], fingerprint[:16]))
                raise ApiError(409, "IDEMPOTENCY_CONFLICT", "batchId reused with different content")

            accepted = 0
            duplicates = 0
            rejected = []
            seen_in_batch = set()
            ts = now_ms()

            for index, event in enumerate(events):
                event_id = event.get("eventId") if isinstance(event, dict) else None

                if not isinstance(event_id, str) or not EVENT_ID_RE.match(event_id):
                    rejected.append({"eventId": event_id or "", "reason": "INVALID_FIELD", "retryable": False})
                    log("INFO", "  #%d 拒绝 INVALID_FIELD eventId=%s" % (index, event_id))
                    continue
                if event_id in seen_in_batch:
                    rejected.append({"eventId": event_id, "reason": "DUPLICATE_IN_BATCH", "retryable": False})
                    log("INFO", "  #%d 拒绝 DUPLICATE_IN_BATCH eventId=%s" % (index, event_id))
                    continue
                seen_in_batch.add(event_id)

                if event.get("deviceId") != device_id:
                    rejected.append({"eventId": event_id, "reason": "INVALID_FIELD", "retryable": False})
                    log("INFO", "  #%d 拒绝 INVALID_FIELD(deviceId) eventId=%s" % (index, event_id))
                    continue
                if event.get("schemaVersion") not in SUPPORTED_SCHEMA_VERSIONS:
                    rejected.append({"eventId": event_id, "reason": "SCHEMA_UNSUPPORTED", "retryable": False})
                    log("INFO", "  #%d 拒绝 SCHEMA_UNSUPPORTED eventId=%s" % (index, event_id))
                    continue

                stored = EVENTS.get(event_id)
                if stored:
                    if stored["deviceId"] == device_id:
                        duplicates += 1
                        log("INFO", "  #%d 重复 eventId=%s" % (index, event_id))
                    else:
                        rejected.append({"eventId": event_id, "reason": "EVENT_ID_CONFLICT", "retryable": False})
                        log("INFO", "  #%d 拒绝 EVENT_ID_CONFLICT eventId=%s" % (index, event_id))
                    continue

                captured_at = event.get("capturedAt")
                if not isinstance(captured_at, (int, float)):
                    rejected.append({"eventId": event_id, "reason": "INVALID_FIELD", "retryable": False})
                    log("INFO", "  #%d 拒绝 INVALID_FIELD(capturedAt) eventId=%s" % (index, event_id))
                    continue
                if ts - int(captured_at) > TTL_MS:
                    rejected.append({"eventId": event_id, "reason": "EVENT_EXPIRED", "retryable": False})
                    log("INFO", "  #%d 拒绝 EVENT_EXPIRED eventId=%s" % (index, event_id))
                    continue

                if self._is_sensitive(event):
                    rejected.append({"eventId": event_id, "reason": "SENSITIVE_REJECTED", "retryable": False})
                    log("INFO", "  #%d 拒绝 SENSITIVE_REJECTED eventId=%s" % (index, event_id))
                    continue

                EVENTS[event_id] = {
                    "eventId": event_id,
                    "deviceId": device_id,
                    "packageName": event.get("packageName"),
                    "capturedAt": int(captured_at),
                    "receivedAt": ts,
                    "bodyQuality": event.get("bodyQuality"),
                    "seq": event.get("seq"),
                }
                accepted += 1
                log("INFO", "  #%d 受理 eventId=%s pkg=%s quality=%s" % (
                    index, event_id, event.get("packageName"), event.get("bodyQuality")))

            total = accepted + duplicates + len(rejected)
            if total != len(events):
                # 契约恒等式：任何分支遗漏都会在这里暴露
                raise ApiError(500, "INTERNAL_ERROR",
                               "invariant broken: %d != %d" % (total, len(events)))

            response = {
                "code": "OK",
                "accepted": accepted,
                "duplicates": duplicates,
                "rejected": rejected,
                "serverTime": ts,
                "configVersion": CONFIG_VERSION,
            }
            BATCHES[batch_id] = {
                "fingerprint": fingerprint,
                "deviceId": device_id,
                "response": response,
                "createdAt": ts,
            }

        log("INFO", "批次完成 batch=%s accepted=%d duplicates=%d rejected=%d 恒等式OK" % (
            batch_id, accepted, duplicates, len(rejected)))
        self._send_json(202, response)

    @staticmethod
    def _is_sensitive(event):
        if event.get("sensitive") is True:
            return True
        parts = [event.get("title"), event.get("text"), event.get("bigText")]
        for message in event.get("messages") or []:
            if isinstance(message, dict):
                parts.append(message.get("text"))
        for part in parts:
            if not isinstance(part, str):
                continue
            lowered = part.lower()
            for keyword in SENSITIVE_KEYWORDS:
                if keyword.lower() in lowered:
                    return True
        return False

    # -- 5. 配置下发 -------------------------------------------------------

    def _config(self, parsed):
        self._require_active_device()
        etag = '"%d"' % CONFIG_VERSION
        if self.headers.get("If-None-Match") == etag:
            log("INFO", "配置未变更，返回 304")
            self._send_empty(304, {"ETag": etag})
            return
        query = parse_qs(parsed.query)
        log("INFO", "下发配置 schemaVersion=%s clientVersion=%s" % (
            (query.get("schemaVersion") or ["-"])[0],
            (query.get("clientVersion") or ["-"])[0]))
        self._send_json(200, CONFIG_DOC, {"ETag": etag})

    # -- 6. 心跳 -----------------------------------------------------------

    def _heartbeat(self):
        device = self._require_active_device()
        device_id = device["deviceId"]
        body = self._json_body()
        if body.get("deviceId") != device_id:
            raise ApiError(400, "INVALID_PAYLOAD", "body.deviceId must equal X-Device-Id")

        ts = now_ms()
        with STATE_LOCK:
            last = device.get("lastHeartbeatAt", 0)
            device["lastHeartbeatAt"] = ts
            too_frequent = bool(last) and (ts - last) < HEARTBEAT_MIN_INTERVAL_MS

        if too_frequent:
            log("INFO", "心跳超频，静默丢弃并返回 204 device=%s 间隔=%dms" % (
                mask_device(device_id), ts - last))
            self._send_empty(204)
            return

        log("INFO", "心跳 device=%s nls=%s perm=%s queue=%s batteryIgnore=%s quality=%s" % (
            mask_device(device_id), body.get("nlsConnected"), body.get("permissionGranted"),
            body.get("queueDepth"), body.get("batteryOptimizationIgnored"),
            body.get("bodyQuality24h")))
        self._send_empty(204)

    # -- 7. 诊断样本 -------------------------------------------------------

    def _diagnostics(self):
        device = self._require_active_device()
        device_id = device["deviceId"]
        body = self._json_body()
        if body.get("deviceId") != device_id:
            raise ApiError(400, "INVALID_PAYLOAD", "body.deviceId must equal X-Device-Id")
        samples = body.get("samples")
        if not isinstance(samples, list) or not (1 <= len(samples) <= MAX_DIAG_SAMPLES):
            raise ApiError(400, "INVALID_PAYLOAD",
                           "samples must be an array of 1..%d" % MAX_DIAG_SAMPLES)

        forbidden = ("title", "text", "bigText", "messages")
        for index, sample in enumerate(samples):
            if not isinstance(sample, dict):
                raise ApiError(400, "INVALID_PAYLOAD", "sample #%d must be an object" % index)
            for field in forbidden:
                if field in sample:
                    raise ApiError(400, "INVALID_PAYLOAD",
                                   "sample #%d must not contain body field: %s" % (index, field))

        ts = now_ms()
        with STATE_LOCK:
            for sample in samples:
                SAMPLES.append({
                    "deviceId": device_id,
                    "sampleId": sample.get("sampleId"),
                    "category": sample.get("category"),
                    "packageName": sample.get("packageName"),
                    "receivedAt": ts,
                })
        log("INFO", "诊断样本 device=%s count=%d categories=%s" % (
            mask_device(device_id), len(samples), [s.get("category") for s in samples]))
        self._send_json(202, {"code": "OK", "accepted": len(samples), "serverTime": ts})

    # -- /_mock 控制面 -----------------------------------------------------

    def _handle_mock(self, method, path, parsed):
        if method == "GET" and path == "/_mock/health":
            self._send_json(200, {"ok": True, "serverTime": now_ms(), "contract": "v0.2"})
            return

        if method == "GET" and path == "/_mock/state":
            with STATE_LOCK:
                payload = {
                    "contract": "v0.2",
                    "authMode": "NO_TOKEN_VERIFY",
                    "configVersion": CONFIG_VERSION,
                    "deviceCount": len(DEVICES),
                    "batchCount": len(BATCHES),
                    "eventCount": len(EVENTS),
                    "sampleCount": len(SAMPLES),
                    "faults": dict(FAULTS),
                    "devices": [
                        {
                            "deviceId": d["deviceId"],
                            "status": d["status"],
                            "registerCount": d["registerCount"],
                            "firstIp": d.get("firstIp"),
                        }
                        for d in DEVICES.values()
                    ],
                }
            self._send_json(200, payload)
            return

        if method == "POST" and path == "/_mock/reset":
            with STATE_LOCK:
                DEVICES.clear()
                BATCHES.clear()
                EVENTS.clear()
                del SAMPLES[:]
                for key in FAULTS:
                    FAULTS[key] = 0 if isinstance(FAULTS[key], (int, float)) else ""
            log("WARN", "控制面：已清空全部内存状态与故障配置")
            self._send_json(200, {"ok": True, "serverTime": now_ms()})
            return

        if method == "POST" and path == "/_mock/fault":
            body = self._json_body()
            allowed = set(FAULTS.keys())
            unknown = [key for key in body if key not in allowed]
            if unknown:
                raise ApiError(400, "INVALID_PAYLOAD", "unknown fault keys: %s" % unknown)
            with STATE_LOCK:
                for key, value in body.items():
                    if key in ("latency_ms", "force_status"):
                        FAULTS[key] = int(value)
                    elif key in ("error_rate", "drop_rate"):
                        FAULTS[key] = max(0.0, min(1.0, float(value)))
                    else:
                        FAULTS[key] = str(value)
                snapshot = dict(FAULTS)
            log("WARN", "控制面：故障配置更新 %s" % snapshot)
            self._send_json(200, {"ok": True, "faults": snapshot})
            return

        if method == "POST" and path == "/_mock/device/status":
            body = self._json_body()
            device_id = body.get("deviceId")
            status = body.get("status")
            if status not in ("ACTIVE", "DISABLED"):
                raise ApiError(400, "INVALID_PAYLOAD", "status must be ACTIVE or DISABLED")
            with STATE_LOCK:
                device = DEVICES.get(device_id)
                if not device:
                    raise ApiError(404, "NOT_FOUND", "device not registered")
                device["status"] = status
            log("WARN", "控制面：设备 %s 状态改为 %s" % (mask_device(device_id), status))
            self._send_json(200, {"ok": True, "deviceId": device_id, "status": status})
            return

        if method == "GET" and path == "/_mock/events":
            query = parse_qs(parsed.query)
            device_id = (query.get("deviceId") or [None])[0]
            limit = int((query.get("limit") or ["100"])[0])
            with STATE_LOCK:
                rows = [row for row in EVENTS.values()
                        if device_id is None or row["deviceId"] == device_id]
            rows.sort(key=lambda row: row["receivedAt"])
            self._send_json(200, {"total": len(rows), "events": rows[-limit:]})
            return

        raise ApiError(404, "NOT_FOUND", "unknown mock endpoint: %s %s" % (method, path))


HELP_TEXT = """REQ-001 平台侧 Mock 服务（契约 v0.2 / 设备侧接口免 token）

业务端点
  POST /v1/device/register
  POST /v1/notify/events
  GET  /v1/config
  POST /v1/device/heartbeat
  POST /v1/diagnostics/samples

控制面
  GET  /_mock/health
  GET  /_mock/state
  POST /_mock/reset
  POST /_mock/fault            {"latency_ms":800,"error_rate":0.2,"force_status":503,"drop_rate":0.05}
  POST /_mock/device/status    {"deviceId":"...","status":"DISABLED"}
  GET  /_mock/events?deviceId=...&limit=100

所有接口只需 X-Device-Id（32 位小写 hex），不校验 Authorization。
"""


def parse_args(argv):
    parser = argparse.ArgumentParser(description="REQ-001 平台侧 Mock 服务（契约 v0.2）")
    parser.add_argument("--host", default="0.0.0.0", help="监听地址，默认 0.0.0.0")
    parser.add_argument("--port", type=int, default=8080, help="监听端口，默认 8080")
    parser.add_argument("--quiet", action="store_true", help="只打印请求摘要，不打印逐条事件")
    return parser.parse_args(argv)


def main(argv=None):
    global VERBOSE
    args = parse_args(argv if argv is not None else sys.argv[1:])
    VERBOSE = not args.quiet

    server = ThreadingHTTPServer((args.host, args.port), Handler)
    server.daemon_threads = True

    log("INFO", "=" * 72)
    log("INFO", " REQ-001 平台侧 Mock 服务  v0.2")
    log("INFO", " 监听: http://%s:%d" % (args.host, args.port))
    log("INFO", " 鉴权: 设备侧接口全部免 token，仅校验 X-Device-Id")
    log("INFO", " 控制面: /_mock/health /_mock/state /_mock/fault /_mock/reset")
    log("INFO", "=" * 72)

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        log("WARN", "收到 Ctrl+C，正在关闭 Mock 服务")
    finally:
        server.shutdown()
        server.server_close()
        log("INFO", "Mock 服务已停止")


if __name__ == "__main__":
    main()
