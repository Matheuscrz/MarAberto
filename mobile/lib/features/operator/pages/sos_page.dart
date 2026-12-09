import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/notifications/push_service.dart';
import 'package:mobile/core/notifications/sos_alarm.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/operator/shift_panel.dart';
import 'package:mobile/features/operator/sos_alert_tracker.dart';
import 'package:mobile/features/operator/sos_order.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';
import 'package:url_launcher/url_launcher.dart';

/// Fila do SOS: plantão, chamados disponíveis e atendimentos em curso.
///
/// Espelha a tela `/operador` do painel web: a fila do servidor é a fonte da
/// verdade e o polling de 10 s reconcilia qualquer aviso perdido.
class SosPage extends StatefulWidget {
  const SosPage({
    super.key,
    required this.api,
    required this.locationService,
    required this.initials,
    required this.onOpenProfile,
    this.onOpenPublicMap,
    this.onOpenStations,
    this.onIncomingCall,
  });

  final OperatorApi api;
  final LocationService locationService;
  final String initials;
  final VoidCallback onOpenProfile;
  final VoidCallback? onOpenPublicMap;
  final VoidCallback? onOpenStations;
  final VoidCallback? onIncomingCall;

  @override
  State<SosPage> createState() => _SosPageState();
}

class _SosPageState extends State<SosPage> with WidgetsBindingObserver {
  List<DispatchOpenCall> _open = const [];
  List<DispatchAssignedCall> _assigned = const [];
  ShiftSnapshot? _shift;
  bool _loading = true;
  bool _refreshing = false;
  String? _busyCallId;
  String? _error;
  String? _notice;
  Timer? _poll;
  final SosAlertTracker _alerts = SosAlertTracker();
  StreamSubscription<void>? _pushSub;
  bool _alarmOpen = false;
  String? _alarmCallId;
  BuildContext? _alarmDialogContext;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    SosAlarm.ensurePermission();
    _pushSub = PushService.instance.messages.listen((_) => _load());
    _load(initial: true);
    _poll = Timer.periodic(const Duration(seconds: 10), (_) => _load());
  }

  @override
  void dispose() {
    _poll?.cancel();
    _pushSub?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    SosAlarm.stop();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _load();
      _poll?.cancel();
      _poll = Timer.periodic(const Duration(seconds: 10), (_) => _load());
    } else {
      _poll?.cancel();
      _poll = null;
    }
  }

  Future<void> _load({bool initial = false}) async {
    if (_refreshing) return;
    if (initial) {
      setState(() => _loading = true);
    } else {
      _refreshing = true;
    }
    try {
      final results = await Future.wait([
        widget.api.openCalls(),
        widget.api.assignedCalls(),
        widget.api.currentShift(),
      ]);
      if (!mounted) return;
      setState(() {
        // O servidor já ordena; reaplicar no cliente mantém o contrato mesmo
        // quando o push ou um polling parcial adianta a resposta.
        _open = sortOpenCalls(results[0] as List<DispatchOpenCall>);
        _assigned = sortAssignedCalls(results[1] as List<DispatchAssignedCall>);
        _shift = results[2] as ShiftSnapshot?;
        _loading = false;
        _refreshing = false;
        _error = null;
      });
      final fresh = _alerts.register(_open);
      if (_alarmOpen &&
          _alarmCallId != null &&
          !_open.any((c) => c.callId == _alarmCallId)) {
        final dialogCtx = _alarmDialogContext;
        if (dialogCtx != null && dialogCtx.mounted) {
          Navigator.of(dialogCtx).pop(false);
        }
        unawaited(SosAlarm.stop());
      }
      if (fresh.isNotEmpty && _shift != null) {
        unawaited(_raiseAlarm(fresh.first));
      }
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _refreshing = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _raiseAlarm(DispatchOpenCall call) async {
    if (_alarmOpen) return;
    _alarmOpen = true;
    _alarmCallId = call.callId;
    widget.onIncomingCall?.call();
    await SosAlarm.start(
      callId: call.callId,
      distanceLabel: call.distanceMeters == null
          ? null
          : formatDistance(call.distanceMeters),
    );
    if (!mounted) {
      _alarmOpen = false;
      _alarmCallId = null;
      await SosAlarm.stop();
      return;
    }
    final acknowledge = await showDialog<bool>(
      context: context,
      barrierDismissible: false,
      useSafeArea: false,
      builder: (dialogCtx) {
        _alarmDialogContext = dialogCtx;
        return SosAlarmDialog(call: call);
      },
    );
    _alarmDialogContext = null;
    await SosAlarm.stop();
    _alarmOpen = false;
    _alarmCallId = null;
    if (acknowledge == true && mounted) {
      await _ack(call);
    }
  }

  Future<void> _ack(DispatchOpenCall call) async {
    setState(() {
      _busyCallId = call.callId;
      _error = null;
      _notice = null;
    });
    try {
      await widget.api.acknowledgeCall(call.callId);
      if (!mounted) return;
      setState(() => _notice = 'Chamado assumido. Abra a rota e vá até o banhista.');
      await _load();
    } on ApiException catch (error) {
      if (!mounted) return;
      setState(() {
        _error = error.statusCode == 409
            ? 'Outro guarda-vidas assumiu este chamado antes de você. A fila foi atualizada.'
            : error.statusCode == 403
                ? 'Este chamado não está atribuído a você.'
                : error.message;
      });
      await _load();
    } catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _busyCallId = null);
    }
  }

  Future<void> _openRoute(DispatchAssignedCall call) async {
    final uri = Uri.parse(
      'https://www.google.com/maps/dir/?api=1&destination=${call.latitude},${call.longitude}',
    );
    await launchUrl(uri, mode: LaunchMode.externalApplication);
  }

  /// Encerramento direto no card: usa o mesmo `POST /occurrences/{id}/close`
  /// da ficha completa, que fecha a ocorrência e o chamado do SOS na mesma
  /// transação (ADR-013). A ficha segue disponível para CIOSP/vítima na tela
  /// de ocorrências.
  Future<void> _closeAssigned(
    DispatchAssignedCall call,
    OccurrenceOutcome outcome,
    String summary,
  ) async {
    final detail = await widget.api.occurrenceByCall(call.callId);
    if (detail == null) {
      throw Exception(
        'A ficha deste chamado ainda não foi criada pelo servidor. '
        'Aguarde alguns segundos e tente novamente.',
      );
    }
    await widget.api.closeOccurrence(detail.occurrence.id, {
      'outcome': outcome.apiValue,
      'summary': summary,
    });
    if (!mounted) return;
    setState(() => _notice =
        'Atendimento encerrado. A ocorrência foi atualizada com o desfecho.');
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    return OperatorPageScaffold(
      title: 'Alertas SOS',
      subtitle:
          'Fila de chamados do banhista. A ordem vem do servidor, do mais recente para o mais antigo.',
      initials: widget.initials,
      onOpenProfile: widget.onOpenProfile,
      onOpenPublicMap: widget.onOpenPublicMap,
      onRefresh: _load,
      refreshing: _refreshing,
      child: _loading
          ? const LoadingBlock(message: 'Carregando chamados…')
          : RefreshIndicator(
              onRefresh: _load,
              child: ListView(
                padding: const EdgeInsets.fromLTRB(16, 0, 16, 24),
                children: [
                  ShiftPanel(
                    api: widget.api,
                    locationService: widget.locationService,
                    onShiftChanged: (shift) => setState(() => _shift = shift),
                    onOpenStations: widget.onOpenStations,
                  ),
                  if (_error != null) ...[
                    const SizedBox(height: 10),
                    InfoBanner(
                      message: _error!,
                      tone: BannerTone.error,
                      onClose: () => setState(() => _error = null),
                    ),
                  ],
                  if (_notice != null) ...[
                    const SizedBox(height: 10),
                    InfoBanner(
                      message: _notice!,
                      tone: BannerTone.success,
                      onClose: () => setState(() => _notice = null),
                    ),
                  ],
                  const SizedBox(height: 14),
                  Row(
                    children: [
                      Expanded(
                        child: _SosKpiCard(
                          label: 'Em atendimento',
                          value: '${_assigned.length}',
                          icon: Icons.medical_services_rounded,
                          accentColor: AppColors.ocean700,
                          highlight: _assigned.isNotEmpty,
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: _SosKpiCard(
                          label: 'Na fila SOS',
                          value: '${_open.length}',
                          icon: Icons.sos_rounded,
                          accentColor: _open.isNotEmpty
                              ? AppColors.coral600
                              : AppColors.ocean600,
                          highlight: _open.isNotEmpty,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 14),
                  if (_shift == null)
                    InfoBanner(
                      message:
                          'Abra o plantão para entrar na fila do SOS. Sem plantão o despacho não encaminha chamados para você.',
                      tone: BannerTone.warning,
                    ),
                  const SizedBox(height: 14),
                  SectionTitle(
                    'Em atendimento por você',
                    trailing: '${_assigned.length}',
                  ),
                  if (_assigned.isEmpty)
                    const Padding(
                      padding: EdgeInsets.only(bottom: 8),
                      child: Text(
                        'Nenhum chamado em atendimento.',
                        style: TextStyle(fontSize: 12.5, color: AppColors.ocean600),
                      ),
                    )
                  else
                    for (final call in _assigned) ...[
                      _AssignedCallCard(
                        call: call,
                        onRoute: () => _openRoute(call),
                        onClose: (outcome, summary) =>
                            _closeAssigned(call, outcome, summary),
                      ),
                      const SizedBox(height: 10),
                    ],
                  const SizedBox(height: 10),
                  SectionTitle('Aguardando alguém assumir', trailing: '${_open.length}'),
                  if (_open.isEmpty)
                    const Padding(
                      padding: EdgeInsets.only(top: 4),
                      child: Text(
                        'Nenhum chamado na fila agora.',
                        style: TextStyle(fontSize: 12.5, color: AppColors.ocean600),
                      ),
                    )
                  else
                    for (final call in _open) ...[
                      _OpenCallCard(
                        call: call,
                        busy: _busyCallId == call.callId,
                        onAck: () => _ack(call),
                      ),
                      const SizedBox(height: 10),
                    ],
                ],
              ),
            ),
    );
  }
}

class _OpenCallCard extends StatelessWidget {
  const _OpenCallCard({
    required this.call,
    required this.busy,
    required this.onAck,
  });

  final DispatchOpenCall call;
  final bool busy;
  final VoidCallback onAck;

  @override
  Widget build(BuildContext context) {
    return Panel(
      borderColor: AppColors.coral200,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Container(
                width: 40,
                height: 40,
                decoration: BoxDecoration(
                  color: AppColors.coral50,
                  borderRadius: BorderRadius.circular(13),
                ),
                child: const Icon(
                  Icons.sos_rounded,
                  color: AppColors.coral600,
                  size: 22,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      'Chamado aguardando',
                      style: TextStyle(
                        fontSize: 14.5,
                        fontWeight: FontWeight.w800,
                        color: AppColors.ocean950,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      'Recebido ${formatAgo(call.createdAt)} · rodada ${call.round}',
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: AppColors.ocean700,
                      ),
                    ),
                  ],
                ),
              ),
              if (call.positionStale)
                const StatusChip(
                  label: 'Posição antiga',
                  color: Color(0xFFB45309),
                ),
            ],
          ),
          const SizedBox(height: 10),
          KeyValue(
            label: 'Distância',
            value: formatDistance(call.distanceMeters),
            icon: Icons.straighten_rounded,
          ),
          KeyValue(
            label: 'Precisão',
            value: formatAccuracy(call.accuracyMeters),
            icon: Icons.gps_fixed_rounded,
          ),
          KeyValue(
            label: 'Coordenada',
            value:
                '${formatCoordinate(call.latitude)}, ${formatCoordinate(call.longitude)}',
            icon: Icons.place_rounded,
          ),
          const SizedBox(height: 10),
          SizedBox(
            height: 46,
            child: FilledButton.icon(
              onPressed: busy ? null : onAck,
              style: FilledButton.styleFrom(backgroundColor: AppColors.coral600),
              icon: busy
                  ? const SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(
                        strokeWidth: 2,
                        color: Colors.white,
                      ),
                    )
                  : const Icon(Icons.pan_tool_alt_rounded, size: 18),
              label: const Text('Assumir chamado'),
            ),
          ),
        ],
      ),
    );
  }
}

