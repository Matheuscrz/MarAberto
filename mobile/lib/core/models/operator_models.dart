import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

/// Operador autenticado (`GET /api/v1/auth/me`).
class OperatorUser {
  const OperatorUser({
    required this.id,
    required this.name,
    required this.role,
    required this.badgeNumber,
    required this.mustChangePassword,
    required this.email,
    required this.mfaEnabled,
  });

  final String id;
  final String name;
  final String role;
  final String? badgeNumber;
  final bool mustChangePassword;
  final String? email;
  final bool mfaEnabled;

  String get roleLabel => switch (role.toUpperCase()) {
        'LIFEGUARD' => 'Guarda-vidas',
        'COORDINATOR' => 'Coordenação',
        'ADMIN' => 'Administração',
        _ => role,
      };

  factory OperatorUser.fromJson(Map<String, dynamic> json) {
    return OperatorUser(
      id: (json['id'] ?? '').toString(),
      name: (json['name'] ?? '').toString(),
      role: (json['role'] ?? 'LIFEGUARD').toString(),
      badgeNumber: json['badgeNumber']?.toString(),
      mustChangePassword: json['mustChangePassword'] == true,
      email: json['email']?.toString(),
      mfaEnabled: json['mfaEnabled'] == true,
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'name': name,
        'role': role,
        if (badgeNumber != null) 'badgeNumber': badgeNumber,
        'mustChangePassword': mustChangePassword,
        if (email != null) 'email': email,
        'mfaEnabled': mfaEnabled,
      };
}

/// Sessão ativa (`GET /api/v1/auth/sessions`).
class ActiveSession {
  const ActiveSession({
    required this.id,
    required this.userAgent,
    required this.createdAt,
    required this.lastUsedAt,
    required this.expiresAt,
    required this.current,
  });

  final String id;
  final String userAgent;
  final String? createdAt;
  final String? lastUsedAt;
  final String? expiresAt;
  final bool current;

  String get deviceLabel {
    final agent = (userAgent).toLowerCase();
    if (agent.contains('android')) return 'Android';
    if (agent.contains('iphone') || agent.contains('ipad')) return 'iPhone / iPad';
    if (agent.contains('windows')) return 'Windows';
    if (agent.contains('mac os') || agent.contains('macintosh')) return 'macOS';
    if (agent.contains('linux')) return 'Linux';
    if (agent.isEmpty) return 'Dispositivo desconhecido';
    return 'Navegador';
  }

  factory ActiveSession.fromJson(Map<String, dynamic> json) {
    return ActiveSession(
      id: (json['id'] ?? '').toString(),
      userAgent: (json['userAgent'] ?? '').toString(),
      createdAt: json['createdAt']?.toString(),
      lastUsedAt: json['lastUsedAt']?.toString(),
      expiresAt: json['expiresAt']?.toString(),
      current: json['current'] == true,
    );
  }
}

class MfaSetup {
  const MfaSetup({required this.secret, required this.otpauthUri});

  final String secret;
  final String otpauthUri;

  factory MfaSetup.fromJson(Map<String, dynamic> json) {
    return MfaSetup(
      secret: (json['secret'] ?? '').toString(),
      otpauthUri: (json['otpauthUri'] ?? '').toString(),
    );
  }
}

// ---------------------------------------------------------------------------
// Plantão
// ---------------------------------------------------------------------------

enum ShiftTargetKind {
  post,
  mobileBase;

  static ShiftTargetKind fromApi(String? value) =>
      value?.toUpperCase() == 'MOBILE_BASE'
          ? ShiftTargetKind.mobileBase
          : ShiftTargetKind.post;

  String get apiValue =>
      this == ShiftTargetKind.mobileBase ? 'MOBILE_BASE' : 'POST';

  String get label =>
      this == ShiftTargetKind.mobileBase ? 'Base móvel' : 'Posto fixo';
}

enum ShiftEndReason {
  manual,
  idleTimeout,
  logout;

  static ShiftEndReason? fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'MANUAL':
        return ShiftEndReason.manual;
      case 'IDLE_TIMEOUT':
        return ShiftEndReason.idleTimeout;
      case 'LOGOUT':
        return ShiftEndReason.logout;
      default:
        return null;
    }
  }

  String get label => switch (this) {
        ShiftEndReason.manual => 'Encerrado por você',
        ShiftEndReason.idleTimeout => 'Encerrado por inatividade',
        ShiftEndReason.logout => 'Encerrado no logout',
      };
}

class ShiftTarget {
  const ShiftTarget({
    required this.id,
    required this.kind,
    required this.name,
    required this.beachName,
    required this.latitude,
    required this.longitude,
    required this.positionUpdatedAt,
    required this.positionAccuracyMeters,
    required this.coverageRadiusMeters,
  });

