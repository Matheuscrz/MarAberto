import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/operator/occurrence_sheet.dart';
import 'package:mobile/features/operator/pages/occurrences_page.dart';
import 'package:mobile/features/operator/pages/risk_zones_page.dart';
import 'package:mobile/features/operator/pages/sos_page.dart';
import 'package:mobile/features/operator/pages/stations_page.dart';

class _StubLocationService extends LocationService {
  @override
  Future<LocationReadResult> readCurrentPosition({
    bool requestIfDenied = true,
    Duration timeout = const Duration(seconds: 8),
  }) async {
    return const LocationReadResult(status: LocationAccessStatus.denied);
  }
}

class _FakeOperatorApi extends OperatorApi {
  _FakeOperatorApi()
    : super(client: ApiClient(baseUrl: 'http://localhost:8080'));

  ShiftSnapshot? shift;
  List<DispatchOpenCall> openList = const [];
  List<DispatchAssignedCall> assignedList = const [];
  String? ackedCallId;

  @override
  Future<ShiftSnapshot?> currentShift() async => shift;

  @override
  Future<List<ShiftTarget>> shiftTargets() async => const [];

  @override
  Future<List<DispatchOpenCall>> openCalls() async => openList;

  @override
  Future<List<DispatchAssignedCall>> assignedCalls() async => assignedList;

  @override
  Future<void> acknowledgeCall(String callId) async {
    ackedCallId = callId;
  }

  String? closedOccurrenceId;
  Map<String, dynamic>? closedPayload;

  @override
  Future<OccurrenceDetail?> occurrenceByCall(String callId) async {
    if (callId != 'call-1') return null;
    return occurrence('occ-1');
  }

  @override
  Future<OccurrenceDetail> closeOccurrence(
    String id,
    Map<String, dynamic> body,
  ) async {
    closedOccurrenceId = id;
    closedPayload = body;
    return occurrence(id);
  }

  @override
  Future<List<BeachOption>> riskZoneBeaches() async => const [
    BeachOption(
      id: 'b-1',
      name: 'Praia dos Artistas',
      kind: 'BEACH',
      municipality: 'Aracaju',
      stateCode: 'SE',
      sectorCount: 2,
    ),
  ];

  @override
  Future<OccurrencePageData> occurrences({
    bool active = false,
    bool closed = false,
    bool ciospPending = false,
    String? emergencyCallId,
    String? beforeOccurredAt,
    String? beforeNumber,
    int limit = 20,
  }) async {
    return OccurrencePageData(
      items: [
        OccurrenceView(
          id: 'occ-1',
          number: 77,
          origin: OccurrenceOrigin.sosCitizen,
          nature: OccurrenceNature.rescue,
          status: OccurrenceStatus.inProgress,
          outcome: null,
          occurredAt: '2026-12-02T10:00:00Z',
          createdAt: '2026-12-02T10:00:00Z',
          acknowledgedAt: '2026-12-02T10:01:00Z',
          closedAt: null,
          emergencyCallId: 'call-1',
          beachId: 'b-1',
          beachName: 'Praia dos Artistas',
          sectorId: null,
          sectorLabel: 'Setor 1',
          postId: null,
          postName: null,
          responderId: 'op-1',
          responderName: 'Ana Costa',
          latitude: -10.95,
          longitude: -37.04,
          accuracyMeters: 8,
          ciospStatus: CiospStatus.pending,
        ),
      ],
      nextCursor: null,
      hasMore: false,
    );
  }

  @override
  Future<OccurrenceDetail> occurrence(String id) async {
    return OccurrenceDetail(
      occurrence: OccurrenceView(
        id: id,
        number: 77,
        origin: OccurrenceOrigin.sosCitizen,
        nature: OccurrenceNature.rescue,
        status: OccurrenceStatus.inProgress,
        outcome: null,
        occurredAt: '2026-12-02T10:00:00Z',
        createdAt: '2026-12-02T10:00:00Z',
        acknowledgedAt: '2026-12-02T10:01:00Z',
        closedAt: null,
        emergencyCallId: 'call-1',
        beachId: 'b-1',
        beachName: 'Praia dos Artistas',
        sectorId: null,
        sectorLabel: 'Setor 1',
        postId: null,
        postName: null,
        responderId: 'op-1',
        responderName: 'Ana Costa',
        latitude: -10.95,
        longitude: -37.04,
        accuracyMeters: 8,
        ciospStatus: CiospStatus.pending,
      ),
      summary: 'Atendimento em andamento',
      outcomeNotes: null,
      referenceText: 'Próximo ao quiosque',
      externalProtocol: null,
      ciospProtocol: null,
      ciospRegisteredAt: null,
      closedBy: null,
      closedByName: null,
      victim: const VictimView(
        recorded: false,
        revealed: false,
        name: null,
        age: null,
        contact: null,
        condition: null,
      ),
      version: 1,
    );
  }

  @override
  Future<StationPageData> stations({
    bool? active,
    StationKind? kind,
    String? query,
    String? cursor,
    int limit = 20,
  }) async {
    return const StationPageData(
      items: [
        OperatorStation(
          id: 'st-1',
          name: 'Posto 1',
          kind: StationKind.fixed,
          beachId: 'b-1',
          beachName: 'Praia dos Artistas',
          latitude: -10.95,
          longitude: -37.04,
          positionSource: StationPositionSource.deviceGps,
          positionAccuracyMeters: 5,
          positionUpdatedAt: '2026-12-02T09:00:00Z',
          active: true,
          deactivatedAt: null,
          statusNote: null,
          photoUrls: [],
        ),
      ],
      nextCursor: null,
      hasMore: false,
      total: 1,
    );
  }

