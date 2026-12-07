import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/location/shift_lease_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Painel de plantão (equivalente ao `ShiftPanel` do painel web).
///
/// Abre, renova e encerra o turno. O sinal de vida roda a cada 60 s enquanto o
/// app está visível; sem GPS autorizado envia o batimento vazio, e o servidor
/// encerra o turno sozinho se o aparelho parar de responder (lease `PT15M`).
class ShiftPanel extends StatefulWidget {
  const ShiftPanel({
    super.key,
    required this.api,
    required this.locationService,
    this.onShiftChanged,
    this.onOpenStations,
  });

  final OperatorApi api;
  final LocationService locationService;
  final ValueChanged<ShiftSnapshot?>? onShiftChanged;
  final VoidCallback? onOpenStations;

  @override
  State<ShiftPanel> createState() => _ShiftPanelState();
}

enum _ShiftDestination { free, post, mobileBase }

class _ShiftPanelState extends State<ShiftPanel> with WidgetsBindingObserver {
  ShiftSnapshot? _shift;
  List<ShiftTarget> _targets = const [];
  bool _loading = true;
  bool _busy = false;
  bool _formOpen = false;
  bool _confirmClose = false;
  String? _error;
  String? _feedback;

  _ShiftDestination _destination = _ShiftDestination.free;
  String? _selectedTargetId;
  DevicePosition? _position;
  bool _readingPosition = false;

  Timer? _signalTimer;

