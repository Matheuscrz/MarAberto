import 'dart:async';

import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:mobile/core/services/operator_api.dart';

/// Handler de mensagens em background. A notificação com `notification` no
/// payload é exibida pelo próprio sistema Android; aqui só garantimos o Firebase.
@pragma('vm:entry-point')
Future<void> firebaseMessagingBackgroundHandler(RemoteMessage message) async {
  if (Firebase.apps.isEmpty) {
    await Firebase.initializeApp();
  }
}

/// Ponte entre o Firebase Cloud Messaging e o console do guarda-vidas.
///
/// - Registra o token do aparelho no backend (`POST /api/v1/push/subscriptions`)
///   depois do login.
/// - Encaminha mensagens recebidas em primeiro plano para o SOS recarregar a
///   fila imediatamente (o polling de 10 s continua como fallback).
class PushService {
  PushService._();

  static final PushService instance = PushService._();

  final _messages = StreamController<void>.broadcast();

  /// Avisa o SOS para recarregar a fila assim que uma mensagem chega.
  Stream<void> get messages => _messages.stream;

  /// Mensagens recebidas em primeiro plano ou ao tocar na notificação.
  /// O `SosPage` consome com [takePending].
  final List<RemoteMessage> _pending = [];

  bool _bootstrapped = false;
  bool _available = false;
  String? _token;
  OperatorApi? _api;

  bool get available => _available;

  /// Inicializa o Firebase e captura mensagens. Seguro quando o projeto não
  /// tem `google-services.json` (o app segue sem push).
  Future<void> bootstrap() async {
    if (_bootstrapped) return;
    _bootstrapped = true;
    try {
      if (Firebase.apps.isEmpty) {
        await Firebase.initializeApp();
      }
      FirebaseMessaging.onBackgroundMessage(firebaseMessagingBackgroundHandler);
      final messaging = FirebaseMessaging.instance;
      await messaging.requestPermission(
        alert: true,
        badge: true,
        sound: true,
      );
      FirebaseMessaging.onMessage.listen(_onMessage);
      FirebaseMessaging.onMessageOpenedApp.listen(_onMessage);
      final initial = await messaging.getInitialMessage();
      if (initial != null) _onMessage(initial);
      _available = true;
    } catch (_) {
      _available = false;
    }
  }

  void _onMessage(RemoteMessage message) {
    if (_pending.length > 20) _pending.removeAt(0);
    _pending.add(message);
    if (!_messages.isClosed) _messages.add(null);
  }

  /// Devolve e limpa as mensagens acumuladas desde a última chamada.
  List<RemoteMessage> takePending() {
    if (_pending.isEmpty) return const [];
    final copy = List<RemoteMessage>.unmodifiable(_pending);
    _pending.clear();
    return copy;
  }

  /// Registra o token FCM do aparelho para o operador autenticado.
  Future<void> register(OperatorApi api) async {
    if (!_available) return;
    _api = api;
    try {
      // ignore: deprecated_member_use
      final token = await FirebaseMessaging.instance.getToken();
      if (token == null || token.isEmpty) return;
      _token = token;
      await api.registerPushToken(token);
      // ignore: deprecated_member_use
      FirebaseMessaging.instance.onTokenRefresh.listen((fresh) async {
        _token = fresh;
        try {
          await api.registerPushToken(fresh);
        } catch (_) {
          // Sem rede: o próximo login reenvia o token.
        }
      });
    } catch (_) {
      // Sem rede ou permissão: o polling do SOS continua.
    }
  }

  /// Remove o token do operador antes do logout (evita push para a conta errada).
  Future<void> unregister(OperatorApi api) async {
    final token = _token;
    _token = null;
    _api = null;
    if (token == null) return;
    try {
      await api.unregisterPushToken(token);
    } catch (_) {
      // Sessão já expirada: o backend remove tokens inválidos no próximo envio.
    }
  }

  String? get token => _token;

  OperatorApi? get api => _api;
}