  final String id;
  final ShiftTargetKind kind;
  final String name;
  final String? beachName;
  final double latitude;
  final double longitude;
  final String? positionUpdatedAt;
  final double? positionAccuracyMeters;
  final int? coverageRadiusMeters;

  factory ShiftTarget.fromJson(Map<String, dynamic> json) {
    return ShiftTarget(
      id: (json['id'] ?? '').toString(),
      kind: ShiftTargetKind.fromApi(json['kind']?.toString()),
      name: (json['name'] ?? '').toString(),
      beachName: json['beachName']?.toString(),
      latitude: (json['latitude'] as num?)?.toDouble() ?? 0,
      longitude: (json['longitude'] as num?)?.toDouble() ?? 0,
      positionUpdatedAt: json['positionUpdatedAt']?.toString(),
      positionAccuracyMeters:
          (json['positionAccuracyM'] as num?)?.toDouble(),
      coverageRadiusMeters: (json['coverageRadiusMeters'] as num?)?.toInt(),
    );
  }
}

class ShiftSnapshot {
  const ShiftSnapshot({
    required this.id,
    required this.postId,
    required this.mobileBaseId,
    required this.startedAt,
    required this.endedAt,
    required this.endedReason,
    required this.lastPositionAt,
    required this.lastPositionAccuracyMeters,
  });

  final String id;
  final String? postId;
  final String? mobileBaseId;
  final String startedAt;
  final String? endedAt;
  final ShiftEndReason? endedReason;
  final String? lastPositionAt;
  final double? lastPositionAccuracyMeters;

  bool get hasStructure => postId != null || mobileBaseId != null;

  Duration get duration {
    final start = DateTime.tryParse(startedAt);
    if (start == null) return Duration.zero;
    return DateTime.now().toUtc().difference(start.toUtc());
  }

  factory ShiftSnapshot.fromJson(Map<String, dynamic> json) {
    return ShiftSnapshot(
      id: (json['id'] ?? '').toString(),
      postId: json['postId']?.toString(),
      mobileBaseId: json['mobileBaseId']?.toString(),
      startedAt: (json['startedAt'] ?? '').toString(),
      endedAt: json['endedAt']?.toString(),
      endedReason: ShiftEndReason.fromApi(json['endedReason']?.toString()),
      lastPositionAt: json['lastPositionAt']?.toString(),
      lastPositionAccuracyMeters:
          (json['lastPositionAccuracyMeters'] as num?)?.toDouble(),
    );
  }
}

// ---------------------------------------------------------------------------
// SOS / despacho
// ---------------------------------------------------------------------------

class DispatchOpenCall {
  const DispatchOpenCall({
    required this.callId,
    required this.status,
    required this.latitude,
    required this.longitude,
    required this.accuracyMeters,
    required this.createdAt,
    required this.dispatchId,
    required this.round,
    required this.distanceMeters,
    required this.positionStale,
  });

  final String callId;
  final String status;
  final double latitude;
  final double longitude;
  final double? accuracyMeters;
  final String createdAt;
  final String dispatchId;
  final int round;
  final double? distanceMeters;
  final bool positionStale;

  factory DispatchOpenCall.fromJson(Map<String, dynamic> json) {
    return DispatchOpenCall(
      callId: (json['callId'] ?? '').toString(),
      status: (json['status'] ?? '').toString(),
      latitude: (json['latitude'] as num?)?.toDouble() ?? 0,
      longitude: (json['longitude'] as num?)?.toDouble() ?? 0,
      accuracyMeters: (json['accuracyMeters'] as num?)?.toDouble(),
      createdAt: (json['createdAt'] ?? '').toString(),
      dispatchId: (json['dispatchId'] ?? '').toString(),
      round: (json['round'] as num?)?.toInt() ?? 0,
      distanceMeters: (json['distanceMeters'] as num?)?.toDouble(),
      positionStale: json['positionStale'] == true,
    );
  }
}

class DispatchAssignedCall {
  const DispatchAssignedCall({
    required this.callId,
    required this.status,
    required this.latitude,
    required this.longitude,
    required this.accuracyMeters,
    required this.createdAt,
    required this.acknowledgedAt,
    required this.dispatchId,
    required this.round,
    required this.distanceMeters,
    required this.positionStale,
    required this.currentDistanceMeters,
    required this.currentPositionAt,
    required this.currentPositionStale,
  });