  bool get _hasShift => _shift != null;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _load();
  }

  @override
  void dispose() {
    _signalTimer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _load(quiet: true);
      _restartSignal();
    } else {
      _signalTimer?.cancel();
    }
  }

  Future<void> _load({bool quiet = false}) async {
    if (!quiet) setState(() => _loading = true);
    try {
      final results = await Future.wait([
        widget.api.currentShift(),
        widget.api.shiftTargets(),
      ]);
      if (!mounted) return;
      setState(() {
        _shift = results[0] as ShiftSnapshot?;
        _targets = results[1] as List<ShiftTarget>;
        _loading = false;
        _error = null;
      });
      widget.onShiftChanged?.call(_shift);
      _restartSignal();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = error.toString();
      });
    }
  }

  void _restartSignal() {
    _signalTimer?.cancel();
    if (_shift == null) {
      unawaited(ShiftLeaseService.stop());
      return;
    }
    unawaited(ShiftLeaseService.start(
      baseUrl: widget.api.client.baseUrl,
      accessToken: widget.api.client.accessToken,
    ));
    _signalTimer = Timer.periodic(
      const Duration(seconds: 60),
      (_) => _sendSignal(),
    );
  }

  Future<void> _sendSignal() async {
    if (!mounted || _shift == null) return;
    try {
      final result = await widget.locationService.readCurrentPosition(
        requestIfDenied: false,
      );
      if (result.position != null) {
        final position = result.position!;
        if (mounted) setState(() => _position = position);
        final updated = await widget.api.moveShift(
          latitude: position.latitude,
          longitude: position.longitude,
          accuracyMeters: position.accuracyMeters,
        );
        if (!mounted) return;
        setState(() => _shift = updated);
      } else {
        await widget.api.heartbeatShift();
      }
    } on ApiException catch (error) {
      if (!mounted) return;
      if (error.statusCode == 404) {
        _shiftExpired();
      }
    } catch (_) {
      // Falha momentânea de rede: o próximo sinal reconcilia.
    }
  }

  void _shiftExpired() {
    _signalTimer?.cancel();
    unawaited(ShiftLeaseService.stop());
    setState(() {
      _shift = null;
      _feedback =
          'O plantão foi encerrado por inatividade porque o aparelho ficou sem contato com o servidor. Abra um novo plantão.';
    });
    widget.onShiftChanged?.call(null);
  }

  Future<void> _readPosition() async {
    setState(() => _readingPosition = true);
    try {
      final result =
          await widget.locationService.readCurrentPosition(requestIfDenied: true);
      if (!mounted) return;
      setState(() {
        _position = result.position;
        _readingPosition = false;
        if (result.position == null) {
          _error = switch (result.status) {
            LocationAccessStatus.serviceDisabled =>
              'Ative o GPS do aparelho para registrar o plantão.',
            LocationAccessStatus.deniedForever =>
              'A localização está bloqueada. Libere o acesso nas configurações do aplicativo.',
            LocationAccessStatus.denied =>
              'Sem permissão de localização: o plantão sem estrutura exige a posição do aparelho.',
            LocationAccessStatus.granted => _error,
          };
        } else {
          _error = null;
        }
      });
    } catch (error) {
      if (mounted) {
        setState(() {
          _readingPosition = false;
          _error = error.toString();
        });
      }
    }
  }

  Future<void> _openShift() async {
    final destinationId =
        _destination == _ShiftDestination.free ? null : _selectedTargetId;
    if (_destination != _ShiftDestination.free && destinationId == null) {
      setState(() => _error = 'Escolha o posto ou a base móvel do plantão.');
      return;
    }
    if (_destination == _ShiftDestination.free && _position == null) {
      setState(() => _error =
          'O plantão sem estrutura precisa da sua posição. Leia a localização atual.');
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final shift = await widget.api.openShift(
        postId: _destination == _ShiftDestination.post ? destinationId : null,
        mobileBaseId:
            _destination == _ShiftDestination.mobileBase ? destinationId : null,
        latitude: _position?.latitude,
        longitude: _position?.longitude,
        accuracyMeters: _position?.accuracyMeters,
      );
      if (!mounted) return;
      setState(() {
        _shift = shift;
        _busy = false;
        _formOpen = false;
        _selectedTargetId = null;
        _feedback = 'Plantão aberto. Você já pode receber chamados do SOS.';
      });
      widget.onShiftChanged?.call(shift);
      _restartSignal();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = _shiftErrorMessage(error);
      });
    }
  }

  Future<void> _updatePosition() async {
    await _readPosition();
    final position = _position;
    if (position == null || _shift == null) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final shift = await widget.api.moveShift(
        latitude: position.latitude,
        longitude: position.longitude,
        accuracyMeters: position.accuracyMeters,
      );
      if (!mounted) return;
      setState(() {
        _shift = shift;
        _busy = false;
        _feedback = 'Posição do plantão atualizada.';
      });
      widget.onShiftChanged?.call(shift);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = _shiftErrorMessage(error);
      });
    }
  }

  Future<void> _closeShift() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await widget.api.closeShift();
      if (!mounted) return;
      _signalTimer?.cancel();
      unawaited(ShiftLeaseService.stop());
      setState(() {
        _shift = null;
        _busy = false;
        _confirmClose = false;
        _feedback = 'Plantão encerrado. Você não receberá novos chamados.';
      });
      widget.onShiftChanged?.call(null);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = _shiftErrorMessage(error);
      });
    }
  }

  static String _shiftErrorMessage(Object error) {
    final text = error.toString();
    if (text.contains('409') || text.contains('shift-already-open')) {
      return 'Você já tem um plantão aberto. Encerre o atual antes de abrir outro.';
    }
    if (text.contains('403')) {
      return 'Você não tem permissão para esta estrutura. Escolha outro posto ou base.';
    }
    return text;
  }

  ShiftTarget? get _currentTarget {
    final shift = _shift;
    if (shift == null) return null;
    for (final target in _targets) {
      if (target.id == shift.postId || target.id == shift.mobileBaseId) {
        return target;
      }
    }
    return null;
  }

  List<ShiftTarget> get _filteredTargets => _targets
      .where((t) => _destination == _ShiftDestination.post
          ? t.kind == ShiftTargetKind.post
          : t.kind == ShiftTargetKind.mobileBase)
      .toList();

  @override
  Widget build(BuildContext context) {
    if (_loading) {
      return const Panel(
        child: SizedBox(height: 70, child: LoadingBlock(message: 'Carregando plantão…')),
      );
    }

    if (_hasShift) {
      return Container(
        padding: const EdgeInsets.all(20),
        decoration: BoxDecoration(
          gradient: AppColors.oceanHeroGradient,
          borderRadius: BorderRadius.circular(24),
          boxShadow: AppColors.elevatedShadow,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 10,
                    vertical: 5,
                  ),
                  decoration: BoxDecoration(
                    color: AppColors.emerald500.withValues(alpha: 0.2),
                    borderRadius: BorderRadius.circular(999),
                    border: Border.all(
                      color: AppColors.emerald500.withValues(alpha: 0.55),
                    ),
                  ),
                  child: const Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        Icons.circle,
                        size: 8,
                        color: Color(0xFF34D399),
                      ),
                      SizedBox(width: 6),
                      Text(
                        'EM SERVIÇO',
                        style: TextStyle(
                          fontSize: 10.5,
                          fontWeight: FontWeight.w800,
                          letterSpacing: 0.7,
                          color: Color(0xFFA7F3D0),
                        ),
                      ),
                    ],
                  ),
                ),
                const Spacer(),
                Text(
                  formatDuration(_shift!.duration),
                  style: const TextStyle(
                    fontSize: 20,
                    fontWeight: FontWeight.w800,
                    color: Colors.white,
                    letterSpacing: -0.4,
                  ),
                ),
              ],
            ),
            if (_error != null) ...[
              const SizedBox(height: 12),
              InfoBanner(message: _error!, tone: BannerTone.error),
            ],
            if (_feedback != null) ...[
              const SizedBox(height: 12),
              InfoBanner(
                message: _feedback!,
                tone: BannerTone.success,
                onClose: () => setState(() => _feedback = null),
              ),
            ],
            const SizedBox(height: 14),
            _buildOpenShift(),
          ],
        ),
      );
    }

    return Panel(
      title: 'Meu plantão',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (_error != null) ...[
            InfoBanner(message: _error!, tone: BannerTone.error),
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
          _buildClosedShift(),
        ],
      ),
    );
  }

  Widget _buildClosedShift() {
    if (!_formOpen) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          InfoBanner(
            message:
                'Fora de plantão você não recebe chamados do SOS. Abra o turno ao chegar ao posto.',
            tone: BannerTone.warning,
          ),
          const SizedBox(height: 12),
          SizedBox(
            height: 48,
            child: FilledButton.icon(
              onPressed: () {
                setState(() {
                  _formOpen = true;
                  _error = null;
                });
                if (_position == null) _readPosition();
              },
              icon: const Icon(Icons.login_rounded, size: 18),
              label: const Text('Entrar de plantão'),
            ),
          ),
        ],
      );
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const SectionTitle('Onde você está trabalhando?'),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            _DestinationChip(
              label: 'Sem estrutura',
              icon: Icons.my_location_rounded,
              selected: _destination == _ShiftDestination.free,
              onTap: () => setState(() {
                _destination = _ShiftDestination.free;
                _selectedTargetId = null;
              }),
            ),
            _DestinationChip(
              label: 'Posto fixo',
              icon: Icons.support_rounded,
              selected: _destination == _ShiftDestination.post,
              onTap: () => setState(() {
                _destination = _ShiftDestination.post;
                _selectedTargetId = null;
              }),
            ),
            _DestinationChip(
              label: 'Base móvel',
              icon: Icons.local_shipping_rounded,
              selected: _destination == _ShiftDestination.mobileBase,
              onTap: () => setState(() {
                _destination = _ShiftDestination.mobileBase;
                _selectedTargetId = null;
              }),
            ),
          ],
        ),
        const SizedBox(height: 14),
        if (_destination == _ShiftDestination.free)
          InfoBanner(
            message:
                'Plantão livre: a sua posição é a referência usada pelo SOS para escolher quem atende.',
            tone: BannerTone.info,
          )
        else if (_filteredTargets.isEmpty)
          Panel(
            color: AppColors.sand50,
            borderColor: AppColors.sand200,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  _destination == _ShiftDestination.post
                      ? 'Nenhum posto ativo disponível.'
                      : 'Nenhuma base móvel ativa disponível.',
                  style: const TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w700,
                    color: AppColors.ocean900,
                  ),
                ),
                if (widget.onOpenStations != null)
                  TextButton(
                    onPressed: widget.onOpenStations,
                    child: const Text('Cadastrar/ativar em Postos e bases'),
                  ),
              ],
            ),
          )
        else
          Column(
            children: _filteredTargets
                .map((target) => _TargetTile(
                      target: target,
                      selected: _selectedTargetId == target.id,
                      origin: _position,
                      onTap: () =>
                          setState(() => _selectedTargetId = target.id),
                    ))
                .toList(),
          ),
        const SizedBox(height: 12),
        _buildPositionRow(),
        const SizedBox(height: 14),
        Row(
          children: [
            Expanded(
              child: SizedBox(
                height: 48,
                child: FilledButton.icon(
                  onPressed: _busy ? null : _openShift,
                  icon: _busy
                      ? const SizedBox(
                          width: 16,
                          height: 16,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : const Icon(Icons.play_arrow_rounded, size: 20),
                  label: const Text('Abrir plantão'),
                ),
              ),
            ),
            const SizedBox(width: 8),
            SizedBox(
              height: 48,
              child: OutlinedButton(
                onPressed: _busy ? null : () => setState(() => _formOpen = false),
                child: const Text('Cancelar'),
              ),
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildOpenShift() {
    final target = _currentTarget;
    final shift = _shift!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Container(
              width: 44,
              height: 44,
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.14),
                borderRadius: BorderRadius.circular(14),
                border: Border.all(color: Colors.white.withValues(alpha: 0.18)),
              ),
              child: Icon(
                target?.kind == ShiftTargetKind.mobileBase
                    ? Icons.local_shipping_rounded
                    : target == null
                        ? Icons.my_location_rounded
                        : Icons.support_rounded,
                color: Colors.white,
                size: 22,
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    target?.name ?? 'Plantão sem estrutura',
                    style: const TextStyle(
                      fontSize: 16.5,
                      fontWeight: FontWeight.w800,
                      color: Colors.white,
                      letterSpacing: -0.3,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    target?.beachName ?? 'Você aparece pela posição do aparelho',
                    style: TextStyle(
                      fontSize: 12.5,
                      color: Colors.white.withValues(alpha: 0.8),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
        const SizedBox(height: 12),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            _HeroMetaPill(
              icon: Icons.schedule_rounded,
              label: 'Início ${formatDateTime(shift.startedAt)}',
            ),
            _HeroMetaPill(
              icon: Icons.place_rounded,
              label: shift.lastPositionAt == null
                  ? 'Sem GPS reportado'
                  : '${formatAgo(shift.lastPositionAt)} · ${formatAccuracy(shift.lastPositionAccuracyMeters)}',
            ),
            if (_position != null)
              _HeroMetaPill(
                icon: Icons.gps_fixed_rounded,
                label:
                    '${formatCoordinate(_position!.latitude)}, ${formatCoordinate(_position!.longitude)}',
              ),
          ],
        ),
        const SizedBox(height: 16),
        Row(
          children: [
            Expanded(
              child: FilledButton.icon(
                onPressed: _busy ? null : _updatePosition,
                style: FilledButton.styleFrom(
                  backgroundColor: Colors.white.withValues(alpha: 0.16),
                  foregroundColor: Colors.white,
                  padding: const EdgeInsets.symmetric(vertical: 12),
                ),
                icon: _readingPosition
                    ? const SizedBox(
                        width: 15,
                        height: 15,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: Colors.white,
                        ),
                      )
                    : const Icon(Icons.my_location_rounded, size: 17),
                label: const Text('Atualizar GPS'),
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: _confirmClose
                  ? FilledButton(
                      onPressed: _busy ? null : _closeShift,
                      style: FilledButton.styleFrom(
                        backgroundColor: AppColors.coral600,
                        padding: const EdgeInsets.symmetric(vertical: 12),
                      ),
                      child: const Text('Confirmar'),
                    )
                  : OutlinedButton.icon(
                      onPressed: _busy
                          ? null
                          : () => setState(() => _confirmClose = true),
                      style: OutlinedButton.styleFrom(
                        foregroundColor: const Color(0xFFFECACA),
                        side: BorderSide(
                          color: const Color(0xFFFCA5A5).withValues(alpha: 0.5),
                        ),
                        padding: const EdgeInsets.symmetric(vertical: 12),
                      ),
                      icon: const Icon(Icons.logout_rounded, size: 17),
                      label: const Text('Encerrar'),
                    ),
            ),
          ],
        ),
        const SizedBox(height: 10),
        SizedBox(
          width: double.infinity,
          child: OutlinedButton.icon(
            onPressed: _busy ? null : _openOccupancyObservationSheet,
            style: OutlinedButton.styleFrom(
              foregroundColor: Colors.white,
              side: BorderSide(color: Colors.white.withValues(alpha: 0.35)),
              padding: const EdgeInsets.symmetric(vertical: 10),
            ),
            icon: const Icon(Icons.groups_rounded, size: 17),
            label: const Text('Informar lotação observada'),
          ),
        ),
        if (_confirmClose) ...[
          const SizedBox(height: 8),
          InfoBanner(
            message:
                'Encerrar o plantão retira você da fila do SOS. A base móvel continua ativa no mapa.',
            tone: BannerTone.warning,
            actionLabel: 'Voltar',
            onAction: () => setState(() => _confirmClose = false),
          ),
        ],
      ],
    );
  }

  Future<void> _openOccupancyObservationSheet() async {
    List<BeachOption> beaches;
    try {
      beaches = await widget.api.riskZoneBeaches();
    } catch (error) {
      if (!mounted) return;
      setState(() => _error = 'Não foi possível carregar as áreas de banho: $error');
      return;
    }
    if (!mounted) return;
    if (beaches.isEmpty) {
      setState(() => _error = 'Nenhuma área de banho mapeada disponível.');
      return;
    }
    final targetBeachName = _currentTarget?.beachName?.toLowerCase();
    String selectedBeachId = beaches.first.id;
    if (targetBeachName != null) {
      for (final b in beaches) {
        if (b.name.toLowerCase() == targetBeachName) {
          selectedBeachId = b.id;
          break;
        }
      }
    }

    final result = await showModalBottomSheet<String>(
      context: context,
      showDragHandle: true,
      builder: (ctx) {
        String currentBeachId = selectedBeachId;
        return StatefulBuilder(
          builder: (ctx, setModalState) => SafeArea(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const Text(
                    'Lotação observada em campo',
                    style: TextStyle(fontSize: 17, fontWeight: FontWeight.w800),
                  ),
                  const SizedBox(height: 6),
                  const Text(
                    'Registre a faixa observada agora (válida por 60 min).',
                    style: TextStyle(fontSize: 12.5, color: Colors.black54),
                  ),
                  const SizedBox(height: 12),
                  DropdownButtonFormField<String>(
                    initialValue: currentBeachId,
                    isExpanded: true,
                    decoration: const InputDecoration(
                      labelText: 'Área de banho',
                      border: OutlineInputBorder(),
                      isDense: true,
                    ),
                    items: beaches
                        .map((b) => DropdownMenuItem(
                              value: b.id,
                              child: Text(b.name, overflow: TextOverflow.ellipsis),
                            ))
                        .toList(),
                    onChanged: (v) {
                      if (v != null) setModalState(() => currentBeachId = v);
                    },
                  ),
                  const SizedBox(height: 14),
                  Wrap(
                    spacing: 8,
                    runSpacing: 8,
                    children: [
                      for (final entry in const [
                        ('LOW', 'Baixa'),
                        ('MODERATE', 'Moderada'),
                        ('HIGH', 'Alta'),
                        ('EXTREME', 'Muito alta'),
                      ])
                        FilledButton.tonal(
                          onPressed: () =>
                              Navigator.of(ctx).pop('$currentBeachId|${entry.$1}'),
                          child: Text(entry.$2),
                        ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );

    if (result == null || !mounted) return;
    final parts = result.split('|');
    if (parts.length != 2) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await widget.api.recordOccupancyObservation(
        beachId: parts[0],
        level: parts[1],
      );
      if (!mounted) return;
      setState(() {
        _busy = false;
        _feedback = 'Lotação observada registrada com sucesso.';
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = 'Falha ao registrar lotação: $error';
      });
    }
  }

  Widget _buildPositionRow() {
    final position = _position;
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: AppColors.sand50,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: AppColors.sand200),
      ),
      child: Row(
        children: [
          const Icon(Icons.place_rounded, size: 18, color: AppColors.ocean700),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              position == null
                  ? 'Leia a localização atual do aparelho'
                  : '${formatCoordinate(position.latitude)}, ${formatCoordinate(position.longitude)}'
                      ' · ${formatAccuracy(position.accuracyMeters)}',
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
    );
  }
}

class _DestinationChip extends StatelessWidget {
  const _DestinationChip({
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
      color: selected ? AppColors.ocean950 : Colors.white,
      shape: StadiumBorder(
        side: BorderSide(
          color: selected ? AppColors.ocean950 : AppColors.ocean200,
        ),
      ),
      child: InkWell(
        onTap: onTap,
        customBorder: const StadiumBorder(),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 13, vertical: 9),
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
                  fontWeight: FontWeight.w700,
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

class _TargetTile extends StatelessWidget {
  const _TargetTile({
    required this.target,
    required this.selected,
    required this.origin,
    required this.onTap,
  });

  final ShiftTarget target;
  final bool selected;
  final DevicePosition? origin;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final distance = origin == null
        ? null
        : distanceMeters(
            origin!.latitude,
            origin!.longitude,
            target.latitude,
            target.longitude,
          );
    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      decoration: BoxDecoration(
        color: selected ? AppColors.ocean50 : Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(
          color: selected ? AppColors.ocean700 : AppColors.ocean100,
          width: selected ? 1.5 : 1,
        ),
      ),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(14),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
          child: Row(
            children: [
              Icon(
                selected
                    ? Icons.radio_button_checked_rounded
                    : Icons.radio_button_off_rounded,
                size: 18,
                color: selected ? AppColors.ocean800 : AppColors.ocean400,
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      target.name,
                      style: const TextStyle(
                        fontSize: 13.5,
                        fontWeight: FontWeight.w800,
                        color: AppColors.ocean950,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      [
                        if (target.beachName != null) target.beachName!,
                        if (distance != null) formatDistance(distance),
                        if (target.coverageRadiusMeters != null)
                          'raio ${formatDistance(target.coverageRadiusMeters!.toDouble())}',
                      ].join(' · '),
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: AppColors.ocean700,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _HeroMetaPill extends StatelessWidget {
  const _HeroMetaPill({required this.icon, required this.label});

  final IconData icon;
  final String label;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
      decoration: BoxDecoration(
        color: Colors.white.withValues(alpha: 0.12),
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: Colors.white.withValues(alpha: 0.14)),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, size: 14, color: AppColors.ocean200),
          const SizedBox(width: 6),
          Text(
            label,
            style: const TextStyle(
              fontSize: 11.5,
              fontWeight: FontWeight.w600,
              color: Colors.white,
            ),
          ),
        ],
      ),
    );
  }
}
