import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:mobile/features/sos/sos_sheet.dart';

class _FastThenAccurateLocationService extends LocationService {
  bool fastCalled = false;
  bool highCalled = false;

  @override
  Future<LocationReadResult> readFastPosition({
    bool requestIfDenied = true,
    Duration timeout = const Duration(seconds: 2),
    Duration maxLastKnownAge = const Duration(minutes: 2),
  }) async {
    fastCalled = true;
    return const LocationReadResult(
      status: LocationAccessStatus.granted,
      position: DevicePosition(
        latitude: -10.9472,
        longitude: -37.0731,
        accuracyMeters: 120,
      ),
    );
  }

  @override
  Future<LocationReadResult> readCurrentPosition({
    bool requestIfDenied = true,
    Duration timeout = const Duration(seconds: 8),
  }) async {
    highCalled = true;
    return const LocationReadResult(
      status: LocationAccessStatus.granted,
      position: DevicePosition(
        latitude: -10.9475,
        longitude: -37.0733,
        accuracyMeters: 6,
      ),
    );
  }
}

class _FakeSosPublicApi extends PublicApi {
  String? createdRequestId;
  bool refinedCalled = false;
  double? refinedAccuracy;

  @override
  Future<SosResult> createEmergencyCall({
    required String clientRequestId,
    required double latitude,
    required double longitude,
    double? accuracyMeters,
  }) async {
    createdRequestId = clientRequestId;
    return SosResult(
      callId: '11111111-2222-3333-4444-555555555555',
      status: 'DISPATCHED',
      clientRequestId: clientRequestId,
      createdAt: '2026-12-07T12:00:00Z',
      accuracyMeters: accuracyMeters,
    );
  }

  @override
  Future<SosResult> refineEmergencyCallLocation({
    required String clientRequestId,
    required double latitude,
    required double longitude,
    double? accuracyMeters,
  }) async {
    refinedCalled = true;
    refinedAccuracy = accuracyMeters;
    return SosResult(
      callId: '11111111-2222-3333-4444-555555555555',
      status: 'ACKNOWLEDGED',
      clientRequestId: clientRequestId,
      createdAt: '2026-12-07T12:00:00Z',
      accuracyMeters: accuracyMeters,
    );
  }

  @override
  Future<SosResult> fetchEmergencyCallStatus(String clientRequestId) async {
    return SosResult(
      callId: '11111111-2222-3333-4444-555555555555',
      status: 'ACKNOWLEDGED',
      clientRequestId: clientRequestId,
      createdAt: '2026-12-07T12:00:00Z',
    );
  }
}

void main() {
  testWidgets('SosSheet usa fast-path, refina GPS e exibe status assumido',
      (tester) async {
    final location = _FastThenAccurateLocationService();
    final api = _FakeSosPublicApi();

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SosSheet(api: api, locationService: location),
        ),
      ),
    );

    await tester.tap(find.text('Confirmar envio de SOS'));
    await tester.pumpAndSettle();

    expect(location.fastCalled, isTrue);
    expect(location.highCalled, isTrue);
    expect(api.createdRequestId, isNotNull);
    expect(api.refinedCalled, isTrue);
    expect(api.refinedAccuracy, 6);
    expect(find.text('Guarda-vidas assumiu seu chamado!'), findsOneWidget);
  });

  test('BeachOccupancy exibe rótulo honesto conforme origem', () {
    const appMovement = BeachOccupancy(
      beachId: 'b1',
      status: 'ESTIMATE',
      level: 'MODERATE',
      source: 'APP_MOVEMENT',
      windowMinutes: 15,
    );
    const fieldObserved = BeachOccupancy(
      beachId: 'b1',
      status: 'ESTIMATE',
      level: 'HIGH',
      source: 'FIELD_OBSERVED',
      windowMinutes: 15,
    );

    expect(appMovement.displayLabel, 'Movimento moderado no app');
    expect(fieldObserved.displayLabel, 'Lotação alta (observada em campo)');
  });
}