  @override
  Future<List<ManagedRiskZone>> riskZones({String? beachId}) async {
    return const [
      ManagedRiskZone(
        id: 'rz-1',
        beachId: 'b-1',
        beachName: 'Praia dos Artistas',
        name: 'Corrente de retorno',
        riskType: RiskType.ripCurrent,
        persistence: RiskPersistence.semiPermanent,
        description: 'Sinalizada',
        color: '#EA580C',
        validFrom: null,
        validUntil: null,
        lastConfirmedAt: '2026-12-02T09:00:00Z',
        active: true,
        rings: [
          [
            LatLngLike(-10.95, -37.05),
            LatLngLike(-10.95, -37.04),
            LatLngLike(-10.94, -37.04),
          ],
        ],
      ),
    ];
  }
}

void main() {
  testWidgets('SosPage mostra aviso sem plantão e botão para mapa público', (
    tester,
  ) async {
    final api = _FakeOperatorApi()
      ..openList = [
        const DispatchOpenCall(
          callId: 'call-1',
          dispatchId: 'disp-1',
          status: 'DISPATCHED',
          round: 1,
          latitude: -10.95,
          longitude: -37.04,
          accuracyMeters: 10,
          distanceMeters: 150,
          positionStale: false,
          createdAt: '2026-12-02T10:00:00Z',
        ),
      ];
    var openedPublicMap = false;

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SosPage(
            api: api,
            locationService: _StubLocationService(),
            initials: 'AC',
            onOpenProfile: () {},
            onOpenPublicMap: () => openedPublicMap = true,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('SOS'), findsOneWidget);
    expect(
      find.textContaining('Fora de plantão você não recebe chamados do SOS'),
      findsOneWidget,
    );
    expect(find.text('Chamado aguardando'), findsOneWidget);

    final assumeButton = find.text('Assumir chamado');
    expect(
      tester.getTopLeft(assumeButton).dy,
      lessThan(tester.getTopLeft(find.text('Meu plantão')).dy),
    );
    await tester.tap(find.byTooltip('Mapa público'));
    expect(openedPublicMap, isTrue);

    await tester.ensureVisible(assumeButton);
    await tester.tap(assumeButton);
    await tester.pumpAndSettle();
    expect(api.ackedCallId, 'call-1');
  });

  testWidgets('SosPage encerra o atendimento direto no card', (tester) async {
    final api = _FakeOperatorApi()
      ..assignedList = [
        const DispatchAssignedCall(
          callId: 'call-1',
          status: 'ACKNOWLEDGED',
          round: 1,
          latitude: -10.95,
          longitude: -37.04,
          accuracyMeters: 10,
          distanceMeters: 150,
          positionStale: false,
          createdAt: '2026-12-02T10:00:00Z',
          acknowledgedAt: '2026-12-02T10:01:00Z',
          dispatchId: 'disp-1',
          currentDistanceMeters: null,
          currentPositionAt: null,
          currentPositionStale: false,
        ),
      ];

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SosPage(
            api: api,
            locationService: _StubLocationService(),
            initials: 'AC',
            onOpenProfile: () {},
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final closeButton = find.text('Encerrar');
    await tester.drag(find.byType(ListView), const Offset(0, -300));
    await tester.pumpAndSettle();
    await tester.tap(closeButton);
    await tester.pumpAndSettle();

    expect(find.text('Desfecho'), findsOneWidget);
    await tester.enterText(
      find.byType(TextField),
      'Banhista retirado da correnteza e liberado no local.',
    );
    final confirm = find.text('Confirmar encerramento');
    await tester.ensureVisible(confirm);
    await tester.pumpAndSettle();
    await tester.tap(confirm);
    await tester.pumpAndSettle();

    expect(api.closedOccurrenceId, 'occ-1');
    expect(api.closedPayload?['outcome'], 'RESOLVED');
    expect(
      api.closedPayload?['summary'],
      'Banhista retirado da correnteza e liberado no local.',
    );
  });

  testWidgets(
    'OccurrencesPage lista ocorrências e OccurrenceSheet fixa botão de encerrar',
    (tester) async {
      final api = _FakeOperatorApi();
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: OccurrencesPage(
              api: api,
              locationService: _StubLocationService(),
              initials: 'AC',
              onOpenProfile: () {},
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Ocorrências'), findsOneWidget);
      expect(find.textContaining('#77'), findsOneWidget);

      // Abre a ficha da ocorrência e valida o botão fixo no rodapé
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: OccurrenceSheet(api: api, occurrenceId: 'occ-1'),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Ocorrência #77'), findsOneWidget);
      expect(
        find.widgetWithText(FilledButton, 'Encerrar atendimento'),
        findsOneWidget,
      );
    },
  );

  testWidgets('StationsPage e RiskZonesPage carregam registros da API', (
    tester,
  ) async {
    final api = _FakeOperatorApi();

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: StationsPage(
            api: api,
            locationService: _StubLocationService(),
            initials: 'AC',
            onOpenProfile: () {},
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('Postos e bases'), findsOneWidget);
    expect(find.text('Posto 1'), findsOneWidget);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: RiskZonesPage(api: api, initials: 'AC', onOpenProfile: () {}),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('Zonas de risco'), findsOneWidget);
    expect(find.text('Corrente de retorno'), findsOneWidget);
  });
}
