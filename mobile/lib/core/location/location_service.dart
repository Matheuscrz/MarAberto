import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:geolocator/geolocator.dart';

/// Device position snapshot with horizontal accuracy in meters.
class DevicePosition {
  const DevicePosition({
    required this.latitude,
    required this.longitude,
    this.accuracyMeters,
  });

  final double latitude;
  final double longitude;
  final double? accuracyMeters;
}

enum LocationAccessStatus {
  granted,
  denied,
  deniedForever,
  serviceDisabled,
}

class LocationReadResult {
  const LocationReadResult({required this.status, this.position});

  final LocationAccessStatus status;
  final DevicePosition? position;
}

/// Cross-platform GPS reader using `geolocator` (Android & iOS).
///
/// Separates three location profiles:
/// - **Economic (`readCoarsePosition`)**: public map & 30 km nearby lookup (low accuracy + 60 s cache).
/// - **Operational (`readCurrentPosition`)**: lifeguard shift & field actions (high accuracy).
/// - **Emergency (`readFastPosition`)**: SOS dispatch under 3 s (fresh last-known or bounded medium fix).
class LocationService {
  DevicePosition? _cachedPosition;
  DateTime? _cachedAt;

  DevicePosition? get lastKnownCachedPosition => _cachedPosition;

  void _remember(DevicePosition position) {
    _cachedPosition = position;
    _cachedAt = DateTime.now();
  }
  Future<LocationAccessStatus> _ensureAccess({required bool requestIfDenied}) async {
    final serviceEnabled = await Geolocator.isLocationServiceEnabled();
    if (!serviceEnabled) {
      return LocationAccessStatus.serviceDisabled;
    }

    var permission = await Geolocator.checkPermission();
    if (permission == LocationPermission.denied && requestIfDenied) {
      permission = await Geolocator.requestPermission();
    }

    if (permission == LocationPermission.denied) {
      return LocationAccessStatus.denied;
    }
    if (permission == LocationPermission.deniedForever) {
      return LocationAccessStatus.deniedForever;
    }
    return LocationAccessStatus.granted;
  }

  LocationSettings _settings(LocationAccuracy accuracy, Duration timeLimit) {
    if (defaultTargetPlatform == TargetPlatform.android) {
      return AndroidSettings(accuracy: accuracy, timeLimit: timeLimit);
    }
    if (defaultTargetPlatform == TargetPlatform.iOS) {
      return AppleSettings(accuracy: accuracy, timeLimit: timeLimit);
    }
    return LocationSettings(accuracy: accuracy, timeLimit: timeLimit);
  }

  /// Instantaneous last-known OS fix (no active GPS wait) to center the map
  /// immediately on cold start before a fresh fix completes.
  Future<DevicePosition?> readLastKnownPosition() async {
    if (_cachedPosition != null) return _cachedPosition;
    try {
      final access = await _ensureAccess(requestIfDenied: false);
      if (access != LocationAccessStatus.granted) return null;
      final lastKnown = await Geolocator.getLastKnownPosition();
      if (lastKnown == null) return null;
      final pos = DevicePosition(
        latitude: lastKnown.latitude,
        longitude: lastKnown.longitude,
        accuracyMeters: lastKnown.accuracy,
      );
      return pos;
    } catch (_) {
      return null;
    }
  }

  /// Economic GPS read for public map and nearby beaches (30 km radius).
  ///
  /// Reuses in-memory cache within [cacheTtl] and prefers `getLastKnownPosition()`
  /// or `LocationAccuracy.low` to avoid waking high-accuracy GPS every 30 s.
  Future<LocationReadResult> readCoarsePosition({
    bool requestIfDenied = false,
    Duration cacheTtl = const Duration(seconds: 60),
    Duration timeout = const Duration(seconds: 3),
  }) async {
    final access = await _ensureAccess(requestIfDenied: requestIfDenied);
    if (access != LocationAccessStatus.granted) {
      return LocationReadResult(status: access);
    }

    if (_cachedPosition != null &&
        _cachedAt != null &&
        DateTime.now().difference(_cachedAt!) <= cacheTtl) {
      return LocationReadResult(
        status: LocationAccessStatus.granted,
        position: _cachedPosition,
      );
    }

    Position? lastKnown;
    try {
      lastKnown = await Geolocator.getLastKnownPosition();
      if (lastKnown != null &&
          DateTime.now().difference(lastKnown.timestamp) <=
              const Duration(minutes: 3)) {
        final devicePos = DevicePosition(
          latitude: lastKnown.latitude,
          longitude: lastKnown.longitude,
          accuracyMeters: lastKnown.accuracy,
        );
        _remember(devicePos);
        return LocationReadResult(
          status: LocationAccessStatus.granted,
          position: devicePos,
        );
      }
    } catch (_) {}

    try {
      final pos = await Geolocator.getCurrentPosition(
        locationSettings: _settings(LocationAccuracy.low, timeout),
      );
      final devicePos = DevicePosition(
        latitude: pos.latitude,
        longitude: pos.longitude,
        accuracyMeters: pos.accuracy,
      );
      _remember(devicePos);
      return LocationReadResult(
        status: LocationAccessStatus.granted,
        position: devicePos,
      );
    } on TimeoutException {
      final fallback = lastKnown != null
          ? DevicePosition(
              latitude: lastKnown.latitude,
              longitude: lastKnown.longitude,
              accuracyMeters: lastKnown.accuracy,
            )
          : _cachedPosition;
      return LocationReadResult(
        status: LocationAccessStatus.granted,
        position: fallback,
      );
    }
  }

