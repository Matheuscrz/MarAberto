import 'dart:math';
import 'package:mobile/app/config.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/network/api_client.dart';

/// Public REST API client covering all M1 citizen endpoints.
class PublicApi {
  PublicApi({ApiClient? client}) : _client = client ?? ApiClient();

  final ApiClient _client;

  Uri resolveMediaUrl(String path) => _client.resolveUri(path);

  Future<List<BeachSummary>> fetchNearbyBeaches({
    required double latitude,
    required double longitude,
    int radiusMeters = AppConfig.nearbyRadiusMeters,
  }) async {
    final query =
        'lat=${latitude.toStringAsFixed(5)}&lon=${longitude.toStringAsFixed(5)}&radiusM=$radiusMeters';
    final data = await _client.getJson('/api/v1/beaches?$query');
    if (data is! Map<String, dynamic>) return const [];
    final list = data['beaches'] as List<dynamic>? ?? const [];
    return list
        .whereType<Map<String, dynamic>>()
        .map(BeachSummary.fromJson)
        .toList();
  }

  Future<BeachDetail> fetchBeachDetail(String beachId) async {
    final encoded = Uri.encodeComponent(beachId);
    final data = await _client.getJson('/api/v1/beaches/$encoded');
    return BeachDetail.fromJson(data as Map<String, dynamic>);
  }

  Future<BeachMapData> fetchBeachMap(String beachId) async {
    final encoded = Uri.encodeComponent(beachId);
    final data = await _client.getJson('/api/v1/beaches/$encoded/map');
    return BeachMapData.fromJson(data as Map<String, dynamic>);
  }

  Future<List<PublicStation>> fetchStations({
    double? latitude,
    double? longitude,
  }) async {
    final suffix = _proximityQuery(latitude, longitude);
    final data = await _client.getJson('/api/v1/stations$suffix');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(PublicStation.fromJson)
        .toList();
  }

  Future<List<BeachFlagSignal>> fetchFlags({
    double? latitude,
    double? longitude,
    String? beachId,
    bool includeExpired = false,
  }) async {
    final String path;
    if (beachId != null) {
      path =
          '/api/v1/flags?beachId=${Uri.encodeComponent(beachId)}&includeExpired=$includeExpired';
    } else {
      path = '/api/v1/flags${_proximityQuery(latitude, longitude)}';
    }
    final data = await _client.getJson(path);
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(BeachFlagSignal.fromJson)
        .toList();
  }

  Future<List<UnmappedSignal>> fetchUnmappedSignals({
    double? latitude,
    double? longitude,
  }) async {
    final suffix = _proximityQuery(latitude, longitude);
    final data = await _client.getJson('/api/v1/unmapped-signals$suffix');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(UnmappedSignal.fromJson)
        .toList();
  }

  Future<List<RiskZoneFeature>> fetchRiskZones({
    double? latitude,
    double? longitude,
  }) async {
    String suffix = '';
    if (latitude != null && longitude != null) {
      const delta = 0.28; // ~30 km bounding box
      final minLon = (longitude - delta).toStringAsFixed(4);
      final minLat = (latitude - delta).toStringAsFixed(4);
      final maxLon = (longitude + delta).toStringAsFixed(4);
      final maxLat = (latitude + delta).toStringAsFixed(4);
      suffix = '?west=$minLon&south=$minLat&east=$maxLon&north=$maxLat';
    }
    final data = await _client.getJson('/api/v1/risk-zones$suffix');
    if (data is! Map<String, dynamic>) return const [];
    return RiskZoneFeature.parseGeoJsonCollection(data);
  }

  Future<List<EducationalContentItem>> fetchPublicContent() async {
    final data = await _client.getJson('/api/v1/content');
    if (data is! List) return const [];
    return data
        .whereType<Map<String, dynamic>>()
        .map(EducationalContentItem.fromJson)
        .toList();
  }

  Future<BeachOccupancy> fetchBeachOccupancy(String beachId) async {
    final data = await _client.getJson(
      '/api/v1/occupancy/beaches/${Uri.encodeComponent(beachId)}',
    );
    return BeachOccupancy.fromJson(data as Map<String, dynamic>);
  }

  Future<BeachWeather?> fetchBeachWeather(String beachId) async {
    try {
      final data = await _client.getJson(
        '/api/v1/beaches/${Uri.encodeComponent(beachId)}/weather',
      );
      if (data is! Map<String, dynamic>) return null;
      return BeachWeather.fromJson(data);
    } catch (_) {
      return null;
    }
  }

  Future<BeachTide?> fetchBeachTide(String beachId) async {
    try {
      final data = await _client.getJson(
        '/api/v1/tides/beaches/${Uri.encodeComponent(beachId)}',
      );
      if (data is! Map<String, dynamic>) return null;
      return BeachTide.fromJson(data);
    } catch (_) {
      return null;
    }
  }

  Future<void> sendOccupancySample({
    required double latitude,
    required double longitude,
    required String token,
  }) async {
    await _client.postJson(
      '/api/v1/occupancy/samples',
      body: {
        'latitude': latitude,
        'longitude': longitude,
        'token': token,
      },
    );
  }

  Future<SosResult> createEmergencyCall({
    required String clientRequestId,
    required double latitude,
    required double longitude,
    double? accuracyMeters,
  }) async {
    final body = <String, dynamic>{
      'clientRequestId': clientRequestId,
      'latitude': latitude,
      'longitude': longitude,
    };
    if (accuracyMeters != null) {
      body['accuracyMeters'] = accuracyMeters;
    }
    final data = await _client.postJson(
      '/api/v1/emergency-calls',
      body: body,
      timeout: const Duration(seconds: 5),
    );
    return SosResult.fromJson(data as Map<String, dynamic>);
  }

  Future<SosResult> fetchEmergencyCallStatus(String clientRequestId) async {
    final encoded = Uri.encodeComponent(clientRequestId);
    final data = await _client.getJson(
      '/api/v1/emergency-calls/$encoded',
      timeout: const Duration(seconds: 5),
    );
    return SosResult.fromJson(data as Map<String, dynamic>);
  }

  Future<SosResult> refineEmergencyCallLocation({
    required String clientRequestId,
    required double latitude,
    required double longitude,
    double? accuracyMeters,
  }) async {
    final encoded = Uri.encodeComponent(clientRequestId);
    final body = <String, dynamic>{
      'latitude': latitude,
      'longitude': longitude,
    };
    if (accuracyMeters != null) {
      body['accuracyMeters'] = accuracyMeters;
    }
    final data = await _client.patchJson(
      '/api/v1/emergency-calls/$encoded/location',
      body: body,
      timeout: const Duration(seconds: 5),
    );
    return SosResult.fromJson(data as Map<String, dynamic>);
  }

  static String generateClientRequestId() {
    final rng = Random.secure();
    final bytes = List<int>.generate(16, (_) => rng.nextInt(256));
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    final hex = bytes.map((b) => b.toRadixString(16).padLeft(2, '0')).join();
    return '${hex.substring(0, 8)}-${hex.substring(8, 12)}-'
        '${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}';
  }

  static String _proximityQuery(double? lat, double? lon) {
    if (lat == null || lon == null) return '';
    return '?lat=${lat.toStringAsFixed(5)}&lon=${lon.toStringAsFixed(5)}';
  }
}