  final String callId;
  final String status;
  final double latitude;
  final double longitude;
  final double? accuracyMeters;
  final String createdAt;
  final String acknowledgedAt;
  final String dispatchId;
  final int round;
  final double? distanceMeters;
  final bool positionStale;
  final double? currentDistanceMeters;
  final String? currentPositionAt;
  final bool currentPositionStale;

  factory DispatchAssignedCall.fromJson(Map<String, dynamic> json) {
    return DispatchAssignedCall(
      callId: (json['callId'] ?? '').toString(),
      status: (json['status'] ?? '').toString(),
      latitude: (json['latitude'] as num?)?.toDouble() ?? 0,
      longitude: (json['longitude'] as num?)?.toDouble() ?? 0,
      accuracyMeters: (json['accuracyMeters'] as num?)?.toDouble(),
      createdAt: (json['createdAt'] ?? '').toString(),
      acknowledgedAt: (json['acknowledgedAt'] ?? '').toString(),
      dispatchId: (json['dispatchId'] ?? '').toString(),
      round: (json['round'] as num?)?.toInt() ?? 0,
      distanceMeters: (json['distanceMeters'] as num?)?.toDouble(),
      positionStale: json['positionStale'] == true,
      currentDistanceMeters: (json['currentDistanceMeters'] as num?)?.toDouble(),
      currentPositionAt: json['currentPositionAt']?.toString(),
      currentPositionStale: json['currentPositionStale'] == true,
    );
  }
}

// ---------------------------------------------------------------------------
// Ocorrências
// ---------------------------------------------------------------------------

enum OccurrenceOrigin {
  sosCitizen,
  cbm193,
  externalOther,
  fieldAttended;

  static OccurrenceOrigin fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'SOS_CITIZEN':
        return OccurrenceOrigin.sosCitizen;
      case 'CBM_193':
        return OccurrenceOrigin.cbm193;
      case 'EXTERNAL_OTHER':
        return OccurrenceOrigin.externalOther;
      default:
        return OccurrenceOrigin.fieldAttended;
    }
  }

  String get apiValue => switch (this) {
        OccurrenceOrigin.sosCitizen => 'SOS_CITIZEN',
        OccurrenceOrigin.cbm193 => 'CBM_193',
        OccurrenceOrigin.externalOther => 'EXTERNAL_OTHER',
        OccurrenceOrigin.fieldAttended => 'FIELD_ATTENDED',
      };

  String get label => switch (this) {
        OccurrenceOrigin.sosCitizen => 'SOS do banhista',
        OccurrenceOrigin.cbm193 => 'Chamado do 193',
        OccurrenceOrigin.externalOther => 'Rádio, presencial ou outro posto',
        OccurrenceOrigin.fieldAttended => 'Atendimento em campo (sem chamado)',
      };

  /// Origem escolhível no registro manual (SOS vem do despacho).
  static const manualOptions = [
    OccurrenceOrigin.fieldAttended,
    OccurrenceOrigin.cbm193,
    OccurrenceOrigin.externalOther,
  ];
}

enum OccurrenceNature {
  rescue,
  firstAid,
  drowning,
  missingPerson,
  marineAnimal,
  other;

  static OccurrenceNature fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'RESCUE':
        return OccurrenceNature.rescue;
      case 'FIRST_AID':
        return OccurrenceNature.firstAid;
      case 'DROWNING':
        return OccurrenceNature.drowning;
      case 'MISSING_PERSON':
        return OccurrenceNature.missingPerson;
      case 'MARINE_ANIMAL':
        return OccurrenceNature.marineAnimal;
      default:
        return OccurrenceNature.other;
    }
  }

  String get apiValue => switch (this) {
        OccurrenceNature.rescue => 'RESCUE',
        OccurrenceNature.firstAid => 'FIRST_AID',
        OccurrenceNature.drowning => 'DROWNING',
        OccurrenceNature.missingPerson => 'MISSING_PERSON',
        OccurrenceNature.marineAnimal => 'MARINE_ANIMAL',
        OccurrenceNature.other => 'OTHER',
      };

  String get label => switch (this) {
        OccurrenceNature.rescue => 'Salvamento',
        OccurrenceNature.firstAid => 'Primeiros socorros',
        OccurrenceNature.drowning => 'Afogamento',
        OccurrenceNature.missingPerson => 'Pessoa desaparecida',
        OccurrenceNature.marineAnimal => 'Animal marinho',
        OccurrenceNature.other => 'Outra',
      };

  IconData get icon => switch (this) {
        OccurrenceNature.rescue => Icons.safety_check_rounded,
        OccurrenceNature.firstAid => Icons.medical_services_rounded,
        OccurrenceNature.drowning => Icons.water_rounded,
        OccurrenceNature.missingPerson => Icons.person_search_rounded,
        OccurrenceNature.marineAnimal => Icons.pets_rounded,
        OccurrenceNature.other => Icons.report_rounded,
      };
}

