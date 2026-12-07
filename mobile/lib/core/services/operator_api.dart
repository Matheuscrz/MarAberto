import 'dart:convert';

import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/network/api_client.dart';

/// Cliente REST do console do guarda-vidas (espelha o `/operador` da web).
class OperatorApi {
  OperatorApi({ApiClient? client}) : _client = client ?? ApiClient();

  final ApiClient _client;

  ApiClient get client => _client;

  Uri resolveMediaUrl(String path) => _client.resolveMediaUrl(path);

  // -------------------------------------------------------------------------
  // Autenticação e conta
  // -------------------------------------------------------------------------

  Future<Map<String, dynamic>> login({
    required String identifier,
    required String password,
  }) async {
    final data = await _client.postJson(
      '/api/v1/auth/login',
      body: {'identifier': identifier.trim(), 'password': password},
      timeout: const Duration(seconds: 12),
    );
    return _asMap(data);
  }

  Future<Map<String, dynamic>> verifyMfa({
    required String challengeToken,
    required String code,
    bool trustDevice = false,
  }) async {
    final data = await _client.postJson(
      '/api/v1/auth/mfa/verify',
      body: {
        'challengeToken': challengeToken,
        'code': code.trim(),
        'trustDevice': trustDevice,
      },
      timeout: const Duration(seconds: 12),
    );
    return _asMap(data);
  }

  Future<OperatorUser> me() async {
    final data = await _client.getJson('/api/v1/auth/me');
    return OperatorUser.fromJson(_asMap(data));
  }

  Future<bool> passwordResetEnabled() async {
    try {
      final data =
          await _client.getJson('/api/v1/auth/password-reset/status');
      return _asMap(data)['enabled'] == true;
    } catch (_) {
      return false;
    }
  }

  Future<void> requestPasswordReset(String email) async {
    await _client.postJson(
      '/api/v1/auth/password-reset/request',
      body: {'email': email.trim()},
      timeout: const Duration(seconds: 12),
    );
  }

  Future<void> confirmPasswordReset({
    required String token,
    required String newPassword,
  }) async {
    await _client.postJson(
      '/api/v1/auth/password-reset/confirm',
      body: {'token': token.trim(), 'newPassword': newPassword},
      timeout: const Duration(seconds: 12),
    );
  }

  Future<void> requestMfaRecovery(String challengeToken) async {
    await _client.postJson(
      '/api/v1/auth/mfa/recovery/request',
      body: {'challengeToken': challengeToken},
      timeout: const Duration(seconds: 12),
    );
  }

  Future<void> confirmMfaRecovery({
    required String token,
    required String currentPassword,
  }) async {
    await _client.postJson(
      '/api/v1/auth/mfa/recovery/confirm',
      body: {'token': token.trim(), 'currentPassword': currentPassword},
      timeout: const Duration(seconds: 12),
    );
  }

  Future<void> changePassword({
    required String currentPassword,
    required String newPassword,
  }) async {
    await _client.postJson(
      '/api/v1/auth/password',
      body: {'currentPassword': currentPassword, 'newPassword': newPassword},
      timeout: const Duration(seconds: 12),
    );
  }

  Future<void> logout() async {
    await _client.postJson('/api/v1/auth/logout');
  }

  Future<List<ActiveSession>> sessions() async {
    final data = await _client.getJson('/api/v1/auth/sessions');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(ActiveSession.fromJson)
        .toList();
  }

  Future<void> revokeSession(String sessionId) async {
    await _client.deleteJson('/api/v1/auth/sessions/${Uri.encodeComponent(sessionId)}');
  }

  Future<void> revokeOtherSessions() async {
    await _client.deleteJson('/api/v1/auth/sessions/others');
  }

  Future<MfaSetup> setupMfa() async {
    final data = await _client.postJson('/api/v1/auth/mfa/setup');
    return MfaSetup.fromJson(_asMap(data));
  }

  Future<List<String>> confirmMfa(String code) async {
    final data = await _client.postJson(
      '/api/v1/auth/mfa/confirm',
      body: {'code': code.trim()},
    );
    return _recoveryCodes(data);
  }

  Future<void> disableMfa({
    required String currentPassword,
    required String code,
  }) async {
    await _client.postJson(
      '/api/v1/auth/mfa/disable',
      body: {'currentPassword': currentPassword, 'code': code.trim()},
    );
  }

  Future<List<String>> regenerateRecoveryCodes({
    required String currentPassword,
    required String code,
  }) async {
    final data = await _client.postJson(
      '/api/v1/auth/mfa/recovery-codes/regenerate',
      body: {'currentPassword': currentPassword, 'code': code.trim()},
    );
    return _recoveryCodes(data);
  }

