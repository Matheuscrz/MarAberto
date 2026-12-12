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
      ]);
      if (!mounted) return;
      final fetchedFlags = (results[2] as List<BeachFlagSignal>)
          .where((f) => !f.isExpired)
          .toList();
      setState(() {
        _detail = results[0] as BeachDetail;
        _occupancy = results[1] as BeachOccupancy;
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