enum OccurrenceStatus {
  open,
  inProgress,
  closed,
  cancelled,
  falseAlarm;

  static OccurrenceStatus fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'OPEN':
        return OccurrenceStatus.open;
      case 'IN_PROGRESS':
        return OccurrenceStatus.inProgress;
      case 'CANCELLED':
        return OccurrenceStatus.cancelled;
      case 'FALSE_ALARM':
        return OccurrenceStatus.falseAlarm;
      default:
        return OccurrenceStatus.closed;
    }
  }

  String get label => switch (this) {
        OccurrenceStatus.open => 'Aberta',
        OccurrenceStatus.inProgress => 'Em atendimento',
        OccurrenceStatus.closed => 'Encerrada',
        OccurrenceStatus.cancelled => 'Cancelada',
        OccurrenceStatus.falseAlarm => 'Falso alarme',
      };

  bool get isActive =>
      this == OccurrenceStatus.open || this == OccurrenceStatus.inProgress;

  Color get color => switch (this) {
        OccurrenceStatus.open => const Color(0xFFB45309),
        OccurrenceStatus.inProgress => const Color(0xFFB91C1C),
        OccurrenceStatus.cancelled || OccurrenceStatus.falseAlarm =>
          const Color(0xFF64748B),
        OccurrenceStatus.closed => const Color(0xFF047857),
      };
}

enum OccurrenceOutcome {
  resolved,
  referred,
  falseAlarm,
  cancelled;

  static OccurrenceOutcome? fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'RESOLVED':
        return OccurrenceOutcome.resolved;
      case 'REFERRED':
        return OccurrenceOutcome.referred;
      case 'FALSE_ALARM':
        return OccurrenceOutcome.falseAlarm;
      case 'CANCELLED':
        return OccurrenceOutcome.cancelled;
      default:
        return null;
    }
  }

  String get apiValue => switch (this) {
        OccurrenceOutcome.resolved => 'RESOLVED',
        OccurrenceOutcome.referred => 'REFERRED',
        OccurrenceOutcome.falseAlarm => 'FALSE_ALARM',
        OccurrenceOutcome.cancelled => 'CANCELLED',
      };

  String get label => switch (this) {
        OccurrenceOutcome.resolved => 'Atendido e liberado no local',
        OccurrenceOutcome.referred => 'Encaminhado ao serviço de saúde',
        OccurrenceOutcome.falseAlarm => 'Falso alarme',
        OccurrenceOutcome.cancelled => 'Cancelado',
      };
}

enum CiospStatus {
  pending,
  registered,
  notRequired;

  static CiospStatus fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'REGISTERED':
        return CiospStatus.registered;
      case 'NOT_REQUIRED':
        return CiospStatus.notRequired;
      default:
        return CiospStatus.pending;
    }
  }

  String get apiValue => switch (this) {
        CiospStatus.pending => 'PENDING',
        CiospStatus.registered => 'REGISTERED',
        CiospStatus.notRequired => 'NOT_REQUIRED',
      };

  String get label => switch (this) {
        CiospStatus.pending => 'CIOSP pendente',
        CiospStatus.registered => 'CIOSP registrado',
        CiospStatus.notRequired => 'Sem CIOSP',
      };
}

class OccurrenceView {
  const OccurrenceView({
    required this.id,
    required this.number,
    required this.origin,
    required this.nature,
    required this.status,
    required this.outcome,
    required this.occurredAt,
    required this.createdAt,
    required this.acknowledgedAt,
    required this.closedAt,
    required this.emergencyCallId,
    required this.beachId,
    required this.beachName,
    required this.sectorId,
    required this.sectorLabel,
    required this.postId,
    required this.postName,
    required this.responderId,
    required this.responderName,
    required this.latitude,
    required this.longitude,
    required this.accuracyMeters,
    required this.ciospStatus,
  });

  final String id;
  final int number;
  final OccurrenceOrigin origin;
  final OccurrenceNature nature;
  final OccurrenceStatus status;
  final OccurrenceOutcome? outcome;
  final String occurredAt;
  final String createdAt;
  final String? acknowledgedAt;
  final String? closedAt;
  final String? emergencyCallId;
  final String? beachId;
  final String? beachName;
  final String? sectorId;
  final String? sectorLabel;
  final String? postId;
  final String? postName;
  final String? responderId;
  final String? responderName;
  final double? latitude;
  final double? longitude;
  final double? accuracyMeters;
  final CiospStatus ciospStatus;

