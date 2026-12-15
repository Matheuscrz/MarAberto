import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'package:flutter/foundation.dart';
import 'package:mobile/app/config.dart';

/// Exception representing an HTTP or RFC 9457 Problem Details error.
class ApiException implements Exception {
  ApiException({
    required this.statusCode,
    required this.message,
    this.problemType,
  });

  final int statusCode;
  final String message;
  final String? problemType;

  bool get isUnauthorized => statusCode == 401 || statusCode == 403;

  @override
  String toString() => message;
}

/// Lightweight native HTTP client built on `dart:io` (no external HTTP packages).
///
/// O access token fica apenas em memória (ADR-012) e é anexado como
/// `Authorization: Bearer` em toda requisição autenticada.
class ApiClient {
  ApiClient({String? baseUrl}) : baseUrl = baseUrl ?? AppConfig.apiBaseUrl;

  final String baseUrl;
  final HttpClient _http = HttpClient()
    ..connectionTimeout = const Duration(seconds: 8)
    ..idleTimeout = const Duration(seconds: 30)
    ..maxConnectionsPerHost = 6;

  String? _accessToken;
  VoidCallback? onUnauthorized;

  String? get accessToken => _accessToken;

  set accessToken(String? token) {
    _accessToken = (token == null || token.isEmpty) ? null : token;
  }

  Uri resolveUri(String path) {
    final Uri uri;
    if (path.startsWith('http://') || path.startsWith('https://')) {
      uri = Uri.parse(path);
    } else {
      final normalized = path.startsWith('/') ? path : '/$path';
      uri = Uri.parse('$baseUrl$normalized');
    }
    if (kReleaseMode && uri.scheme != 'https') {
      throw StateError('Tráfego HTTP em texto claro bloqueado em release.');
    }
    return uri;
  }

  void close({bool force = false}) {
    _http.close(force: force);
  }

  Uri resolveMediaUrl(String path) => resolveUri(path);

  Future<dynamic> getJson(
    String path, {
    Duration timeout = const Duration(seconds: 10),
  }) async {
    return _send('GET', path, timeout: timeout);
  }

  Future<dynamic> postJson(
    String path, {
    Map<String, dynamic>? body,
    Duration timeout = const Duration(seconds: 10),
  }) async {
    return _send('POST', path, body: body, timeout: timeout);
  }

  Future<dynamic> putJson(
    String path, {
    Map<String, dynamic>? body,
    Duration timeout = const Duration(seconds: 10),
  }) async {
    return _send('PUT', path, body: body, timeout: timeout);
  }

  Future<dynamic> patchJson(
    String path, {
    Map<String, dynamic>? body,
    Duration timeout = const Duration(seconds: 10),
  }) async {
    return _send('PATCH', path, body: body, timeout: timeout);
  }

  Future<dynamic> deleteJson(
    String path, {
    Map<String, dynamic>? body,
    Duration timeout = const Duration(seconds: 10),
  }) async {
    return _send('DELETE', path, body: body, timeout: timeout);
  }

  Future<dynamic> _send(
    String method,
    String path, {
    Map<String, dynamic>? body,
    required Duration timeout,
  }) async {
    try {
      final request =
          await _http.openUrl(method, resolveUri(path)).timeout(timeout);
      request.headers.set(HttpHeaders.acceptHeader, 'application/json');
      final token = _accessToken;
      if (token != null) {
        request.headers.set(HttpHeaders.authorizationHeader, 'Bearer $token');
      }
      if (body != null) {
        request.headers.contentType = ContentType.json;
        request.add(utf8.encode(jsonEncode(body)));
      }
      final response = await request.close().timeout(timeout);
      final raw =
          await response.transform(utf8.decoder).join().timeout(timeout);

      if (response.statusCode == HttpStatus.noContent || raw.trim().isEmpty) {
        if (response.statusCode >= 400) {
          _maybeNotifyUnauthorized(response.statusCode);
          throw ApiException(
            statusCode: response.statusCode,
            message: _fallbackMessage(response.statusCode),
          );
        }
        return null;
      }

      dynamic decoded;
      try {
        decoded = jsonDecode(raw);
      } on FormatException {
        decoded = null;
      }

      if (response.statusCode >= 400) {
        _maybeNotifyUnauthorized(response.statusCode);
        final detail = decoded is Map<String, dynamic>
            ? (decoded['detail'] ?? decoded['title'] ?? _fallbackMessage(response.statusCode)).toString()
            : _fallbackMessage(response.statusCode);
        throw ApiException(
          statusCode: response.statusCode,
          message: detail,
          problemType:
              decoded is Map<String, dynamic> ? decoded['type']?.toString() : null,
        );
      }
      return decoded;
    } on ApiException {
      rethrow;
    } on TimeoutException {
      throw ApiException(
        statusCode: 408,
        message: 'Tempo de conexão esgotado. Verifique sua internet.',
      );
    } on SocketException {
      throw ApiException(
        statusCode: 503,
        message: 'Sem conexão com o servidor do MarAberto.',
      );
    } on HandshakeException {
      throw ApiException(
        statusCode: 503,
        message: 'Não foi possível estabelecer uma conexão segura.',
      );
    }
  }

  void _maybeNotifyUnauthorized(int statusCode) {
    if (statusCode == 401) {
      onUnauthorized?.call();
    }
  }

  static String _fallbackMessage(int statusCode) {
    switch (statusCode) {
      case 400:
        return 'Dados inválidos. Revise as informações e tente novamente.';
      case 401:
        return 'Sessão expirada. Entre novamente.';
      case 403:
        return 'Você não tem permissão para esta ação.';
      case 404:
        return 'Registro não encontrado.';
      case 409:
        return 'Este registro já foi alterado por outra pessoa. Atualize a lista.';
      case 429:
        return 'Muitas tentativas. Aguarde alguns instantes.';
      default:
        return statusCode >= 500
            ? 'O servidor não conseguiu concluir a ação. Tente novamente.'
            : 'Erro HTTP $statusCode.';
    }
  }
}

/// Compatível com `VoidCallback` do Flutter sem importar widgets no cliente HTTP.
typedef VoidCallback = void Function();
