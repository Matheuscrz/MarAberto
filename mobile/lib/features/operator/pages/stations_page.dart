import 'dart:typed_data';

import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/services/native_media_picker.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Postos fixos e bases móveis (espelha `/operador/postos`).
class StationsPage extends StatefulWidget {
  const StationsPage({
    super.key,
    required this.api,
    required this.locationService,
    required this.initials,
    required this.onOpenProfile,
    this.onOpenPublicMap,
  });

  final OperatorApi api;
  final LocationService locationService;
  final String initials;
  final VoidCallback onOpenProfile;
  final VoidCallback? onOpenPublicMap;

  @override
  State<StationsPage> createState() => _StationsPageState();
}

class _StationsPageState extends State<StationsPage> {
  final List<OperatorStation> _items = [];
  List<BeachOption> _beaches = const [];
  String? _cursor;
  bool _hasMore = false;
  bool _loading = true;
  bool _loadingMore = false;
  bool _refreshing = false;
  String? _error;
  String? _busyStationId;

  bool? _activeFilter = true;
  StationKind? _kindFilter;

  @override
  void initState() {
    super.initState();
    _load();
    _loadBeaches();
  }

  Future<void> _loadBeaches() async {
    try {
      final beaches = await widget.api.riskZoneBeaches();
      if (mounted) setState(() => _beaches = beaches);
    } catch (_) {
      // Opcional: sem a lista não é possível cadastrar posto fixo.
    }
  }

  Future<void> _load() async {
    if (_refreshing) return;
    _refreshing = true;
    if (_items.isEmpty) setState(() => _loading = true);
    try {
      final page = await widget.api.stations(
        active: _activeFilter,
        kind: _kindFilter,
      );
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
      final page = await widget.api.stations(
        active: _activeFilter,
        kind: _kindFilter,
        cursor: cursor,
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

  Future<void> _toggleActive(OperatorStation station) async {
    if (!station.active) {
      setState(() => _busyStationId = station.id);
      try {
        await widget.api.setStationActive(station: station, active: true);
        if (!mounted) return;
        setState(() => _busyStationId = null);
        await _load();
      } catch (error) {
        if (!mounted) return;
        setState(() {
          _busyStationId = null;
          _error = error.toString();
        });
      }
      return;
    }

    final noteCtrl = TextEditingController();
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: Colors.white,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
        title: const Text(
          'Desativar estrutura',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              '“${station.name}” sai do mapa e da elegibilidade do plantão. Plantões e ocorrências não são apagados.',
              style: const TextStyle(fontSize: 13, height: 1.4),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: noteCtrl,
              maxLength: 200,
              decoration: const InputDecoration(labelText: 'Motivo (opcional)'),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(ctx).pop(true),
            style: FilledButton.styleFrom(backgroundColor: AppColors.coral600),
            child: const Text('Desativar'),
          ),
        ],
      ),
    );
    final note = noteCtrl.text.trim();
    noteCtrl.dispose();
    if (confirmed != true || !mounted) return;

    setState(() => _busyStationId = station.id);
    try {
      await widget.api.setStationActive(
        station: station,
        active: false,
        statusNote: note.isEmpty ? null : note,
      );
      if (!mounted) return;
      setState(() => _busyStationId = null);
      await _load();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busyStationId = null;
        _error = error.toString();
      });
    }
  }

  Future<void> _moveStation(OperatorStation station) async {
    final result = await widget.locationService.readCurrentPosition(
      requestIfDenied: true,
    );
    if (!mounted) return;
    if (result.position == null) {
      setState(
        () => _error = 'Não foi possível ler a posição atual para reposicionar a estrutura.',
      );
      return;
    }
    setState(() => _busyStationId = station.id);
    try {
      await widget.api.moveStation(
        station: station,
        latitude: result.position!.latitude,
        longitude: result.position!.longitude,
        accuracyMeters: result.position!.accuracyMeters,
      );
      if (!mounted) return;
      setState(() => _busyStationId = null);
      await _load();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busyStationId = null;
        _error = error.toString();
      });
    }
  }

  Future<void> _createStation() async {
    final created = await showModalBottomSheet<bool>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      useSafeArea: true,
      builder: (_) => _NewStationSheet(
        api: widget.api,
        locationService: widget.locationService,
        beaches: _beaches,
      ),
    );
    if (created == true) await _load();
  }

  @override
  Widget build(BuildContext context) {
    return OperatorPageScaffold(
      title: 'Postos e bases',
      subtitle: 'Estruturas de campo. Bases móveis aparecem no mapa enquanto o plantão está vivo.',
      initials: widget.initials,
      onOpenProfile: widget.onOpenProfile,
      onOpenPublicMap: widget.onOpenPublicMap,
      onRefresh: _load,
      refreshing: _refreshing,
      actions: [
        FilledButton.icon(
          onPressed: _createStation,
          style: FilledButton.styleFrom(
            visualDensity: VisualDensity.compact,
            padding: const EdgeInsets.symmetric(horizontal: 14),
          ),
          icon: const Icon(Icons.add_rounded, size: 17),
          label: const Text('Nova estrutura'),
        ),
        _FilterChip(
          label: 'Ativos',
          selected: _activeFilter == true,
          onTap: () {
            setState(() => _activeFilter = true);
            _load();
          },
        ),
        _FilterChip(
          label: 'Inativos',
          selected: _activeFilter == false,
          onTap: () {
            setState(() => _activeFilter = false);
            _load();
          },
        ),
        _FilterChip(
          label: 'Todos',
          selected: _activeFilter == null,
          onTap: () {
            setState(() => _activeFilter = null);
            _load();
          },
        ),
        _FilterChip(
          label: 'Postos',
          selected: _kindFilter == StationKind.fixed,
          onTap: () {
            setState(
              () => _kindFilter = _kindFilter == StationKind.fixed
                  ? null
                  : StationKind.fixed,
            );
            _load();
          },
        ),
        _FilterChip(
          label: 'Bases móveis',
          selected: _kindFilter == StationKind.mobile,
          onTap: () {
            setState(
              () => _kindFilter = _kindFilter == StationKind.mobile
                  ? null
                  : StationKind.mobile,
            );
            _load();
          },
        ),
      ],
      child: _loading
          ? const LoadingBlock(message: 'Carregando estruturas…')
          : RefreshIndicator(
              onRefresh: _load,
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
                  if (_items.isEmpty)
                    Padding(
                      padding: const EdgeInsets.only(top: 30),
                      child: EmptyState(
                        icon: Icons.support_rounded,
                        title: 'Nenhuma estrutura encontrada',
                        message: 'Cadastre o posto fixo ou a base móvel usada pelo seu plantão.',
                        action: FilledButton.icon(
                          onPressed: _createStation,
                          icon: const Icon(Icons.add_rounded, size: 17),
                          label: const Text('Cadastrar estrutura'),
                        ),
                      ),
                    )
                  else
                    for (final station in _items) ...[
                      _StationCard(
                        station: station,
                        busy: _busyStationId == station.id,
                        onToggle: () => _toggleActive(station),
                        onMove: () => _moveStation(station),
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
                                child: CircularProgressIndicator(
                                  strokeWidth: 2,
                                ),
                              )
                            : const Icon(Icons.expand_more_rounded, size: 18),
                        label: const Text('Carregar mais estruturas'),
                      ),
                    ),
                ],
              ),
            ),
    );
  }
}

