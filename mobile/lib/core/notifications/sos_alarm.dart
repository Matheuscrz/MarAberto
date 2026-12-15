import 'dart:io';

import 'package:flutter/services.dart';

/// Alarme nativo do SOS (som de alarme + vibração + notificação em tela cheia).
///
/// O canal é implementado em `MainActivity`/`SosAlarmManager` no Android. Em
/// outras plataformas e em testes, as chamadas viram no-ops silenciosos.
class SosAlarm {
  const SosAlarm._();

  static const MethodChannel _channel =
      MethodChannel('org.maraberto.app/sos_alarm');

  static bool get isSupported => Platform.isAndroid || Platform.isIOS;

  /// Pede a permissão de notificação (Android 13+). Seguro para chamar mais de
  /// uma vez.
  static Future<void> ensurePermission() async {
    if (!isSupported) return;
    try {
      await _channel.invokeMethod<void>('ensurePermission');
    } on PlatformException {
      // Permissão negada ou canal indisponível: o alerta visual continua.
    } on MissingPluginException {
      // Execução em teste/desktop.
    }
  }

  /// Inicia o alarme sonoro/vibratório e publica a notificação do chamado.
  static Future<void> start({
    required String callId,
    String? distanceLabel,
  }) async {
    if (!isSupported) return;
    try {
      await _channel.invokeMethod<void>('alert', {
        'callId': callId,
        'distance': distanceLabel,
      });
    } on PlatformException {
      // Ignora: o diálogo em tela cheia segue como alerta.
    } on MissingPluginException {
      // Execução em teste/desktop.
    }
  }

  /// Para o som, a vibração e remove a notificação.
  static Future<void> stop() async {
    if (!isSupported) return;
    try {
      await _channel.invokeMethod<void>('stop');
    } on PlatformException {
      // Ignora.
    } on MissingPluginException {
      // Execução em teste/desktop.
    }
  }
}
