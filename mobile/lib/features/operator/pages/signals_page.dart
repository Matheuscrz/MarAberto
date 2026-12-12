import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/native_media_picker.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Lançamento e acompanhamento de bandeiras (espelha `/operador/sinalizacao`).
class SignalsPage extends StatefulWidget {
  const SignalsPage({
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
  State<SignalsPage> createState() => _SignalsPageState();
}

enum _SignalMode { beach, location }

class _SignalsPageState extends State<SignalsPage> {
  List<BeachSummary> _beaches = const [];
  BeachMapData? _beachMap;
  List<BeachFlagSignal> _history = const [];
  DevicePosition? _position;

  _SignalMode _mode = _SignalMode.beach;
  String? _beachId;
  String? _sectorId;
  FlagColor _flag = FlagColor.green;
  final _notesCtrl = TextEditingController();
  final List<Uint8List> _photos = [];
  double _validityHours = 12;

  bool _loading = true;
  bool _busy = false;
  bool _readingPosition = false;
  String? _error;
  String? _feedback;

  @override
  void initState() {
    super.initState();
    _bootstrap();
  }

  @override
  void dispose() {
    _notesCtrl.dispose();
    super.dispose();
  }

  Future<void> _bootstrap() async {
    setState(() => _loading = true);
    final result = await widget.locationService.readCurrentPosition(
      requestIfDenied: true,
    );
    _position = result.position;
    try {
      if (result.position != null) {
        _beaches = await widget.api.nearbyBeaches(
          latitude: result.position!.latitude,
          longitude: result.position!.longitude,
        );
      }
      if (_beaches.isNotEmpty) {
        _beachId = _beaches.first.id;
        await _loadBeachData();
      }
      if (!mounted) return;
      setState(() => _loading = false);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _loadBeachData() async {
    final beachId = _beachId;
    if (beachId == null) return;
    try {
      final results = await Future.wait([
        widget.api.beachMap(beachId),
        widget.api.beachFlags(beachId),
      ]);
      if (!mounted) return;
      setState(() {
        _beachMap = results[0] as BeachMapData;
        _history = results[1] as List<BeachFlagSignal>;
        _sectorId = null;
        _error = null;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() => _error = error.toString());
    }
  }

  Future<void> _readPosition() async {
    setState(() => _readingPosition = true);
    final result = await widget.locationService.readCurrentPosition(
      requestIfDenied: true,
    );
    if (!mounted) return;
    setState(() {
      _position = result.position;
      _readingPosition = false;
      if (result.position == null) {
        _error = switch (result.status) {
          LocationAccessStatus.serviceDisabled =>
            'Ative o GPS do aparelho para usar a sua localização.',
          LocationAccessStatus.deniedForever => 'A localização está bloqueada. Libere o acesso nas configurações do aplicativo.',
          LocationAccessStatus.denied =>
            'Sem permissão de localização. Use o modo praia e setor.',
          LocationAccessStatus.granted => _error,
        };
      } else {
        _error = null;
      }
    });
  }

  Future<void> _launch() async {
    if (_mode == _SignalMode.beach && _beachId == null) {
      setState(() => _error = 'Escolha a área de banho da sinalização.');
      return;
    }
    if (_validityHours < 0.5 || _validityHours > 24) {
      setState(() => _error = 'A validade precisa estar entre 0,5 e 24 horas.');
      return;
    }
    if (_mode == _SignalMode.location && _position == null) {
      setState(
        () => _error = 'Leia a localização atual antes de lançar a bandeira.',
      );
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
      _feedback = null;
    });
    try {
      final mediaIds = <String>[];
      for (final bytes in _photos) {
        final mediaId = await widget.api.uploadMedia(bytes);
        mediaIds.add(mediaId);
      }
      final result = await widget.api.launchFlag(
        beachId: _mode == _SignalMode.beach ? _beachId : null,
        sectorId: _mode == _SignalMode.beach ? _sectorId : null,
        flag: _flag,
        notes: _notesCtrl.text,
        validityHours: _validityHours,
        latitude: _mode == _SignalMode.location ? _position?.latitude : null,
        longitude: _mode == _SignalMode.location ? _position?.longitude : null,
        accuracyMeters: _mode == _SignalMode.location
            ? _position?.accuracyMeters
            : null,
        mediaIds: mediaIds,
      );
      if (!mounted) return;
      if (result.outcome == 'UNMAPPED') {
        setState(() {
          _busy = false;
          _photos.clear();
          _feedback = result.unmappedMessage;
        });
      } else {
        _notesCtrl.clear();
        setState(() {
          _busy = false;
          _photos.clear();
          _feedback =
              'Sinalização publicada. O mapa público já mostra a bandeira.';
        });
        if (_mode == _SignalMode.beach) await _loadBeachData();
      }
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = _signalErrorMessage(error);
      });
    }
  }

  Future<void> _closeFlag(BeachFlagSignal signal) async {
    final confirmed = await confirmAction(
      context,
      title: 'Encerrar sinalização',
      message:
          'A bandeira ${signal.flag.shortLabel.toLowerCase()} sai do mapa público. O histórico é preservado.',
      confirmLabel: 'Encerrar',
      destructive: true,
    );
    if (!confirmed) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await widget.api.closeFlag(signal.id);
      if (!mounted) return;
      setState(() {
        _busy = false;
        _feedback = 'Sinalização encerrada.';
      });
      await _loadBeachData();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = _signalErrorMessage(error);
      });
    }
  }

  static String _signalErrorMessage(Object error) {
    final text = error.toString();
    if (text.contains('403')) {
      return 'Você não pode sinalizar fora do escopo territorial ou do seu plantão.';
    }
    if (text.contains('404')) {
      return 'Sinalização não encontrada ou já encerrada.';
    }
    return text;
  }

  @override
  Widget build(BuildContext context) {
    return OperatorPageScaffold(
      title: 'Sinalização',
      subtitle: 'Lance a bandeira da praia ou do seu ponto atual. Lançar de novo no mesmo escopo encerra a anterior.',
      initials: widget.initials,
      onOpenProfile: widget.onOpenProfile,
      onOpenPublicMap: widget.onOpenPublicMap,
      onRefresh: _loadBeachData,
      child: _loading
          ? const LoadingBlock(message: 'Carregando praias próximas…')
          : RefreshIndicator(
              onRefresh: _bootstrap,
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
                  if (_feedback != null) ...[
                    InfoBanner(
                      message: _feedback!,
                      tone: BannerTone.success,
                      onClose: () => setState(() => _feedback = null),
                    ),
                    const SizedBox(height: 10),
                  ],
                  if (_beaches.isEmpty)
                    Panel(
                      child: EmptyState(
                        icon: Icons.wifi_off_rounded,
                        title: 'Nenhuma área de banho próxima',
                        message: 'Não encontrei praias mapeadas em 30 km. Você ainda pode lançar pela sua localização atual.',
                        action: OutlinedButton(
                          onPressed: () =>
                              setState(() => _mode = _SignalMode.location),
                          child: const Text('Usar minha localização'),
                        ),
                      ),
                    )
                  else
                    _buildForm(),
                  const SizedBox(height: 14),
                  SectionTitle(
                    'Último lançamento de cada escopo',
                    trailing: '${_history.length}',
                  ),
                  if (_beachId == null)
                    const Text(
                      'Escolha uma praia para ver o histórico.',
                      style: TextStyle(
                        fontSize: 12.5,
                        color: AppColors.ocean600,
                      ),
                    )
                  else if (_history.isEmpty)
                    const Text(
                      'Nenhuma sinalização registrada nesta praia.',
                      style: TextStyle(
                        fontSize: 12.5,
                        color: AppColors.ocean600,
                      ),
                    )
                  else
                    for (final signal in _history) ...[
                      _SignalCard(
                        signal: signal,
                        busy: _busy,
                        onClose: () => _closeFlag(signal),
                      ),
                      const SizedBox(height: 10),
                    ],
                ],
              ),
            ),
    );
  }

  Widget _buildForm() {
    final sectors = _beachMap?.sectors ?? const <BeachMapSectorData>[];
    return Panel(
      title: 'Lançar sinalização',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(
                child: _ModeChip(
                  label: 'Praia e setor',
                  icon: Icons.beach_access_rounded,
                  selected: _mode == _SignalMode.beach,
                  onTap: () => setState(() => _mode = _SignalMode.beach),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: _ModeChip(
                  label: 'Minha localização',
                  icon: Icons.my_location_rounded,
                  selected: _mode == _SignalMode.location,
                  onTap: () {
                    setState(() => _mode = _SignalMode.location);
                    if (_position == null) _readPosition();
                  },
                ),
              ),
            ],
          ),
          const SizedBox(height: 14),
          if (_mode == _SignalMode.beach) ...[
            FieldGroup(
              label: 'Área de banho',
              child: DropdownButtonFormField<String>(
                initialValue: _beachId,
                isExpanded: true,
                items: _beaches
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
                  setState(() => _beachId = value);
                  _loadBeachData();
                },
              ),
            ),
            const SizedBox(height: 12),
            FieldGroup(
              label: 'Onde vale',
              child: DropdownButtonFormField<String>(
                initialValue: _sectorId,
                isExpanded: true,
                items: [
                  const DropdownMenuItem(
                    value: null,
                    child: Text('Praia inteira'),
                  ),
                  ...sectors.map(
                    (sector) => DropdownMenuItem(
                      value: sector.id,
                      child: Text(
                        sector.label,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                  ),
                ],
                onChanged: (value) => setState(() => _sectorId = value),
              ),
            ),
          ] else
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
                          ? 'Leia a localização atual do aparelho'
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
          const SizedBox(height: 14),
          const SectionTitle('Bandeira'),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: FlagColor.values
                .map(
                  (color) => _FlagChip(
                    flag: color,
                    selected: _flag == color,
                    onTap: () => setState(() => _flag = color),
                  ),
                )
                .toList(),
          ),
          const SizedBox(height: 14),
          FieldGroup(
            label: 'Observação (opcional)',
            child: TextField(
              controller: _notesCtrl,
              maxLength: 400,
              minLines: 2,
              maxLines: 4,
              decoration: const InputDecoration(
                hintText: 'Ex.: correnteza forte na saída do canal',
              ),
            ),
          ),
          const SizedBox(height: 4),
          FieldGroup(
            label: 'Validade',
            child: Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [6.0, 12.0, 24.0]
                  .map(
                    (hours) => ChoiceChip(
                      label: Text(
                        hours == 24
                            ? '24 horas'
                            : '${hours.toStringAsFixed(0)} horas',
                      ),
                      selected: _validityHours == hours,
                      onSelected: (_) => setState(() => _validityHours = hours),
                    ),
                  )
                  .toList(),
            ),
          ),
          const SizedBox(height: 12),
          FieldGroup(
            label: 'Fotos (opcional, até 3)',
            child: PhotoAttachmentField(
              photos: _photos,
              disabled: _busy,
              onAddPhoto: (bytes) => setState(() => _photos.add(bytes)),
              onRemoveAt: (index) => setState(() => _photos.removeAt(index)),
            ),
          ),
          const SizedBox(height: 14),
          SizedBox(
            height: 48,
            child: FilledButton.icon(
              onPressed: _busy ? null : _launch,
              icon: _busy
                  ? const SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(
                        strokeWidth: 2,
                        color: Colors.white,
                      ),
                    )
                  : const Icon(Icons.flag_rounded, size: 18),
              label: const Text('Lançar bandeira'),
            ),
          ),
        ],
      ),
    );
  }
}

