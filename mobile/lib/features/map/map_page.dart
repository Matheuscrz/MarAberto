import 'dart:ui' as ui;
import 'package:material_ui/material_ui.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_map/flutter_map.dart';
import 'package:latlong2/latlong.dart';
import 'package:mobile/app/config.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:mobile/features/auth/auth_controller.dart';
import 'package:mobile/features/beaches/beach_detail_sheet.dart';
import 'package:mobile/features/beaches/occupancy_sampler.dart';
import 'package:mobile/features/map/map_controller.dart';
import 'package:mobile/features/map/map_focus.dart';
import 'package:mobile/features/map/sheets.dart';
import 'package:mobile/features/sos/sos_sheet.dart';
import 'package:url_launcher/url_launcher.dart';

/// Google Maps / Waze-inspired main citizen map screen.
class PublicMapPage extends StatefulWidget {
  const PublicMapPage({
    super.key,
    required this.controller,
    required this.api,
    required this.locationService,
    required this.occupancySampler,
    required this.authController,
    required this.onOpenLogin,
    this.focusRequests,
  });

  final PublicMapController controller;
  final PublicApi api;
  final LocationService locationService;
  final OccupancySampler occupancySampler;
  final AuthController authController;
  final VoidCallback onOpenLogin;

  /// Pedidos de foco originados em outras abas.
  final ValueListenable<MapFocusRequest?>? focusRequests;

  @override
  State<PublicMapPage> createState() => _PublicMapPageState();
}

class _PublicMapPageState extends State<PublicMapPage> {
  final MapController _mapController = MapController();
  final TextEditingController _searchController = TextEditingController();
  bool _mapReady = false;
  bool _centeredOnUser = false;
  bool _showBeaches = false;
  String _searchQuery = '';
  int _lastFocusToken = 0;

  @override
  void initState() {
    super.initState();
    widget.controller.addListener(_onControllerUpdated);
    widget.focusRequests?.addListener(_onExternalFocusRequested);
    WidgetsBinding.instance.addPostFrameCallback((_) => _onExternalFocusRequested());
  }

  @override
  void dispose() {
    widget.focusRequests?.removeListener(_onExternalFocusRequested);
    widget.controller.removeListener(_onControllerUpdated);
    _mapController.dispose();
    _searchController.dispose();
    super.dispose();
  }

  void _onExternalFocusRequested() {
    final request = widget.focusRequests?.value;
    if (request == null || request.token == _lastFocusToken || !mounted) return;
    _lastFocusToken = request.token;
    _focusBeach(request.beach, sectorId: request.sectorId);
  }

  void _onMapReady() {
    _mapReady = true;
    _tryCenterOnUser();
  }

  void _onControllerUpdated() {
    _tryCenterOnUser();
  }

  void _tryCenterOnUser() {
    if (!mounted || !_mapReady || _centeredOnUser) return;
    final pos = widget.controller.position;
    if (pos == null) return;
    _centeredOnUser = true;
    _mapController.move(
      LatLng(pos.latitude, pos.longitude),
      AppConfig.focusedZoom,
    );
  }