  Future<void> registerPushToken(String token) async {
    await _client.postJson(
      '/api/v1/push/subscriptions',
      body: {'channel': 'FCM', 'token': token},
    );
  }

  Future<void> unregisterPushToken(String token) async {
    await _client.deleteJson(
      '/api/v1/push/subscriptions',
      body: {'token': token},
    );
  }

  Future<void> revokeTrustedDevices() async {
    await _client.deleteJson('/api/v1/auth/mfa/trusted-devices');
  }

  // -------------------------------------------------------------------------
  // Plantão
  // -------------------------------------------------------------------------

  Future<ShiftSnapshot?> currentShift() async {
    try {
      final data = await _client.getJson('/api/v1/dispatch/shifts/current');
      return ShiftSnapshot.fromJson(_asMap(data));
    } on ApiException catch (error) {
      if (error.statusCode == 404) return null;
      rethrow;
    }
  }

  Future<List<ShiftTarget>> shiftTargets() async {
    final data = await _client.getJson('/api/v1/dispatch/shifts/targets');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(ShiftTarget.fromJson)
        .toList();
  }

  Future<ShiftSnapshot> openShift({
    String? postId,
    String? mobileBaseId,
    double? latitude,
    double? longitude,
    double? accuracyMeters,
  }) async {
    final body = <String, dynamic>{};
    if (postId != null) body['postId'] = postId;
    if (mobileBaseId != null) body['mobileBaseId'] = mobileBaseId;
    if (latitude != null && longitude != null) {
      body['latitude'] = latitude;
      body['longitude'] = longitude;
      if (accuracyMeters != null) body['accuracyMeters'] = accuracyMeters;
    }
    final data = await _client.postJson('/api/v1/dispatch/shifts', body: body);
    return ShiftSnapshot.fromJson(_asMap(data));
  }

  Future<ShiftSnapshot> moveShift({
    required double latitude,
    required double longitude,
    double? accuracyMeters,
  }) async {
    final body = <String, dynamic>{
      'latitude': latitude,
      'longitude': longitude,
    };
    if (accuracyMeters != null) body['accuracyMeters'] = accuracyMeters;
    final data = await _client.putJson(
      '/api/v1/dispatch/shifts/current/position',
      body: body,
    );
    return ShiftSnapshot.fromJson(_asMap(data));
  }

  Future<void> heartbeatShift() async {
    await _client.postJson('/api/v1/dispatch/shifts/current/heartbeat');
  }

  Future<ShiftSnapshot> closeShift() async {
    final data =
        await _client.postJson('/api/v1/dispatch/shifts/current/close');
    return ShiftSnapshot.fromJson(_asMap(data));
  }

  // -------------------------------------------------------------------------
  // SOS
  // -------------------------------------------------------------------------

  Future<List<DispatchOpenCall>> openCalls() async {
    final data = await _client.getJson('/api/v1/dispatch/calls');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(DispatchOpenCall.fromJson)
        .toList();
  }

  Future<List<DispatchAssignedCall>> assignedCalls() async {
    final data = await _client.getJson('/api/v1/dispatch/calls/assigned');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(DispatchAssignedCall.fromJson)
        .toList();
  }

  Future<void> acknowledgeCall(String callId) async {
    await _client.postJson(
      '/api/v1/dispatch/calls/${Uri.encodeComponent(callId)}/ack',
    );
  }

  // -------------------------------------------------------------------------
  // Áreas de banho (leitura compartilhada com o mapa público)
  // -------------------------------------------------------------------------

  Future<List<BeachSummary>> nearbyBeaches({
    required double latitude,
    required double longitude,
    int radiusMeters = 30000,
  }) async {
    final data = await _client.getJson(
      '/api/v1/beaches?lat=${latitude.toStringAsFixed(5)}'
      '&lon=${longitude.toStringAsFixed(5)}&radiusM=$radiusMeters',
    );
    if (data is! Map<String, dynamic>) return const [];
    final list = data['beaches'] as List<dynamic>? ?? const [];
    return list
        .whereType<Map<String, dynamic>>()
        .map(BeachSummary.fromJson)
        .toList();
  }

  Future<BeachMapData> beachMap(String beachId) async {
    final data = await _client
        .getJson('/api/v1/beaches/${Uri.encodeComponent(beachId)}/map');
    return BeachMapData.fromJson(_asMap(data));
  }

