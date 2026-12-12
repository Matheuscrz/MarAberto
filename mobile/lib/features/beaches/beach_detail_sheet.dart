import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';
import 'package:latlong2/latlong.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:mobile/features/beaches/occupancy_sampler.dart';

Future<void> showBeachDetailSheet(
  BuildContext context, {
  required BeachSummary summary,
  required PublicApi api,
  required OccupancySampler occupancySampler,
  List<BeachFlagSignal> flags = const [],
  List<PublicStation> stations = const [],
  List<RiskZoneFeature> riskZones = const [],
  List<UnmappedSignal> unmappedSignals = const [],
  BeachMapData? beachMap,
  String? selectedSectorId,
  void Function(String sectorId, LatLng? center)? onSelectSector,
  VoidCallback? onFocusMap,
}) {
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    showDragHandle: true,
    builder: (_) => BeachDetailSheet(
      summary: summary,
      api: api,
      occupancySampler: occupancySampler,
      flags: flags,
      stations: stations,
      riskZones: riskZones,
      unmappedSignals: unmappedSignals,
      beachMap: beachMap,
      initialSelectedSectorId: selectedSectorId,
      onSelectSector: onSelectSector,
      onFocusMap: onFocusMap,
    ),
  );
}

class BeachDetailSheet extends StatefulWidget {
  const BeachDetailSheet({
    super.key,
    required this.summary,
    required this.api,
    required this.occupancySampler,
    this.flags = const [],
    this.stations = const [],
    this.riskZones = const [],
    this.unmappedSignals = const [],
    this.beachMap,
    this.initialSelectedSectorId,
    this.onSelectSector,
    this.onFocusMap,
  });

  final BeachSummary summary;
  final PublicApi api;
  final OccupancySampler occupancySampler;
  final List<BeachFlagSignal> flags;
  final List<PublicStation> stations;
  final List<RiskZoneFeature> riskZones;
  final List<UnmappedSignal> unmappedSignals;
  final BeachMapData? beachMap;
  final String? initialSelectedSectorId;
  final void Function(String sectorId, LatLng? center)? onSelectSector;
  final VoidCallback? onFocusMap;

  @override
  State<BeachDetailSheet> createState() => _BeachDetailSheetState();
}

