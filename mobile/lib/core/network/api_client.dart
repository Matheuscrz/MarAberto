import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';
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
  ApiClient({String? baseUrl, Set<String>? pinnedCertSha256s})
      : baseUrl = baseUrl ?? AppConfig.apiBaseUrl,
        _pinnedCertSha256s = pinnedCertSha256s ?? AppConfig.pinnedCertSha256s {
    _baseHost = Uri.tryParse(this.baseUrl)?.host ?? '';
    _http = _buildHttpClient();
  }

  final String baseUrl;
  final Set<String> _pinnedCertSha256s;
  late final String _baseHost;
  late final HttpClient _http;

  HttpClient _buildHttpClient() {
    final bool hasPins = _pinnedCertSha256s.isNotEmpty;
    final HttpClient client = hasPins
        ? HttpClient(context: SecurityContext(withTrustedRoots: false))
        : HttpClient();
    client
      ..connectionTimeout = const Duration(seconds: 8)
      ..idleTimeout = const Duration(seconds: 30)
      ..maxConnectionsPerHost = 6;
    if (hasPins) {
      client.badCertificateCallback =
          (X509Certificate cert, String host, int port) {
        if (_baseHost.isEmpty || host != _baseHost) {
          return false;
        }
        final now = DateTime.now().toUtc();
        if (now.isBefore(cert.startValidity.toUtc()) ||
            now.isAfter(cert.endValidity.toUtc())) {
          return false;
        }
        final digest = base64Encode(_sha256(cert.der));
        return _pinnedCertSha256s.contains(digest);
      };
    }
    return client;
  }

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
      final uri = resolveUri(path);
      final request = await _http.openUrl(method, uri).timeout(timeout);
      request.headers.set(HttpHeaders.acceptHeader, 'application/json');
      final token = _accessToken;
      if (token != null && (_baseHost.isEmpty || uri.host == _baseHost)) {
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
    } on TlsException {
      throw ApiException(
        statusCode: 503,
        message: 'Não foi possível estabelecer uma conexão segura.',
      );
    } on HttpException {
      throw ApiException(
        statusCode: 503,
        message: 'A conexão com o servidor foi interrompida. Tente novamente.',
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

/// Implementação nativa de SHA-256 (FIPS 180-4) sem dependências externas,
/// usada para certificate pinning sobre `X509Certificate.der`.
Uint8List _sha256(Uint8List data) {
  const k = <int>[
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
  ];
  int h0 = 0x6a09e667, h1 = 0xbb67ae85, h2 = 0x3c6ef372, h3 = 0xa54ff53a;
  int h4 = 0x510e527f, h5 = 0x9b05688c, h6 = 0x1f83d9ab, h7 = 0x5be0cd19;

  int rotr(int x, int n) => ((x & 0xffffffff) >>> n) | ((x << (32 - n)) & 0xffffffff);

  final bitLen = data.length * 8;
  final paddedLen = ((data.length + 9 + 63) ~/ 64) * 64;
  final padded = Uint8List(paddedLen)..setAll(0, data);
  padded[data.length] = 0x80;
  final bd = ByteData.sublistView(padded);
  bd.setUint32(paddedLen - 8, (bitLen ~/ 0x100000000) & 0xffffffff);
  bd.setUint32(paddedLen - 4, bitLen & 0xffffffff);

  final w = Uint32List(64);
  for (int offset = 0; offset < paddedLen; offset += 64) {
    for (int i = 0; i < 16; i++) {
      w[i] = bd.getUint32(offset + i * 4);
    }
    for (int i = 16; i < 64; i++) {
      final s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3);
      final s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10);
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) & 0xffffffff;
    }
    int a = h0, b = h1, c = h2, d = h3, e = h4, f = h5, g = h6, h = h7;
    for (int i = 0; i < 64; i++) {
      final s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
      final ch = (e & f) ^ ((~e & 0xffffffff) & g);
      final temp1 = (h + s1 + ch + k[i] + w[i]) & 0xffffffff;
      final s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
      final maj = (a & b) ^ (a & c) ^ (b & c);
      final temp2 = (s0 + maj) & 0xffffffff;
      h = g;
      g = f;
      f = e;
      e = (d + temp1) & 0xffffffff;
      d = c;
      c = b;
      b = a;
      a = (temp1 + temp2) & 0xffffffff;
    }
    h0 = (h0 + a) & 0xffffffff;
    h1 = (h1 + b) & 0xffffffff;
    h2 = (h2 + c) & 0xffffffff;
    h3 = (h3 + d) & 0xffffffff;
    h4 = (h4 + e) & 0xffffffff;
    h5 = (h5 + f) & 0xffffffff;
    h6 = (h6 + g) & 0xffffffff;
    h7 = (h7 + h) & 0xffffffff;
  }

  final out = Uint8List(32);
  final outBd = ByteData.sublistView(out);
  outBd.setUint32(0, h0);
  outBd.setUint32(4, h1);
  outBd.setUint32(8, h2);
  outBd.setUint32(12, h3);
  outBd.setUint32(16, h4);
  outBd.setUint32(20, h5);
  outBd.setUint32(24, h6);
  outBd.setUint32(28, h7);
  return out;
}