  // -------------------------------------------------------------------------
  // Sinalização
  // -------------------------------------------------------------------------

  Future<({String outcome, BeachFlagSignal? flag, String? unmappedMessage})>
      launchFlag({
    String? beachId,
    String? sectorId,
    required FlagColor flag,
    String? notes,
    double? validityHours,
    double? latitude,
    double? longitude,
    double? accuracyMeters,
    List<String> mediaIds = const [],
  }) async {
    final body = <String, dynamic>{'flag': flag.apiValue};
    if (beachId != null) body['beachId'] = beachId;
    if (sectorId != null) body['sectorId'] = sectorId;
    if (notes != null && notes.trim().isNotEmpty) body['notes'] = notes.trim();
    if (validityHours != null) body['validityHours'] = validityHours;
    if (latitude != null && longitude != null) {
      body['latitude'] = latitude;
      body['longitude'] = longitude;
      if (accuracyMeters != null) body['accuracyMeters'] = accuracyMeters;
    }
    if (mediaIds.isNotEmpty) body['mediaIds'] = mediaIds;
    final data = await _client.postJson(
      '/api/v1/operations/flags',
      body: body,
      timeout: const Duration(seconds: 20),
    );
    final map = _asMap(data);
    final flagJson = map['flag'] as Map<String, dynamic>?;
    final unmapped = map['unmapped'] as Map<String, dynamic>?;
    final outcome = (map['outcome'] ?? 'PLACED').toString();
    return (
      outcome: outcome,
      flag: flagJson == null ? null : _signalFromFlagResponse(flagJson),
      unmappedMessage: unmapped == null
          ? null
          : _unmappedMessage(unmapped),
    );
  }

  Future<void> closeFlag(String flagId) async {
    await _client.postJson(
      '/api/v1/operations/flags/${Uri.encodeComponent(flagId)}/close',
    );
  }

  Future<List<BeachFlagSignal>> beachFlags(
    String beachId, {
    bool includeExpired = true,
  }) async {
    final data = await _client.getJson(
      '/api/v1/flags?beachId=${Uri.encodeComponent(beachId)}'
      '&includeExpired=$includeExpired',
    );
    return _parseFlags(data);
  }

  Future<List<BeachFlagSignal>> activeFlags() async {
    final data = await _client.getJson('/api/v1/flags');
    return _parseFlags(data);
  }

  // -------------------------------------------------------------------------
  // Ocorrências
  // -------------------------------------------------------------------------

  Future<OccurrencePageData> occurrences({
    int limit = 30,
    bool active = false,
    bool closed = false,
    bool ciospPending = false,
    String? emergencyCallId,
    String? beforeOccurredAt,
    String? beforeNumber,
  }) async {
    final params = <String, String>{'limit': '$limit'};
    if (active) params['active'] = 'true';
    if (closed) params['closed'] = 'true';
    if (ciospPending) params['ciospPending'] = 'true';
    if (emergencyCallId != null) params['emergencyCallId'] = emergencyCallId;
    if (beforeOccurredAt != null) params['beforeOccurredAt'] = beforeOccurredAt;
    if (beforeNumber != null) params['beforeNumber'] = beforeNumber;
    final query = params.entries
        .map((e) => '${e.key}=${Uri.encodeQueryComponent(e.value)}')
        .join('&');
    final data = await _client.getJson('/api/v1/occurrences?$query');
    return OccurrencePageData.fromJson(_asMap(data));
  }

  Future<OccurrenceDetail> occurrence(String id) async {
    final data =
        await _client.getJson('/api/v1/occurrences/${Uri.encodeComponent(id)}');
    return OccurrenceDetail.fromJson(_asMap(data));
  }

  Future<OccurrenceDetail?> occurrenceByCall(String callId) async {
    final page = await occurrences(emergencyCallId: callId, limit: 1);
    if (page.items.isEmpty) return null;
    return occurrence(page.items.first.id);
  }

  Future<CreateOccurrenceResult> createOccurrence(
    Map<String, dynamic> body,
  ) async {
    final data = await _client.postJson(
      '/api/v1/occurrences',
      body: body,
      timeout: const Duration(seconds: 15),
    );
    final map = _asMap(data);
    final duplicates = map['possibleDuplicates'] as List<dynamic>? ?? const [];
    return CreateOccurrenceResult(
      detail: OccurrenceDetail.fromJson(
        map['detail'] as Map<String, dynamic>? ?? const {},
      ),
      possibleDuplicates: duplicates
          .whereType<Map<String, dynamic>>()
          .map(DuplicateCandidate.fromJson)
          .toList(),
    );
  }

