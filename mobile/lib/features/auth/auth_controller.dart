import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:mobile/core/location/shift_lease_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/notifications/push_service.dart';
import 'package:mobile/core/offline/offline_queue.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/auth/session_storage.dart';

/// Authenticated operator session kept strictly in memory (LGPD / ADR-012).
class OperatorSession {
  const OperatorSession({required this.accessToken, required this.user});

  final String accessToken;
  final OperatorUser user;

  String get displayName => user.name;
  String get username => user.email ?? user.badgeNumber ?? user.name;
  String get role => user.role;
  String get roleLabel => user.roleLabel;
  String? get badgeNumber => user.badgeNumber;
  bool get mustChangePassword => user.mustChangePassword;
  bool get mfaEnabled => user.mfaEnabled;

  String get initials {
    final parts = displayName.trim().split(RegExp(r'\s+'));
    if (parts.isEmpty || parts.first.isEmpty) {
      return 'OP';
    }
    if (parts.length == 1) return parts.first[0].toUpperCase();
    return '${parts.first[0]}${parts.last[0]}'.toUpperCase();
  }
}

class AuthController extends ChangeNotifier {
  AuthController({
    OperatorApi? api,
    SessionStorage? storage,
    BiometricAccess? biometricAccess,
  }) : api = api ?? OperatorApi(),
       _storage = storage ?? const NativeSessionStorage(),
       _biometricAccess = biometricAccess ?? const NativeBiometricAccess() {
    this.api.client.onUnauthorized = _handleUnauthorized;
  }

  final OperatorApi api;
  final SessionStorage _storage;
  final BiometricAccess _biometricAccess;
  OperatorSession? _session;
  String? _mfaChallengeToken;
  bool _restored = false;
  bool _biometricAvailable = false;
  bool _biometricEnabled = false;
  bool _biometricLocked = false;

  OperatorSession? get session => _session;
  bool get biometricAvailable => _biometricAvailable;
  bool get biometricEnabled => _biometricEnabled;
  bool get biometricLocked => _biometricLocked;
  OperatorUser? get user => _session?.user;
  bool get isAuthenticated => _session != null;
  bool get mfaPending => _mfaChallengeToken != null;
  String? get mfaChallengeToken => _mfaChallengeToken;
  bool get restored => _restored;

  /// Restaura a sessão salva localmente enquanto o JWT ainda estiver válido.
  Future<bool> restoreSession() async {
    if (_session != null) return true;
    _restored = true;
    await refreshBiometricSettings();
    if (_biometricEnabled) {
      _biometricLocked = true;
      notifyListeners();
      final unlocked = await _biometricAccess.authenticate(
        reason: 'Desbloquear acesso à operação MarAberto',
      );
      if (!unlocked) return false;
      _biometricLocked = false;
    }

    final stored = await _storage.read();
    if (stored == null || !isJwtActive(stored.accessToken)) {
      await _clearStoredAccess();
      notifyListeners();
      return false;
    }
    if (stored.user.role.toUpperCase() != 'LIFEGUARD') {
      await _clearStoredAccess();
      notifyListeners();
      return false;
    }
    api.client.accessToken = stored.accessToken;
    _session = OperatorSession(
      accessToken: stored.accessToken,
      user: stored.user,
    );
    notifyListeners();
    try {
      await refreshProfile();
    } on ApiException catch (error) {
      if (error.isUnauthorized) {
        return false;
      }
      // Erro transitório: mantém a sessão local até a próxima chamada.
    } catch (_) {
      // Sem rede no boot: mantém a sessão local dentro da validade do JWT.
    }
    return isAuthenticated;
  }

  Future<void> refreshBiometricSettings() async {
    _biometricAvailable = await _biometricAccess.isAvailable();
    _biometricEnabled = await _biometricAccess.isEnabled();
    notifyListeners();
  }

  Future<bool> setBiometricEnabled(bool enabled) async {
    if (_session == null) return false;
    if (enabled) {
      _biometricAvailable = await _biometricAccess.isAvailable();
      if (!_biometricAvailable) return false;
      final verified = await _biometricAccess.authenticate(
        reason: 'Confirmar biometria para desbloquear o MarAberto',
      );
      if (!verified) return false;
    }
    await _biometricAccess.setEnabled(enabled);
    _biometricEnabled = enabled;
    notifyListeners();
    return true;
  }

