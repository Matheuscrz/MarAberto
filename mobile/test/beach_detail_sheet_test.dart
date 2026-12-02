import 'package:flutter_test/flutter_test.dart';
import 'package:latlong2/latlong.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:mobile/features/beaches/beach_detail_sheet.dart';
import 'package:mobile/features/beaches/occupancy_sampler.dart';

class _FakePublicApi extends PublicApi {
  @override
  Future<BeachDetail> fetchBeachDetail(String beachId) async {
    return BeachDetail(
      id: beachId,
      name: 'Praia dos Artistas',
      kind: 'BEACH',
      municipality: 'Aracaju',
      stateCode: 'SE',
      latitude: -10.9500,
      longitude: -37.0400,
      sectors: const [],
    );
  }

  @override
  Future<BeachOccupancy> fetchBeachOccupancy(String beachId) async {
    return BeachOccupancy(
      beachId: beachId,
      status: 'INSUFFICIENT',
      level: null,
      windowMinutes: 15,
    );
  }

  @override
  Future<List<BeachFlagSignal>> fetchFlags({
    String? beachId,
    double? latitude,
    double? longitude,
    bool includeExpired = false,
  }) async {
    return const [];
  }
}

void main() {
  test('RiskZoneFeature lê beachId e beachName do GeoJSON', () {
    final zones = RiskZoneFeature.parseGeoJsonCollection({
      'type': 'FeatureCollection',
      'features': [
        {
          'id': 'rz-restinho',
          'properties': {
            'beachId': 'beach-restinho',
            'beachName': 'Praia do Restinho',
            'name': 'Vala do Restinho',
            'severity': 'HIGH',
            'kind': 'PERMANENT',
          },
          'geometry': {
            'type': 'Polygon',
            'coordinates': [
              [
                [-37.05, -10.95],
                [-37.04, -10.95],
                [-37.04, -10.94],
                [-37.05, -10.95],
              ],
            ],
          },
        },
      ],
    });

    expect(zones, hasLength(1));
    expect(zones.first.beachId, 'beach-restinho');
    expect(zones.first.beachName, 'Praia do Restinho');
  });

  testWidgets(
      'BeachDetailSheet exibe apenas zonas de risco pertencentes à praia selecionada',
      (tester) async {
    const artistas = BeachSummary(
      id: 'beach-artistas',
      name: 'Praia dos Artistas',
      kind: 'BEACH',
      municipality: 'Aracaju',
      stateCode: 'SE',
      sectorCount: 2,
      latitude: -10.9500,
      longitude: -37.0400,
      distanceMeters: 200,
    );

    // Zona da Praia do Restinho a apenas ~110m de distância, mas com outro beachId
    const zoneRestinho = RiskZoneFeature(
      id: 'rz-restinho',
      name: 'Pedral do Restinho',
      severity: 'HIGH',
      kind: 'PERMANENT',
      description: 'Corrente forte',
      rings: [
        [LatLng(-10.9510, -37.0400), LatLng(-10.9515, -37.0405)],
      ],
      beachId: 'beach-restinho',
      beachName: 'Praia do Restinho',
    );

    const zoneArtistas = RiskZoneFeature(
      id: 'rz-artistas',
      name: 'Vala dos Artistas',
      severity: 'MODERATE',
      kind: 'SEMI_PERMANENT',
      description: 'Atenção na maré vazante',
      rings: [
        [LatLng(-10.9502, -37.0402), LatLng(-10.9504, -37.0404)],
      ],
      beachId: 'beach-artistas',
      beachName: 'Praia dos Artistas',
    );

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: BeachDetailSheet(
            summary: artistas,
            api: _FakePublicApi(),
            occupancySampler: OccupancySampler(),
            riskZones: const [zoneRestinho, zoneArtistas],
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Vala dos Artistas'), findsOneWidget);
    expect(find.text('Pedral do Restinho'), findsNothing);
  });
}
