import 'package:flutter_map/flutter_map.dart';
import 'package:latlong2/latlong.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Zonas de risco (espelha `/operador/zonas-de-risco`).
class RiskZonesPage extends StatefulWidget {
  const RiskZonesPage({
    super.key,
    required this.api,
    required this.initials,
    required this.onOpenProfile,
    this.onOpenPublicMap,
  });

  final OperatorApi api;
  final String initials;
  final VoidCallback onOpenProfile;
  final VoidCallback? onOpenPublicMap;

  @override
  State<RiskZonesPage> createState() => _RiskZonesPageState();
}

class _RiskZonesPageState extends State<RiskZonesPage> {
  List<ManagedRiskZone> _zones = const [];
  List<BeachOption> _beaches = const [];
  bool _loading = true;
  bool _refreshing = false;
  String? _error;
  String? _busyId;
  String? _beachFilter;
  bool? _activeFilter;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    if (_refreshing) return;
    _refreshing = true;
    if (_zones.isEmpty) setState(() => _loading = true);
    try {
      final results = await Future.wait([
        widget.api.riskZones(beachId: _beachFilter),
        widget.api.riskZoneBeaches(),
      ]);
      if (!mounted) return;
      setState(() {
        _zones = results[0] as List<ManagedRiskZone>;
        _beaches = results[1] as List<BeachOption>;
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

  Future<void> _confirm(ManagedRiskZone zone) async {
    setState(() => _busyId = zone.id);
    try {
      await widget.api.confirmRiskZone(zone.id);
      if (!mounted) return;
      setState(() => _busyId = null);
      await _load();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busyId = null;
        _error = error.toString();
      });
    }
  }

  Future<void> _toggleActive(ManagedRiskZone zone) async {
    setState(() => _busyId = zone.id);
    try {
      await widget.api.setRiskZoneActive(zone.id, !zone.active);
      if (!mounted) return;
      setState(() => _busyId = null);
      await _load();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busyId = null;
        _error = error.toString();
      });
    }
  }

  Future<void> _delete(ManagedRiskZone zone) async {
    final confirmed = await confirmAction(
      context,
      title: 'Excluir zona de risco',
      message:
          'A zona “${zone.name}” será removida definitivamente do mapa e do histórico de gestão.',
      confirmLabel: 'Excluir',
      destructive: true,
    );
    if (!confirmed) return;
    setState(() => _busyId = zone.id);
    try {
      await widget.api.deleteRiskZone(zone.id);
      if (!mounted) return;
      setState(() => _busyId = null);
      await _load();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busyId = null;
        _error = error.toString();
      });
    }
  }

  Future<void> _edit({ManagedRiskZone? zone}) async {
    final saved = await showModalBottomSheet<bool>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      useSafeArea: false,
      builder: (_) => _RiskZoneEditor(
        api: widget.api,
        beaches: _beaches,
        zone: zone,
      ),
    );
    if (saved == true) await _load();
  }

  List<ManagedRiskZone> get _filtered => _zones.where((zone) {
        if (_activeFilter != null && zone.active != _activeFilter) return false;
        return true;
      }).toList();

  @override
  Widget build(BuildContext context) {
    return OperatorPageScaffold(
      title: 'Zonas de risco',
      subtitle:
          'Áreas perigosas do setor. Só zonas ativas e dentro da validade aparecem no mapa público.',
      initials: widget.initials,
      onOpenProfile: widget.onOpenProfile,
      onOpenPublicMap: widget.onOpenPublicMap,
      onRefresh: _load,
      refreshing: _refreshing,
      actions: [
        FilledButton.icon(
          onPressed: () => _edit(),
          style: FilledButton.styleFrom(
            visualDensity: VisualDensity.compact,
            padding: const EdgeInsets.symmetric(horizontal: 14),
          ),
          icon: const Icon(Icons.add_location_alt_rounded, size: 17),
          label: const Text('Nova zona'),
        ),
        _FilterChip(
          label: 'Todas',
          selected: _activeFilter == null,
          onTap: () => setState(() => _activeFilter = null),
        ),
        _FilterChip(
          label: 'Ativas',
          selected: _activeFilter == true,
          onTap: () => setState(() => _activeFilter = true),
        ),
        _FilterChip(
          label: 'Inativas',
          selected: _activeFilter == false,
          onTap: () => setState(() => _activeFilter = false),
        ),
      ],
      child: _loading
          ? const LoadingBlock(message: 'Carregando zonas de risco…')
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
                  if (_beaches.isNotEmpty)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 10),
                      child: DropdownButtonFormField<String>(
                        initialValue: _beachFilter,
                        isExpanded: true,
                        items: [
                          const DropdownMenuItem(
                              value: null, child: Text('Todas as praias')),
                          ..._beaches.map(
                            (beach) => DropdownMenuItem(
                              value: beach.id,
                              child: Text(
                                '${beach.name} · ${beach.municipality}',
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                          ),
                        ],
                        onChanged: (value) {
                          setState(() => _beachFilter = value);
                          _load();
                        },
                      ),
                    ),
                  if (_filtered.isEmpty)
                    Padding(
                      padding: const EdgeInsets.only(top: 30),
                      child: EmptyState(
                        icon: Icons.warning_amber_rounded,
                        title: 'Nenhuma zona de risco',
                        message:
                            'Marque no mapa os trechos perigosos: corrente de retorno, valas, pedras e poluição.',
                        action: FilledButton.icon(
                          onPressed: () => _edit(),
                          icon: const Icon(Icons.add_location_alt_rounded, size: 17),
                          label: const Text('Criar zona de risco'),
                        ),
                      ),
                    )
                  else
                    for (final zone in _filtered) ...[
                      _ZoneCard(
                        zone: zone,
                        busy: _busyId == zone.id,
                        onEdit: () => _edit(zone: zone),
                        onConfirm: () => _confirm(zone),
                        onToggle: () => _toggleActive(zone),
                        onDelete: () => _delete(zone),
                      ),
                      const SizedBox(height: 10),
                    ],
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
      labelStyle: TextStyle(
        fontSize: 12,
        fontWeight: FontWeight.w700,
        color: selected ? Colors.white : AppColors.ocean800,
      ),
      selectedColor: AppColors.ocean950,
      backgroundColor: Colors.white,
      side: BorderSide(
        color: selected ? AppColors.ocean950 : AppColors.ocean200,
      ),
      showCheckmark: false,
    );
  }
}