class _FilterChip extends StatelessWidget {
  const _FilterChip({
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ChoiceChip(
      label: Text(label),
      selected: selected,
      onSelected: (_) => onTap(),
      labelStyle: const TextStyle(
        fontSize: 12,
        fontWeight: FontWeight.w600,
        color: AppColors.ocean950,
      ),
      selectedColor: AppColors.ocean50,
      backgroundColor: Colors.white,
      side: BorderSide(
        color: selected ? AppColors.ocean300 : AppColors.ocean100,
      ),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
      materialTapTargetSize: MaterialTapTargetSize.padded,
      showCheckmark: false,
    );
  }
}

class _StationCard extends StatelessWidget {
  const _StationCard({
    required this.station,
    required this.busy,
    required this.onToggle,
    required this.onMove,
  });

  final OperatorStation station;
  final bool busy;
  final VoidCallback onToggle;
  final VoidCallback onMove;

  @override
  Widget build(BuildContext context) {
    return Panel(
      borderColor: station.active
          ? AppColors.ocean100
          : const Color(0xFFE2E8F0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Container(
                width: 38,
                height: 38,
                decoration: BoxDecoration(
                  color: station.active
                      ? AppColors.ocean50
                      : const Color(0xFFF1F5F9),
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Icon(
                  station.kind == StationKind.mobile
                      ? Icons.local_shipping_rounded
                      : Icons.support_rounded,
                  size: 19,
                  color: station.active
                      ? AppColors.ocean800
                      : const Color(0xFF64748B),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      station.name,
                      style: const TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w600,
                        color: AppColors.ocean950,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      [
                        station.kind.label,
                        if (station.beachName != null) station.beachName!,
                      ].join(' · '),
                      style: const TextStyle(
                        fontSize: 12,
                        color: AppColors.ocean700,
                      ),
                    ),
                  ],
                ),
              ),
              StatusChip(
                label: station.active ? 'Ativa' : 'Inativa',
                color: station.active
                    ? const Color(0xFF047857)
                    : const Color(0xFF64748B),
              ),
            ],
          ),
          const SizedBox(height: 10),
          KeyValue(
            label: 'Coordenada',
            value:
                '${formatCoordinate(station.latitude)}, ${formatCoordinate(station.longitude)}',
            icon: LucideIcons.mapPin,
          ),
          KeyValue(
            label: 'Posição',
            value:
                '${station.positionSource.label} · ${formatAgo(station.positionUpdatedAt)} (${formatAccuracy(station.positionAccuracyMeters)})',
            icon: LucideIcons.locateFixed,
          ),
          if (station.statusNote != null && station.statusNote!.isNotEmpty)
            KeyValue(
              label: 'Motivo',
              value: station.statusNote!,
              icon: LucideIcons.info,
            ),
          const SizedBox(height: 12),
          Row(
            children: [
              if (station.active)
                Expanded(
                  child: OutlinedButton.icon(
                    onPressed: busy ? null : onMove,
                    style: OutlinedButton.styleFrom(
                      minimumSize: const Size(0, 40),
                      padding: const EdgeInsets.symmetric(horizontal: 10),
                    ),
                    icon: const Icon(LucideIcons.crosshair, size: 15),
                    label: const Text('Reposicionar'),
                  ),
                ),
              if (station.active) const SizedBox(width: 8),
              Expanded(
                child: busy
                    ? const Center(
                        child: SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        ),
                      )
                    : station.active
                    ? OutlinedButton.icon(
                        onPressed: onToggle,
                        style: OutlinedButton.styleFrom(
                          minimumSize: const Size(0, 40),
                          padding: const EdgeInsets.symmetric(horizontal: 10),
                          foregroundColor: AppColors.coral700,
                          side: const BorderSide(color: AppColors.coral200),
                        ),
                        icon: const Icon(
                          LucideIcons.eyeOff,
                          size: 15,
                        ),
                        label: const Text('Desativar'),
                      )
                    : FilledButton.icon(
                        onPressed: onToggle,
                        style: FilledButton.styleFrom(
                          minimumSize: const Size(0, 40),
                          padding: const EdgeInsets.symmetric(horizontal: 10),
                        ),
                        icon: const Icon(LucideIcons.eye, size: 15),
                        label: const Text('Ativar'),
                      ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _NewStationSheet extends StatefulWidget {
  const _NewStationSheet({
    required this.api,
    required this.locationService,
    required this.beaches,
  });

  final OperatorApi api;
  final LocationService locationService;
  final List<BeachOption> beaches;

  @override
  State<_NewStationSheet> createState() => _NewStationSheetState();
}

class _NewStationSheetState extends State<_NewStationSheet> {
  StationKind _kind = StationKind.mobile;
  final _nameCtrl = TextEditingController();
  String? _beachId;
  DevicePosition? _position;
  bool _readingPosition = false;
  bool _saving = false;
  String? _error;
  final List<Uint8List> _photos = [];

  @override
  void dispose() {
    _nameCtrl.dispose();
    super.dispose();
  }

  Future<void> _readPosition() async {
    setState(() => _readingPosition = true);
    final result = await widget.locationService.readCurrentPosition(
      requestIfDenied: true,
    );
    if (!mounted) return;
    setState(() {
      _readingPosition = false;
      _position = result.position;
      if (result.position == null) {
        _error = 'Leia a posição atual antes de cadastrar.';
      } else {
        _error = null;
      }
    });
  }

  Future<void> _submit() async {
    if (_nameCtrl.text.trim().isEmpty) {
      setState(() => _error = 'Informe o nome da estrutura.');
      return;
    }
    if (_position == null) {
      setState(() => _error = 'Leia a posição atual antes de cadastrar.');
      return;
    }
    if (_kind == StationKind.fixed && _beachId == null) {
      setState(() => _error = 'Escolha a área de banho do posto fixo.');
      return;
    }
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      final mediaIds = <String>[];
      for (final bytes in _photos) {
        final mediaId = await widget.api.uploadMedia(bytes);
        mediaIds.add(mediaId);
      }
      await widget.api.createStation(
        kind: _kind,
        name: _nameCtrl.text,
        beachId: _kind == StationKind.fixed ? _beachId : null,
        latitude: _position!.latitude,
        longitude: _position!.longitude,
        accuracyMeters: _position!.accuracyMeters,
        mediaIds: mediaIds,
      );
      if (!mounted) return;
      Navigator.of(context).pop(true);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _saving = false;
        _error = error.toString();
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return FractionallySizedBox(
      heightFactor: 0.86,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 12, 8),
            child: Row(
              children: [
                const Expanded(
                  child: Text(
                    'Nova estrutura',
                    style: TextStyle(
                      fontSize: 20,
                      fontWeight: FontWeight.w600,
                      color: AppColors.ocean950,
                    ),
                  ),
                ),
                IconButton(
                  onPressed: () => Navigator.of(context).pop(),
                  icon: const Icon(Icons.close_rounded),
                ),
              ],
            ),
          ),
          Expanded(
            child: SingleChildScrollView(
              padding: const EdgeInsets.fromLTRB(20, 4, 20, 24),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (_error != null) ...[
                    InfoBanner(message: _error!, tone: BannerTone.error),
                    const SizedBox(height: 10),
                  ],
                  FieldGroup(
                    label: 'Tipo *',
                    child: Row(
                      children: [
                        Expanded(
                          child: _FilterChip(
                            label: 'Posto fixo',
                            selected: _kind == StationKind.fixed,
                            onTap: () =>
                                setState(() => _kind = StationKind.fixed),
                          ),
                        ),
                        const SizedBox(width: 8),
                        Expanded(
                          child: _FilterChip(
                            label: 'Base móvel',
                            selected: _kind == StationKind.mobile,
                            onTap: () =>
                                setState(() => _kind = StationKind.mobile),
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 12),
                  FieldGroup(
                    label: 'Nome *',
                    child: TextField(
                      controller: _nameCtrl,
                      maxLength: 120,
                      decoration: const InputDecoration(
                        hintText: 'Ex.: Base móvel Norte',
                      ),
                    ),
                  ),
                  if (_kind == StationKind.fixed) ...[
                    const SizedBox(height: 4),
                    FieldGroup(
                      label: 'Área de banho *',
                      child: DropdownButtonFormField<String>(
                        initialValue: _beachId,
                        isExpanded: true,
                        items: widget.beaches
                            .map(
                              (beach) => DropdownMenuItem(
                                value: beach.id,
                                child: Text(
                                  '${beach.name} · ${beach.municipality}',
                                  overflow: TextOverflow.ellipsis,
                                ),
                              ),
                            )
                            .toList(),
                        onChanged: (value) => setState(() => _beachId = value),
                      ),
                    ),
                  ],
                  const SizedBox(height: 12),
                  Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: AppColors.sand50,
                      borderRadius: BorderRadius.circular(14),
                      border: Border.all(color: AppColors.sand200),
                    ),
                    child: Row(
                      children: [
                        const Icon(
                          Icons.place_rounded,
                          size: 18,
                          color: AppColors.ocean700,
                        ),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            _position == null
                                ? 'Leia a posição atual do aparelho'
                                : '${formatCoordinate(_position!.latitude)}, '
                                      '${formatCoordinate(_position!.longitude)}'
                                      ' · ${formatAccuracy(_position!.accuracyMeters)}',
                            style: const TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w600,
                              color: AppColors.ocean900,
                            ),
                          ),
                        ),
                        TextButton(
                          onPressed: _readingPosition ? null : _readPosition,
                          child: Text(_readingPosition ? 'Lendo…' : 'Ler GPS'),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 12),
                  FieldGroup(
                    label: 'Fotos da estrutura (opcional, até 3)',
                    child: PhotoAttachmentField(
                      photos: _photos,
                      disabled: _saving,
                      onAddPhoto: (bytes) => setState(() => _photos.add(bytes)),
                      onRemoveAt: (index) =>
                          setState(() => _photos.removeAt(index)),
                    ),
                  ),
                  const SizedBox(height: 18),
                  SizedBox(
                    height: 48,
                    child: FilledButton.icon(
                      onPressed: _saving ? null : _submit,
                      icon: _saving
                          ? const SizedBox(
                              width: 16,
                              height: 16,
                              child: CircularProgressIndicator(
                                strokeWidth: 2,
                                color: Colors.white,
                              ),
                            )
                          : const Icon(Icons.save_rounded, size: 18),
                      label: const Text('Cadastrar estrutura'),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