  factory OccurrenceView.fromJson(Map<String, dynamic> json) {
    return OccurrenceView(
      id: (json['id'] ?? '').toString(),
      number: (json['number'] as num?)?.toInt() ?? 0,
      origin: OccurrenceOrigin.fromApi(json['origin']?.toString()),
      nature: OccurrenceNature.fromApi(json['nature']?.toString()),
      status: OccurrenceStatus.fromApi(json['status']?.toString()),
      outcome: OccurrenceOutcome.fromApi(json['outcome']?.toString()),
      occurredAt: (json['occurredAt'] ?? '').toString(),
      createdAt: (json['createdAt'] ?? '').toString(),
      acknowledgedAt: json['acknowledgedAt']?.toString(),
      closedAt: json['closedAt']?.toString(),
      emergencyCallId: json['emergencyCallId']?.toString(),
      beachId: json['beachId']?.toString(),
      beachName: json['beachName']?.toString(),
      sectorId: json['sectorId']?.toString(),
      sectorLabel: json['sectorLabel']?.toString(),
      postId: json['postId']?.toString(),
      postName: json['postName']?.toString(),
      responderId: json['responderId']?.toString(),
      responderName: json['responderName']?.toString(),
      latitude: (json['latitude'] as num?)?.toDouble(),
      longitude: (json['longitude'] as num?)?.toDouble(),
      accuracyMeters: (json['accuracyMeters'] as num?)?.toDouble(),
      ciospStatus: CiospStatus.fromApi(json['ciospStatus']?.toString()),
    );
  }
}

class VictimView {
  const VictimView({
    required this.recorded,
    required this.revealed,
    required this.name,
    required this.age,
    required this.contact,
    required this.condition,
  });

  final bool recorded;
  final bool revealed;
  final String? name;
  final String? age;
  final String? contact;
  final String? condition;

  factory VictimView.fromJson(Map<String, dynamic> json) {
    return VictimView(
      recorded: json['recorded'] == true,
      revealed: json['revealed'] == true,
      name: json['name']?.toString(),
      age: json['age']?.toString(),
      contact: json['contact']?.toString(),
      condition: json['condition']?.toString(),
    );
  }
}

class OccurrenceDetail {
  const OccurrenceDetail({
    required this.occurrence,
    required this.summary,
    required this.outcomeNotes,
    required this.referenceText,
    required this.externalProtocol,
    required this.ciospProtocol,
    required this.ciospRegisteredAt,
    required this.closedBy,
    required this.closedByName,
    required this.victim,
    required this.version,
  });

  final OccurrenceView occurrence;
  final String? summary;
  final String? outcomeNotes;
  final String? referenceText;
  final String? externalProtocol;
  final String? ciospProtocol;
  final String? ciospRegisteredAt;
  final String? closedBy;
  final String? closedByName;
  final VictimView victim;
  final int version;

  factory OccurrenceDetail.fromJson(Map<String, dynamic> json) {
    return OccurrenceDetail(
      occurrence:
          OccurrenceView.fromJson(json['occurrence'] as Map<String, dynamic>? ?? const {}),
      summary: json['summary']?.toString(),
      outcomeNotes: json['outcomeNotes']?.toString(),
      referenceText: json['referenceText']?.toString(),
      externalProtocol: json['externalProtocol']?.toString(),
      ciospProtocol: json['ciospProtocol']?.toString(),
      ciospRegisteredAt: json['ciospRegisteredAt']?.toString(),
      closedBy: json['closedBy']?.toString(),
      closedByName: json['closedByName']?.toString(),
      victim: VictimView.fromJson(
        json['victim'] as Map<String, dynamic>? ?? const {},
      ),
      version: (json['version'] as num?)?.toInt() ?? 0,
    );
  }
}

class OccurrenceCursor {
  const OccurrenceCursor({required this.occurredAt, required this.number});

  final String occurredAt;
  final int number;
}

class OccurrencePageData {
  const OccurrencePageData({
    required this.items,
    required this.nextCursor,
    required this.hasMore,
  });

  final List<OccurrenceView> items;
  final OccurrenceCursor? nextCursor;
  final bool hasMore;

  factory OccurrencePageData.fromJson(Map<String, dynamic> json) {
    final raw = json['items'] as List<dynamic>? ?? const [];
    final cursor = json['nextCursor'] as Map<String, dynamic>?;
    return OccurrencePageData(
      items: raw
          .whereType<Map<String, dynamic>>()
          .map(OccurrenceView.fromJson)
          .toList(),
      nextCursor: cursor == null
          ? null
          : OccurrenceCursor(
              occurredAt: (cursor['occurredAt'] ?? '').toString(),
              number: (cursor['number'] as num?)?.toInt() ?? 0,
            ),
      hasMore: json['hasMore'] == true,
    );
  }
}

