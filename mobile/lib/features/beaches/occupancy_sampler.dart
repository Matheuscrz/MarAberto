import 'dart:async';
import 'dart:math';
import 'package:flutter/widgets.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:mobile/core/offline/offline_sync_service.dart';

/// Anonymous occupancy sampler (RF10 / RNF04).
///
/// Keeps an ephemeral token in memory only and automatically submits at most
/// one anonymous sample per 15-minute bucket after explicit user consent.
/// Pauses periodic collection while the app is in background.
class OccupancySampler extends ChangeNotifier with WidgetsBindingObserver {
  OccupancySampler({
    PublicApi? api,
    LocationService? locationService,
    this._syncService,
  })  : _api = api ?? PublicApi(),
        _locationService = locationService ?? LocationService(),
        _ephemeralToken = _generateToken() {
    WidgetsBinding.instance.addObserver(this);
  }

  final PublicApi _api;
  final LocationService _locationService;
  final OfflineSyncService? _syncService;
  final String _ephemeralToken;

  bool _consentGranted = false;
  bool _promptShownThisSession = false;
  int? _lastBucketSent;
  double? _lastLatSent;
  double? _lastLonSent;
  Timer? _timer;

  bool get consentGranted => _consentGranted;
  bool get promptShownThisSession => _promptShownThisSession;

  void markPromptShown() {
    _promptShownThisSession = true;
  }

  Future<void> setConsent(bool granted) async {
    _consentGranted = granted;
    _promptShownThisSession = true;
    notifyListeners();

    _timer?.cancel();
    _timer = null;

    if (granted) {
      await _collectSample();
      _timer = Timer.periodic(
        const Duration(minutes: 15),
        (_) => _collectSample(),
      );
    }
  }

  Future<bool> _collectSample() async {
    if (!_consentGranted) return false;
    try {
      final loc = await _locationService.readCoarsePosition(
        requestIfDenied: true,
      );
      if (loc.position == null) return false;
      return await submitIfAllowed(
        latitude: loc.position!.latitude,
        longitude: loc.position!.longitude,
      );
    } catch (_) {
      return false;
    }
  }

  Future<bool> submitIfAllowed({
    required double latitude,
    required double longitude,
  }) async {
    if (!_consentGranted) return false;
    final bucket = DateTime.now().toUtc().millisecondsSinceEpoch ~/
        const Duration(minutes: 15).inMilliseconds;
    final movedSignificantly = _lastLatSent == null ||
        _lastLonSent == null ||
        (latitude - _lastLatSent!).abs() >= 0.003 ||
        (longitude - _lastLonSent!).abs() >= 0.003;
    if (_lastBucketSent == bucket && !movedSignificantly) {
      return false;
    }
    try {
      await _api.sendOccupancySample(
        latitude: latitude,
        longitude: longitude,
        token: _ephemeralToken,
      );
    } catch (error) {
      if (OfflineSyncService.isNetworkUnavailable(error) &&
          _syncService != null) {
        await _syncService.enqueueOccupancy(
          latitude: latitude,
          longitude: longitude,
          token: _ephemeralToken,
        );
        _lastBucketSent = bucket;
        _lastLatSent = latitude;
        _lastLonSent = longitude;
        notifyListeners();
        return true;
      }
      rethrow;
    }
    _lastBucketSent = bucket;
    _lastLatSent = latitude;
    _lastLonSent = longitude;
    notifyListeners();
    return true;
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      if (_consentGranted) {
        _timer?.cancel();
        _timer = Timer.periodic(
          const Duration(minutes: 15),
          (_) => _collectSample(),
        );
      }
    } else {
      _timer?.cancel();
      _timer = null;
    }
  }

  @override
  void dispose() {
    _timer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  static String _generateToken() {
    final rng = Random.secure();
    return List<int>.generate(16, (_) => rng.nextInt(256))
        .map((b) => b.toRadixString(16).padLeft(2, '0'))
        .join();
  }
}