  Future<OccurrenceDetail> closeOccurrence(
    String id,
    Map<String, dynamic> body,
  ) async {
    final data = await _client.postJson(
      '/api/v1/occurrences/${Uri.encodeComponent(id)}/close',
      body: body,
    );
    return OccurrenceDetail.fromJson(_asMap(data));
  }

  Future<OccurrenceDetail> updateOccurrence(
    String id,
    Map<String, dynamic> body,
  ) async {
    final data = await _client.patchJson(
      '/api/v1/occurrences/${Uri.encodeComponent(id)}',
      body: body,
    );
    return OccurrenceDetail.fromJson(_asMap(data));
  }

  Future<VictimView> revealVictim(String id, String reason) async {
    final data = await _client.postJson(
      '/api/v1/occurrences/${Uri.encodeComponent(id)}/victim/reveal',
      body: {'reason': reason},
    );
    return VictimView.fromJson(_asMap(data));
  }

  // -------------------------------------------------------------------------
  // Estruturas
  // -------------------------------------------------------------------------

  Future<StationPageData> stations({
    bool? active,
    StationKind? kind,
    String? query,
    int limit = 50,
    String? cursor,
  }) async {
    final params = <String, String>{'limit': '$limit'};
    if (active != null) params['active'] = '$active';
    if (kind != null) params['kind'] = kind.apiValue;
    if (query != null && query.trim().isNotEmpty) params['q'] = query.trim();
    if (cursor != null) params['cursor'] = cursor;
    final queryString = params.entries
        .map((e) => '${e.key}=${Uri.encodeQueryComponent(e.value)}')
        .join('&');
    final data =
        await _client.getJson('/api/v1/operations/stations?$queryString');
    return StationPageData.fromJson(_asMap(data));
  }

  Future<OperatorStation> createStation({
    required StationKind kind,
    required String name,
    String? beachId,
    required double latitude,
    required double longitude,
    double? accuracyMeters,
    List<String> mediaIds = const [],
  }) async {
    final body = <String, dynamic>{
      'kind': kind.apiValue,
      'name': name.trim(),
      'latitude': latitude,
      'longitude': longitude,
    };
    if (beachId != null) body['beachId'] = beachId;
    if (accuracyMeters != null) body['accuracyMeters'] = accuracyMeters;
    if (mediaIds.isNotEmpty) body['mediaIds'] = mediaIds;
    final data =
        await _client.postJson('/api/v1/operations/stations', body: body);
    return OperatorStation.fromJson(_asMap(data));
  }

  Future<OperatorStation> setStationActive({
    required OperatorStation station,
    required bool active,
    String? statusNote,
  }) async {
    final body = <String, dynamic>{'active': active};
    if (statusNote != null && statusNote.trim().isNotEmpty) {
      body['statusNote'] = statusNote.trim();
    }
    final data = await _client.patchJson(
      '/api/v1/operations/stations/${station.kind.apiValue}/${Uri.encodeComponent(station.id)}',
      body: body,
    );
    return OperatorStation.fromJson(_asMap(data));
  }

  Future<OperatorStation> moveStation({
    required OperatorStation station,
    required double latitude,
    required double longitude,
    double? accuracyMeters,
  }) async {
    final body = <String, dynamic>{
      'latitude': latitude,
      'longitude': longitude,
    };
    if (accuracyMeters != null) body['accuracyMeters'] = accuracyMeters;
    final data = await _client.patchJson(
      '/api/v1/operations/stations/${station.kind.apiValue}/${Uri.encodeComponent(station.id)}/position',
      body: body,
    );
    return OperatorStation.fromJson(_asMap(data));
  }

  // -------------------------------------------------------------------------
  // Zonas de risco
  // -------------------------------------------------------------------------

  Future<List<ManagedRiskZone>> riskZones({String? beachId}) async {
    final suffix = beachId == null
        ? ''
        : '?beachId=${Uri.encodeComponent(beachId)}';
    final data = await _client.getJson('/api/v1/operations/risk-zones$suffix');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(ManagedRiskZone.fromJson)
        .toList();
  }

  Future<List<BeachOption>> riskZoneBeaches() async {
    final data =
        await _client.getJson('/api/v1/operations/risk-zones/beaches');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(BeachOption.fromJson)
        .toList();
  }

