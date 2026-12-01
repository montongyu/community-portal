import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:http/http.dart' as http;

import '../config/portal_config.dart';
import '../models/portal_models.dart';

/// Typed exception representing an HTTP or protocol error from the backend API.
class ApiException implements Exception {
  /// Creates an [ApiException] with status code, optional domain [code], and localized [message].
  const ApiException({
    required this.statusCode,
    required this.code,
    required this.message,
    this.payload = const <String, Object?>{},
    this.isNetworkError = false,
  });

  /// HTTP status code (`0` when no HTTP response was received).
  final int statusCode;

  /// Backend problem code (for example `SESSION_EXPIRED` or `CONFLICT`).
  final String code;

  /// Human-readable message suitable for display in UI banners.
  final String message;

  /// Raw response payload for conflict or current-fee inspection.
  final Map<String, Object?> payload;

  /// Whether the failure occurred at transport/timeout level before an HTTP response arrived.
  final bool isNetworkError;

  /// Whether the session has expired (`401` or `SESSION_EXPIRED`).
  bool get isSessionExpired => statusCode == 401 || code == 'SESSION_EXPIRED';

  /// Whether the outcome on the server may be unknown (transport failure or `5xx`).
  bool get isUnknownOutcome => isNetworkError || statusCode >= 500;

  @override
  String toString() => 'ApiException($statusCode, $code, $message)';
}

/// Stateless REST & multipart client communicating with `/api/mobile/v1`.
class PortalApiClient {
  /// Creates a [PortalApiClient] backed by an injectable [http.Client].
  PortalApiClient({
    required String baseUrl,
    http.Client? httpClient,
    Duration timeout = const Duration(seconds: 8),
  }) : _baseUrl = _normalizeOrigin(baseUrl),
       _client = httpClient ?? http.Client(),
       _ownsClient = httpClient == null,
       _timeout = timeout;

  final http.Client _client;
  final bool _ownsClient;
  final Duration _timeout;
  String _baseUrl;
  String? _sessionCookie;

  /// Current normalized backend origin URL.
  String get baseUrl => _baseUrl;

  /// Current `JSESSIONID` cookie value, if signed in.
  String? get sessionCookie => _sessionCookie;

  /// Updates the active backend origin and optionally clears an incompatible cookie.
  void configure({required String baseUrl, String? sessionCookie}) {
    _baseUrl = _normalizeOrigin(baseUrl);
    _sessionCookie = sessionCookie;
  }

  /// Restores a previously saved session cookie.
  void restoreSessionCookie(String? cookie) {
    _sessionCookie = (cookie != null && cookie.isNotEmpty) ? cookie : null;
  }

  /// Fetches `/api/mobile/v1/session` and returns the parsed [UserProfile].
  Future<UserProfile> fetchSession() async {
    final Map<String, Object?> data = await getJson('/session');
    return UserProfile.fromJson(data);
  }

  /// Fetches `/api/mobile/v1/registration/options`.
  Future<Map<String, Object?>> fetchRegistrationOptions() => getJson('/registration/options');

  /// Signs in using `/api/mobile/v1/login` form-urlencoded and loads session profile.
  Future<UserProfile> login({required String username, required String password}) async {
    final String body =
        'username=${Uri.encodeQueryComponent(username.trim())}&password=${Uri.encodeQueryComponent(password)}';
    await _sendBytes(
      path: '/login',
      method: 'POST',
      body: utf8.encode(body),
      contentType: 'application/x-www-form-urlencoded',
    );
    return fetchSession();
  }

  /// Registers a new community account and returns either profile data or review notice.
  Future<Map<String, Object?>> register(Map<String, Object?> fields) =>
      postJson('/register', fields);

  /// Sends a `PUT` JSON request with automatic CSRF protection.
  Future<Map<String, Object?>> putJson(String path, Map<String, Object?> payload) =>
      postJson(path, payload, method: 'PUT');

  /// Sends a `DELETE` JSON request with automatic CSRF protection.
  Future<Map<String, Object?>> deleteJson(
    String path, [
    Map<String, Object?> payload = const <String, Object?>{},
  ]) => postJson(path, payload, method: 'DELETE');