  Future<void> _centerOnUser() async {
    await widget.controller.refresh(requestPermission: true);
    final pos = widget.controller.position;
    if (pos != null) {
      _mapController.move(
        LatLng(pos.latitude, pos.longitude),
        AppConfig.focusedZoom,
      );
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Ative a localização para centralizar no seu ponto.'),
        ),
      );
    }
  }

  Future<void> _focusBeach(
    BeachSummary beach, {
    String? sectorId,
    LatLng? target,
    bool openSheet = true,
  }) async {
    final ctrl = widget.controller;
    ctrl.selectArea(beachId: beach.id, sectorId: sectorId);
    final mapData = await ctrl.ensureBeachMap(beach.id);
    if (!mounted) return;

    final rings = <List<LatLng>>[];
    LatLng? sectorCenter;
    if (mapData != null) {
      if (sectorId != null) {
        for (final sector in mapData.sectors) {
          if (sector.id == sectorId) {
            rings.addAll(sector.rings);
            sectorCenter = sector.center;
            break;
          }
        }
      }
      if (rings.isEmpty) rings.addAll(mapData.rings);
    }
    final bounds = _boundsOfRings(rings);
    if (bounds != null) {
      try {
        _mapController.fitCamera(
          CameraFit.bounds(
            bounds: bounds,
            padding: const EdgeInsets.fromLTRB(48, 150, 48, 220),
            maxZoom: sectorId != null ? 17 : 16,
          ),
        );
      } catch (_) {
        _mapController.move(
          sectorCenter ?? target ?? LatLng(beach.latitude, beach.longitude),
          AppConfig.focusedZoom,
        );
      }
    } else {
      _mapController.move(
        target ?? LatLng(beach.latitude, beach.longitude),
        AppConfig.focusedZoom,
      );
    }

    if (!mounted || !openSheet) return;
    showBeachDetailSheet(
      context,
      summary: beach,
      api: widget.api,
      occupancySampler: widget.occupancySampler,
      flags: ctrl.flags,
      stations: ctrl.stations,
      riskZones: ctrl.riskZones,
      unmappedSignals: ctrl.unmappedSignals,
      beachMap: ctrl.beachMaps[beach.id],
      selectedSectorId: sectorId,
      onSelectSector: (secId, secCenter) {
        ctrl.selectArea(beachId: beach.id, sectorId: secId);
        Navigator.of(context).pop();
        _focusBeach(
          beach,
          sectorId: secId,
          target: secCenter,
          openSheet: false,
        );
      },
    );
  }

  static LatLngBounds? _boundsOfRings(List<List<LatLng>> rings) {
    final points = rings.expand((ring) => ring).toList();
    if (points.isEmpty) return null;
    return LatLngBounds.fromPoints(points);
  }

  void _openSos() {
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => SosSheet(
        api: widget.api,
        locationService: widget.locationService,
      ),
    );
  }

  Future<void> _call193() async {
    final uri = Uri(scheme: 'tel', path: AppConfig.emergencyNumber);
    await launchUrl(uri, mode: LaunchMode.externalApplication);
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: widget.controller,
      builder: (context, _) {
        final ctrl = widget.controller;
        final polygons = <Polygon>[];
        final selectedSectorPolygons = <Polygon>[];
        for (final beach in ctrl.nearbyBeaches) {
          final isBeachSelected = ctrl.selectedBeachId == beach.id;
          if (!_showBeaches && !isBeachSelected) continue;
          final mapData = ctrl.beachMaps[beach.id];
          if (mapData == null) continue;
          for (final ring in mapData.rings) {
            polygons.add(
              Polygon(
                points: ring,
                color: AppColors.ocean400
                    .withValues(alpha: isBeachSelected ? 0.18 : 0.10),
                borderColor:
                    isBeachSelected ? AppColors.ocean800 : AppColors.ocean600,
                borderStrokeWidth: isBeachSelected ? 2.5 : 1.5,
              ),
            );
          }
          for (final sector in mapData.sectors) {
            final isSectorSelected = ctrl.selectedSectorId == sector.id;
            for (final ring in sector.rings) {
              final poly = Polygon(
                points: ring,
                color: (isSectorSelected
                        ? AppColors.ocean600
                        : AppColors.ocean500)
                    .withValues(alpha: isSectorSelected ? 0.42 : 0.14),
                borderColor: isSectorSelected
                    ? AppColors.ocean950
                    : AppColors.ocean700,
                borderStrokeWidth: isSectorSelected ? 3.5 : 1.5,
              );
              if (isSectorSelected) {
                selectedSectorPolygons.add(poly);
              } else {
                polygons.add(poly);
              }
            }
          }
        }
        polygons.addAll(selectedSectorPolygons);
        if (ctrl.showRiskZones) {
          for (final zone in ctrl.riskZones) {
            for (final ring in zone.rings) {
              polygons.add(
                Polygon(
                  points: ring,
                  color: zone.strokeColor.withValues(alpha: 0.22),
                  borderColor: zone.strokeColor,
                  borderStrokeWidth: 2.5,
                ),
              );
            }
          }
        }

        final markers = <Marker>[];

        if (ctrl.showStations) {
          for (final station in ctrl.stations) {
            markers.add(
              Marker(
                point: LatLng(station.latitude, station.longitude),
                width: 44,
                height: 52,
                alignment: Alignment.topCenter,
                child: GestureDetector(
                  onTap: () => showStationSheet(
                    context,
                    station: station,
                    api: widget.api,
                  ),
                  child: _MapPin(
                    color: station.isMobile
                        ? AppColors.ocean500
                        : AppColors.ocean950,
                    icon: station.isMobile
                        ? Icons.local_shipping_rounded
                        : Icons.support_rounded,
                  ),
                ),
              ),
            );
          }
        }

        if (ctrl.showFlags) {
          for (final signal in ctrl.flags) {
            markers.add(
              Marker(
                point: LatLng(signal.latitude, signal.longitude),
                width: 44,
                height: 52,
                alignment: Alignment.topCenter,
                child: GestureDetector(
                  onTap: () => showFlagSheet(
                    context,
                    signal: signal,
                    api: widget.api,
                  ),
                  child: _MapPin(
                    color: signal.flag.color,
                    icon: Icons.flag_rounded,
                  ),
                ),
              ),
            );
          }
        }

        if (ctrl.showUnmapped) {
          for (final alert in ctrl.unmappedSignals) {
            markers.add(
              Marker(
                point: LatLng(alert.latitude, alert.longitude),
                width: 44,
                height: 52,
                alignment: Alignment.topCenter,
                child: GestureDetector(
                  onTap: () => showUnmappedSignalSheet(
                    context,
                    signal: alert,
                    api: widget.api,
                  ),
                  child: _MapPin(
                    color: alert.flag.color,
                    icon: Icons.warning_rounded,
                  ),
                ),
              ),
            );
          }
        }

        if (ctrl.position != null) {
          markers.add(
            Marker(
              point: LatLng(
                ctrl.position!.latitude,
                ctrl.position!.longitude,
              ),
              width: 42,
              height: 42,
              child: Container(
                decoration: BoxDecoration(
                  color: const Color(0xFF2563EB).withValues(alpha: 0.18),
                  shape: BoxShape.circle,
                ),
                alignment: Alignment.center,
                child: Container(
                  width: 18,
                  height: 18,
                  decoration: BoxDecoration(
                    color: const Color(0xFF2563EB),
                    shape: BoxShape.circle,
                    border: Border.all(color: Colors.white, width: 3),
                    boxShadow: const [
                      BoxShadow(blurRadius: 6, color: Colors.black26),
                    ],
                  ),
                ),
              ),
            ),
          );
        }

        final searchMatches = _searchQuery.trim().isEmpty
            ? const <BeachSummary>[]
            : ctrl.nearbyBeaches
                .where(
                  (b) => b.name
                      .toLowerCase()
                      .contains(_searchQuery.trim().toLowerCase()),
                )
                .take(4)
                .toList();

        return Stack(
          children: [
            FlutterMap(
              mapController: _mapController,
              options: MapOptions(
                initialCenter: ctrl.initialCenter,
                initialZoom: ctrl.position != null
                    ? AppConfig.focusedZoom
                    : AppConfig.defaultZoom,
                onMapReady: _onMapReady,
                onTap: (_, point) {
                  FocusScope.of(context).unfocus();
                  if (_showBeaches || ctrl.selectedBeachId != null) {
                    for (final beach in ctrl.nearbyBeaches) {
                      if (!_showBeaches && ctrl.selectedBeachId != beach.id) {
                        continue;
                      }
                      final mapData = ctrl.beachMaps[beach.id];
                      if (mapData == null) continue;
                      for (final sector in mapData.sectors) {
                        if (sector.rings
                            .any((r) => _pointInPolygon(point, r))) {
                          _focusBeach(
                            beach,
                            sectorId: sector.id,
                            target: sector.center,
                          );
                          return;
                        }
                      }
                      if (mapData.rings
                          .any((r) => _pointInPolygon(point, r))) {
                        _focusBeach(beach);
                        return;
                      }
                    }
                  }
                  if (!ctrl.showRiskZones) return;
                  for (final zone in ctrl.riskZones) {
                    if (zone.rings.any((r) => _pointInPolygon(point, r))) {
                      showRiskZoneSheet(context, zone: zone);
                      break;
                    }
                  }
                },
              ),
              children: [
                TileLayer(
                  urlTemplate: 'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
                  userAgentPackageName: 'org.maraberto.app',
                ),
                if (polygons.isNotEmpty) PolygonLayer(polygons: polygons),
                if (markers.isNotEmpty) MarkerLayer(markers: markers),
              ],
            ),

            // Google Maps-style floating search bar + layer pills
            SafeArea(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(14, 10, 14, 0),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Container(
                      height: 52,
                      padding: const EdgeInsets.symmetric(horizontal: 14),
                      decoration: BoxDecoration(
                        color: Colors.white,
                        borderRadius: BorderRadius.circular(28),
                        boxShadow: AppColors.softShadow,
                      ),
                      child: Row(
                        children: [
                          const Icon(
                            Icons.search_rounded,
                            color: AppColors.ocean600,
                            size: 22,
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: TextField(
                              controller: _searchController,
                              onChanged: (v) =>
                                  setState(() => _searchQuery = v),
                              decoration: const InputDecoration(
                                hintText: 'Buscar praia, rio ou área...',
                                border: InputBorder.none,
                                enabledBorder: InputBorder.none,
                                focusedBorder: InputBorder.none,
                                filled: false,
                                isDense: true,
                                contentPadding: EdgeInsets.zero,
                              ),
                              style: const TextStyle(
                                fontSize: 15,
                                fontWeight: FontWeight.w600,
                                color: AppColors.ocean950,
                              ),
                            ),
                          ),
                          if (_searchQuery.isNotEmpty)
                            IconButton(
                              onPressed: () {
                                _searchController.clear();
                                setState(() => _searchQuery = '');
                              },
                              icon: const Icon(
                                Icons.close_rounded,
                                size: 20,
                                color: AppColors.ocean600,
                              ),
                            ),
                          ListenableBuilder(
                            listenable: widget.authController,
                            builder: (context, _) {
                              final session = widget.authController.session;
                              return InkWell(
                                onTap: widget.onOpenLogin,
                                borderRadius: BorderRadius.circular(999),
                                child: CircleAvatar(
                                  radius: 17,
                                  backgroundColor: session != null
                                      ? AppColors.ocean950
                                      : AppColors.ocean50,
                                  child: session != null
                                      ? Text(
                                          session.initials,
                                          style: const TextStyle(
                                            fontSize: 12,
                                            fontWeight: FontWeight.w600,
                                            color: Colors.white,
                                          ),
                                        )
                                      : const Icon(
                                          Icons.person_rounded,
                                          size: 19,
                                          color: AppColors.ocean700,
                                        ),
                                ),
                              );
                            },
                          ),
                        ],
                      ),
                    ),
                    if (searchMatches.isNotEmpty)
                      Container(
                        margin: const EdgeInsets.only(top: 6),
                        decoration: BoxDecoration(
                          color: Colors.white,
                          borderRadius: BorderRadius.circular(20),
                          boxShadow: AppColors.softShadow,
                        ),
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: searchMatches
                              .map(
                                (b) => ListTile(
                                  dense: true,
                                  leading: const Icon(
                                    Icons.waves_rounded,
                                    color: AppColors.ocean600,
                                    size: 20,
                                  ),
                                  title: Text(
                                    b.name,
                                    style: const TextStyle(
                                      fontWeight: FontWeight.w600,
                                      color: AppColors.ocean950,
                                    ),
                                  ),
                                  subtitle: Text(
                                    '${b.kindLabel} · ${b.municipality}',
                                    style: const TextStyle(
                                      fontSize: 12,
                                      color: AppColors.ocean700,
                                    ),
                                  ),
                                  onTap: () {
                                    _searchController.clear();
                                    setState(() => _searchQuery = '');
                                    FocusScope.of(context).unfocus();
                                    _focusBeach(b);
                                  },
                                ),
                              )
                              .toList(),
                        ),
                      ),
                    const SizedBox(height: 10),
                    SingleChildScrollView(
                      scrollDirection: Axis.horizontal,
                      child: Row(
                        children: [
                          ListenableBuilder(
                            listenable: widget.authController,
                            builder: (context, _) {
                              if (!widget.authController.isAuthenticated) {
                                return const SizedBox.shrink();
                              }
                              return Padding(
                                padding: const EdgeInsets.only(right: 8),
                                child: ActionChip(
                                  onPressed: widget.onOpenLogin,
                                  avatar: const Icon(
                                    Icons.shield_rounded,
                                    size: 16,
                                    color: Colors.white,
                                  ),
                                  label: const Text(
                                    'Painel SOS',
                                    style: TextStyle(
                                      color: Colors.white,
                                      fontWeight: FontWeight.w600,
                                      fontSize: 12.5,
                                    ),
                                  ),
                                  backgroundColor: AppColors.ocean950,
                                  side: BorderSide.none,
                                  shape: RoundedRectangleBorder(
                                    borderRadius: BorderRadius.circular(999),
                                  ),
                                ),
                              );
                            },
                          ),
                          _LayerChip(
                            label: 'Praias',
                            icon: Icons.waves_rounded,
                            selected: _showBeaches,
                            onSelected: (v) =>
                                setState(() => _showBeaches = v),
                          ),
                          const SizedBox(width: 8),
                          _LayerChip(
                            label: 'Postos',
                            icon: Icons.support_rounded,
                            selected: ctrl.showStations,
                            onSelected: (v) =>
                                ctrl.toggleLayer(stationsLayer: v),
                          ),
                          const SizedBox(width: 8),
                          _LayerChip(
                            label: 'Bandeiras',
                            icon: Icons.flag_rounded,
                            selected: ctrl.showFlags,
                            onSelected: (v) => ctrl.toggleLayer(flagsLayer: v),
                          ),
                          const SizedBox(width: 8),
                          _LayerChip(
                            label: 'Zonas de risco',
                            icon: Icons.warning_rounded,
                            selected: ctrl.showRiskZones,
                            onSelected: (v) =>
                                ctrl.toggleLayer(riskZonesLayer: v),
                          ),
                        ],
                      ),
                    ),
                    if (ctrl.errorMessage != null)
                      Container(
                        margin: const EdgeInsets.only(top: 10),
                        padding: const EdgeInsets.symmetric(
                          horizontal: 14,
                          vertical: 10,
                        ),
                        decoration: BoxDecoration(
                          color: AppColors.coral50,
                          borderRadius: BorderRadius.circular(16),
                          border: Border.all(color: AppColors.coral200),
                          boxShadow: AppColors.softShadow,
                        ),
                        child: Row(
                          children: [
                            const Icon(
                              Icons.wifi_off_rounded,
                              size: 16,
                              color: AppColors.coral600,
                            ),
                            const SizedBox(width: 8),
                            Expanded(
                              child: Text(
                                ctrl.errorMessage!,
                                style: const TextStyle(
                                  fontSize: 12,
                                  color: AppColors.coral900,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ),
                            TextButton(
                              onPressed: () => ctrl.refresh(),
                              style: TextButton.styleFrom(
                                foregroundColor: AppColors.coral700,
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 8,
                                  vertical: 4,
                                ),
                                minimumSize: Size.zero,
                                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                              ),
                              child: const Text(
                                'Atualizar',
                                style: TextStyle(
                                  fontSize: 12,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ),
                          ],
                        ),
                      ),
                  ],
                ),
              ),
            ),

            // Floating right-side controls (GPS, 193, SOS) positioned above sheet
            Positioned(
              right: 14,
              bottom: 138,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Material(
                    color: Colors.white,
                    shape: const CircleBorder(),
                    elevation: 4,
                    shadowColor: Colors.black26,
                    child: InkWell(
                      onTap: _centerOnUser,
                      customBorder: const CircleBorder(),
                      child: const SizedBox(
                        width: 48,
                        height: 48,
                        child: Icon(
                          Icons.my_location_rounded,
                          color: AppColors.ocean950,
                          size: 22,
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(height: 10),
                  Material(
                    color: AppColors.ocean950,
                    borderRadius: BorderRadius.circular(24),
                    elevation: 4,
                    shadowColor: Colors.black26,
                    child: InkWell(
                      onTap: _call193,
                      borderRadius: BorderRadius.circular(24),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 14,
                          vertical: 11,
                        ),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            const Icon(
                              Icons.call_rounded,
                              color: Colors.white,
                              size: 18,
                            ),
                            const SizedBox(width: 6),
                            Text(
                              AppConfig.emergencyNumber,
                              style: const TextStyle(
                                color: Colors.white,
                                fontWeight: FontWeight.w600,
                                fontSize: 13,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(height: 10),
                  Container(
                    decoration: BoxDecoration(
                      gradient: AppColors.coralAlertGradient,
                      borderRadius: BorderRadius.circular(24),
                      boxShadow: [
                        BoxShadow(
                          blurRadius: 18,
                          offset: const Offset(0, 6),
                          color: AppColors.coral600.withValues(alpha: 0.45),
                        ),
                      ],
                    ),
                    child: Material(
                      color: Colors.transparent,
                      borderRadius: BorderRadius.circular(24),
                      child: InkWell(
                        onTap: _openSos,
                        borderRadius: BorderRadius.circular(24),
                        child: const Padding(
                          padding: EdgeInsets.symmetric(
                            horizontal: 18,
                            vertical: 13,
                          ),
                          child: Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Icon(
                                Icons.emergency_rounded,
                                color: Colors.white,
                                size: 20,
                              ),
                              SizedBox(width: 6),
                              Text(
                                'SOS',
                                style: TextStyle(
                                  color: Colors.white,
                                  fontWeight: FontWeight.w600,
                                  fontSize: 14,
                                  letterSpacing: 0.6,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),

            // Google Maps-style draggable bottom sheet
            DraggableScrollableSheet(
              initialChildSize: 0.16,
              minChildSize: 0.14,
              maxChildSize: 0.56,
              snap: true,
              builder: (context, scrollController) {
                return Container(
                  decoration: BoxDecoration(
                    color: Colors.white,
                    borderRadius: const BorderRadius.vertical(
                      top: Radius.circular(28),
                    ),
                    boxShadow: [
                      BoxShadow(
                        blurRadius: 20,
                        offset: const Offset(0, -4),
                        color: Colors.black.withValues(alpha: 0.09),
                      ),
                    ],
                  ),
                  child: ListView(
                    controller: scrollController,
                    padding: const EdgeInsets.fromLTRB(20, 10, 20, 20),
                    children: [
                      Center(
                        child: Container(
                          width: 40,
                          height: 4,
                          decoration: BoxDecoration(
                            color: AppColors.ocean200,
                            borderRadius: BorderRadius.circular(999),
                          ),
                        ),
                      ),
                      const SizedBox(height: 12),
                      Row(
                        children: [
                          Expanded(
                            child: Text(
                              ctrl.nearbyBeaches.isEmpty
                                  ? 'Explore o mapa ao redor'
                                  : '${ctrl.nearbyBeaches.length} áreas próximas · ${ctrl.stations.length} postos',
                              style: const TextStyle(
                                fontSize: 15,
                                fontWeight: FontWeight.w600,
                                color: AppColors.ocean950,
                              ),
                            ),
                          ),
                          const Icon(
                            Icons.keyboard_arrow_up_rounded,
                            color: AppColors.ocean500,
                          ),
                        ],
                      ),
                      const SizedBox(height: 8),
                      const Wrap(
                        spacing: 12,
                        runSpacing: 6,
                        children: [
                          _LegendChip(
                            color: AppColors.ocean600,
                            icon: Icons.crop_square_rounded,
                            label: 'Área / Setor',
                          ),
                          _LegendChip(
                            color: AppColors.ocean950,
                            icon: Icons.support_rounded,
                            label: 'Posto',
                          ),
                          _LegendChip(
                            color: Color(0xFF16A34A),
                            icon: Icons.flag_rounded,
                            label: 'Bandeira',
                          ),
                          _LegendChip(
                            color: AppColors.coral600,
                            icon: Icons.warning_rounded,
                            label: 'Risco',
                          ),
                        ],
                      ),
                      if (ctrl.nearbyBeaches.isNotEmpty) ...[
                        const SizedBox(height: 16),
                        const Divider(color: AppColors.ocean50, height: 1),
                        const SizedBox(height: 10),
                        ...ctrl.nearbyBeaches.take(8).map((beach) {
                          final km =
                              (beach.distanceMeters / 1000).toStringAsFixed(1);
                          return ListTile(
                            contentPadding: EdgeInsets.zero,
                            leading: Container(
                              width: 40,
                              height: 40,
                              decoration: BoxDecoration(
                                color: AppColors.ocean50,
                                borderRadius: BorderRadius.circular(12),
                              ),
                              child: const Icon(
                                Icons.waves_rounded,
                                color: AppColors.ocean700,
                                size: 20,
                              ),
                            ),
                            title: Text(
                              beach.name,
                              style: const TextStyle(
                                fontWeight: FontWeight.w600,
                                fontSize: 14,
                                color: AppColors.ocean950,
                              ),
                            ),
                            subtitle: Text(
                              '${beach.kindLabel} · ${beach.sectorCount} setores · $km km',
                              style: const TextStyle(
                                fontSize: 12,
                                color: AppColors.ocean700,
                              ),
                            ),
                            trailing: const Icon(
                              Icons.chevron_right_rounded,
                              color: AppColors.ocean500,
                            ),
                            onTap: () => _focusBeach(beach),
                          );
                        }),
                      ],
                    ],
                  ),
                );
              },
            ),
          ],
        );
      },
    );
  }

  static bool _pointInPolygon(LatLng point, List<LatLng> ring) {
    var inside = false;
    for (int i = 0, j = ring.length - 1; i < ring.length; j = i++) {
      final xi = ring[i].latitude;
      final yi = ring[i].longitude;
      final xj = ring[j].latitude;
      final yj = ring[j].longitude;
      final intersect = ((yi > point.longitude) != (yj > point.longitude)) &&
          (point.latitude <
              (xj - xi) * (point.longitude - yi) / (yj - yi) + xi);
      if (intersect) inside = !inside;
    }
    return inside;
  }
}

/// Google Maps / Waze-style teardrop pin marker pointing to the exact coordinate.
class _MapPin extends StatelessWidget {
  const _MapPin({required this.color, required this.icon});

  final Color color;
  final IconData icon;

  @override
  Widget build(BuildContext context) {
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          width: 36,
          height: 36,
          decoration: BoxDecoration(
            color: color,
            shape: BoxShape.circle,
            border: Border.all(color: Colors.white, width: 2.5),
            boxShadow: const [
              BoxShadow(
                blurRadius: 8,
                offset: Offset(0, 3),
                color: Colors.black26,
              ),
            ],
          ),
          child: Icon(icon, color: Colors.white, size: 18),
        ),
        CustomPaint(
          size: const Size(12, 8),
          painter: _PinTipPainter(color: color),
        ),
      ],
    );
  }
}

class _PinTipPainter extends CustomPainter {
  const _PinTipPainter({required this.color});

  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final path = ui.Path()
      ..moveTo(0, 0)
      ..lineTo(size.width / 2, size.height)
      ..lineTo(size.width, 0)
      ..close();
    canvas.drawPath(path, Paint()..color = color);
  }

  @override
  bool shouldRepaint(_PinTipPainter oldDelegate) => oldDelegate.color != color;
}

class _LayerChip extends StatelessWidget {
  const _LayerChip({
    required this.label,
    required this.icon,
    required this.selected,
    required this.onSelected,
  });

  final String label;
  final IconData icon;
  final bool selected;
  final ValueChanged<bool> onSelected;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: selected ? AppColors.ocean950 : Colors.white,
      elevation: 2,
      shadowColor: Colors.black12,
      shape: const StadiumBorder(),
      child: InkWell(
        onTap: () => onSelected(!selected),
        customBorder: const StadiumBorder(),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(
                icon,
                size: 15,
                color: selected ? Colors.white : AppColors.ocean700,
              ),
              const SizedBox(width: 6),
              Text(
                label,
                style: TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                  color: selected ? Colors.white : AppColors.ocean950,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _LegendChip extends StatelessWidget {
  const _LegendChip({
    required this.color,
    required this.icon,
    required this.label,
  });

  final Color color;
  final IconData icon;
  final String label;

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          width: 18,
          height: 18,
          decoration: BoxDecoration(color: color, shape: BoxShape.circle),
          child: Icon(icon, size: 11, color: Colors.white),
        ),
        const SizedBox(width: 5),
        Text(
          label,
          style: const TextStyle(
            fontSize: 11,
            fontWeight: FontWeight.w600,
            color: AppColors.ocean800,
          ),
        ),
      ],
    );
  }
}