class DuplicateCandidate {
  const DuplicateCandidate({
    required this.kind,
    required this.id,
    required this.number,
    required this.origin,
    required this.status,
    required this.occurredAt,
    required this.distanceMeters,
  });

  final String kind;
  final String id;
  final int? number;
  final String origin;
  final String status;
  final String occurredAt;
  final double distanceMeters;

  factory DuplicateCandidate.fromJson(Map<String, dynamic> json) {
    return DuplicateCandidate(
      kind: (json['kind'] ?? '').toString(),
      id: (json['id'] ?? '').toString(),
      number: (json['number'] as num?)?.toInt(),
      origin: (json['origin'] ?? '').toString(),
      status: (json['status'] ?? '').toString(),
      occurredAt: (json['occurredAt'] ?? '').toString(),
      distanceMeters: (json['distanceMeters'] as num?)?.toDouble() ?? 0,
    );
  }
}

class CreateOccurrenceResult {
  const CreateOccurrenceResult({
    required this.detail,
    required this.possibleDuplicates,
  });

  final OccurrenceDetail detail;
  final List<DuplicateCandidate> possibleDuplicates;
}

// ---------------------------------------------------------------------------
// Estruturas (postos e bases)
// ---------------------------------------------------------------------------

enum StationKind {
  fixed,
  mobile;

  static StationKind fromApi(String? value) =>
      value?.toUpperCase() == 'MOBILE' ? StationKind.mobile : StationKind.fixed;

  String get apiValue => this == StationKind.mobile ? 'MOBILE' : 'FIXED';

  String get label => this == StationKind.mobile ? 'Base móvel' : 'Posto fixo';
}

enum StationPositionSource {
  manual,
  deviceGps,
  mapPick;

  static StationPositionSource fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'DEVICE_GPS':
        return StationPositionSource.deviceGps;
      case 'MAP_PICK':
        return StationPositionSource.mapPick;
      default:
        return StationPositionSource.manual;
    }
  }

  String get label => switch (this) {
        StationPositionSource.manual => 'Posição de cadastro',
        StationPositionSource.deviceGps => 'GPS do aparelho',
        StationPositionSource.mapPick => 'Ponto escolhido no mapa',
      };
}

class OperatorStation {
  const OperatorStation({
    required this.id,
    required this.kind,
    required this.name,
    required this.beachId,
    required this.beachName,
    required this.latitude,
    required this.longitude,
    required this.positionSource,
    required this.positionAccuracyMeters,
    required this.positionUpdatedAt,
    required this.active,
    required this.deactivatedAt,
    required this.statusNote,
    required this.photoUrls,
  });

  final String id;
  final StationKind kind;
  final String name;
  final String? beachId;
  final String? beachName;
  final double latitude;
  final double longitude;
  final StationPositionSource positionSource;
  final double? positionAccuracyMeters;
  final String? positionUpdatedAt;
  final bool active;
  final String? deactivatedAt;
  final String? statusNote;
  final List<String> photoUrls;

  factory OperatorStation.fromJson(Map<String, dynamic> json) {
    final photos = json['photoUrls'] as List<dynamic>? ?? const [];
    return OperatorStation(
      id: (json['id'] ?? '').toString(),
      kind: StationKind.fromApi(json['kind']?.toString()),
      name: (json['name'] ?? '').toString(),
      beachId: json['beachId']?.toString(),
      beachName: json['beachName']?.toString(),
      latitude: (json['latitude'] as num?)?.toDouble() ?? 0,
      longitude: (json['longitude'] as num?)?.toDouble() ?? 0,
      positionSource:
          StationPositionSource.fromApi(json['positionSource']?.toString()),
      positionAccuracyMeters:
          (json['positionAccuracyM'] as num?)?.toDouble(),
      positionUpdatedAt: json['positionUpdatedAt']?.toString(),
      active: json['active'] == true,
      deactivatedAt: json['deactivatedAt']?.toString(),
      statusNote: json['statusNote']?.toString(),
      photoUrls: photos.map((e) => e.toString()).toList(),
    );
  }
}

class StationPageData {
  const StationPageData({
    required this.items,
    required this.nextCursor,
    required this.hasMore,
    required this.total,
  });

  final List<OperatorStation> items;
  final String? nextCursor;
  final bool hasMore;
  final int total;

  factory StationPageData.fromJson(Map<String, dynamic> json) {
    final raw = json['items'] as List<dynamic>? ?? const [];
    return StationPageData(
      items: raw
          .whereType<Map<String, dynamic>>()
          .map(OperatorStation.fromJson)
          .toList(),
      nextCursor: json['nextCursor']?.toString(),
      hasMore: json['hasMore'] == true,
      total: (json['total'] as num?)?.toInt() ?? 0,
    );
  }
}