class _ModeChip extends StatelessWidget {
  const _ModeChip({
    required this.label,
    required this.icon,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final IconData icon;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: selected ? AppColors.ocean50 : Colors.white,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(10),
        side: BorderSide(
          color: selected ? AppColors.ocean300 : AppColors.ocean100,
        ),
      ),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(10),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 11),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Icon(icon, size: 16, color: AppColors.ocean700),
                const SizedBox(width: 6),
                Flexible(
                  child: Text(
                    label,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w600,
                      color: AppColors.ocean950,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _FlagChip extends StatelessWidget {
  const _FlagChip({
    required this.flag,
    required this.selected,
    required this.onTap,
  });

  final FlagColor flag;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: selected ? flag.color : Colors.white,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(8),
        side: BorderSide(
          color: selected ? flag.color : flag.color.withValues(alpha: 0.45),
          width: selected ? 1.5 : 1,
        ),
      ),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(8),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 12),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(
                  width: 12,
                  height: 12,
                  decoration: BoxDecoration(
                    color: flag.color,
                    shape: BoxShape.circle,
                    border: Border.all(color: Colors.white, width: 1.5),
                  ),
                ),
                const SizedBox(width: 7),
                Text(
                  flag.shortLabel,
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
      ),
    );
  }
}

class _SignalCard extends StatelessWidget {
  const _SignalCard({
    required this.signal,
    required this.busy,
    required this.onClose,
  });