  /// Signs out cleanly via `/api/mobile/v1/logout` and clears local session cookie.
  Future<void> logout() async {
    try {
      await postJson('/logout', const <String, Object?>{});
    } finally {
      _sessionCookie = null;
    }
  }

  /// Updates the server-persisted appearance preferences (`LIGHT`/`DARK`/`SYSTEM` + hue).
  Future<void> updateAppearance({required PortalThemeMode mode, required int? themeHue}) async {
    final StringBuffer body = StringBuffer('mode=${Uri.encodeQueryComponent(mode.apiValue)}');
    if (themeHue != null) {
      body.write('&hue=$themeHue');
    }
    await _sendBytes(
      path: '/account/appearance',
      method: 'POST',
      apiPrefix: '',
      body: utf8.encode(body.toString()),
      contentType: 'application/x-www-form-urlencoded',
    );
  }

  /// Sends a `GET` request returning a typed JSON object.
  Future<Map<String, Object?>> getJson(String path) async {
    final Uint8List bytes = await _sendBytes(path: path, method: 'GET');
    if (bytes.isEmpty) {
      return <String, Object?>{};
    }
    final Object? decoded = jsonDecode(utf8.decode(bytes));
    return asJsonMap(decoded);
  }

  /// Sends a JSON `POST`, `PUT`, `PATCH`, or `DELETE` request with automatic CSRF protection.
  Future<Map<String, Object?>> postJson(
    String path,
    Map<String, Object?> payload, {
    String method = 'POST',
  }) async {
    final Uint8List bytes = await _sendBytes(
      path: path,
      method: method,
      body: utf8.encode(jsonEncode(payload)),
      contentType: 'application/json',
    );
    if (bytes.isEmpty) {
      return <String, Object?>{};
    }
    final Object? decoded = jsonDecode(utf8.decode(bytes));
    return asJsonMap(decoded);
  }

  /// Submits a multipart form with optional file bytes and automatic CSRF protection.
  Future<Map<String, Object?>> postMultipart({
    required String path,
    required Map<String, String> fields,
    String? fileField,
    String? filename,
    Uint8List? fileBytes,
  }) async {
    final Map<String, String> csrf = await _fetchCsrf();
    final Uri uri = _resolveUri('/api/mobile/v1$path');
    final http.MultipartRequest request = http.MultipartRequest('POST', uri);
    if (_sessionCookie != null) {
      request.headers['Cookie'] = 'JSESSIONID=$_sessionCookie';
    }
    final String? csrfHeader = csrf['header'];
    final String? csrfToken = csrf['token'];
    if (csrfHeader != null && csrfToken != null && csrfHeader.isNotEmpty) {
      request.headers[csrfHeader] = csrfToken;
    }
    request.headers['Accept'] = 'application/json';
    request.fields.addAll(fields);
    if (fileField != null && fileBytes != null) {
      request.files.add(
        http.MultipartFile.fromBytes(fileField, fileBytes, filename: filename ?? 'upload.jpg'),
      );
    }
    try {
      final http.StreamedResponse streamed = await _client.send(request).timeout(_timeout);
      final http.Response response = await http.Response.fromStream(streamed).timeout(_timeout);
      _captureCookies(response.headers);
      if (response.statusCode < 200 || response.statusCode >= 300) {
        throw _decodeError(response.statusCode, response.bodyBytes);
      }
      if (response.bodyBytes.isEmpty) {
        return <String, Object?>{};
      }
      return asJsonMap(jsonDecode(utf8.decode(response.bodyBytes)));
    } on ApiException {
      rethrow;
    } on Exception {
      throw const ApiException(
        statusCode: 0,
        code: 'NETWORK_ERROR',
        message: '提交结果未知。请先刷新列表核对；如未查到，可保留原内容重试同一笔提交。',
        isNetworkError: true,
      );
    }
  }

  /// Downloads raw authenticated bytes (for repair photos, meal photos, and receipts).
  Future<Uint8List> fetchBytes(String path) =>
      _sendBytes(path: path, method: 'GET', accept: 'image/*, application/json');

  /// Closes the owned HTTP client when no longer needed.
  void dispose() {
    if (_ownsClient) {
      _client.close();
    }
  }

