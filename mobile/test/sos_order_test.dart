import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/features/operator/sos_order.dart';

DispatchOpenCall _openCall(String callId, String createdAt) {
  return DispatchOpenCall(
    callId: callId,
    status: 'DISPATCHED',
    latitude: 0,
    longitude: 0,
    accuracyMeters: null,
    createdAt: createdAt,
    dispatchId: 'dispatch-$callId',
    round: 1,
    distanceMeters: null,
    positionStale: false,
  );
}

DispatchAssignedCall _assignedCall(String callId, String acknowledgedAt) {
  return DispatchAssignedCall(
    callId: callId,
    status: 'ACKNOWLEDGED',
    latitude: 0,
    longitude: 0,
    accuracyMeters: null,
    createdAt: acknowledgedAt,
    acknowledgedAt: acknowledgedAt,
    dispatchId: 'dispatch-$callId',
    round: 1,
    distanceMeters: null,
    positionStale: false,
    currentDistanceMeters: null,
    currentPositionAt: null,
    currentPositionStale: false,
  );
}

void main() {
  group('sos_order', () {
    test('ordena a fila aberta da mais recente para a mais antiga', () {
      final sorted = sortOpenCalls([
        _openCall('a', '2026-12-09T10:00:00Z'),
        _openCall('c', '2026-12-09T12:00:00Z'),
        _openCall('b', '2026-12-09T11:00:00Z'),
      ]);

      expect(sorted.map((call) => call.callId), ['c', 'b', 'a']);
    });

    test('desempata pelo id quando o instante é o mesmo', () {
      final sorted = sortOpenCalls([
        _openCall('a', '2026-12-09T10:00:00Z'),
        _openCall('c', '2026-12-09T10:00:00Z'),
        _openCall('b', '2026-12-09T10:00:00Z'),
      ]);

      expect(sorted.map((call) => call.callId), ['c', 'b', 'a']);
    });

    test('ordena o atendimento pelo horário do ack', () {
      final sorted = sortAssignedCalls([
        _assignedCall('a', '2026-12-09T10:00:00Z'),
        _assignedCall('c', '2026-12-09T12:00:00Z'),
        _assignedCall('b', '2026-12-09T11:00:00Z'),
      ]);

      expect(sorted.map((call) => call.callId), ['c', 'b', 'a']);
    });

    test('não muta a lista recebida', () {
      final calls = [
        _openCall('a', '2026-12-09T10:00:00Z'),
        _openCall('b', '2026-12-09T11:00:00Z'),
      ];

      sortOpenCalls(calls);

      expect(calls.map((call) => call.callId), ['a', 'b']);
    });
  });
}
