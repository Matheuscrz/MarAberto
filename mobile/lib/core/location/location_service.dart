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
class LocationService {
  Future<LocationReadResult> readCurrentPosition({
    bool requestIfDenied = true,
  }) async {
    final serviceEnabled = await Geolocator.isLocationServiceEnabled();
    if (!serviceEnabled) {
      return const LocationReadResult(
        status: LocationAccessStatus.serviceDisabled,
      );
    }

    var permission = await Geolocator.checkPermission();
    if (permission == LocationPermission.denied && requestIfDenied) {
      permission = await Geolocator.requestPermission();
    }

    if (permission == LocationPermission.denied) {
      return const LocationReadResult(status: LocationAccessStatus.denied);
    }
    if (permission == LocationPermission.deniedForever) {
      return const LocationReadResult(
        status: LocationAccessStatus.deniedForever,
      );
    }

    final LocationSettings settings;
    if (defaultTargetPlatform == TargetPlatform.android) {
      settings = AndroidSettings(
        accuracy: LocationAccuracy.high,
        timeLimit: const Duration(seconds: 12),
      );
    } else if (defaultTargetPlatform == TargetPlatform.iOS) {
      settings = AppleSettings(
        accuracy: LocationAccuracy.high,
        timeLimit: const Duration(seconds: 12),
      );
    } else {
      settings = const LocationSettings(
        accuracy: LocationAccuracy.high,
        timeLimit: Duration(seconds: 12),
      );
    }

    final pos = await Geolocator.getCurrentPosition(locationSettings: settings);
    return LocationReadResult(
      status: LocationAccessStatus.granted,
      position: DevicePosition(
        latitude: pos.latitude,
        longitude: pos.longitude,
        accuracyMeters: pos.accuracy,
      ),
    );
  }
}