class _ZoneCard extends StatelessWidget {
  const _ZoneCard({
    required this.zone,
    required this.busy,
    required this.onEdit,
    required this.onConfirm,
    required this.onToggle,
    required this.onDelete,
  });

  final ManagedRiskZone zone;
  final bool busy;
  final VoidCallback onEdit;
  final VoidCallback onConfirm;
  final VoidCallback onToggle;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final expired = zone.isExpired;
    return Panel(
      borderColor: zone.riskType.color.withValues(alpha: 0.35),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Container(
                width: 38,
                height: 38,
                decoration: BoxDecoration(
                  color: zone.riskType.color.withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Icon(
                  Icons.warning_amber_rounded,
                  size: 19,
                  color: zone.riskType.color,
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      zone.name,
                      style: const TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w800,
                        color: AppColors.ocean950,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      [zone.riskType.label, if (zone.beachName != null) zone.beachName!]
                          .join(' · '),
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: AppColors.ocean700,
                      ),
                    ),
                  ],
                ),
              ),
              StatusChip(
                label: !zone.active
                    ? 'Inativa'
                    : expired
                        ? 'Vencida'
                        : 'Ativa',
                color: !zone.active
                    ? const Color(0xFF64748B)
                    : expired
                        ? const Color(0xFFB45309)
                        : const Color(0xFF047857),
              ),
            ],
          ),
          if (zone.description != null && zone.description!.isNotEmpty) ...[
            const SizedBox(height: 8),
            Text(
              zone.description!,
              style: const TextStyle(
                fontSize: 12.5,
                height: 1.4,
                color: AppColors.ocean800,
              ),
            ),
          ],
          const SizedBox(height: 6),
          KeyValue(
            label: 'Persistência',
            value: zone.persistence.label,
            icon: Icons.schedule_rounded,
          ),
          if (zone.validUntil != null)
            KeyValue(
              label: 'Válida até',
              value: formatFullDateTime(zone.validUntil),
              valueColor: expired ? AppColors.coral700 : null,
              icon: Icons.event_rounded,
            ),
          KeyValue(
            label: 'Confirmada',
            value: zone.lastConfirmedAt == null
                ? 'Nunca confirmada em campo'
                : formatFullDateTime(zone.lastConfirmedAt),
            icon: Icons.verified_rounded,
          ),
          const SizedBox(height: 10),
          if (busy)
            const Center(
              child: SizedBox(
                width: 18,
                height: 18,
                child: CircularProgressIndicator(strokeWidth: 2),
              ),
            )
          else
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                OutlinedButton.icon(
                  onPressed: onEdit,
                  icon: const Icon(Icons.edit_rounded, size: 16),
                  label: const Text('Editar'),
                ),
                OutlinedButton.icon(
                  onPressed: onConfirm,
                  icon: const Icon(Icons.verified_rounded, size: 16),
                  label: const Text('Confirmar'),
                ),
                OutlinedButton.icon(
                  onPressed: onToggle,
                  icon: Icon(
                    zone.active
                        ? Icons.visibility_off_rounded
                        : Icons.visibility_rounded,
                    size: 16,
                  ),
                  label: Text(zone.active ? 'Ocultar' : 'Ativar'),
                ),
                OutlinedButton.icon(
                  onPressed: onDelete,
                  style: OutlinedButton.styleFrom(
                    foregroundColor: AppColors.coral700,
                    side: const BorderSide(color: AppColors.coral200),
                  ),
                  icon: const Icon(Icons.delete_outline_rounded, size: 16),
                  label: const Text('Excluir'),
                ),
              ],
            ),
        ],
      ),
    );
  }
}

