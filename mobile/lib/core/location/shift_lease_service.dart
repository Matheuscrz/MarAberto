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

/// Controle de privacidade de tela (`FLAG_SECURE` no Android / blur no app
/// switcher no iOS) e área de transferência sensível.
class WindowSecurity {
  static const MethodChannel _channel =
      MethodChannel('org.maraberto.app/window_security');
  static int _secureDepth = 0;

  static bool get _isSupportedPlatform =>
      !kIsWeb &&
      (defaultTargetPlatform == TargetPlatform.android ||
          defaultTargetPlatform == TargetPlatform.iOS);

  static Future<void> setSecure(bool enabled) async {
    if (enabled) {
      _secureDepth++;
    } else if (_secureDepth > 0) {
      _secureDepth--;
    }
    if (!_isSupportedPlatform) return;
    final shouldBeSecure = _secureDepth > 0;
    try {
      await _channel.invokeMethod<void>('setSecure', {'enabled': shouldBeSecure});
    } on MissingPluginException {
      // Ignora em testes unitários.
    } catch (_) {}
  }

  /// Copia texto sensível (segredo TOTP, códigos de recuperação) marcando
  /// `ClipDescription.EXTRA_IS_SENSITIVE` no Android 13+ e `localOnly` +
  /// expiração no iOS (`UIPasteboard`).
  static Future<void> copySensitive(
    String text, {
    String label = 'Segredo',
  }) async {
    if (_isSupportedPlatform) {
      try {
        final ok = await _channel.invokeMethod<bool>('copySensitive', {
          'text': text,
          'label': label,
        });
        if (ok == true) return;
      } on MissingPluginException {
        // Fallback para testes unitários / plataformas sem canal nativo.
      } catch (_) {}
    }
    await Clipboard.setData(ClipboardData(text: text));
  }
}
