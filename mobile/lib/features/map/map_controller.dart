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
  bool _refreshing = false;
  bool _loadingBeachMaps = false;
  bool _active = true;
  bool _disposed = false;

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
    // Centra o mapa imediatamente na última posição conhecida do SO (sem
    // esperar o fix de GPS nem o round-trip HTTP) para evitar baixar tiles do
    // país inteiro em zoom 4.5 antes de pular para a área do usuário.
    if (_position == null) {
      final quick = await _locationService.readLastKnownPosition();
      if (quick != null && _position == null) {
        _position = quick;
        notifyListeners();
      }
    }
    await refresh(requestPermission: true);
    _startPolling();
  }

  void _safeNotify() {
    if (!_disposed) {
      notifyListeners();
    }
  }

  /// Pausa o polling quando o mapa público não está visível (ex.: console do
  /// operador ou abas Aprender/Sobre/Conta), economizando bateria e dados.
  void setActive(bool active) {
    if (_active == active) return;
    _active = active;
    if (!active) {
      _pollTimer?.cancel();
      _pollTimer = null;
    } else if (!_disposed) {
      unawaited(refresh(requestPermission: false));
      _startPolling();
    }
  }

  void _startPolling() {
    _pollTimer?.cancel();
    if (!_active || _disposed) return;
    _pollTimer = Timer.periodic(
      const Duration(seconds: 30),
      (_) => refresh(requestPermission: false),
    );
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      if (_active) {
        refresh(requestPermission: false);
        _startPolling();
      }
    } else {
      _pollTimer?.cancel();
      _pollTimer = null;
    }
  }

  Future<void> refresh({bool requestPermission = false}) async {
    if (_refreshing) return;
    _refreshing = true;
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
          _safeNotify();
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
    } catch (error) {
      _errorMessage = error.toString();
    } finally {
      _refreshing = false;
      _loading = false;
      _safeNotify();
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

  /// Carrega sob demanda as geometrias das praias próximas em pequenos lotes
  /// (evita dezenas de downloads de GeoJSON no startup quando a camada "Praias"
  /// está desligada).
  Future<void> loadAllNearbyBeachMaps() async {
    if (_loadingBeachMaps) return;
    final missing =
        nearbyBeaches.where((b) => !beachMaps.containsKey(b.id)).toList();
    if (missing.isEmpty) return;
    _loadingBeachMaps = true;
    try {
      const batchSize = 3;
      for (var i = 0; i < missing.length; i += batchSize) {
        final batch = missing.sublist(
          i,
          i + batchSize > missing.length ? missing.length : i + batchSize,
        );
        var loadedAny = false;
        await Future.wait(
          batch.map((b) async {
            try {
              beachMaps[b.id] = await _api.fetchBeachMap(b.id);
              loadedAny = true;
            } catch (_) {
              // Ignore beaches without published map geometry
            }
          }),
        );
        if (loadedAny) {
          notifyListeners();
        }
      }
    } finally {
      _loadingBeachMaps = false;
    }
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
    _disposed = true;
    _pollTimer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }
}