  /// Fast-path GPS read for SOS (RNF01: dispatch under 3 s).
  ///
  /// Uses a recent `getLastKnownPosition()` immediately when available;
  /// otherwise attempts a bounded `medium`-accuracy fix (default 2 s) and
  /// falls back to any older cached fix rather than failing on cold GPS.
  Future<LocationReadResult> readFastPosition({
    bool requestIfDenied = true,
    Duration timeout = const Duration(seconds: 2),
    Duration maxLastKnownAge = const Duration(minutes: 2),
  }) async {
    final access = await _ensureAccess(requestIfDenied: requestIfDenied);
    if (access != LocationAccessStatus.granted) {
      return LocationReadResult(status: access);
    }

    Position? lastKnown;
    try {
      lastKnown = await Geolocator.getLastKnownPosition();
      if (lastKnown != null) {
        final age = DateTime.now().difference(lastKnown.timestamp);
        if (age <= maxLastKnownAge) {
          return LocationReadResult(
            status: LocationAccessStatus.granted,
            position: DevicePosition(
              latitude: lastKnown.latitude,
              longitude: lastKnown.longitude,
              accuracyMeters: lastKnown.accuracy,
            ),
          );
        }
      }
    } catch (_) {
      // Ignore cached-location errors and try live fix.
    }

    try {
      final pos = await Geolocator.getCurrentPosition(
        locationSettings: _settings(LocationAccuracy.medium, timeout),
      );
      return LocationReadResult(
        status: LocationAccessStatus.granted,
        position: DevicePosition(
          latitude: pos.latitude,
          longitude: pos.longitude,
          accuracyMeters: pos.accuracy,
        ),
      );
    } on TimeoutException {
      if (lastKnown != null) {
        return LocationReadResult(
          status: LocationAccessStatus.granted,
          position: DevicePosition(
            latitude: lastKnown.latitude,
            longitude: lastKnown.longitude,
            accuracyMeters: lastKnown.accuracy,
          ),
        );
      }
      return const LocationReadResult(status: LocationAccessStatus.granted);
    }
  }

  Future<LocationReadResult> readCurrentPosition({
    bool requestIfDenied = true,
    Duration timeout = const Duration(seconds: 8),
  }) async {
    final access = await _ensureAccess(requestIfDenied: requestIfDenied);
    if (access != LocationAccessStatus.granted) {
      return LocationReadResult(status: access);
    }

    try {
      final pos = await Geolocator.getCurrentPosition(
        locationSettings: _settings(LocationAccuracy.high, timeout),
      );
      final devicePos = DevicePosition(
        latitude: pos.latitude,
        longitude: pos.longitude,
        accuracyMeters: pos.accuracy,
      );
      _remember(devicePos);
      return LocationReadResult(
        status: LocationAccessStatus.granted,
        position: devicePos,
      );
    } catch (_) {
      Position? lastKnown;
      try {
        lastKnown = await Geolocator.getLastKnownPosition();
      } catch (_) {}
      if (lastKnown != null) {
        final devicePos = DevicePosition(
          latitude: lastKnown.latitude,
          longitude: lastKnown.longitude,
          accuracyMeters: lastKnown.accuracy,
        );
        _remember(devicePos);
        return LocationReadResult(
          status: LocationAccessStatus.granted,
          position: devicePos,
        );
      }
      return const LocationReadResult(status: LocationAccessStatus.granted);
    }
  }
}
