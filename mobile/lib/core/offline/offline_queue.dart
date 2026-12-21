import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';

enum OfflineOperationKind { occurrence, occupancy }

class OfflineOperation {
  const OfflineOperation({
    required this.id,
    required this.kind,
    required this.payload,
    required this.createdAt,
    this.attemptCount = 0,
  });

  final String id;
  final OfflineOperationKind kind;
  final Map<String, dynamic> payload;
  final DateTime createdAt;
  final int attemptCount;

  Map<String, dynamic> toJson() => {
        'id': id,
        'kind': kind.name,
        'payload': payload,
        'createdAt': createdAt.toUtc().toIso8601String(),
        'attemptCount': attemptCount,
      };

  factory OfflineOperation.fromJson(Map<String, dynamic> json) {
    final kindName = json['kind']?.toString();
    final kind = OfflineOperationKind.values.firstWhere(
      (value) => value.name == kindName,
      orElse: () => OfflineOperationKind.occurrence,
    );
    return OfflineOperation(
      id: json['id']?.toString() ?? '',
      kind: kind,
      payload: Map<String, dynamic>.from(
        json['payload'] is Map ? json['payload'] as Map : const {},
      ),
      createdAt:
          DateTime.tryParse(json['createdAt']?.toString() ?? '')?.toUtc() ??
              DateTime.now().toUtc(),
      attemptCount:
          json['attemptCount'] is int ? json['attemptCount'] as int : 0,
    );
  }

  OfflineOperation withAttempt() => OfflineOperation(
        id: id,
        kind: kind,
        payload: payload,
        createdAt: createdAt,
        attemptCount: attemptCount + 1,
      );
}

abstract class OfflineQueueStore {
  Future<List<OfflineOperation>> read();
  Future<void> write(List<OfflineOperation> operations);
}

class JsonOfflineQueueStore implements OfflineQueueStore {
  JsonOfflineQueueStore({this._directory});

  static const MethodChannel _secureChannel =
      MethodChannel('org.maraberto.app/session_storage');
  static const String _secureKey = 'offline_sync_queue';

  Directory? _directory;

  bool get _useSecureChannel =>
      _directory == null &&
      !kIsWeb &&
      (defaultTargetPlatform == TargetPlatform.android ||
          defaultTargetPlatform == TargetPlatform.iOS);

  Future<Directory> get _target async {
    if (_directory != null) return _directory!;
    _directory = await getApplicationDocumentsDirectory();
    return _directory!;
  }

  Future<File> get _file async {
    final directory = await _target;
    final offlineDirectory = Directory('${directory.path}/offline');
    if (!await offlineDirectory.exists()) {
      await offlineDirectory.create(recursive: true);
    }
    return File('${offlineDirectory.path}/sync_queue.json');
  }

  @override
  Future<List<OfflineOperation>> read() async {
    if (_useSecureChannel) {
      try {
        final raw = await _secureChannel.invokeMethod<String>(
          'readEncrypted',
          {'key': _secureKey},
        );
        if (raw == null || raw.isEmpty) return const [];
        return _decode(raw);
      } on MissingPluginException {
        // Fallback em testes unitários sem canal nativo.
      } catch (_) {
        return const [];
      }
    }
    final file = await _file;
    if (!await file.exists()) return const [];
    try {
      return _decode(await file.readAsString());
    } on FileSystemException {
      return const [];
    }
  }

  List<OfflineOperation> _decode(String raw) {
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return const [];
      return decoded
          .whereType<Map>()
          .map((item) => OfflineOperation.fromJson(
                Map<String, dynamic>.from(item),
              ))
          .where((item) => item.id.isNotEmpty)
          .toList(growable: true);
    } on FormatException {
      return const [];
    }
  }

  @override
  Future<void> write(List<OfflineOperation> operations) async {
    final encoded =
        jsonEncode(operations.map((operation) => operation.toJson()).toList());
    if (_useSecureChannel) {
      try {
        if (operations.isEmpty) {
          await _secureChannel.invokeMethod<void>(
            'deleteEncrypted',
            {'key': _secureKey},
          );
        } else {
          await _secureChannel.invokeMethod<void>(
            'writeEncrypted',
            {'key': _secureKey, 'payload': encoded},
          );
        }
        return;
      } on MissingPluginException {
        // Fallback em testes unitários sem canal nativo.
      }
    }
    final file = await _file;
    final tmp = File('${file.path}.tmp');
    await tmp.writeAsString(encoded, flush: true);
    if (await file.exists()) {
      await file.delete();
    }
    await tmp.rename(file.path);
  }
}

class OfflineQueue {
  OfflineQueue({OfflineQueueStore? store})
      : _store = store ?? JsonOfflineQueueStore();

  static const int maxOperations = 50;
  static final OfflineQueue shared = OfflineQueue();

  final OfflineQueueStore _store;
  List<OfflineOperation>? _cache;

  Future<List<OfflineOperation>> operations() async {
    _cache ??= await _store.read();
    return List<OfflineOperation>.unmodifiable(_cache!);
  }

  Future<void> add(OfflineOperation operation) async {
    final current = await operations();
    if (current.any((item) => item.id == operation.id)) return;
    final trimmed = current.length >= maxOperations
        ? current.sublist(current.length - maxOperations + 1)
        : current;
    final next = [...trimmed, operation];
    await _store.write(next);
    _cache = next;
  }

  Future<void> remove(String id) async {
    final current = await operations();
    final next = current.where((item) => item.id != id).toList();
    await _store.write(next);
    _cache = next;
  }

  Future<void> incrementAttempt(String id) async {
    final current = await operations();
    final next = current
        .map((item) => item.id == id ? item.withAttempt() : item)
        .toList();
    await _store.write(next);
    _cache = next;
  }

  Future<void> clear() async {
    _cache = const [];
    try {
      await _store.write(const []);
    } on MissingPluginException {
      // Ambiente de teste unitário sem canal nativo / path_provider.
    }
  }
}
