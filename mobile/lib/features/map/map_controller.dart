import 'dart:async';
import 'package:flutter/widgets.dart';
import 'package:latlong2/latlong.dart';
import 'package:mobile/app/config.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';

/// Holds public map layers, 30 km proximity data, and 30-second refresh polling.
/// Polling pauses automatically while the app is backgrounded.
class PublicMapController extends ChangeNotifier with WidgetsBindingObserver {
  PublicMapController({
    PublicApi? api,
    LocationService? locationService,
  })  : _api = api ?? PublicApi(),
        _locationService = locationService ?? LocationService() {
    WidgetsBinding.instance.addObserver(this);
  }

  final PublicApi _api;
  final LocationService _locationService;

  DevicePosition? _position;
  LocationAccessStatus? _locationStatus;
  bool _loading = true;
  String? _errorMessage;

  bool showStations = true;
  bool showFlags = true;
  bool showUnmapped = true;
  bool showRiskZones = true;

  List<PublicStation> stations = const [];
  List<BeachFlagSignal> flags = const [];
  List<UnmappedSignal> unmappedSignals = const [];
  List<RiskZoneFeature> riskZones = const [];
  List<BeachSummary> nearbyBeaches = const [];
  final Map<String, BeachMapData> beachMaps = {};
  String? selectedBeachId;
  String? selectedSectorId;

  Timer? _pollTimer;

  DevicePosition? get position => _position;
  LocationAccessStatus? get locationStatus => _locationStatus;
  bool get loading => _loading;
  String? get errorMessage => _errorMessage;

  LatLng get initialCenter {
    if (_position != null) {
      return LatLng(_position!.latitude, _position!.longitude);
    }
    return AppConfig.defaultCenter;
  }

  Future<void> initialize() async {
    await refresh(requestPermission: true);
    _startPolling();
  }

  void _startPolling() {
    _pollTimer?.cancel();
    _pollTimer = Timer.periodic(
      const Duration(seconds: 30),
      (_) => refresh(requestPermission: false),
    );
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      refresh(requestPermission: false);
      _startPolling();
    } else {
      _pollTimer?.cancel();
      _pollTimer = null;
    }
  }

  Future<void> refresh({bool requestPermission = false}) async {
    try {
      final loc = await _locationService.readCoarsePosition(
        requestIfDenied: requestPermission,
      );
      _locationStatus = loc.status;
      if (loc.position != null) {
        final hadPosition = _position != null;
        _position = loc.position;
        if (!hadPosition) {
          // Notifica imediatamente para o mapa centralizar no usuário sem
          // esperar o round-trip HTTP das camadas.
          notifyListeners();
        }
      }

      final lat = _position?.latitude;
      final lon = _position?.longitude;

      final results = await Future.wait([
        _api.fetchStations(latitude: lat, longitude: lon),
        _api.fetchFlags(latitude: lat, longitude: lon),
        _api.fetchUnmappedSignals(latitude: lat, longitude: lon),
        _api.fetchRiskZones(latitude: lat, longitude: lon),
        if (lat != null && lon != null)
          _api.fetchNearbyBeaches(latitude: lat, longitude: lon)
        else
          Future.value(const <BeachSummary>[]),
      ]);

      stations = results[0] as List<PublicStation>;
      flags = (results[1] as List<BeachFlagSignal>)
          .where((f) => !f.isExpired)
          .toList();
      unmappedSignals = results[2] as List<UnmappedSignal>;
      riskZones = results[3] as List<RiskZoneFeature>;
      nearbyBeaches = results[4] as List<BeachSummary>;
      _errorMessage = null;
      await _loadMissingBeachMaps();
    } catch (error) {
      _errorMessage = error.toString();
    } finally {
      _loading = false;
      notifyListeners();
    }
  }

  void selectArea({String? beachId, String? sectorId}) {
    selectedBeachId = beachId;
    selectedSectorId = sectorId;
    notifyListeners();
  }

  /// Garante que a geometria da praia esteja em cache (usado ao abrir pelo
  /// rodapé, busca, aba Praias ou ficha da praia).
  Future<BeachMapData?> ensureBeachMap(String beachId) async {
    final cached = beachMaps[beachId];
    if (cached != null) return cached;
    try {
      final data = await _api.fetchBeachMap(beachId);
      beachMaps[beachId] = data;
      notifyListeners();
      return data;
    } catch (_) {
      return null;
    }
  }

  Future<void> _loadMissingBeachMaps() async {
    final missing =
        nearbyBeaches.where((b) => !beachMaps.containsKey(b.id)).toList();
    if (missing.isEmpty) return;
    await Future.wait(
      missing.map((b) async {
        try {
          beachMaps[b.id] = await _api.fetchBeachMap(b.id);
        } catch (_) {
          // Ignore beaches without published map geometry
        }
      }),
    );
  }

  void toggleLayer({
    bool? stationsLayer,
    bool? flagsLayer,
    bool? unmappedLayer,
    bool? riskZonesLayer,
  }) {
    if (stationsLayer != null) showStations = stationsLayer;
    if (flagsLayer != null) showFlags = flagsLayer;
    if (unmappedLayer != null) showUnmapped = unmappedLayer;
    if (riskZonesLayer != null) showRiskZones = riskZonesLayer;
    notifyListeners();
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }
}
