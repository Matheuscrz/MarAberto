import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:mobile/core/models/operator_models.dart';

/// Sessão persistida localmente pelo tempo de validade do JWT.
class StoredSession {
  const StoredSession({required this.accessToken, required this.user});

  final String accessToken;
  final OperatorUser user;
}

/// Contrato de armazenamento seguro de sessão (Android KeyStore / memória em testes).
abstract class SessionStorage {
  Future<StoredSession?> read();
  Future<void> write(StoredSession session);
  Future<void> clear();
}

/// Optional biometric unlock for the session saved on this device.
abstract class BiometricAccess {
  Future<bool> isAvailable();
  Future<bool> isEnabled();
  Future<void> setEnabled(bool enabled);
  Future<bool> authenticate({required String reason});
}

class NativeBiometricAccess implements BiometricAccess {
  const NativeBiometricAccess();

  static const MethodChannel _channel = MethodChannel(
    'org.maraberto.app/biometric_access',
  );

  @override
  Future<bool> isAvailable() async {
    try {
      return await _channel.invokeMethod<bool>('isAvailable') ?? false;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }

  @override
  Future<bool> isEnabled() async {
    try {
      return await _channel.invokeMethod<bool>('isEnabled') ?? false;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }

  @override
  Future<void> setEnabled(bool enabled) async {
    try {
      await _channel.invokeMethod<void>('setEnabled', {'enabled': enabled});
    } on MissingPluginException {
      // Testes/desktop sem canal nativo.
    } on PlatformException {
      // Ignora falha de persistência de preferência biométrica.
    }
  }

  @override
  Future<bool> authenticate({required String reason}) async {
    try {
      return await _channel.invokeMethod<bool>('authenticate', {
            'reason': reason,
          }) ??
          false;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }
}

/// Extrai a data de expiração (`exp`) de um JWT sem validar assinatura.
DateTime? parseJwtExpiry(String token) {
  final parts = token.split('.');
  if (parts.length != 3) return null;
  try {
    final normalized = base64Url.normalize(parts[1]);
    final payload = jsonDecode(utf8.decode(base64Url.decode(normalized)));
    if (payload is! Map<String, dynamic>) return null;
    final exp = payload['exp'];
    if (exp is num) {
      return DateTime.fromMillisecondsSinceEpoch(
        exp.toInt() * 1000,
        isUtc: true,
      );
    }
    return null;
  } catch (_) {
    return null;
  }
}

/// Indica se o JWT ainda está válido com uma pequena folga de segurança.
bool isJwtActive(
  String token, {
  DateTime? now,
  Duration leeway = const Duration(seconds: 15),
}) {
  if (token.trim().isEmpty) return false;
  final expiry = parseJwtExpiry(token);
  if (expiry == null) return false;
  final clock = (now ?? DateTime.now()).toUtc();
  return expiry.isAfter(clock.add(leeway));
}

/// Armazena o JWT cifrado no Android KeyStore / iOS Keychain via MethodChannel nativo.
class NativeSessionStorage implements SessionStorage {
  const NativeSessionStorage();

  static const MethodChannel _channel = MethodChannel(
    'org.maraberto.app/session_storage',
  );

  @override
  Future<StoredSession?> read() async {
    try {
      final raw = await _channel.invokeMethod<String>('read');
      if (raw == null || raw.isEmpty) return null;
      final decoded = jsonDecode(raw);
      if (decoded is! Map<String, dynamic>) {
        await clear();
        return null;
      }
      final token = (decoded['accessToken'] ?? '').toString();
      final userJson = decoded['user'];
      if (token.isEmpty || userJson is! Map<String, dynamic>) {
        await clear();
        return null;
      }
      if (!isJwtActive(token)) {
        await clear();
        return null;
      }
      return StoredSession(
        accessToken: token,
        user: OperatorUser.fromJson(userJson),
      );
    } on MissingPluginException {
      return null;
    } on PlatformException {
      return null;
    } catch (_) {
      await clear();
      return null;
    }
  }

  @override
  Future<void> write(StoredSession session) async {
    try {
      final payload = jsonEncode({
        'accessToken': session.accessToken,
        'user': session.user.toJson(),
      });
      await _channel.invokeMethod<void>('write', {'payload': payload});
    } on MissingPluginException {
      // Testes/desktop sem canal nativo.
    } on PlatformException {
      // Falha silenciosa: a sessão segue em memória.
    }
  }

  @override
  Future<void> clear() async {
    try {
      await _channel.invokeMethod<void>('clear');
    } on MissingPluginException {
      // Testes/desktop.
    } on PlatformException {
      // Ignora.
    }
  }
}
