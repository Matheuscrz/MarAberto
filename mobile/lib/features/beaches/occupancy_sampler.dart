import 'dart:async';
import 'dart:math';
import 'package:flutter/foundation.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/services/public_api.dart';

/// Anonymous occupancy sampler (RF10 / RNF04).
///
/// Keeps an ephemeral token in memory only and automatically submits at most
/// one anonymous sample per 15-minute bucket after explicit user consent.
class OccupancySampler extends ChangeNotifier {
  OccupancySampler({
    PublicApi? api,
    LocationService? locationService,
  })  : _api = api ?? PublicApi(),
        _locationService = locationService ?? LocationService(),
        _ephemeralToken = _generateToken();

  final PublicApi _api;
  final LocationService _locationService;
  final String _ephemeralToken;

  bool _consentGranted = false;
  bool _promptShownThisSession = false;
  int? _lastBucketSent;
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
      final loc = await _locationService.readCurrentPosition(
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
    if (_lastBucketSent == bucket) {
      return false;
    }
    await _api.sendOccupancySample(
      latitude: latitude,
      longitude: longitude,
      token: _ephemeralToken,
    );
    _lastBucketSent = bucket;
    notifyListeners();
    return true;
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  static String _generateToken() {
    final rng = Random.secure();
    return List<int>.generate(16, (_) => rng.nextInt(256))
        .map((b) => b.toRadixString(16).padLeft(2, '0'))
        .join();
  }
}
