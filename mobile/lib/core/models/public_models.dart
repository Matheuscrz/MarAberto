import 'package:material_ui/material_ui.dart';
import 'package:latlong2/latlong.dart';

enum FlagColor {
  green,
  yellow,
  red,
  purple,
  black;

  String get apiValue => switch (this) {
        FlagColor.green => 'GREEN',
        FlagColor.yellow => 'YELLOW',
        FlagColor.red => 'RED',
        FlagColor.purple => 'PURPLE',
        FlagColor.black => 'BLACK',
      };

  String get shortLabel => switch (this) {
        FlagColor.green => 'Verde',
        FlagColor.yellow => 'Amarela',
        FlagColor.red => 'Vermelha',
        FlagColor.purple => 'Roxa',
        FlagColor.black => 'Preta',
      };

  static FlagColor fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'GREEN':
        return FlagColor.green;
      case 'YELLOW':
        return FlagColor.yellow;
      case 'RED':
        return FlagColor.red;
      case 'PURPLE':
        return FlagColor.purple;
      case 'BLACK':
        return FlagColor.black;
      default:
        return FlagColor.yellow;
    }
  }

  String get label {
    switch (this) {
      case FlagColor.green:
        return 'Verde · Mar calmo';
      case FlagColor.yellow:
        return 'Amarela · Atenção';
      case FlagColor.red:
        return 'Vermelha · Alto risco';
      case FlagColor.purple:
        return 'Roxa · Água-viva / fauna';
      case FlagColor.black:
        return 'Preta · Interditada';
    }
  }

  Color get color {
    switch (this) {
      case FlagColor.green:
        return const Color(0xFF16A34A);
      case FlagColor.yellow:
        return const Color(0xFFEAB308);
      case FlagColor.red:
        return const Color(0xFFDC2626);
      case FlagColor.purple:
        return const Color(0xFF9333EA);
      case FlagColor.black:
        return const Color(0xFF111827);
    }
  }
}

class BeachSummary {
  const BeachSummary({
    required this.id,
    required this.name,
    required this.kind,
    required this.municipality,
    required this.stateCode,
    required this.sectorCount,
    required this.latitude,
    required this.longitude,
    required this.distanceMeters,
  });

  final String id;
  final String name;
  final String kind;
  final String municipality;
  final String stateCode;
  final int sectorCount;
  final double latitude;
  final double longitude;
  final double distanceMeters;

  String get kindLabel {
    switch (kind) {
      case 'RIVER':
        return 'Rio';
      case 'DAM':
        return 'Barragem';
      case 'LAGOON':
        return 'Lagoa';
      default:
        return 'Praia';
    }
  }

  factory BeachSummary.fromJson(Map<String, dynamic> json) {
    return BeachSummary(
      id: json['id'].toString(),
      name: (json['name'] ?? '').toString(),
      kind: (json['kind'] ?? 'BEACH').toString(),
      municipality: (json['municipality'] ?? '').toString(),
      stateCode: (json['stateCode'] ?? '').toString(),
      sectorCount: (json['sectorCount'] as num?)?.toInt() ?? 0,
      latitude: (json['latitude'] as num).toDouble(),
      longitude: (json['longitude'] as num).toDouble(),
      distanceMeters: (json['distanceMeters'] as num?)?.toDouble() ?? 0,
    );
  }
}

class BeachSector {
  const BeachSector({
    required this.id,
    required this.name,
    required this.displayOrder,
    required this.latitude,
    required this.longitude,
  });

  final String id;
  final String? name;
  final int displayOrder;
  final double latitude;
  final double longitude;

  String get label =>
      (name != null && name!.trim().isNotEmpty) ? name! : 'Setor $displayOrder';

  factory BeachSector.fromJson(Map<String, dynamic> json) {
    return BeachSector(
      id: json['id'].toString(),
      name: json['name']?.toString(),
      displayOrder: (json['displayOrder'] as num?)?.toInt() ?? 1,
      latitude: (json['latitude'] as num).toDouble(),
      longitude: (json['longitude'] as num).toDouble(),
    );
  }
}

class BeachDetail {
  const BeachDetail({
    required this.id,
    required this.name,
    required this.kind,
    required this.municipality,
    required this.stateCode,
    required this.latitude,
    required this.longitude,
    required this.sectors,
  });

