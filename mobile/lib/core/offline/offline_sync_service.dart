import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/offline/offline_queue.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/core/services/public_api.dart';

class OfflineSyncStatus {
  const OfflineSyncStatus({
    required this.pending,
    required this.syncing,
  });

  final int pending;
  final bool syncing;
}

class OfflineSyncService extends ChangeNotifier {
  OfflineSyncService({
    OfflineQueue? queue,
    OperatorApi? operatorApi,
    PublicApi? publicApi,
  })  : _queue = queue ?? OfflineQueue.shared,
        _operatorApi = operatorApi ?? OperatorApi(),
        _publicApi = publicApi ?? PublicApi();

  final OfflineQueue _queue;
  final OperatorApi _operatorApi;
  final PublicApi _publicApi;

  bool _syncing = false;
  int _pending = 0;

  OfflineSyncStatus get status =>
      OfflineSyncStatus(pending: _pending, syncing: _syncing);

  Future<void> initialize({bool syncIfPending = false}) async {
    await refreshPending();
    if (syncIfPending && _pending > 0) {
      await sync();
    }
  }

  Future<void> refreshPending() async {
    _pending = (await _queue.operations()).length;
    notifyListeners();
  }

  static bool isNetworkUnavailable(Object error) {
    if (error is ApiException) {
      return error.statusCode == 408 ||
          error.statusCode == 429 ||
          error.statusCode >= 500;
    }
    return false;
  }

  Future<void> enqueueOccurrence(Map<String, dynamic> payload) async {
    final id = payload['clientRequestId']?.toString() ?? '';
    if (id.isEmpty) {
      throw ArgumentError.value(payload, 'payload', 'clientRequestId obrigatório');
    }
    await _queue.add(OfflineOperation(
      id: id,
      kind: OfflineOperationKind.occurrence,
      payload: payload,
      createdAt: DateTime.now().toUtc(),
    ));
    await refreshPending();
  }

  Future<void> enqueueOccupancy({
    required double latitude,
    required double longitude,
    required String token,
  }) async {
    final id = '$token-${DateTime.now().toUtc().millisecondsSinceEpoch}';
    await _queue.add(OfflineOperation(
      id: id,
      kind: OfflineOperationKind.occupancy,
      payload: {
        'latitude': latitude,
        'longitude': longitude,
        'token': token,
      },
      createdAt: DateTime.now().toUtc(),
    ));
    await refreshPending();
  }

  Future<void> clearAll() async {
    await _queue.clear();
    await refreshPending();
  }

  Future<bool> sync() async {
    if (_syncing) return false;
    _syncing = true;
    notifyListeners();

    try {
      final operations = await _queue.operations();
      for (final operation in operations) {
        if (operation.attemptCount >= 8) {
          await _queue.remove(operation.id);
          continue;
        }
        if (operation.kind == OfflineOperationKind.occurrence &&
            (_operatorApi.client.accessToken == null ||
                _operatorApi.client.accessToken!.isEmpty)) {
          // Aguarda restauração/login da sessão sem descartar a ocorrência.
          continue;
        }
        try {
          await _send(operation);
          await _queue.remove(operation.id);
        } on ApiException catch (error) {
          if (error.statusCode == 401) {
            // Sessão ainda não restaurada ou expirada: mantém na fila.
            continue;
          }
          if (error.statusCode == 403 || error.statusCode == 422) {
            await _queue.remove(operation.id);
            continue;
          }
          await _queue.incrementAttempt(operation.id);
        } catch (_) {
          await _queue.incrementAttempt(operation.id);
        }
      }
      await refreshPending();
      return true;
    } finally {
      _syncing = false;
      notifyListeners();
    }
  }

  Future<void> _send(OfflineOperation operation) async {
    switch (operation.kind) {
      case OfflineOperationKind.occurrence:
        await _operatorApi.createOccurrence(operation.payload);
      case OfflineOperationKind.occupancy:
        await _publicApi.sendOccupancySample(
          latitude: (operation.payload['latitude'] as num).toDouble(),
          longitude: (operation.payload['longitude'] as num).toDouble(),
          token: operation.payload['token']?.toString() ?? '',
        );
    }
  }
}
