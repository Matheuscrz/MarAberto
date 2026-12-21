import 'package:flutter/foundation.dart';
import 'package:latlong2/latlong.dart';

/// Runtime configuration injected via `--dart-define` with safe local defaults.
class AppConfig {
  AppConfig._();

  static const String _envApiBaseUrl = String.fromEnvironment('API_BASE_URL');
  static const String _envPinPrimary = String.fromEnvironment('PIN_CERT_SHA256_PRIMARY');
  static const String _envPinBackup = String.fromEnvironment('PIN_CERT_SHA256_BACKUP');

  /// Hashes SHA-256 (Base64) dos certificados DER permitidos para a API.
  /// Quando configurados via `--dart-define`, o `ApiClient` impõe pinning
  /// diretamente no handshake TLS (`dart:io` `HttpClient`) no Android e no iOS.
  static Set<String> get pinnedCertSha256s {
    final pins = <String>{};
    if (_envPinPrimary.trim().isNotEmpty) pins.add(_envPinPrimary.trim());
    if (_envPinBackup.trim().isNotEmpty) pins.add(_envPinBackup.trim());
    return Set.unmodifiable(pins);
  }
  static const String appVersion = String.fromEnvironment(
    'APP_VERSION',
    defaultValue: '1.4.5',
  );
  static const String emergencyNumber = String.fromEnvironment(
    'EMERGENCY_NUMBER',
    defaultValue: '193',
  );

  static const double _defaultLat = -14.2350;
  static const double _defaultLon = -51.9253;
  static const double defaultZoom = 4.5;
  static const double focusedZoom = 14.5;
  static const int nearbyRadiusMeters = 30000;

  static LatLng get defaultCenter {
    const latStr = String.fromEnvironment('MAP_DEFAULT_LAT');
    const lonStr = String.fromEnvironment('MAP_DEFAULT_LON');
    final lat = double.tryParse(latStr) ?? _defaultLat;
    final lon = double.tryParse(lonStr) ?? _defaultLon;
    return LatLng(lat, lon);
  }

  static String get apiBaseUrl {
    if (_envApiBaseUrl.isNotEmpty) {
      final cleaned = _envApiBaseUrl.replaceAll(RegExp(r'/+$'), '');
      if (kReleaseMode && !cleaned.startsWith('https://')) {
        throw StateError(
          'API_BASE_URL deve usar https:// em builds de release.',
        );
      }
      return cleaned;
    }
    if (kReleaseMode) {
      throw StateError(
        'API_BASE_URL obrigatório em builds de release (--dart-define=API_BASE_URL=https://...).',
      );
    }
    if (defaultTargetPlatform == TargetPlatform.android) {
      return 'http://10.0.2.2:8080';
    }
    return 'http://localhost:8080';
  }
}