  final String id;
  final String name;
  final String kind;
  final String municipality;
  final String stateCode;
  final double latitude;
  final double longitude;
  final List<BeachSector> sectors;

  factory BeachDetail.fromJson(Map<String, dynamic> json) {
    final rawSectors = json['sectors'] as List<dynamic>? ?? const [];
    return BeachDetail(
      id: json['id'].toString(),
      name: (json['name'] ?? '').toString(),
      kind: (json['kind'] ?? 'BEACH').toString(),
      municipality: (json['municipality'] ?? '').toString(),
      stateCode: (json['stateCode'] ?? '').toString(),
      latitude: (json['latitude'] as num).toDouble(),
      longitude: (json['longitude'] as num).toDouble(),
      sectors: rawSectors
          .whereType<Map<String, dynamic>>()
          .map(BeachSector.fromJson)
          .toList(),
    );
  }
}

class PublicStation {
  const PublicStation({
    required this.id,
    required this.kind,
    required this.name,
    required this.beachName,
    required this.latitude,
    required this.longitude,
    required this.positionUpdatedAt,
    required this.photoUrls,
  });

  final String id;
  final String kind; // FIXED | MOBILE
  final String name;
  final String? beachName;
  final double latitude;
  final double longitude;
  final String? positionUpdatedAt;
  final List<String> photoUrls;

  bool get isMobile => kind == 'MOBILE';

  factory PublicStation.fromJson(Map<String, dynamic> json) {
    final photos = json['photoUrls'] as List<dynamic>? ?? const [];
    return PublicStation(
      id: json['id'].toString(),
      kind: (json['kind'] ?? 'FIXED').toString(),
      name: (json['name'] ?? '').toString(),
      beachName: json['beachName']?.toString(),
      latitude: (json['latitude'] as num).toDouble(),
      longitude: (json['longitude'] as num).toDouble(),
      positionUpdatedAt: json['positionUpdatedAt']?.toString(),
      photoUrls: photos.map((e) => e.toString()).toList(),
    );
  }
}

class BeachFlagSignal {
  const BeachFlagSignal({
    required this.id,
    required this.beachId,
    required this.beachName,
    required this.sectorId,
    required this.sectorLabel,
    required this.flag,
    required this.notes,
    required this.latitude,
    required this.longitude,
    required this.stationName,
    required this.postedAt,
    required this.validUntil,
    required this.closedAt,
    required this.photoUrls,
  });

  final String id;
  final String beachId;
  final String beachName;
  final String? sectorId;
  final String? sectorLabel;
  final FlagColor flag;
  final String? notes;
  final double latitude;
  final double longitude;
  final String? stationName;
  final String postedAt;
  final String validUntil;
  final String? closedAt;
  final List<String> photoUrls;

  bool get isExpired {
    final until = DateTime.tryParse(validUntil);
    if (until == null) return false;
    return until.isBefore(DateTime.now().toUtc());
  }

  /// Vigente no mapa: nem encerrada, nem vencida.
  bool get isCurrent => closedAt == null && !isExpired;

  factory BeachFlagSignal.fromJson(Map<String, dynamic> json) {
    final photos = json['photoUrls'] as List<dynamic>? ?? const [];
    return BeachFlagSignal(
      id: json['id'].toString(),
      beachId: json['beachId'].toString(),
      beachName: (json['beachName'] ?? '').toString(),
      sectorId: json['sectorId']?.toString(),
      sectorLabel: json['sectorLabel']?.toString(),
      flag: FlagColor.fromApi(json['flag']?.toString()),
      notes: json['notes']?.toString(),
      latitude: (json['latitude'] as num).toDouble(),
      longitude: (json['longitude'] as num).toDouble(),
      stationName: json['stationName']?.toString(),
      postedAt: (json['postedAt'] ?? '').toString(),
      validUntil: (json['validUntil'] ?? '').toString(),
      closedAt: json['closedAt']?.toString(),
      photoUrls: photos.map((e) => e.toString()).toList(),
    );
  }
}

class UnmappedSignal {
  const UnmappedSignal({
    required this.id,
    required this.flag,
    required this.notes,
    required this.latitude,
    required this.longitude,
    required this.postedAt,
    required this.validUntil,
    required this.photoUrls,
  });