typedef _CloseAttendance = Future<void> Function(
  OccurrenceOutcome outcome,
  String summary,
);

class _AssignedCallCard extends StatefulWidget {
  const _AssignedCallCard({
    required this.call,
    required this.onRoute,
    required this.onClose,
  });

  final DispatchAssignedCall call;
  final VoidCallback onRoute;
  final _CloseAttendance onClose;

  @override
  State<_AssignedCallCard> createState() => _AssignedCallCardState();
}

class _AssignedCallCardState extends State<_AssignedCallCard> {
  final TextEditingController _summaryCtrl = TextEditingController();
  bool _formOpen = false;
  bool _busy = false;
  OccurrenceOutcome _outcome = OccurrenceOutcome.resolved;
  String? _error;

  @override
  void dispose() {
    _summaryCtrl.dispose();
    super.dispose();
  }

  static String _statusLabel(String raw) => switch (raw.toUpperCase()) {
        'ACKNOWLEDGED' => 'Assumido',
        'IN_PROGRESS' => 'Em curso',
        'DISPATCHED' => 'Despachado',
        'CLOSED' => 'Encerrado',
        _ => raw,
      };

  Future<void> _submit() async {
    final summary = _summaryCtrl.text.trim();
    if (summary.isEmpty) {
      setState(() =>
          _error = 'Descreva o que aconteceu e como foi o atendimento.');
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await widget.onClose(_outcome, summary);
      if (!mounted) return;
      setState(() {
        _busy = false;
        _formOpen = false;
        _summaryCtrl.clear();
      });
    } catch (cause) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = _closeErrorMessage(cause);
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final call = widget.call;
    return Panel(
      title: 'Em atendimento',
      trailing: StatusChip(
        label: _statusLabel(call.status),
        color: AppColors.emerald700,
        icon: Icons.check_circle_rounded,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          KeyValue(
            label: 'Assumido',
            value: formatDateTime(call.acknowledgedAt),
            icon: Icons.schedule_rounded,
          ),
          KeyValue(
            label: 'Distância',
            value: call.currentDistanceMeters == null
                ? formatDistance(call.distanceMeters)
                : '${formatDistance(call.currentDistanceMeters)} agora '
                    '(${formatDistance(call.distanceMeters)} no aviso)',
            icon: Icons.straighten_rounded,
          ),
          KeyValue(
            label: 'Precisão',
            value: formatAccuracy(call.accuracyMeters),
            icon: Icons.gps_fixed_rounded,
          ),
          KeyValue(
            label: 'Coordenada',
            value:
                '${formatCoordinate(call.latitude)}, ${formatCoordinate(call.longitude)}',
            icon: Icons.place_rounded,
          ),
          if (call.currentPositionStale)
            KeyValue(
              label: 'Sinal desde',
              value: formatAgo(call.currentPositionAt),
              valueColor: AppColors.coral700,
              icon: Icons.warning_amber_rounded,
            ),
          const SizedBox(height: 10),
          Row(
            children: [
              Expanded(
                child: OutlinedButton.icon(
                  onPressed: widget.onRoute,
                  icon: const Icon(Icons.directions_rounded, size: 17),
                  label: const Text('Abrir rota'),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: FilledButton.icon(
                  onPressed: _busy
                      ? null
                      : () => setState(() {
                            _formOpen = !_formOpen;
                            _error = null;
                          }),
                  icon: _busy
                      ? const SizedBox(
                          width: 15,
                          height: 15,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : const Icon(Icons.check_circle_outline_rounded, size: 17),
                  label: Text(
                    _busy
                        ? 'Encerrando…'
                        : _formOpen
                            ? 'Cancelar'
                            : 'Encerrar atendimento',
                  ),
                ),
              ),
            ],
          ),
          if (_formOpen) ...[
            const SizedBox(height: 10),
            Container(
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
                color: AppColors.ocean50,
                borderRadius: BorderRadius.circular(14),
                border: Border.all(color: AppColors.ocean200),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const Text(
                    'O encerramento fecha o atendimento e o chamado do SOS na '
                    'mesma transação. Protocolo do CIOSP e dados da vítima '
                    'continuam na ficha da ocorrência.',
                    style: TextStyle(
                      fontSize: 11.5,
                      height: 1.35,
                      fontWeight: FontWeight.w600,
                      color: AppColors.ocean700,
                    ),
                  ),
                  const SizedBox(height: 10),
                  DropdownButtonFormField<OccurrenceOutcome>(
                    initialValue: _outcome,
                    isExpanded: true,
                    decoration: const InputDecoration(
                      labelText: 'Desfecho',
                    ),
                    items: OccurrenceOutcome.values
                        .map(
                          (outcome) => DropdownMenuItem(
                            value: outcome,
                            child: Text(
                              outcome.label,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                        )
                        .toList(),
                    onChanged: _busy
                        ? null
                        : (value) {
                            if (value != null) {
                              setState(() => _outcome = value);
                            }
                          },
                  ),
                  const SizedBox(height: 10),
                  TextField(
                    controller: _summaryCtrl,
                    enabled: !_busy,
                    maxLength: 2000,
                    minLines: 2,
                    maxLines: 4,
                    decoration: const InputDecoration(
                      labelText: 'O que aconteceu e como foi o atendimento *',
                      alignLabelWithHint: true,
                    ),
                  ),
                  if (_error != null)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(
                        _error!,
                        style: const TextStyle(
                          fontSize: 11.5,
                          fontWeight: FontWeight.w700,
                          color: AppColors.coral700,
                        ),
                      ),
                    ),
                  Row(
                    children: [
                      Expanded(
                        child: OutlinedButton(
                          onPressed: _busy
                              ? null
                              : () => setState(() {
                                    _formOpen = false;
                                    _error = null;
                                  }),
                          child: const Text('Cancelar'),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: FilledButton.icon(
                          onPressed: _busy ? null : _submit,
                          icon: _busy
                              ? const SizedBox(
                                  width: 15,
                                  height: 15,
                                  child: CircularProgressIndicator(
                                    strokeWidth: 2,
                                    color: Colors.white,
                                  ),
                                )
                              : const Icon(Icons.check_circle_rounded, size: 17),
                          label: Text(
                            _busy ? 'Encerrando…' : 'Confirmar encerramento',
                          ),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    );
  }
}

String _closeErrorMessage(Object cause) {
  if (cause is ApiException) {
    if (cause.statusCode == 409) {
      return 'A ocorrência mudou no servidor. Atualize e tente de novo.';
    }
    if (cause.statusCode == 403) {
      return 'Seu perfil não tem acesso para encerrar esta ocorrência.';
    }
    if (cause.statusCode == 404) {
      return 'Ocorrência não encontrada ou fora do seu escopo.';
    }
    return cause.message;
  }
  final text = cause.toString();
  const prefix = 'Exception: ';
  return text.startsWith(prefix) ? text.substring(prefix.length) : text;
}

/// Alerta em tela cheia enquanto um chamado novo aguarda alguém assumir.
class SosAlarmDialog extends StatelessWidget {
  const SosAlarmDialog({super.key, required this.call});

  final DispatchOpenCall call;

  @override
  Widget build(BuildContext context) {
    final distance = call.distanceMeters == null
        ? null
        : formatDistance(call.distanceMeters);
    return PopScope(
      canPop: false,
      child: Dialog.fullscreen(
        backgroundColor: AppColors.coral700,
        child: SafeArea(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(24, 24, 24, 20),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const Spacer(),
                Center(
                  child: Container(
                    width: 132,
                    height: 132,
                    decoration: BoxDecoration(
                      color: Colors.white.withValues(alpha: 0.16),
                      shape: BoxShape.circle,
                      border: Border.all(
                        color: Colors.white.withValues(alpha: 0.55),
                        width: 3,
                      ),
                    ),
                    child: const Center(
                      child: Text(
                        'SOS',
                        style: TextStyle(
                          fontSize: 40,
                          fontWeight: FontWeight.w900,
                          letterSpacing: 1.5,
                          color: Colors.white,
                        ),
                      ),
                    ),
                  ),
                ),
                const SizedBox(height: 22),
                const Text(
                  'CHAMADO DE EMERGÊNCIA',
                  textAlign: TextAlign.center,
                  style: TextStyle(
                    fontSize: 12.5,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 2.2,
                    color: Colors.white70,
                  ),
                ),
                const SizedBox(height: 6),
                const Text(
                  'Banhista precisa de ajuda',
                  textAlign: TextAlign.center,
                  style: TextStyle(
                    fontSize: 24,
                    height: 1.15,
                    fontWeight: FontWeight.w900,
                    color: Colors.white,
                  ),
                ),
                const SizedBox(height: 14),
                if (distance != null)
                  Text(
                    'A $distance de você',
                    textAlign: TextAlign.center,
                    style: const TextStyle(
                      fontSize: 17,
                      fontWeight: FontWeight.w800,
                      color: Colors.white,
                    ),
                  ),
                const SizedBox(height: 6),
                Text(
                  'Recebido ${formatAgo(call.createdAt)} · rodada ${call.round}',
                  textAlign: TextAlign.center,
                  style: const TextStyle(
                    fontSize: 12.5,
                    color: Colors.white70,
                  ),
                ),
                const Spacer(),
                SizedBox(
                  height: 58,
                  child: FilledButton.icon(
                    onPressed: () => Navigator.of(context).pop(true),
                    style: FilledButton.styleFrom(
                      backgroundColor: Colors.white,
                      foregroundColor: AppColors.coral700,
                    ),
                    icon: const Icon(Icons.directions_run_rounded, size: 22),
                    label: const Text(
                      'Assumir chamado agora',
                      style: TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                  ),
                ),
                const SizedBox(height: 8),
                TextButton(
                  onPressed: () => Navigator.of(context).pop(false),
                  style: TextButton.styleFrom(
                    foregroundColor: Colors.white,
                  ),
                  child: const Text(
                    'Silenciar alarme',
                    style: TextStyle(fontWeight: FontWeight.w800),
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

class _SosKpiCard extends StatelessWidget {
  const _SosKpiCard({
    required this.label,
    required this.value,
    required this.icon,
    required this.accentColor,
    this.highlight = false,
  });

  final String label;
  final String value;
  final IconData icon;
  final Color accentColor;
  final bool highlight;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: highlight ? accentColor.withValues(alpha: 0.08) : Colors.white,
        borderRadius: BorderRadius.circular(20),
        border: Border.all(
          color: highlight
              ? accentColor.withValues(alpha: 0.35)
              : AppColors.ocean100,
        ),
        boxShadow: AppColors.softShadow,
      ),
      child: Row(
        children: [
          Container(
            width: 38,
            height: 38,
            decoration: BoxDecoration(
              color: accentColor.withValues(alpha: 0.12),
              borderRadius: BorderRadius.circular(12),
            ),
            child: Icon(icon, size: 20, color: accentColor),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  value,
                  style: TextStyle(
                    fontSize: 20,
                    fontWeight: FontWeight.w900,
                    color: highlight ? accentColor : AppColors.ocean950,
                    height: 1.05,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 11.5,
                    fontWeight: FontWeight.w600,
                    color: AppColors.ocean700,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
