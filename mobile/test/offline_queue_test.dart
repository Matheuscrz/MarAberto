import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/offline/offline_queue.dart';

void main() {
  test('fila persiste item e restaura após novo store', () async {
    final directory = await Directory.systemTemp.createTemp('maraberto-offline-');
    addTearDown(() => directory.delete(recursive: true));

    final queue = OfflineQueue(store: JsonOfflineQueueStore(directory: directory));
    await queue.add(OfflineOperation(
      id: 'occ-123',
      kind: OfflineOperationKind.occurrence,
      payload: {
        'clientRequestId': 'occ-123',
        'origin': 'FIELD_ATTENDED',
        'nature': 'FIRST_AID',
        'summary': 'Atendimento offline',
      },
      createdAt: DateTime.utc(2026, 12, 12, 14),
    ));

    final restored = OfflineQueue(
      store: JsonOfflineQueueStore(directory: directory),
    );
    final operations = await restored.operations();

    expect(operations, hasLength(1));
    expect(operations.first.id, 'occ-123');
    expect(operations.first.kind, OfflineOperationKind.occurrence);
    expect(operations.first.payload['summary'], 'Atendimento offline');
  });

  test('mesmo id não cria item duplicado', () async {
    final directory = await Directory.systemTemp.createTemp('maraberto-offline-');
    addTearDown(() => directory.delete(recursive: true));

    final queue = OfflineQueue(store: JsonOfflineQueueStore(directory: directory));
    final operation = OfflineOperation(
      id: 'client-request-42',
      kind: OfflineOperationKind.occurrence,
      payload: const {'clientRequestId': 'client-request-42'},
      createdAt: DateTime.utc(2026, 12, 12, 14),
    );

    await queue.add(operation);
    await queue.add(operation);

    expect(await queue.operations(), hasLength(1));
  });

  test('remove item enviado e incrementa tentativa', () async {
    final directory = await Directory.systemTemp.createTemp('maraberto-offline-');
    addTearDown(() => directory.delete(recursive: true));

    final queue = OfflineQueue(store: JsonOfflineQueueStore(directory: directory));
    await queue.add(OfflineOperation(
      id: 'sample-1',
      kind: OfflineOperationKind.occupancy,
      payload: const {
        'latitude': -23.0,
        'longitude': -42.0,
        'token': 'anonymous-token',
      },
      createdAt: DateTime.utc(2026, 12, 12, 14),
    ));

    await queue.incrementAttempt('sample-1');
    var operations = await queue.operations();
    expect(operations.first.attemptCount, 1);

    await queue.remove('sample-1');
    operations = await queue.operations();
    expect(operations, isEmpty);
  });
}