  final String id;
  final FlagColor flag;
  final String? notes;
  final double latitude;
  final double longitude;
  final String postedAt;
  final String validUntil;
  final List<String> photoUrls;

  factory UnmappedSignal.fromJson(Map<String, dynamic> json) {
    final photos = json['photoUrls'] as List<dynamic>? ?? const [];
    return UnmappedSignal(
      id: json['id'].toString(),
      flag: FlagColor.fromApi(json['flag']?.toString()),
      notes: json['notes']?.toString(),
      latitude: (json['latitude'] as num).toDouble(),
      longitude: (json['longitude'] as num).toDouble(),
      postedAt: (json['postedAt'] ?? '').toString(),
      validUntil: (json['validUntil'] ?? '').toString(),
      photoUrls: photos.map((e) => e.toString()).toList(),
    );
  }
}

class RiskZoneFeature {
  const RiskZoneFeature({
    required this.id,
    required this.name,
    required this.severity,
    required this.kind,
    required this.description,
    required this.rings,
    this.beachId,
    this.beachName,
  });

  final String id;
  final String name;
  final String severity;
  final String kind;
  final String? description;
  final List<List<LatLng>> rings;
  final String? beachId;
  final String? beachName;

  Color get strokeColor {
    switch (severity.toUpperCase()) {
      case 'EXTREME':
        return const Color(0xFFB91C1C);
      case 'HIGH':
        return const Color(0xFFEA580C);
      default:
        return const Color(0xFFD97706);
    }
  }

  static List<RiskZoneFeature> parseGeoJsonCollection(Map<String, dynamic> geo) {
    final features = geo['features'] as List<dynamic>? ?? const [];
    final result = <RiskZoneFeature>[];
    for (final raw in features) {
      if (raw is! Map<String, dynamic>) continue;
      final props = raw['properties'] as Map<String, dynamic>? ?? const {};
      final geom = raw['geometry'] as Map<String, dynamic>? ?? const {};
      final rings = _extractRings(geom);
      if (rings.isEmpty) continue;
      result.add(
        RiskZoneFeature(
          id: (raw['id'] ?? props['id'] ?? '').toString(),
          name: (props['name'] ?? 'Zona de risco').toString(),
          severity: (props['severity'] ?? 'MODERATE').toString(),
          kind: (props['kind'] ?? 'PERMANENT').toString(),
          description: props['description']?.toString(),
          rings: rings,
          beachId: props['beachId']?.toString(),
          beachName: props['beachName']?.toString(),
        ),
      );
    }
    return result;
  }

  static List<List<LatLng>> _extractRings(Map<String, dynamic> geom) =>
      extractGeoJsonRings(geom);
}

List<List<LatLng>> extractGeoJsonRings(Map<String, dynamic> geom) {
  final type = geom['type']?.toString();
  final coords = geom['coordinates'];
  if (coords is! List) return const [];
  if (type == 'Polygon') {
    return _parseGeoJsonPolygonRings(coords);
  }
  if (type == 'MultiPolygon') {
    final all = <List<LatLng>>[];
    for (final poly in coords) {
      if (poly is List) {
        all.addAll(_parseGeoJsonPolygonRings(poly));
      }
    }
    return all;
  }
  return const [];
}

List<List<LatLng>> _parseGeoJsonPolygonRings(List<dynamic> polyCoords) {
  if (polyCoords.isEmpty) return const [];
  final outer = polyCoords.first;
  if (outer is! List) return const [];
  final ring = <LatLng>[];
  for (final pt in outer) {
    if (pt is List && pt.length >= 2) {
      final lon = (pt[0] as num).toDouble();
      final lat = (pt[1] as num).toDouble();
      ring.add(LatLng(lat, lon));
    }
  }
  return ring.length >= 3 ? [ring] : const [];
}

class BeachMapSectorData {
  const BeachMapSectorData({
    required this.id,
    required this.name,
    required this.displayOrder,
    required this.rings,
  });

  final String id;
  final String? name;
  final int displayOrder;
  final List<List<LatLng>> rings;

  String get label =>
      (name != null && name!.trim().isNotEmpty) ? name!.trim() : 'Setor $displayOrder';