// ---------------------------------------------------------------------------
// Zonas de risco
// ---------------------------------------------------------------------------

enum RiskType {
  ripCurrent,
  submergedDropOff,
  strongWaves,
  rocksAndPiers,
  whirlpoolOrDeepPool,
  marineAnimals,
  waterPollution,
  extremeWeather,
  other;

  static RiskType fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'RIP_CURRENT':
        return RiskType.ripCurrent;
      case 'SUBMERGED_DROP_OFF':
        return RiskType.submergedDropOff;
      case 'STRONG_WAVES':
        return RiskType.strongWaves;
      case 'ROCKS_AND_PIERS':
        return RiskType.rocksAndPiers;
      case 'WHIRLPOOL_OR_DEEP_POOL':
        return RiskType.whirlpoolOrDeepPool;
      case 'MARINE_ANIMALS':
        return RiskType.marineAnimals;
      case 'WATER_POLLUTION':
        return RiskType.waterPollution;
      case 'EXTREME_WEATHER':
        return RiskType.extremeWeather;
      default:
        return RiskType.other;
    }
  }

  String get apiValue => switch (this) {
        RiskType.ripCurrent => 'RIP_CURRENT',
        RiskType.submergedDropOff => 'SUBMERGED_DROP_OFF',
        RiskType.strongWaves => 'STRONG_WAVES',
        RiskType.rocksAndPiers => 'ROCKS_AND_PIERS',
        RiskType.whirlpoolOrDeepPool => 'WHIRLPOOL_OR_DEEP_POOL',
        RiskType.marineAnimals => 'MARINE_ANIMALS',
        RiskType.waterPollution => 'WATER_POLLUTION',
        RiskType.extremeWeather => 'EXTREME_WEATHER',
        RiskType.other => 'OTHER',
      };

  String get label => switch (this) {
        RiskType.ripCurrent => 'Corrente de retorno',
        RiskType.submergedDropOff => 'Vala ou degrau submerso',
        RiskType.strongWaves => 'Ondas fortes / arrebentação',
        RiskType.rocksAndPiers => 'Pedras, costão ou píer',
        RiskType.whirlpoolOrDeepPool => 'Redemoinho ou poço profundo',
        RiskType.marineAnimals => 'Animais marinhos',
        RiskType.waterPollution => 'Água imprópria / poluição',
        RiskType.extremeWeather => 'Tempo severo',
        RiskType.other => 'Outro risco',
      };

  Color get color => switch (this) {
        RiskType.ripCurrent => const Color(0xFFEF4444),
        RiskType.submergedDropOff => const Color(0xFFF97316),
        RiskType.strongWaves => const Color(0xFFF59E0B),
        RiskType.rocksAndPiers => const Color(0xFF7C3AED),
        RiskType.whirlpoolOrDeepPool => const Color(0xFF0EA5E9),
        RiskType.marineAnimals => const Color(0xFFD946EF),
        RiskType.waterPollution => const Color(0xFF65A30D),
        RiskType.extremeWeather => const Color(0xFF0F172A),
        RiskType.other => const Color(0xFF64748B),
      };
}

enum RiskPersistence {
  permanent,
  semiPermanent,
  ephemeral;

  static RiskPersistence fromApi(String? value) {
    switch (value?.toUpperCase()) {
      case 'SEMI_PERMANENT':
        return RiskPersistence.semiPermanent;
      case 'EPHEMERAL':
        return RiskPersistence.ephemeral;
      default:
        return RiskPersistence.permanent;
    }
  }

  String get apiValue => switch (this) {
        RiskPersistence.permanent => 'PERMANENT',
        RiskPersistence.semiPermanent => 'SEMI_PERMANENT',
        RiskPersistence.ephemeral => 'EPHEMERAL',
      };

  String get label => switch (this) {
        RiskPersistence.permanent => 'Permanente',
        RiskPersistence.semiPermanent => 'Temporária (com validade)',
        RiskPersistence.ephemeral => 'Efêmera',
      };

  bool get needsValidity => this != RiskPersistence.permanent;
}

/// Área de banho resumida para seletores operacionais
/// (`GET /api/v1/operations/risk-zones/beaches`).
class BeachOption {
  const BeachOption({
    required this.id,
    required this.name,
    required this.kind,
    required this.municipality,
    required this.stateCode,
    required this.sectorCount,
  });

  final String id;
  final String name;
  final String kind;
  final String municipality;
  final String stateCode;
  final int sectorCount;

