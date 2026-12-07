import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// Bridge para o Foreground Service nativo de manutenção do plantão (Android).
///
/// Mantém o lease (`PT15M`) e a posição do guarda-vidas atualizados mesmo com
/// a tela bloqueada. No iOS, o modo de localização em segundo plano depende de
/// `UIBackgroundModes: location` e permissão `Always`.
class ShiftLeaseService {
  static const MethodChannel _channel =
      MethodChannel('org.maraberto.app/shift_lease');

  static Future<void> start({
    required String baseUrl,
    required String? accessToken,
  }) async {
    if (kIsWeb || defaultTargetPlatform != TargetPlatform.android) return;
    if (accessToken == null || accessToken.isEmpty) return;
    try {
      await _channel.invokeMethod<void>('start', {
        'baseUrl': baseUrl,
        'accessToken': accessToken,
      });
    } on MissingPluginException {
      // Ambiente de teste widget/unitário sem canal nativo registrado.
    } catch (_) {
      // Melhor esforço: o timer em primeiro plano continua operando.
    }
  }

  static Future<void> updateToken(String? accessToken) async {
    if (kIsWeb || defaultTargetPlatform != TargetPlatform.android) return;
    try {
      await _channel.invokeMethod<void>('updateToken', {
        'accessToken': accessToken ?? '',
      });
    } on MissingPluginException {
      // Ignora em testes unitários.
    } catch (_) {}
  }

  static Future<void> stop() async {
    if (kIsWeb || defaultTargetPlatform != TargetPlatform.android) return;
    try {
      await _channel.invokeMethod<void>('stop');
    } on MissingPluginException {
      // Ignora em testes unitários.
    } catch (_) {}
  }
}

/// Controle de `FLAG_SECURE` no Android para telas com PII ou segredos MFA.
class WindowSecurity {
  static const MethodChannel _channel =
      MethodChannel('org.maraberto.app/window_security');

  static Future<void> setSecure(bool enabled) async {
    if (kIsWeb || defaultTargetPlatform != TargetPlatform.android) return;
    try {
      await _channel.invokeMethod<void>('setSecure', {'enabled': enabled});
    } on MissingPluginException {
      // Ignora em testes unitários.
    } catch (_) {}
  }
}