  Future<Map<String, String>> _fetchCsrf() async {
    final Uint8List bytes = await _sendBytes(path: '/csrf', method: 'GET');
    final Map<String, Object?> map = asJsonMap(jsonDecode(utf8.decode(bytes)));
    return <String, String>{'header': jsonString(map, 'header'), 'token': jsonString(map, 'token')};
  }

  Future<Uint8List> _sendBytes({
    required String path,
    required String method,
    String apiPrefix = '/api/mobile/v1',
    List<int>? body,
    String? contentType,
    String accept = 'application/json',
  }) async {
    final Map<String, String>? csrf = method == 'GET' ? null : await _fetchCsrf();
    final Uri uri = _resolveUri('$apiPrefix$path');
    final Map<String, String> headers = <String, String>{'Accept': accept};
    if (_sessionCookie != null) {
      headers['Cookie'] = 'JSESSIONID=$_sessionCookie';
    }
    if (csrf != null) {
      final String h = csrf['header'] ?? '';
      final String t = csrf['token'] ?? '';
      if (h.isNotEmpty && t.isNotEmpty) {
        headers[h] = t;
      }
    }
    if (body != null && contentType != null) {
      headers['Content-Type'] = contentType;
    }
    try {
      final http.Response response = await switch (method) {
        'GET' => _client.get(uri, headers: headers).timeout(_timeout),
        'DELETE' => _client.delete(uri, headers: headers, body: body).timeout(_timeout),
        'PUT' => _client.put(uri, headers: headers, body: body).timeout(_timeout),
        'PATCH' => _client.patch(uri, headers: headers, body: body).timeout(_timeout),
        _ => _client.post(uri, headers: headers, body: body).timeout(_timeout),
      };
      _captureCookies(response.headers);
      if (response.statusCode < 200 || response.statusCode >= 300) {
        throw _decodeError(response.statusCode, response.bodyBytes);
      }
      return response.statusCode == 204 ? Uint8List(0) : response.bodyBytes;
    } on ApiException {
      rethrow;
    } on Exception {
      throw const ApiException(
        statusCode: 0,
        code: 'NETWORK_ERROR',
        message: '暂时无法连接服务器，请检查网络或服务地址后重试。',
        isNetworkError: true,
      );
    }
  }

  Uri _resolveUri(String pathAndQuery) {
    if (_baseUrl.isEmpty) {
      throw const ApiException(
        statusCode: 0,
        code: 'NO_ENDPOINT',
        message: '未配置有效的后端服务地址。',
        isNetworkError: true,
      );
    }
    return Uri.parse('$_baseUrl$pathAndQuery');
  }

  void _captureCookies(Map<String, String> headers) {
    for (final MapEntry<String, String> entry in headers.entries) {
      if (entry.key.toLowerCase() != 'set-cookie') {
        continue;
      }
      final RegExpMatch? match = RegExp(r'JSESSIONID=([^;,\s]+)').firstMatch(entry.value);
      if (match != null) {
        final String? parsed = match.group(1);
        _sessionCookie = (parsed != null && parsed.isNotEmpty) ? parsed : null;
      }
    }
  }

  ApiException _decodeError(int statusCode, Uint8List bytes) {
    Map<String, Object?> payload = const <String, Object?>{};
    try {
      if (bytes.isNotEmpty) {
        payload = asJsonMap(jsonDecode(utf8.decode(bytes)));
      }
    } on FormatException {
      // Non-JSON error bodies fall back to status defaults.
    }
    final String code = jsonString(payload, 'code');
    final String msg = jsonString(payload, 'message');
    final String fallback = statusCode == 401 ? '登录状态已失效，请重新登录。' : '服务器无法完成操作，请稍后重试。';
    return ApiException(
      statusCode: statusCode,
      code: code.isNotEmpty ? code : (statusCode == 401 ? 'SESSION_EXPIRED' : 'HTTP_$statusCode'),
      message: msg.isNotEmpty ? msg : fallback,
      payload: payload,
    );
  }

  static String _normalizeOrigin(String raw) {
    final String trimmed = raw.trim();
    if (trimmed.isEmpty) {
      return '';
    }
    return trimmed.endsWith('/') ? trimmed.substring(0, trimmed.length - 1) : trimmed;
  }
}
