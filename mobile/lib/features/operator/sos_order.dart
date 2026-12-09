import 'package:mobile/core/models/operator_models.dart';

/// Ordem do console do SOS: a mais recente primeiro.
///
/// O servidor já responde nessa ordem (`created_at DESC, id DESC` na fila e
/// `acknowledged_at DESC, id DESC` no atendimento). O cliente reaplica a mesma
/// regra para que o polling, o push ou uma reconciliação parcial não alterem a
/// lista sem o servidor. O `id` desempata chamados criados/assumidos no mesmo
/// instante.
int _newestFirst(
  String firstInstant,
  String secondInstant,
  String firstId,
  String secondId,
) {
  final first = DateTime.tryParse(firstInstant)?.millisecondsSinceEpoch ?? 0;
  final second = DateTime.tryParse(secondInstant)?.millisecondsSinceEpoch ?? 0;
  final byInstant = second - first;
  if (byInstant != 0) {
    return byInstant;
  }
  return secondId.compareTo(firstId);
}

/// Fila de disputa: mais recente primeiro, empate por id decrescente.
List<DispatchOpenCall> sortOpenCalls(Iterable<DispatchOpenCall> calls) {
  final sorted = calls.toList();
  sorted.sort(
    (first, second) => _newestFirst(
      first.createdAt,
      second.createdAt,
      first.callId,
      second.callId,
    ),
  );
  return sorted;
}

/// Atendimento em curso: assumido mais recentemente primeiro.
List<DispatchAssignedCall> sortAssignedCalls(
  Iterable<DispatchAssignedCall> calls,
) {
  final sorted = calls.toList();
  sorted.sort(
    (first, second) => _newestFirst(
      first.acknowledgedAt,
      second.acknowledgedAt,
      first.callId,
      second.callId,
    ),
  );
  return sorted;
}
