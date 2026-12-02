import 'package:mobile/core/models/operator_models.dart';

/// Detecta chamados SOS que ainda não tinham sido vistos pelo operador.
///
/// A fila do servidor é a fonte da verdade. O tracker guarda os IDs já
/// conhecidos para que o polling de 10 s não repita o alarme do mesmo chamado,
/// mas volte a alertar se um chamado reaparecer depois de sair da fila.
class SosAlertTracker {
  final Set<String> _seen = <String>{};

  /// Registra a fila atual e devolve apenas os chamados novos.
  List<DispatchOpenCall> register(List<DispatchOpenCall> open) {
    final currentIds = open.map((call) => call.callId).toSet();
    final fresh = open
        .where((call) => call.callId.isNotEmpty && !_seen.contains(call.callId))
        .toList(growable: false);
    _seen
      ..removeWhere((id) => !currentIds.contains(id))
      ..addAll(currentIds.where((id) => id.isNotEmpty));
    return fresh;
  }

  void reset() => _seen.clear();
}
