import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/features/about/about_page.dart';
import 'package:mobile/features/about/system_about_page.dart';
import 'package:mobile/features/auth/auth_controller.dart';
import 'package:mobile/features/beaches/occupancy_sampler.dart';

void main() {
  test('FlagColor maps API values accurately', () {
    expect(FlagColor.fromApi('GREEN'), FlagColor.green);
    expect(FlagColor.fromApi('RED'), FlagColor.red);
    expect(FlagColor.fromApi('BLACK'), FlagColor.black);
  });

  test('RiskZoneFeature parses GeoJSON Polygon', () {
    final zones = RiskZoneFeature.parseGeoJsonCollection({
      'type': 'FeatureCollection',
      'features': [
        {
          'id': 'rz-1',
          'properties': {
            'name': 'Foz do Rio',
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
    expect(zones.first.name, 'Foz do Rio');
    expect(zones.first.rings.first, hasLength(4));
  });

  testWidgets('AboutPage displays 193 non-replacement notice', (tester) async {
    final auth = AuthController();
    final sampler = OccupancySampler();
    await tester.pumpWidget(
      MaterialApp(
        home: AboutPage(
          authController: auth,
          occupancySampler: sampler,
          onOpenLogin: () {},
        ),
      ),
    );
    expect(find.textContaining('193'), findsWidgets);
    expect(find.textContaining('LGPD'), findsOneWidget);
  });

  testWidgets('SystemAboutPage displays version, MIT open source and 193', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(home: SystemAboutPage()),
    );
    expect(find.textContaining('1.2.0'), findsOneWidget);
    expect(find.textContaining('MIT'), findsWidgets);
    expect(find.textContaining('193'), findsWidgets);
  });
}
