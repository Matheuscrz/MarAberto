import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/core/offline/offline_sync_service.dart';
import 'package:mobile/features/operator/manual_occurrence_sheet.dart';
import 'package:mobile/features/operator/occurrence_sheet.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Lista e registro de ocorrências (espelha `/operador/ocorrencias`).
class OccurrencesPage extends StatefulWidget {
  const OccurrencesPage({
    super.key,
    required this.api,
    required this.locationService,
    required this.initials,
    required this.onOpenProfile,
    this.syncService,
    this.isActive = true,
    this.onOpenPublicMap,
  });

  final OperatorApi api;
  final LocationService locationService;
  final String initials;
  final VoidCallback onOpenProfile;
  final OfflineSyncService? syncService;
  final bool isActive;
  final VoidCallback? onOpenPublicMap;

  @override
  State<OccurrencesPage> createState() => _OccurrencesPageState();
}

class _OccurrencesPageState extends State<OccurrencesPage>
    with WidgetsBindingObserver {
  final List<OccurrenceView> _items = [];
  List<BeachOption> _beaches = const [];
  OccurrenceCursor? _cursor;
  bool _hasMore = false;
  bool _loading = true;
  bool _loadingMore = false;
  bool _refreshing = false;
  String? _error;
  Timer? _poll;
  int _tabIndex = 0;
  late final OfflineSyncService _offlineSync;
  late final bool _ownsOfflineSync;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _ownsOfflineSync = widget.syncService == null;
    _offlineSync = widget.syncService ?? OfflineSyncService(operatorApi: widget.api);
    _load();
    if (widget.isActive) {
      _startPoll();
    }
    _loadBeaches();
  }

  void _startPoll() {
    _poll?.cancel();
    _poll = Timer.periodic(const Duration(seconds: 30), (_) => _load(quiet: true));
  }

  @override
  void didUpdateWidget(covariant OccurrencesPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.isActive != oldWidget.isActive) {
      if (widget.isActive) {
        _load(quiet: true);
        _startPoll();
      } else {
        _poll?.cancel();
        _poll = null;
      }
    }
  }

  @override
  void dispose() {
    if (_ownsOfflineSync) {
      _offlineSync.dispose();
    }
    _poll?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _load(quiet: true);
      _poll?.cancel();
      _poll = Timer.periodic(const Duration(seconds: 30), (_) => _load(quiet: true));
    } else {
      _poll?.cancel();
      _poll = null;
    }
  }

  Future<void> _loadBeaches() async {
    try {
      final beaches = await widget.api.riskZoneBeaches();
      if (mounted) setState(() => _beaches = beaches);
    } catch (_) {
      // O seletor de praia é opcional: o formulário aceita só a referência.
    }
  }

  Future<void> _load({bool quiet = false}) async {
    if (_refreshing) return;
    _refreshing = true;
    if (!quiet && _items.isEmpty) setState(() => _loading = true);
    try {
      final page = await widget.api.occurrences(limit: 30);
      if (!mounted) return;
      setState(() {
        _items
          ..clear()
          ..addAll(page.items);
        _cursor = page.nextCursor;
        _hasMore = page.hasMore;
        _loading = false;
        _refreshing = false;
        _error = null;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _refreshing = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _loadMore() async {
    final cursor = _cursor;
    if (cursor == null || _loadingMore) return;
    setState(() => _loadingMore = true);
    try {
      final page = await widget.api.occurrences(
        limit: 30,
        beforeOccurredAt: cursor.occurredAt,
        beforeNumber: '${cursor.number}',
      );
      if (!mounted) return;
      setState(() {
        _items.addAll(page.items);
        _cursor = page.nextCursor;
        _hasMore = page.hasMore;
        _loadingMore = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _loadingMore = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _openDetail(OccurrenceView occurrence) async {
    final changed = await showOccurrenceSheet(
      context,
      api: widget.api,
      occurrenceId: occurrence.id,
    );
    if (changed == true) await _load(quiet: true);
  }

  @override
  Widget build(BuildContext context) {
    final active = _items.where((o) => o.status.isActive).toList();
    final closed = _items.where((o) => !o.status.isActive).toList();
    final ciospPending =
        _items.where((o) => o.ciospStatus == CiospStatus.pending).length;
    final visible = _tabIndex == 0 ? active : closed;

    return OperatorPageScaffold(
      title: 'Ocorrências',
      subtitle:
          'Atendimentos do seu turno. Abra a ficha para encerrar ou complementar o registro.',
      initials: widget.initials,
      onOpenProfile: widget.onOpenProfile,
      onOpenPublicMap: widget.onOpenPublicMap,
      onRefresh: () => _load(),
      refreshing: _refreshing,
      actions: [
        FilledButton.icon(
          onPressed: () => showManualOccurrenceSheet(
            context,
            api: widget.api,
            locationService: widget.locationService,
            beaches: _beaches,
            syncService: _offlineSync,
            onCreated: () => _load(quiet: true),
          ),
          style: FilledButton.styleFrom(
            visualDensity: VisualDensity.compact,
            padding: const EdgeInsets.symmetric(horizontal: 14),
          ),
          icon: const Icon(Icons.add_rounded, size: 17),
          label: const Text('Registrar'),
        ),
      ],
      child: _loading
          ? const LoadingBlock(message: 'Carregando ocorrências…')
          : RefreshIndicator(
              onRefresh: () => _load(),
              child: ListView(
                padding: const EdgeInsets.fromLTRB(16, 0, 16, 24),
                children: [
                  if (_error != null) ...[
                    InfoBanner(
                      message: _error!,
                      tone: BannerTone.error,
                      onClose: () => setState(() => _error = null),
                    ),
                    const SizedBox(height: 10),
                  ],
                  Panel(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 16,
                      vertical: 14,
                    ),
                    child: Row(
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              const Text(
                                'Em atendimento',
                                style: TextStyle(
                                  fontSize: 12,
                                  fontWeight: FontWeight.w500,
                                  color: AppColors.inkMuted,
                                ),
                              ),
                              const SizedBox(height: 2),
                              Text(
                                '${active.length}',
                                style: TextStyle(
                                  fontSize: 26,
                                  fontWeight: FontWeight.w600,
                                  height: 1.1,
                                  fontFeatures: const [
                                    FontFeature.tabularFigures(),
                                  ],
                                  color: active.isNotEmpty
                                      ? AppColors.coral600
                                      : AppColors.ocean950,
                                ),
                              ),
                            ],
                          ),
                        ),
                        Container(
                          width: 1,
                          height: 36,
                          color: AppColors.hairline,
                        ),
                        const SizedBox(width: 16),
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.end,
                          children: [
                            _MiniStat(
                              label: 'No turno',
                              value: '${_items.length}',
                              color: AppColors.ocean950,
                            ),
                            const SizedBox(height: 6),
                            _MiniStat(
                              label: 'CIOSP pendente',
                              value: '$ciospPending',
                              color: ciospPending > 0
                                  ? const Color(0xFFB45309)
                                  : AppColors.inkMuted,
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  Row(
                    children: [
                      Expanded(
                        child: _TabButton(
                          label: 'Em atendimento',
                          count: active.length,
                          selected: _tabIndex == 0,
                          onTap: () => setState(() => _tabIndex = 0),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: _TabButton(
                          label: 'Atendidas',
                          count: closed.length,
                          selected: _tabIndex == 1,
                          onTap: () => setState(() => _tabIndex = 1),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 14),
                  if (visible.isEmpty)
                    Padding(
                      padding: const EdgeInsets.only(top: 30),
                      child: EmptyState(
                        icon: Icons.assignment_turned_in_rounded,
                        title: _tabIndex == 0
                            ? 'Nenhuma ocorrência em aberto'
                            : 'Nenhuma ocorrência encerrada',
                        message: _tabIndex == 0
                            ? 'Assuma um chamado do SOS ou registre um atendimento de campo.'
                            : 'As fichas encerradas aparecem aqui para consulta e correção.',
                      ),
                    )
                  else
                    for (final occurrence in visible) ...[
                      _OccurrenceCard(
                        occurrence: occurrence,
                        onTap: () => _openDetail(occurrence),
                      ),
                      const SizedBox(height: 10),
                    ],
                  if (_hasMore)
                    Padding(
                      padding: const EdgeInsets.only(top: 6),
                      child: OutlinedButton.icon(
                        onPressed: _loadingMore ? null : _loadMore,
                        icon: _loadingMore
                            ? const SizedBox(
                                width: 15,
                                height: 15,
                                child: CircularProgressIndicator(strokeWidth: 2),
                              )
                            : const Icon(Icons.expand_more_rounded, size: 18),
                        label: const Text('Carregar mais antigas'),
                      ),
                    ),
                ],
              ),
            ),
    );
  }
}

class _MiniStat extends StatelessWidget {
  const _MiniStat({
    required this.label,
    required this.value,
    required this.color,
  });

  final String label;
  final String value;
  final Color color;

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(
          label,
          style: const TextStyle(
            fontSize: 12,
            color: AppColors.inkMuted,
          ),
        ),
        const SizedBox(width: 8),
        Text(
          value,
          style: TextStyle(
            fontSize: 13,
            fontWeight: FontWeight.w600,
            fontFeatures: const [FontFeature.tabularFigures()],
            color: color,
          ),
        ),
      ],
    );
  }
}

class _TabButton extends StatelessWidget {
  const _TabButton({
    required this.label,
    required this.count,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final int count;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: selected ? AppColors.ocean50 : Colors.white,
      borderRadius: BorderRadius.circular(10),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(10),
        child: Container(
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(10),
            border: Border.all(
              color: selected ? AppColors.ocean300 : AppColors.ocean100,
            ),
          ),
          child: SizedBox(
            height: 48,
            child: Center(
              child: Text(
                '$label · $count',
                style: const TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                  color: AppColors.ocean950,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _OccurrenceCard extends StatelessWidget {
  const _OccurrenceCard({required this.occurrence, required this.onTap});

  final OccurrenceView occurrence;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Colors.white,
      borderRadius: BorderRadius.circular(16),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(16),
        child: Container(
          padding: const EdgeInsets.all(14),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(16),
            border: Border.all(color: AppColors.ocean100),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Container(
                    width: 38,
                    height: 38,
                    decoration: BoxDecoration(
                      color: AppColors.ocean50,
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Icon(
                      occurrence.nature.icon,
                      size: 19,
                      color: AppColors.ocean800,
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '#${occurrence.number} · ${occurrence.nature.label}',
                          style: const TextStyle(
                            fontSize: 13.5,
                            fontWeight: FontWeight.w600,
                            color: AppColors.ocean950,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          '${formatDateTime(occurrence.occurredAt)} · '
                          '${occurrence.origin.label}',
                          style: const TextStyle(
                            fontSize: 12,
                            color: AppColors.ocean700,
                          ),
                        ),
                      ],
                    ),
                  ),
                  StatusChip(
                    label: occurrence.status.label,
                    color: occurrence.status.color,
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Wrap(
                spacing: 6,
                runSpacing: 6,
                children: [
                  if (occurrence.beachName != null)
                    StatusChip(
                      label: occurrence.sectorLabel == null
                          ? occurrence.beachName!
                          : '${occurrence.beachName} · ${occurrence.sectorLabel}',
                      color: AppColors.ocean700,
                      icon: Icons.place_rounded,
                    ),
                  if (occurrence.ciospStatus != CiospStatus.notRequired)
                    StatusChip(
                      label: occurrence.ciospStatus.label,
                      color: occurrence.ciospStatus == CiospStatus.pending
                          ? const Color(0xFFB45309)
                          : const Color(0xFF047857),
                    ),
                  if (occurrence.latitude != null)
                    StatusChip(
                      label:
                          '${formatCoordinate(occurrence.latitude)}, ${formatCoordinate(occurrence.longitude)}',
                      color: AppColors.ocean600,
                      icon: Icons.my_location_rounded,
                    ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}