  Future<void> _clearStoredAccess() async {
    final wasBiometricEnabled = _biometricEnabled;
    _biometricLocked = false;
    _biometricEnabled = false;
    if (wasBiometricEnabled) await _biometricAccess.setEnabled(false);
    await _storage.clear();
  }

  /// Login por identificador (e-mail, CPF ou matrícula).
  ///
  /// Retorna `true` quando a sessão foi aberta e `false` quando o servidor
  /// pediu o segundo fator (guarde `mfaPending` e chame [verifyMfa]).
  Future<bool> login({
    required String identifier,
    required String password,
  }) async {
    final data = await api.login(identifier: identifier, password: password);
    if (data['mfaRequired'] == true && data['mfaChallengeToken'] != null) {
      _mfaChallengeToken = data['mfaChallengeToken'].toString();
      notifyListeners();
      return false;
    }
    _applySessionResponse(data);
    return true;
  }

  Future<void> verifyMfa(String code, {bool trustDevice = false}) async {
    final challenge = _mfaChallengeToken;
    if (challenge == null) {
      throw ApiException(statusCode: 400, message: 'Desafio MFA expirado.');
    }
    final data = await api.verifyMfa(
      challengeToken: challenge,
      code: code,
      trustDevice: trustDevice,
    );
    _mfaChallengeToken = null;
    _applySessionResponse(data);
  }

  Future<void> requestMfaRecovery() async {
    final challenge = _mfaChallengeToken;
    if (challenge == null) {
      throw ApiException(statusCode: 400, message: 'Desafio MFA expirado.');
    }
    await api.requestMfaRecovery(challenge);
  }

  void cancelMfa() {
    _mfaChallengeToken = null;
    notifyListeners();
  }

  /// Recarrega os dados do operador (`/auth/me`), por exemplo após ativar MFA.
  Future<void> refreshProfile() async {
    if (_session == null) return;
    final fresh = await api.me();
    final updated = OperatorSession(
      accessToken: _session!.accessToken,
      user: fresh,
    );
    _session = updated;
    unawaited(
      _storage.write(
        StoredSession(accessToken: updated.accessToken, user: fresh),
      ),
    );
    notifyListeners();
  }

  Future<void> changePassword({
    required String currentPassword,
    required String newPassword,
  }) async {
    await api.changePassword(
      currentPassword: currentPassword,
      newPassword: newPassword,
    );
    // O backend revoga todas as sessões ao trocar a senha.
    await logout(callApi: false);
  }

  Future<void> logout({bool callApi = true}) async {
    if (_session != null) {
      await PushService.instance.unregister(api);
    }
    if (callApi && _session != null) {
      try {
        await api.logout();
      } catch (_) {
        // Sessão já inválida: o estado local é limpo de qualquer forma.
      }
    }
    _session = null;
    _mfaChallengeToken = null;
    final wasBiometricEnabled = _biometricEnabled;
    _biometricEnabled = false;
    _biometricLocked = false;
    api.client.accessToken = null;
    unawaited(ShiftLeaseService.stop());
    if (wasBiometricEnabled) await _biometricAccess.setEnabled(false);
    await OfflineQueue.shared.clear();
    await _storage.clear();
    notifyListeners();
  }

  void _handleUnauthorized() {
    if (_session == null) return;
    _session = null;
    final wasBiometricEnabled = _biometricEnabled;
    _biometricEnabled = false;
    _biometricLocked = false;
    api.client.accessToken = null;
    unawaited(ShiftLeaseService.stop());
    if (wasBiometricEnabled) unawaited(_biometricAccess.setEnabled(false));
    unawaited(OfflineQueue.shared.clear());
    unawaited(_storage.clear());
    notifyListeners();
  }

  void _applySessionResponse(Map<String, dynamic> data) {
    final userJson = data['user'] as Map<String, dynamic>? ?? const {};
    final user = OperatorUser.fromJson(userJson);
    if (user.role.toUpperCase() != 'LIFEGUARD') {
      throw ApiException(
        statusCode: 403,
        message: 'O aplicativo é exclusivo para guarda-vidas. Coordenação e Administração acessam pelo painel web.',
      );
    }
    final token = (data['accessToken'] ?? '').toString();
    api.client.accessToken = token;
    unawaited(ShiftLeaseService.updateToken(token));
    if (_biometricLocked) {
      _biometricEnabled = false;
      unawaited(_biometricAccess.setEnabled(false));
    }
    _biometricLocked = false;
    _session = OperatorSession(accessToken: token, user: user);
    unawaited(_storage.write(StoredSession(accessToken: token, user: user)));
    notifyListeners();
  }
}