class _BeachDetailSheetState extends State<BeachDetailSheet> {
  BeachDetail? _detail;
  BeachOccupancy? _occupancy;
  BeachWeather? _weather;
  BeachTide? _tide;
  List<BeachFlagSignal> _beachFlags = const [];
  String? _selectedSectorId;
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _selectedSectorId = widget.initialSelectedSectorId;
    _beachFlags = _filterBeachFlags(widget.flags);
    _load();
  }

  List<BeachFlagSignal> _filterBeachFlags(List<BeachFlagSignal> source) {
    final nameLower = widget.summary.name.toLowerCase();
    return source
        .where(
          (f) =>
              !f.isExpired &&
              (f.beachId == widget.summary.id ||
                  (f.beachId.isEmpty &&
                      f.beachName.toLowerCase() == nameLower)),
        )
        .toList();
  }

  Future<void> _load() async {
    try {
      final results = await Future.wait([
        widget.api.fetchBeachDetail(widget.summary.id),
        widget.api.fetchBeachOccupancy(widget.summary.id),
        widget.api.fetchFlags(beachId: widget.summary.id),
        widget.api.fetchBeachWeather(widget.summary.id),
        widget.api.fetchBeachTide(widget.summary.id),
      ]);
      if (!mounted) return;
      final fetchedFlags = (results[2] as List<BeachFlagSignal>)
          .where((f) => !f.isExpired)
          .toList();
      setState(() {
        _detail = results[0] as BeachDetail;
        _occupancy = results[1] as BeachOccupancy;
        _weather = results[3] as BeachWeather?;
        _tide = results[4] as BeachTide?;
        if (fetchedFlags.isNotEmpty) {
          _beachFlags = fetchedFlags;
        }
      });
    } catch (_) {
      // Keep summary & map-level data visible
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final km = (widget.summary.distanceMeters / 1000).toStringAsFixed(1);
    final nameLower = widget.summary.name.toLowerCase();

    final beachStations = widget.stations
        .where(
          (s) => s.beachName != null && s.beachName!.toLowerCase() == nameLower,
        )
        .toList();

    final nearbyZones = widget.riskZones.where((z) {
      if (z.beachId != null && z.beachId!.isNotEmpty) {
        return z.beachId == widget.summary.id;
      }
      if (z.beachName != null && z.beachName!.isNotEmpty) {
        return z.beachName!.toLowerCase() == nameLower;
      }
      if (z.rings.isEmpty || z.rings.first.isEmpty) return false;
      final pt = z.rings.first.first;
      const dist = Distance();
      return dist.as(
            LengthUnit.Meter,
            LatLng(widget.summary.latitude, widget.summary.longitude),
            pt,
          ) <=
          1500;
    }).toList();

    final nearbyAlerts = widget.unmappedSignals.where((a) {
      const dist = Distance();
      return dist.as(
            LengthUnit.Meter,
            LatLng(widget.summary.latitude, widget.summary.longitude),
            LatLng(a.latitude, a.longitude),
          ) <=
          4000;
    }).toList();

    return SafeArea(
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.of(context).size.height * 0.82,
        ),
        child: Padding(
          padding: const EdgeInsets.fromLTRB(22, 4, 22, 24),
          child: _loading && _detail == null
              ? const SizedBox(
                  height: 180,
                  child: Center(child: CircularProgressIndicator()),
                )
              : SingleChildScrollView(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Container(
                            padding: const EdgeInsets.all(12),
                            decoration: BoxDecoration(
                              color: AppColors.ocean50,
                              borderRadius: BorderRadius.circular(16),
                            ),
                            child: const Icon(
                              Icons.waves_rounded,
                              color: AppColors.ocean700,
                              size: 26,
                            ),
                          ),
                          const SizedBox(width: 12),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  widget.summary.name,
                                  style: const TextStyle(
                                    fontSize: 20,
                                    fontWeight: FontWeight.w600,
                                    color: AppColors.ocean950,
                                  ),
                                ),
                                const SizedBox(height: 3),
                                Text(
                                  '${widget.summary.kindLabel} · ${widget.summary.municipality}/${widget.summary.stateCode} · $km km',
                                  style: const TextStyle(
                                    fontSize: 13,
                                    color: AppColors.ocean700,
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 16),
                      if (widget.onFocusMap != null) ...[
                        SizedBox(
                          height: 46,
                          child: FilledButton.icon(
                            onPressed: () {
                              Navigator.of(context).pop();
                              widget.onFocusMap!();
                            },
                            icon: const Icon(Icons.explore_rounded, size: 18),
                            label: const Text('Centralizar no mapa'),
                          ),
                        ),
                        const SizedBox(height: 14),
                      ],
                      if (_occupancy != null)
                        ListenableBuilder(
                          listenable: widget.occupancySampler,
                          builder: (context, _) {
                            final active =
                                widget.occupancySampler.consentGranted;
                            return Container(
                              padding: const EdgeInsets.all(14),
                              decoration: BoxDecoration(
                                color: AppColors.ocean50,
                                borderRadius: BorderRadius.circular(18),
                                border: Border.all(color: AppColors.ocean100),
                              ),
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Row(
                                    children: [
                                      const Icon(
                                        Icons.groups_rounded,
                                        size: 18,
                                        color: AppColors.ocean700,
                                      ),
                                      const SizedBox(width: 8),
                                      Expanded(
                                        child: Text(
                                          _occupancy!.displayLabel,
                                          style: const TextStyle(
                                            fontSize: 14,
                                            fontWeight: FontWeight.w600,
                                            color: AppColors.ocean950,
                                          ),
                                        ),
                                      ),
                                    ],
                                  ),
                                  const SizedBox(height: 6),
                                  Row(
                                    children: [
                                      Icon(
                                        active
                                            ? Icons.check_circle_rounded
                                            : Icons
                                                  .pause_circle_outline_rounded,
                                        size: 14,
                                        color: active
                                            ? const Color(0xFF16A34A)
                                            : AppColors.ocean600,
                                      ),
                                      const SizedBox(width: 6),
                                      Expanded(
                                        child: Text(
                                          active
                                              ? 'Coleta anônima automática ativa (1 amostra/15 min).'
                                              : 'Coleta automática desativada.',
                                          style: const TextStyle(
                                            fontSize: 12,
                                            color: AppColors.ocean700,
                                          ),
                                        ),
                                      ),
                                      if (!active)
                                        TextButton(
                                          onPressed: () => widget
                                              .occupancySampler
                                              .setConsent(true),
                                          style: TextButton.styleFrom(
                                            padding: const EdgeInsets.symmetric(
                                              horizontal: 8,
                                              vertical: 2,
                                            ),
                                            minimumSize: Size.zero,
                                            tapTargetSize: MaterialTapTargetSize
                                                .shrinkWrap,
                                          ),
                                          child: const Text(
                                            'Ativar',
                                            style: TextStyle(
                                              fontSize: 12,
                                              fontWeight: FontWeight.w600,
                                            ),
                                          ),
                                        ),
                                    ],
                                  ),
                                ],
                              ),
                            );
                          },
                        ),

                      if (_weather != null &&
                          _weather!.enabled &&
                          _weather!.available) ...[
                        const SizedBox(height: 16),
                        _WeatherSection(weather: _weather!),
                      ],
                      if (_tide != null &&
                          _tide!.available &&
                          _tide!.events.isNotEmpty) ...[
                        const SizedBox(height: 12),
                        _TideSection(tide: _tide!),
                      ],

                      // Active flags
                      const SizedBox(height: 18),
                      _SectionLabel(
                        'SINALIZAÇÕES VIGENTES (${_beachFlags.length})',
                      ),
                      const SizedBox(height: 8),
                      if (_beachFlags.isEmpty)
                        const _EmptySectionBox(
                          text:
                              'Nenhuma bandeira vigente registrada nesta área.',
                        )
                      else
                        ..._beachFlags.map(
                          (f) => Container(
                            margin: const EdgeInsets.only(bottom: 8),
                            padding: const EdgeInsets.all(12),
                            decoration: BoxDecoration(
                              color: Colors.white,
                              borderRadius: BorderRadius.circular(14),
                              border: Border.all(color: AppColors.ocean100),
                            ),
                            child: Row(
                              children: [
                                Container(
                                  width: 34,
                                  height: 34,
                                  decoration: BoxDecoration(
                                    color: f.flag.color,
                                    borderRadius: BorderRadius.circular(10),
                                  ),
                                  child: const Icon(
                                    Icons.flag_rounded,
                                    color: Colors.white,
                                    size: 18,
                                  ),
                                ),
                                const SizedBox(width: 12),
                                Expanded(
                                  child: Column(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      Text(
                                        f.flag.label,
                                        style: const TextStyle(
                                          fontSize: 14,
                                          fontWeight: FontWeight.w600,
                                          color: AppColors.ocean950,
                                        ),
                                      ),
                                      if (f.sectorLabel != null)
                                        Text(
                                          f.sectorLabel!,
                                          style: const TextStyle(
                                            fontSize: 12,
                                            color: AppColors.ocean700,
                                          ),
                                        ),
                                      if (f.notes != null &&
                                          f.notes!.trim().isNotEmpty)
                                        Padding(
                                          padding: const EdgeInsets.only(
                                            top: 3,
                                          ),
                                          child: Text(
                                            f.notes!,
                                            style: const TextStyle(
                                              fontSize: 12,
                                              color: AppColors.ocean800,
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

                      // Risk zones
                      if (nearbyZones.isNotEmpty) ...[
                        const SizedBox(height: 14),
                        _SectionLabel('ÁREAS DE RISCO (${nearbyZones.length})'),
                        const SizedBox(height: 8),
                        ...nearbyZones.map(
                          (z) => Container(
                            margin: const EdgeInsets.only(bottom: 8),
                            padding: const EdgeInsets.all(12),
                            decoration: BoxDecoration(
                              color: AppColors.coral50,
                              borderRadius: BorderRadius.circular(14),
                              border: Border.all(color: AppColors.coral200),
                            ),
                            child: Row(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Icon(
                                  Icons.warning_rounded,
                                  color: z.strokeColor,
                                  size: 20,
                                ),
                                const SizedBox(width: 10),
                                Expanded(
                                  child: Column(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      Text(
                                        z.name,
                                        style: const TextStyle(
                                          fontSize: 13,
                                          fontWeight: FontWeight.w600,
                                          color: AppColors.coral900,
                                        ),
                                      ),
                                      if (z.description != null &&
                                          z.description!.isNotEmpty)
                                        Padding(
                                          padding: const EdgeInsets.only(
                                            top: 2,
                                          ),
                                          child: Text(
                                            z.description!,
                                            style: const TextStyle(
                                              fontSize: 12,
                                              color: AppColors.coral900,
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
                      ],

                      // Unmapped alerts nearby
                      if (nearbyAlerts.isNotEmpty) ...[
                        const SizedBox(height: 14),
                        _SectionLabel(
                          'ALERTAS PRÓXIMOS (${nearbyAlerts.length})',
                        ),
                        const SizedBox(height: 8),
                        ...nearbyAlerts.map(
                          (a) => Container(
                            margin: const EdgeInsets.only(bottom: 8),
                            padding: const EdgeInsets.all(12),
                            decoration: BoxDecoration(
                              color: AppColors.sand100,
                              borderRadius: BorderRadius.circular(14),
                              border: Border.all(color: AppColors.sand200),
                            ),
                            child: Row(
                              children: [
                                Icon(
                                  Icons.notifications_active_rounded,
                                  color: a.flag.color,
                                  size: 20,
                                ),
                                const SizedBox(width: 10),
                                Expanded(
                                  child: Text(
                                    a.notes != null && a.notes!.isNotEmpty
                                        ? '${a.flag.label} · ${a.notes}'
                                        : a.flag.label,
                                    style: const TextStyle(
                                      fontSize: 13,
                                      fontWeight: FontWeight.w600,
                                      color: AppColors.ocean950,
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ],

                      // Stations on beach
                      if (beachStations.isNotEmpty) ...[
                        const SizedBox(height: 14),
                        _SectionLabel(
                          'POSTOS NA ÁREA (${beachStations.length})',
                        ),
                        const SizedBox(height: 8),
                        ...beachStations.map(
                          (st) => Container(
                            margin: const EdgeInsets.only(bottom: 8),
                            padding: const EdgeInsets.all(12),
                            decoration: BoxDecoration(
                              color: AppColors.ocean50,
                              borderRadius: BorderRadius.circular(14),
                            ),
                            child: Row(
                              children: [
                                Icon(
                                  st.isMobile
                                      ? Icons.local_shipping_rounded
                                      : Icons.support_rounded,
                                  size: 18,
                                  color: AppColors.ocean950,
                                ),
                                const SizedBox(width: 10),
                                Expanded(
                                  child: Text(
                                    st.name,
                                    style: const TextStyle(
                                      fontSize: 13,
                                      fontWeight: FontWeight.w600,
                                      color: AppColors.ocean950,
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ],

                      // Interactive sectors
                      if (_detail != null && _detail!.sectors.isNotEmpty) ...[
                        const SizedBox(height: 14),
                        _SectionLabel(
                          'SETORES MAPEADOS (${_detail!.sectors.length})',
                        ),
                        const SizedBox(height: 8),
                        ..._detail!.sectors.map((s) {
                          final selected = _selectedSectorId == s.id;
                          BeachMapSectorData? geomSector;
                          if (widget.beachMap != null) {
                            for (final gs in widget.beachMap!.sectors) {
                              if (gs.id == s.id) {
                                geomSector = gs;
                                break;
                              }
                            }
                          }
                          return Container(
                            margin: const EdgeInsets.only(bottom: 8),
                            decoration: BoxDecoration(
                              color: selected
                                  ? AppColors.ocean950
                                  : AppColors.sand50,
                              borderRadius: BorderRadius.circular(14),
                              border: Border.all(
                                color: selected
                                    ? AppColors.ocean950
                                    : AppColors.ocean100,
                              ),
                            ),
                            child: InkWell(
                              borderRadius: BorderRadius.circular(14),
                              onTap: () {
                                setState(() => _selectedSectorId = s.id);
                                widget.onSelectSector?.call(
                                  s.id,
                                  geomSector?.center,
                                );
                              },
                              child: Padding(
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 14,
                                  vertical: 12,
                                ),
                                child: Row(
                                  children: [
                                    Icon(
                                      Icons.layers_rounded,
                                      size: 18,
                                      color: selected
                                          ? Colors.white
                                          : AppColors.ocean700,
                                    ),
                                    const SizedBox(width: 10),
                                    Expanded(
                                      child: Text(
                                        s.label,
                                        style: TextStyle(
                                          fontSize: 14,
                                          fontWeight: FontWeight.w600,
                                          color: selected
                                              ? Colors.white
                                              : AppColors.ocean950,
                                        ),
                                      ),
                                    ),
                                    if (selected)
                                      const Text(
                                        'No mapa',
                                        style: TextStyle(
                                          fontSize: 11,
                                          fontWeight: FontWeight.w600,
                                          color: AppColors.ocean200,
                                        ),
                                      )
                                    else
                                      const Icon(
                                        Icons.chevron_right_rounded,
                                        size: 18,
                                        color: AppColors.ocean500,
                                      ),
                                  ],
                                ),
                              ),
                            ),
                          );
                        }),
                      ],
                    ],
                  ),
                ),
        ),
      ),
    );
  }
}

class _SectionLabel extends StatelessWidget {
  const _SectionLabel(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Text(
      text,
      style: const TextStyle(
        fontSize: 13,
        fontWeight: FontWeight.w600,
        color: AppColors.ocean900,
      ),
    );
  }
}

class _EmptySectionBox extends StatelessWidget {
  const _EmptySectionBox({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: AppColors.sand50,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: AppColors.ocean100),
      ),
      child: Text(
        text,
        style: const TextStyle(fontSize: 12, color: AppColors.ocean700),
      ),
    );
  }
}

class _WeatherSection extends StatelessWidget {
  const _WeatherSection({required this.weather});

  final BeachWeather weather;

  @override
  Widget build(BuildContext context) {
    final temp = weather.temperatureC != null
        ? '${weather.temperatureC!.round()}°C'
        : '—';
    final wind = weather.windSpeedKmh != null
        ? '${weather.windSpeedKmh!.round()} km/h'
        : null;
    final humidity =
        weather.humidityPercent != null ? '${weather.humidityPercent}%' : null;

    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: AppColors.hairline),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(
                LucideIcons.cloudSun,
                size: 16,
                color: AppColors.ocean700,
              ),
              const SizedBox(width: 6),
              const Expanded(
                child: Text(
                  'Clima no local',
                  style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                    color: AppColors.ocean950,
                  ),
                ),
              ),
              if (weather.stale)
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 8,
                    vertical: 2,
                  ),
                  decoration: BoxDecoration(
                    color: const Color(0xFFFEF3C7),
                    borderRadius: BorderRadius.circular(6),
                  ),
                  child: const Text(
                    'Desatualizado',
                    style: TextStyle(
                      fontSize: 11,
                      fontWeight: FontWeight.w500,
                      color: Color(0xFF92400E),
                    ),
                  ),
                ),
            ],
          ),
          const SizedBox(height: 10),
          Row(
            crossAxisAlignment: CrossAxisAlignment.baseline,
            textBaseline: TextBaseline.alphabetic,
            children: [
              Text(
                temp,
                style: const TextStyle(
                  fontSize: 24,
                  fontWeight: FontWeight.w600,
                  fontFeatures: [FontFeature.tabularFigures()],
                  color: AppColors.ocean950,
                ),
              ),
              if (weather.conditionLabel != null &&
                  weather.conditionLabel!.isNotEmpty) ...[
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    weather.conditionLabel!,
                    style: const TextStyle(
                      fontSize: 13,
                      color: AppColors.inkMuted,
                    ),
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
              ] else
                const Spacer(),
              if (wind != null) ...[
                const Icon(
                  LucideIcons.wind,
                  size: 14,
                  color: AppColors.inkMuted,
                ),
                const SizedBox(width: 4),
                Text(
                  wind,
                  style: const TextStyle(
                    fontSize: 12,
                    fontFeatures: [FontFeature.tabularFigures()],
                    color: AppColors.ocean800,
                  ),
                ),
              ],
              if (humidity != null) ...[
                const SizedBox(width: 10),
                const Icon(
                  LucideIcons.droplets,
                  size: 14,
                  color: AppColors.inkMuted,
                ),
                const SizedBox(width: 4),
                Text(
                  humidity,
                  style: const TextStyle(
                    fontSize: 12,
                    fontFeatures: [FontFeature.tabularFigures()],
                    color: AppColors.ocean800,
                  ),
                ),
              ],
            ],
          ),
          if (weather.recommendations.isNotEmpty) ...[
            const SizedBox(height: 10),
            Divider(color: AppColors.hairline, height: 1),
            const SizedBox(height: 8),
            for (final rec in weather.recommendations)
              Padding(
                padding: const EdgeInsets.only(bottom: 4),
                child: Text(
                  '• $rec',
                  style: const TextStyle(
                    fontSize: 12,
                    height: 1.35,
                    color: AppColors.ocean800,
                  ),
                ),
              ),
          ],
        ],
      ),
    );
  }
}

class _TideSection extends StatelessWidget {
  const _TideSection({required this.tide});

  final BeachTide tide;

  ({String phase, String detail})? _describeCurrentTide() {
    if (tide.events.isEmpty) return null;
    final now = DateTime.now();
    final nowMinutes = now.hour * 60 + now.minute;

    final parsed = <(TideEvent event, int mins)>[];
    for (final ev in tide.events) {
      final parts = ev.time.split(':');
      if (parts.length < 2) continue;
      final h = int.tryParse(parts[0]);
      final m = int.tryParse(parts[1]);
      if (h != null && m != null) {
        parsed.add((ev, h * 60 + m));
      }
    }
    if (parsed.isEmpty) return null;
    parsed.sort((a, b) => a.$2.compareTo(b.$2));

    for (final item in parsed) {
      if (item.$2 >= nowMinutes) {
        final ev = item.$1;
        final diff = item.$2 - nowMinutes;
        final level = ev.levelMeters.toStringAsFixed(2);
        if (diff <= 30) {
          return ev.type == 'HIGH'
              ? (
                  phase: 'Maré cheia (pico)',
                  detail: 'Pico de maré alta às ${ev.time} ($level m).',
                )
              : (
                  phase: 'Maré seca (mínima)',
                  detail: 'Mínima de maré baixa às ${ev.time} ($level m).',
                );
        }
        return ev.type == 'HIGH'
            ? (
                phase: 'Maré enchente (subindo)',
                detail: 'Água avançando na areia até às ${ev.time} ($level m).',
              )
            : (
                phase: 'Maré vazante (recuando)',
                detail: 'Água recuando até às ${ev.time} ($level m).',
              );
      }
    }

    final last = parsed.last.$1;
    final level = last.levelMeters.toStringAsFixed(2);
    return last.type == 'HIGH'
        ? (
            phase: 'Maré vazante (recuando)',
            detail: 'Último pico foi às ${last.time} ($level m).',
          )
        : (
            phase: 'Maré enchente (subindo)',
            detail: 'Última mínima foi às ${last.time} ($level m).',
          );
  }

  @override
  Widget build(BuildContext context) {
    final status = _describeCurrentTide();
    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: AppColors.hairline),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(
                LucideIcons.waves,
                size: 16,
                color: AppColors.ocean700,
              ),
              const SizedBox(width: 6),
              const Expanded(
                child: Text(
                  'Tábua de marés',
                  style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                    color: AppColors.ocean950,
                  ),
                ),
              ),
              if (tide.stale)
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 8,
                    vertical: 2,
                  ),
                  decoration: BoxDecoration(
                    color: const Color(0xFFFEF3C7),
                    borderRadius: BorderRadius.circular(6),
                  ),
                  child: const Text(
                    'Desatualizado',
                    style: TextStyle(
                      fontSize: 11,
                      fontWeight: FontWeight.w500,
                      color: Color(0xFF92400E),
                    ),
                  ),
                ),
            ],
          ),
          if (tide.harborName != null && tide.harborName!.isNotEmpty) ...[
            const SizedBox(height: 4),
            Text(
              [
                tide.harborName!,
                if (tide.institution != null && tide.institution!.isNotEmpty)
                  tide.institution!,
              ].join(' · '),
              style: const TextStyle(fontSize: 11, color: AppColors.inkMuted),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
          ],
          if (status != null) ...[
            const SizedBox(height: 10),
            Container(
              width: double.infinity,
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
              decoration: BoxDecoration(
                color: AppColors.surfaceCanvas,
                borderRadius: BorderRadius.circular(10),
                border: Border.all(color: AppColors.hairline),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    status.phase,
                    style: const TextStyle(
                      fontSize: 12.5,
                      fontWeight: FontWeight.w600,
                      color: AppColors.ocean950,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    status.detail,
                    style: const TextStyle(
                      fontSize: 11.5,
                      color: AppColors.inkMuted,
                    ),
                  ),
                ],
              ),
            ),
          ],
          const SizedBox(height: 10),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final ev in tide.events.take(4))
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 10,
                    vertical: 6,
                  ),
                  decoration: BoxDecoration(
                    color: AppColors.surfaceCanvas,
                    borderRadius: BorderRadius.circular(10),
                    border: Border.all(color: AppColors.hairline),
                  ),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        ev.type == 'HIGH'
                            ? LucideIcons.arrowUp
                            : LucideIcons.arrowDown,
                        size: 13,
                        color: ev.type == 'HIGH'
                            ? AppColors.ocean900
                            : AppColors.inkMuted,
                      ),
                      const SizedBox(width: 4),
                      Text(
                        '${ev.time} · ${ev.levelMeters.toStringAsFixed(2)} m · ${ev.type == 'HIGH' ? 'Alta' : 'Baixa'}',
                        style: const TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w500,
                          fontFeatures: [FontFeature.tabularFigures()],
                          color: AppColors.ocean950,
                        ),
                      ),
                    ],
                  ),
                ),
            ],
          ),
        ],
      ),
    );
  }
}