  LatLng? get center {
    if (rings.isEmpty || rings.first.isEmpty) return null;
    double latSum = 0;
    double lonSum = 0;
    for (final pt in rings.first) {
      latSum += pt.latitude;
      lonSum += pt.longitude;
    }
    return LatLng(latSum / rings.first.length, lonSum / rings.first.length);
  }

  factory BeachMapSectorData.fromJson(Map<String, dynamic> json) {
    final geom = json['geometry'] as Map<String, dynamic>? ?? const {};
    return BeachMapSectorData(
      id: json['id'].toString(),
      name: json['name']?.toString(),
      displayOrder: (json['displayOrder'] as num?)?.toInt() ?? 1,
      rings: extractGeoJsonRings(geom),
    );
  }
}

class BeachMapData {
  const BeachMapData({
    required this.beachId,
    required this.rings,
    required this.sectors,
  });

  final String beachId;
  final List<List<LatLng>> rings;
  final List<BeachMapSectorData> sectors;

  factory BeachMapData.fromJson(Map<String, dynamic> json) {
    final geom = json['geometry'] as Map<String, dynamic>? ?? const {};
    final sectorsRaw = json['sectors'] as List<dynamic>? ?? const [];
    return BeachMapData(
      beachId: json['id'].toString(),
      rings: extractGeoJsonRings(geom),
      sectors: sectorsRaw
          .whereType<Map<String, dynamic>>()
          .map(BeachMapSectorData.fromJson)
          .toList(),
    );
  }
}

class EducationalContentItem {
  const EducationalContentItem({
    required this.id,
    required this.kind,
    required this.title,
    required this.summary,
    required this.youtubeId,
    required this.externalUrl,
  });

  final String id;
  final String kind;
  final String title;
  final String? summary;
  final String? youtubeId;
  final String? externalUrl;

  factory EducationalContentItem.fromJson(Map<String, dynamic> json) {
    return EducationalContentItem(
      id: json['id'].toString(),
      kind: (json['kind'] ?? 'INFO').toString(),
      title: (json['title'] ?? '').toString(),
      summary: (json['summary'] ?? json['description'])?.toString(),
      youtubeId: json['youtubeId']?.toString(),
      externalUrl: json['externalUrl']?.toString(),
    );
  }
}

class BeachOccupancy {
  const BeachOccupancy({
    required this.beachId,
    required this.status,
    required this.level,
    required this.windowMinutes,
    this.source,
  });

  final String beachId;
  final String status; // INSUFFICIENT | ESTIMATE
  final String? level; // LOW | MODERATE | HIGH | EXTREME
  final String? source; // APP_MOVEMENT | FIELD_OBSERVED
  final int windowMinutes;

  bool get isFieldObserved => source == 'FIELD_OBSERVED';

  String get displayLabel {
    if (status != 'ESTIMATE' || level == null) {
      return 'Dados insuficientes (privacidade k ≥ 5)';
    }
    if (isFieldObserved) {
      switch (level) {
        case 'LOW':
          return 'Lotação baixa (observada em campo)';
        case 'MODERATE':
          return 'Lotação moderada (observada em campo)';
        case 'HIGH':
          return 'Lotação alta (observada em campo)';
        case 'EXTREME':
          return 'Lotação muito alta (observada em campo)';
        default:
          return 'Dados insuficientes';
      }
    }
    switch (level) {
      case 'LOW':
        return 'Movimento baixo no app';
      case 'MODERATE':
        return 'Movimento moderado no app';
      case 'HIGH':
        return 'Movimento alto no app';
      case 'EXTREME':
        return 'Movimento muito alto no app';
      default:
        return 'Dados insuficientes';
    }
  }

  factory BeachOccupancy.fromJson(Map<String, dynamic> json) {
    return BeachOccupancy(
      beachId: json['beachId'].toString(),
      status: (json['status'] ?? 'INSUFFICIENT').toString(),
      level: json['level']?.toString(),
      source: json['source']?.toString(),
      windowMinutes: (json['windowMinutes'] as num?)?.toInt() ?? 15,
    );
  }
}