  final BeachFlagSignal signal;
  final bool busy;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final state = signal.closedAt != null
        ? ('Encerrada', const Color(0xFF64748B))
        : signal.isExpired
        ? ('Desatualizada', const Color(0xFFB45309))
        : ('Vigente', const Color(0xFF047857));
    return Panel(
      borderColor: signal.flag.color.withValues(alpha: 0.35),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Container(
                width: 34,
                height: 34,
                decoration: BoxDecoration(
                  color: signal.flag.color,
                  borderRadius: BorderRadius.circular(11),
                ),
                child: const Icon(
                  Icons.flag_rounded,
                  color: Colors.white,
                  size: 18,
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      signal.flag.label,
                      style: const TextStyle(
                        fontSize: 13.5,
                        fontWeight: FontWeight.w600,
                        color: AppColors.ocean950,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      [
                        signal.sectorLabel ?? 'Praia inteira',
                        formatDateTime(signal.postedAt),
                      ].join(' · '),
                      style: const TextStyle(
                        fontSize: 12,
                        color: AppColors.ocean700,
                      ),
                    ),
                  ],
                ),
              ),
              StatusChip(label: state.$1, color: state.$2),
            ],
          ),
          if (signal.notes != null && signal.notes!.isNotEmpty) ...[
            const SizedBox(height: 8),
            Text(
              signal.notes!,
              style: const TextStyle(
                fontSize: 12.5,
                height: 1.4,
                color: AppColors.ocean800,
              ),
            ),
          ],
          if (signal.isCurrent) ...[
            const SizedBox(height: 8),
            Align(
              alignment: Alignment.centerRight,
              child: OutlinedButton.icon(
                onPressed: busy ? null : onClose,
                style: OutlinedButton.styleFrom(
                  foregroundColor: AppColors.coral700,
                  side: const BorderSide(color: AppColors.coral200),
                  visualDensity: VisualDensity.compact,
                ),
                icon: const Icon(Icons.close_rounded, size: 16),
                label: const Text('Encerrar'),
              ),
            ),
          ],
        ],
      ),
    );
  }
}