  Future<ManagedRiskZone> saveRiskZone({
    String? id,
    required String beachId,
    required String name,
    required RiskType riskType,
    String? description,
    required RiskPersistence persistence,
    String? validUntil,
    required Map<String, dynamic> geometry,
  }) async {
    final body = <String, dynamic>{
      'beachId': beachId,
      'name': name.trim(),
      'riskType': riskType.apiValue,
      'persistence': persistence.apiValue,
      'geometry': geometry,
    };
    if (description != null && description.trim().isNotEmpty) {
      body['description'] = description.trim();
    }
    if (validUntil != null) body['validUntil'] = validUntil;
    final data = id == null
        ? await _client.postJson('/api/v1/operations/risk-zones', body: body)
        : await _client.putJson(
            '/api/v1/operations/risk-zones/${Uri.encodeComponent(id)}',
            body: body,
          );
    return ManagedRiskZone.fromJson(_asMap(data));
  }

  Future<ManagedRiskZone> setRiskZoneActive(String id, bool active) async {
    final data = await _client.patchJson(
      '/api/v1/operations/risk-zones/${Uri.encodeComponent(id)}/active',
      body: {'active': active},
    );
    return ManagedRiskZone.fromJson(_asMap(data));
  }

  Future<ManagedRiskZone> confirmRiskZone(String id) async {
    final data = await _client.postJson(
      '/api/v1/operations/risk-zones/${Uri.encodeComponent(id)}/confirm',
    );
    return ManagedRiskZone.fromJson(_asMap(data));
  }

  Future<void> deleteRiskZone(String id) async {
    await _client.deleteJson(
      '/api/v1/operations/risk-zones/${Uri.encodeComponent(id)}',
    );
  }

  // -------------------------------------------------------------------------
  // Mídia
  // -------------------------------------------------------------------------

  Future<String> uploadMedia(List<int> bytes) async {
    final data = await _client.postJson(
      '/api/v1/media',
      body: {'contentBase64': base64Encode(bytes)},
      timeout: const Duration(seconds: 30),
    );
    return (_asMap(data)['id'] ?? '').toString();
  }

  // -------------------------------------------------------------------------
  // Helpers
  // -------------------------------------------------------------------------

  static Map<String, dynamic> _asMap(dynamic data) {
    if (data is Map<String, dynamic>) return data;
    if (data is Map) return Map<String, dynamic>.from(data);
    return const {};
  }

  static List<String> _recoveryCodes(dynamic data) {
    final raw = _asMap(data)['recoveryCodes'] as List<dynamic>? ?? const [];
    return raw.map((e) => e.toString()).toList();
  }

  static List<BeachFlagSignal> _parseFlags(dynamic data) {
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(BeachFlagSignal.fromJson)
        .toList();
  }

  // -------------------------------------------------------------------------
  // Ocupação observada em campo
  // -------------------------------------------------------------------------

  Future<BeachOccupancy> recordOccupancyObservation({
    required String beachId,
    String? sectorId,
    required String level,
  }) async {
    final body = <String, dynamic>{
      'beachId': beachId,
      'level': level,
    };
    if (sectorId != null && sectorId.isNotEmpty) {
      body['sectorId'] = sectorId;
    }
    final data = await _client.postJson(
      '/api/v1/occupancy/observations',
      body: body,
      timeout: const Duration(seconds: 8),
    );
    return BeachOccupancy.fromJson(_asMap(data));
  }

  static BeachFlagSignal _signalFromFlagResponse(Map<String, dynamic> json) {
    return BeachFlagSignal(
      id: (json['id'] ?? '').toString(),
      beachId: (json['beachId'] ?? '').toString(),
      beachName: '',
      sectorId: json['sectorId']?.toString(),
      sectorLabel: null,
      flag: FlagColor.fromApi(json['flag']?.toString()),
      notes: null,
      latitude: 0,
      longitude: 0,
      stationName: null,
      postedAt: (json['createdAt'] ?? '').toString(),
      validUntil: (json['validUntil'] ?? '').toString(),
      closedAt: json['closedAt']?.toString(),
      photoUrls: const [],
    );
  }

  static String _unmappedMessage(Map<String, dynamic> unmapped) {
    final nearest = unmapped['nearestBeachName']?.toString();
    final distance = (unmapped['nearestBeachDistanceMeters'] as num?)?.toDouble();
    if (nearest == null) {
      return 'Ponto fora do mapeamento: o lançamento foi enviado para triagem da coordenação.';
    }
    final km = distance == null ? null : (distance / 1000).toStringAsFixed(1);
    return 'Ponto fora do mapeamento: o lançamento foi enviado para triagem da coordenação. '
        'Praia mapeada mais próxima: $nearest${km == null ? '' : ' ($km km)'}.';
  }
}