  String get kindLabel => switch (kind) {
        'RIVER' => 'Rio',
        'DAM' => 'Barragem',
        'LAGOON' => 'Lagoa',
        _ => 'Praia',
      };

  factory BeachOption.fromJson(Map<String, dynamic> json) {
    return BeachOption(
      id: (json['id'] ?? '').toString(),
      name: (json['name'] ?? '').toString(),
      kind: (json['kind'] ?? 'BEACH').toString(),
      municipality: (json['municipality'] ?? '').toString(),
      stateCode: (json['stateCode'] ?? '').toString(),
      sectorCount: (json['sectorCount'] as num?)?.toInt() ?? 0,
    );
  }
}

class ManagedRiskZone {

  const ManagedRiskZone({
    required this.id,
    required this.beachId,
    required this.beachName,
    required this.name,
    required this.riskType,
    required this.persistence,
    required this.description,
    required this.color,
    required this.validFrom,
    required this.validUntil,
    required this.lastConfirmedAt,
    required this.active,
    required this.rings,
  });

  final String id;
  final String beachId;
  final String? beachName;
  final String name;
  final RiskType riskType;
  final RiskPersistence persistence;
  final String? description;
  final String? color;
  final String? validFrom;
  final String? validUntil;
  final String? lastConfirmedAt;
  final bool active;
  final List<List<LatLngLike>> rings;

  bool get isExpired {
    final until = DateTime.tryParse(validUntil ?? '');
    if (until == null) return false;
    return until.isBefore(DateTime.now().toUtc());
  }

  factory ManagedRiskZone.fromJson(Map<String, dynamic> json) {
    return ManagedRiskZone(
      id: (json['id'] ?? '').toString(),
      beachId: (json['beachId'] ?? '').toString(),
      beachName: json['beachName']?.toString(),
      name: (json['name'] ?? '').toString(),
      riskType: RiskType.fromApi(json['riskType']?.toString()),
      persistence: RiskPersistence.fromApi(json['persistence']?.toString()),
      description: json['description']?.toString(),
      color: json['color']?.toString(),
      validFrom: json['validFrom']?.toString(),
      validUntil: json['validUntil']?.toString(),
      lastConfirmedAt: json['lastConfirmedAt']?.toString(),
      active: json['active'] == true,
      rings: parseGeoJsonRings(json['geometry']),
    );
  }
}

/// Ponto geográfico neutro usado pelos polígonos de zona de risco.
///
/// Evita acoplar o modelo ao pacote de mapa; a conversão para `LatLng` fica na
/// camada que desenha.
class LatLngLike {
  const LatLngLike(this.latitude, this.longitude);

  final double latitude;
  final double longitude;
}

List<List<LatLngLike>> parseGeoJsonRings(dynamic geometry) {
  if (geometry is! Map<String, dynamic>) return const [];
  final type = (geometry['type'] ?? '').toString();
  final coordinates = geometry['coordinates'];
  final rings = <List<LatLngLike>>[];

  List<LatLngLike>? ringFrom(dynamic rawRing) {
    if (rawRing is! List) return null;
    final points = <LatLngLike>[];
    for (final point in rawRing) {
      if (point is List && point.length >= 2) {
        final lon = (point[0] as num?)?.toDouble();
        final lat = (point[1] as num?)?.toDouble();
        if (lat != null && lon != null) {
          points.add(LatLngLike(lat, lon));
        }
      }
    }
    return points.length >= 3 ? points : null;
  }

  if (type == 'Polygon' && coordinates is List) {
    for (final rawRing in coordinates) {
      final ring = ringFrom(rawRing);
      if (ring != null) rings.add(ring);
    }
  } else if (type == 'MultiPolygon' && coordinates is List) {
    for (final polygon in coordinates) {
      if (polygon is! List) continue;
      for (final rawRing in polygon) {
        final ring = ringFrom(rawRing);
        if (ring != null) rings.add(ring);
      }
    }
  }
  return rings;
}

/// Distância haversine em metros (usada para ordenar destinos do plantão).
double distanceMeters(
  double lat1,
  double lon1,
  double lat2,
  double lon2,
) {
  const earthRadius = 6371000.0;
  final dLat = _radians(lat2 - lat1);
  final dLon = _radians(lon2 - lon1);
  final a = math.sin(dLat / 2) * math.sin(dLat / 2) +
      math.cos(_radians(lat1)) *
          math.cos(_radians(lat2)) *
          math.sin(dLon / 2) *
          math.sin(dLon / 2);
  return earthRadius * 2 * math.atan2(math.sqrt(a), math.sqrt(1 - a));
}

double _radians(double degrees) => degrees * math.pi / 180;