class SosResult {
  const SosResult({
    required this.callId,
    required this.status,
    required this.clientRequestId,
    required this.createdAt,
    this.acknowledgedAt,
    this.accuracyMeters,
    this.updatedAt,
  });

  final String callId;
  final String status;
  final String clientRequestId;
  final String createdAt;
  final String? acknowledgedAt;
  final double? accuracyMeters;
  final String? updatedAt;

  bool get isAcknowledged =>
      status == 'ACKNOWLEDGED' || status == 'EN_ROUTE' || status == 'ON_SCENE';
  bool get isClosed =>
      status == 'RESOLVED' || status == 'CANCELLED' || status == 'FALSE_ALARM';

  String get statusLabel => switch (status) {
        'ACKNOWLEDGED' => 'Assumido por guarda-vidas',
        'EN_ROUTE' => 'Guarda-vidas a caminho',
        'ON_SCENE' => 'Guarda-vidas no local',
        'RESOLVED' => 'Atendimento encerrado',
        'CANCELLED' => 'Chamado cancelado',
        'FALSE_ALARM' => 'Encerrado',
        _ => 'Aguardando guarda-vidas',
      };

  factory SosResult.fromJson(Map<String, dynamic> json) {
    return SosResult(
      callId: json['callId'].toString(),
      status: (json['status'] ?? 'DISPATCHED').toString(),
      clientRequestId: (json['clientRequestId'] ?? '').toString(),
      createdAt: (json['createdAt'] ?? '').toString(),
      acknowledgedAt: json['acknowledgedAt']?.toString(),
      accuracyMeters: (json['accuracyMeters'] as num?)?.toDouble(),
      updatedAt: json['updatedAt']?.toString(),
    );
  }
}

class BeachWeather {
  const BeachWeather({
    required this.enabled,
    required this.available,
    required this.stale,
    this.temperatureC,
    this.windSpeedKmh,
    this.humidityPercent,
    this.conditionLabel,
    this.fetchedAt,
    this.recommendations = const [],
  });

  final bool enabled;
  final bool available;
  final bool stale;
  final double? temperatureC;
  final double? windSpeedKmh;
  final int? humidityPercent;
  final String? conditionLabel;
  final DateTime? fetchedAt;
  final List<String> recommendations;

  factory BeachWeather.fromJson(Map<String, dynamic> json) {
    final current = json['current'] as Map<String, dynamic>?;
    final recs = (json['recommendations'] as List?)
            ?.map((e) => e.toString())
            .toList() ??
        const <String>[];
    return BeachWeather(
      enabled: json['enabled'] == true,
      available: json['available'] == true,
      stale: json['stale'] == true,
      temperatureC: (current?['temperatureC'] as num?)?.toDouble(),
      windSpeedKmh: (current?['windSpeedKmh'] as num?)?.toDouble(),
      humidityPercent: (current?['humidityPercent'] as num?)?.toInt(),
      conditionLabel: current?['conditionLabel']?.toString(),
      fetchedAt: DateTime.tryParse(json['fetchedAt']?.toString() ?? ''),
      recommendations: recs,
    );
  }
}

class TideEvent {
  const TideEvent({
    required this.time,
    required this.levelMeters,
    required this.type,
  });

  final String time;
  final double levelMeters;
  final String type;

  factory TideEvent.fromJson(Map<String, dynamic> json) {
    return TideEvent(
      time: (json['time'] ?? '').toString(),
      levelMeters: (json['levelMeters'] as num?)?.toDouble() ?? 0.0,
      type: (json['type'] ?? 'LOW').toString(),
    );
  }
}

class BeachTide {
  const BeachTide({
    required this.available,
    required this.stale,
    this.harborName,
    this.institution,
    this.events = const [],
  });

  final bool available;
  final bool stale;
  final String? harborName;
  final String? institution;
  final List<TideEvent> events;

  factory BeachTide.fromJson(Map<String, dynamic> json) {
    final events = (json['events'] as List?)
            ?.whereType<Map<String, dynamic>>()
            .map(TideEvent.fromJson)
            .toList() ??
        const <TideEvent>[];
    return BeachTide(
      available: json['available'] == true,
      stale: json['stale'] == true,
      harborName: json['harborName']?.toString(),
      institution: json['institution']?.toString(),
      events: events,
    );
  }
}
