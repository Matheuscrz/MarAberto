import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/models/operator_models.dart';

void main() {
  group('Plantão', () {
    test('mapeia o tipo de destino a partir da API', () {
      expect(ShiftTargetKind.fromApi('POST'), ShiftTargetKind.post);
      expect(ShiftTargetKind.fromApi('MOBILE_BASE'), ShiftTargetKind.mobileBase);
      expect(ShiftTargetKind.fromApi(null), ShiftTargetKind.post);
      expect(ShiftTargetKind.mobileBase.apiValue, 'MOBILE_BASE');
    });

    test('mapeia o motivo de encerramento', () {
      expect(ShiftEndReason.fromApi('MANUAL'), ShiftEndReason.manual);
      expect(ShiftEndReason.fromApi('IDLE_TIMEOUT'), ShiftEndReason.idleTimeout);
      expect(ShiftEndReason.fromApi('LOGOUT'), ShiftEndReason.logout);
      expect(ShiftEndReason.fromApi('QUALQUER'), isNull);
    });

    test('ShiftSnapshot calcula estrutura e duração', () {
      final started = DateTime.now().toUtc().subtract(const Duration(hours: 2));
      final shift = ShiftSnapshot.fromJson({
        'id': 'shift-1',
        'postId': null,
        'mobileBaseId': 'base-1',
        'startedAt': started.toIso8601String(),
        'endedAt': null,
        'endedReason': null,
        'lastPositionAt': null,
        'lastPositionAccuracyMeters': 12.5,
      });

      expect(shift.hasStructure, isTrue);
      expect(shift.duration.inMinutes, greaterThanOrEqualTo(119));
      expect(shift.lastPositionAccuracyMeters, 12.5);
    });

    test('ShiftTarget lê a precisão e o raio de cobertura', () {
      final target = ShiftTarget.fromJson({
        'id': 'post-1',
        'kind': 'POST',
        'name': 'Posto Central',
        'beachName': 'Praia Grande',
        'latitude': -10.5,
        'longitude': -37.2,
        'positionUpdatedAt': '2026-01-01T10:00:00Z',
        'positionAccuracyM': 8,
        'coverageRadiusMeters': 1200,
      });

      expect(target.kind, ShiftTargetKind.post);
      expect(target.beachName, 'Praia Grande');
      expect(target.positionAccuracyMeters, 8);
      expect(target.coverageRadiusMeters, 1200);
    });
  });

  group('Ocorrências', () {
    test('mapeia origem, natureza, status e desfecho', () {
      expect(OccurrenceOrigin.fromApi('CBM_193'), OccurrenceOrigin.cbm193);
      expect(OccurrenceNature.fromApi('DROWNING'), OccurrenceNature.drowning);
      expect(OccurrenceStatus.fromApi('IN_PROGRESS'), OccurrenceStatus.inProgress);
      expect(OccurrenceStatus.fromApi('X'), OccurrenceStatus.closed);
      expect(OccurrenceOutcome.fromApi('REFERRED'), OccurrenceOutcome.referred);
      expect(OccurrenceOutcome.fromApi(null), isNull);
    });

    test('status ativo cobre aberta e em atendimento', () {
      expect(OccurrenceStatus.open.isActive, isTrue);
      expect(OccurrenceStatus.inProgress.isActive, isTrue);
      expect(OccurrenceStatus.closed.isActive, isFalse);
      expect(OccurrenceStatus.cancelled.isActive, isFalse);
    });

    test('somente origens de campo entram no registro manual', () {
      expect(OccurrenceOrigin.manualOptions, isNot(contains(OccurrenceOrigin.sosCitizen)));
      expect(OccurrenceOrigin.manualOptions, contains(OccurrenceOrigin.cbm193));
    });

    test('CiospStatus serializa corretamente', () {
      expect(CiospStatus.pending.apiValue, 'PENDING');
      expect(CiospStatus.registered.apiValue, 'REGISTERED');
      expect(CiospStatus.notRequired.apiValue, 'NOT_REQUIRED');
    });

    test('OccurrencePageData lê itens, cursor e hasMore', () {
      final page = OccurrencePageData.fromJson({
        'items': [
          {
            'id': 'occ-1',
            'number': 42,
            'origin': 'SOS_CITIZEN',
            'nature': 'RESCUE',
            'status': 'OPEN',
            'outcome': null,
            'occurredAt': '2026-01-01T12:00:00Z',
            'createdAt': '2026-01-01T12:01:00Z',
            'acknowledgedAt': null,
            'closedAt': null,
            'emergencyCallId': 'call-1',
            'beachId': 'beach-1',
            'beachName': 'Praia Grande',
            'sectorId': 'sector-2',
            'sectorLabel': 'Setor 2',
            'postId': null,
            'postName': null,
            'responderId': 'user-1',
            'responderName': 'Ana',
            'latitude': -10.5,
            'longitude': -37.2,
            'accuracyMeters': 6.0,
            'ciospStatus': 'PENDING',
          },
        ],
        'nextCursor': {'occurredAt': '2026-01-01T12:00:00Z', 'number': 42},
        'hasMore': true,
      });

      expect(page.items, hasLength(1));
      final occurrence = page.items.first;
      expect(occurrence.number, 42);
      expect(occurrence.nature, OccurrenceNature.rescue);
      expect(occurrence.beachName, 'Praia Grande');
      expect(occurrence.ciospStatus, CiospStatus.pending);
      expect(page.nextCursor?.number, 42);
      expect(page.hasMore, isTrue);
    });

    test('OccurrenceDetail lê vítima mascarada', () {
      final detail = OccurrenceDetail.fromJson({
        'occurrence': {
          'id': 'occ-1',
          'number': 7,
          'origin': 'FIELD_ATTENDED',
          'nature': 'FIRST_AID',
          'status': 'CLOSED',
          'occurredAt': '2026-01-01T12:00:00Z',
          'createdAt': '2026-01-01T12:00:00Z',
          'ciospStatus': 'NOT_REQUIRED',
        },
        'summary': 'Atendimento concluído',
        'victim': {'recorded': true, 'revealed': false},
        'version': 3,
      });

      expect(detail.summary, 'Atendimento concluído');
      expect(detail.victim.recorded, isTrue);
      expect(detail.victim.revealed, isFalse);
      expect(detail.victim.name, isNull);
      expect(detail.version, 3);
    });
  });

  group('Estruturas', () {
    test('OperatorStation lê posição e estado', () {
      final station = OperatorStation.fromJson({
        'id': 'st-1',
        'kind': 'MOBILE',
        'name': 'Base Norte',
        'beachId': null,
        'beachName': null,
        'latitude': -10.5,
        'longitude': -37.2,
        'positionSource': 'DEVICE_GPS',
        'positionAccuracyM': 9.5,
        'positionUpdatedAt': '2026-01-01T10:00:00Z',
        'active': true,
        'deactivatedAt': null,
        'statusNote': null,
        'photoUrls': ['/api/v1/media/1'],
      });

      expect(station.kind, StationKind.mobile);
      expect(station.positionSource, StationPositionSource.deviceGps);
      expect(station.photoUrls, hasLength(1));
      expect(station.active, isTrue);
    });

    test('StationPageData preserva o cursor opaco', () {
      final page = StationPageData.fromJson({
        'items': const [],
        'nextCursor': 'abc123',
        'hasMore': true,
        'total': 12,
      });

      expect(page.nextCursor, 'abc123');
      expect(page.total, 12);
    });
  });

  group('Zonas de risco', () {
    test('lê o polígono GeoJSON em anéis de pontos', () {
      final zone = ManagedRiskZone.fromJson({
        'id': 'rz-1',
        'beachId': 'beach-1',
        'beachName': 'Praia Grande',
        'name': 'Corrente na foz',
        'riskType': 'RIP_CURRENT',
        'persistence': 'SEMI_PERMANENT',
        'description': 'Não entrar neste trecho',
        'validFrom': '2026-01-01T00:00:00Z',
        'validUntil': '2026-01-08T00:00:00Z',
        'lastConfirmedAt': null,
        'active': true,
        'geometry': {
          'type': 'Polygon',
          'coordinates': [
            [
              [-37.20, -10.50],
              [-37.19, -10.50],
              [-37.19, -10.51],
              [-37.20, -10.50],
            ],
          ],
        },
      });

      expect(zone.riskType, RiskType.ripCurrent);
      expect(zone.persistence, RiskPersistence.semiPermanent);
      expect(zone.rings, hasLength(1));
      expect(zone.rings.first, hasLength(4));
      expect(zone.rings.first.first.latitude, -10.50);
      expect(zone.rings.first.first.longitude, -37.20);
      expect(zone.active, isTrue);
    });

    test('ignora geometria inválida e MultiPolygon é suportado', () {
      expect(parseGeoJsonRings(null), isEmpty);
      expect(
        parseGeoJsonRings({
          'type': 'Polygon',
          'coordinates': [
            [
              [1, 2],
              [3, 4],
            ],
          ],
        }),
        isEmpty,
      );

      final multi = parseGeoJsonRings({
        'type': 'MultiPolygon',
        'coordinates': [
          [
            [
              [1, 2],
              [3, 4],
              [5, 6],
              [1, 2],
            ],
          ],
          [
            [
              [7, 8],
              [9, 10],
              [11, 12],
            ],
          ],
        ],
      });
      expect(multi, hasLength(2));
    });

    test('persistência temporária exige validade', () {
      expect(RiskPersistence.permanent.needsValidity, isFalse);
      expect(RiskPersistence.semiPermanent.needsValidity, isTrue);
      expect(RiskPersistence.ephemeral.needsValidity, isTrue);
    });
  });

  group('Utilidades', () {
    test('distanceMeters mede a distância em metros', () {
      final same = distanceMeters(-10.0, -37.0, -10.0, -37.0);
      expect(same, closeTo(0, 0.001));

      // ~111 km por grau de latitude.
      final oneDegree = distanceMeters(-10.0, -37.0, -11.0, -37.0);
      expect(oneDegree, greaterThan(110000));
      expect(oneDegree, lessThan(112000));
    });
  });

  group('Formatação pt-BR', () {
    test('formatDistance usa metros e vírgula em km', () {
      expect(formatDistance(950), '950 m');
      expect(formatDistance(1500), '1,5 km');
      expect(formatDistance(null), '—');
    });

    test('formatAccuracy lida com precisão desconhecida', () {
      expect(formatAccuracy(null), 'precisão desconhecida');
      expect(formatAccuracy(0), 'precisão desconhecida');
      expect(formatAccuracy(12.4), '±12 m');
    });

    test('formatDuration resume horas e minutos', () {
      expect(formatDuration(const Duration(minutes: 45)), '45min');
      expect(formatDuration(const Duration(hours: 2, minutes: 5)), '2h 05min');
    });

    test('formatDateTime devolve traço para valores inválidos', () {
      expect(formatDateTime(null), '—');
      expect(formatDateTime('não é data'), '—');
    });
  });
}