class _RiskZoneEditor extends StatefulWidget {
  const _RiskZoneEditor({
    required this.api,
    required this.beaches,
    this.zone,
  });

  final OperatorApi api;
  final List<BeachOption> beaches;
  final ManagedRiskZone? zone;

  @override
  State<_RiskZoneEditor> createState() => _RiskZoneEditorState();
}

class _RiskZoneEditorState extends State<_RiskZoneEditor> {
  final _nameCtrl = TextEditingController();
  final _descriptionCtrl = TextEditingController();
  final List<LatLng> _points = [];
  BeachMapData? _beachMap;
  String? _beachId;
  RiskType _riskType = RiskType.ripCurrent;
  RiskPersistence _persistence = RiskPersistence.permanent;
  int _validityDays = 7;
  bool _saving = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    final zone = widget.zone;
    if (zone != null) {
      _nameCtrl.text = zone.name;
      _descriptionCtrl.text = zone.description ?? '';
      _riskType = zone.riskType;
      _persistence = zone.persistence;
      _beachId = zone.beachId;
      if (zone.rings.isNotEmpty) {
        _points.addAll(
          zone.rings.first
              .map((p) => LatLng(p.latitude, p.longitude)),
        );
      }
    } else if (widget.beaches.isNotEmpty) {
      _beachId = widget.beaches.first.id;
    }
    if (_beachId != null) _loadBeachMap();
  }

  @override
  void dispose() {
    _nameCtrl.dispose();
    _descriptionCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadBeachMap() async {
    final beachId = _beachId;
    if (beachId == null) return;
    try {
      final map = await widget.api.beachMap(beachId);
      if (!mounted) return;
      setState(() => _beachMap = map);
    } catch (error) {
      if (!mounted) return;
      setState(() => _error = error.toString());
    }
  }

  Future<void> _save() async {
    if (_beachId == null) {
      setState(() => _error = 'Selecione uma área de banho.');
      return;
    }
    if (_nameCtrl.text.trim().isEmpty) {
      setState(() => _error = 'Informe o nome da zona de risco.');
      return;
    }
    if (_points.length < 3) {
      setState(() => _error =
          'Marque pelo menos 3 pontos no mapa para delimitar a área.');
      return;
    }
    setState(() {
      _saving = true;
      _error = null;
    });
    final ring = [..._points, _points.first]
        .map((p) => [p.longitude, p.latitude])
        .toList();
    final validUntil = _persistence == RiskPersistence.permanent
        ? null
        : DateTime.now().add(Duration(days: _validityDays)).toUtc().toIso8601String();
    try {
      await widget.api.saveRiskZone(
        id: widget.zone?.id,
        beachId: _beachId!,
        name: _nameCtrl.text,
        riskType: _riskType,
        description: _descriptionCtrl.text,
        persistence: _persistence,
        validUntil: validUntil,
        geometry: {
          'type': 'Polygon',
          'coordinates': [ring],
        },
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
    final map = _beachMap;
    final center = map != null && map.rings.isNotEmpty && map.rings.first.isNotEmpty
        ? map.rings.first.first
        : const LatLng(-14.2350, -51.9253);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(20, 0, 12, 8),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  widget.zone == null ? 'Nova zona de risco' : 'Editar zona',
                  style: const TextStyle(
                    fontSize: 20,
                    fontWeight: FontWeight.w800,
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
            padding: const EdgeInsets.fromLTRB(20, 0, 20, 24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (_error != null) ...[
                  InfoBanner(message: _error!, tone: BannerTone.error),
                  const SizedBox(height: 10),
                ],
                if (widget.beaches.isNotEmpty)
                  DropdownButtonFormField<String>(
                    initialValue: _beachId,
                    isExpanded: true,
                    decoration: const InputDecoration(labelText: 'Área de banho *'),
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
                    onChanged: (value) {
                      setState(() {
                        _beachId = value;
                        _beachMap = null;
                      });
                      _loadBeachMap();
                    },
                  ),
                const SizedBox(height: 12),
                TextField(
                  controller: _nameCtrl,
                  maxLength: 120,
                  decoration: const InputDecoration(
                    labelText: 'Nome da zona *',
                    hintText: 'Ex.: Corrente na foz do rio',
                  ),
                ),
                const SizedBox(height: 4),
                DropdownButtonFormField<RiskType>(
                  initialValue: _riskType,
                  isExpanded: true,
                  decoration: const InputDecoration(labelText: 'Tipo de risco *'),
                  items: RiskType.values
                      .map(
                        (type) => DropdownMenuItem(
                          value: type,
                          child: Row(
                            children: [
                              Container(
                                width: 10,
                                height: 10,
                                decoration: BoxDecoration(
                                  color: type.color,
                                  shape: BoxShape.circle,
                                ),
                              ),
                              const SizedBox(width: 8),
                              Flexible(
                                child: Text(type.label,
                                    overflow: TextOverflow.ellipsis),
                              ),
                            ],
                          ),
                        ),
                      )
                      .toList(),
                  onChanged: (value) =>
                      setState(() => _riskType = value ?? _riskType),
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<RiskPersistence>(
                  initialValue: _persistence,
                  isExpanded: true,
                  decoration: const InputDecoration(labelText: 'Persistência *'),
                  items: RiskPersistence.values
                      .map(
                        (persistence) => DropdownMenuItem(
                          value: persistence,
                          child: Text(persistence.label,
                              overflow: TextOverflow.ellipsis),
                        ),
                      )
                      .toList(),
                  onChanged: (value) => setState(
                      () => _persistence = value ?? _persistence),
                ),
                if (_persistence != RiskPersistence.permanent) ...[
                  const SizedBox(height: 12),
                  FieldGroup(
                    label: 'Validade',
                    child: Wrap(
                      spacing: 8,
                      children: [3, 7, 15, 30]
                          .map(
                            (days) => ChoiceChip(
                              label: Text('$days dias'),
                              selected: _validityDays == days,
                              onSelected: (_) =>
                                  setState(() => _validityDays = days),
                            ),
                          )
                          .toList(),
                    ),
                  ),
                ],
                const SizedBox(height: 12),
                TextField(
                  controller: _descriptionCtrl,
                  minLines: 2,
                  maxLines: 4,
                  maxLength: 2000,
                  decoration: const InputDecoration(
                    labelText: 'Orientação de segurança',
                    hintText: 'Ex.: não entrar neste trecho; correnteza de retorno.',
                  ),
                ),
                const SizedBox(height: 8),
                SectionTitle(
                  'Polígono da zona',
                  trailing: '${_points.length} ponto(s)',
                ),
                const Text(
                  'Toque no mapa para marcar os vértices. Use a praia como referência.',
                  style: TextStyle(fontSize: 11.5, color: AppColors.ocean600),
                ),
                const SizedBox(height: 8),
                ClipRRect(
                  borderRadius: BorderRadius.circular(18),
                  child: SizedBox(
                    height: 320,
                    child: FlutterMap(
                      options: MapOptions(
                        initialCenter: center,
                        initialZoom: 15,
                        onTap: (_, point) =>
                            setState(() => _points.add(point)),
                      ),
                      children: [
                        TileLayer(
                          urlTemplate:
                              'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
                          userAgentPackageName: 'org.maraberto.app',
                        ),
                        if (map != null)
                          PolygonLayer(
                            polygons: [
                              for (final ring in map.rings)
                                Polygon(
                                  points: ring,
                                  color: AppColors.ocean500.withValues(alpha: 0.10),
                                  borderColor: AppColors.ocean600,
                                  borderStrokeWidth: 1.2,
                                ),
                            ],
                          ),
                        if (_points.isNotEmpty)
                          PolygonLayer(
                            polygons: [
                              Polygon(
                                points: _points,
                                color: _riskType.color.withValues(alpha: 0.28),
                                borderColor: _riskType.color,
                                borderStrokeWidth: 2,
                              ),
                            ],
                          ),
                        if (_points.isNotEmpty)
                          MarkerLayer(
                            markers: [
                              for (final point in _points)
                                Marker(
                                  point: point,
                                  width: 14,
                                  height: 14,
                                  child: Container(
                                    decoration: BoxDecoration(
                                      color: _riskType.color,
                                      shape: BoxShape.circle,
                                      border: Border.all(
                                          color: Colors.white, width: 2),
                                    ),
                                  ),
                                ),
                            ],
                          ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 8),
                Row(
                  children: [
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: _points.isEmpty
                            ? null
                            : () => setState(() => _points.removeLast()),
                        icon: const Icon(Icons.undo_rounded, size: 16),
                        label: const Text('Desfazer ponto'),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: _points.isEmpty
                            ? null
                            : () => setState(() => _points.clear()),
                        icon: const Icon(Icons.clear_rounded, size: 16),
                        label: const Text('Limpar'),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 16),
                SizedBox(
                  height: 50,
                  child: FilledButton.icon(
                    onPressed: _saving ? null : _save,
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
                    label: const Text('Salvar zona'),
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}
