import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/location/shift_lease_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Ficha da ocorrência: encerramento (quando ativa) e correção/complemento.
///
/// Espelha o `OccurrenceSheet` do painel web. Retorna `true` quando a ficha foi
/// alterada, para a lista recarregar.
Future<bool?> showOccurrenceSheet(
  BuildContext context, {
  required OperatorApi api,
  required String occurrenceId,
  OccurrenceDetail? initialDetail,
}) {
  return showModalBottomSheet<bool>(
    context: context,
    isScrollControlled: true,
    showDragHandle: true,
    useSafeArea: true,
    builder: (_) => OccurrenceSheet(
      api: api,
      occurrenceId: occurrenceId,
      initialDetail: initialDetail,
    ),
  );
}

class OccurrenceSheet extends StatefulWidget {
  const OccurrenceSheet({
    super.key,
    required this.api,
    required this.occurrenceId,
    this.initialDetail,
  });

  final OperatorApi api;
  final String occurrenceId;
  final OccurrenceDetail? initialDetail;

  @override
  State<OccurrenceSheet> createState() => _OccurrenceSheetState();
}

class _OccurrenceSheetState extends State<OccurrenceSheet> {
  OccurrenceDetail? _detail;
  bool _loading = true;
  bool _saving = false;
  String? _error;
  String? _feedback;

  OccurrenceOutcome? _outcome;
  OccurrenceNature? _nature;
  CiospStatus? _ciospStatus;
  final _summaryCtrl = TextEditingController();
  final _notesCtrl = TextEditingController();
  final _referenceCtrl = TextEditingController();
  final _externalProtocolCtrl = TextEditingController();
  final _ciospProtocolCtrl = TextEditingController();
  final _victimNameCtrl = TextEditingController();
  final _victimAgeCtrl = TextEditingController();
  final _victimContactCtrl = TextEditingController();
  final _victimConditionCtrl = TextEditingController();

  bool get _isActive => _detail?.occurrence.status.isActive ?? false;

  @override
  void initState() {
    super.initState();
    WindowSecurity.setSecure(true);
    if (widget.initialDetail != null) {
      _applyDetail(widget.initialDetail!);
      _loading = false;
    }
    _load();
  }

  @override
  void dispose() {
    WindowSecurity.setSecure(false);
    _summaryCtrl.dispose();
    _notesCtrl.dispose();
    _referenceCtrl.dispose();
    _externalProtocolCtrl.dispose();
    _ciospProtocolCtrl.dispose();
    _victimNameCtrl.dispose();
    _victimAgeCtrl.dispose();
    _victimContactCtrl.dispose();
    _victimConditionCtrl.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final detail = await widget.api.occurrence(widget.occurrenceId);
      if (!mounted) return;
      setState(() {
        _applyDetail(detail);
        _loading = false;
      });
    } catch (error) {
      if (mounted) {
        setState(() {
          _error = error.toString();
          _loading = false;
        });
      }
    }
  }

  void _applyDetail(OccurrenceDetail detail) {
    final active = detail.occurrence.status.isActive;
    _detail = detail;
    _outcome = active ? null : detail.occurrence.outcome;
    _nature = detail.occurrence.nature;
    _ciospStatus = detail.occurrence.ciospStatus;
    _summaryCtrl.text = detail.summary ?? '';
    _notesCtrl.text = detail.outcomeNotes ?? '';
    _referenceCtrl.text = detail.referenceText ?? '';
    _externalProtocolCtrl.text = detail.externalProtocol ?? '';
    _ciospProtocolCtrl.text = detail.ciospProtocol ?? '';
    _victimNameCtrl.text = detail.victim.name ?? '';
    _victimAgeCtrl.text = detail.victim.age ?? '';
    _victimContactCtrl.text = detail.victim.contact ?? '';
    _victimConditionCtrl.text = detail.victim.condition ?? '';
  }

  Future<void> _revealVictim() async {
    final reasonCtrl = TextEditingController();
    final reason = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: Colors.white,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
        title: const Text(
          'Revelar dados da vítima',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w800),
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Text(
              'A revelação é registrada na auditoria. Informe o motivo.',
              style: TextStyle(fontSize: 13, color: AppColors.ocean700),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: reasonCtrl,
              autofocus: true,
              maxLength: 200,
              decoration: const InputDecoration(
                hintText: 'Ex.: preenchimento da ficha do CIOSP',
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(ctx).pop(reasonCtrl.text.trim()),
            child: const Text('Revelar'),
          ),
        ],
      ),
    );
    reasonCtrl.dispose();
    if (reason == null || reason.isEmpty) return;
    try {
      final victim = await widget.api.revealVictim(widget.occurrenceId, reason);
      if (!mounted) return;
      setState(() {
        final current = _detail!;
        _detail = OccurrenceDetail(
          occurrence: current.occurrence,
          summary: current.summary,
          outcomeNotes: current.outcomeNotes,
          referenceText: current.referenceText,
          externalProtocol: current.externalProtocol,
          ciospProtocol: current.ciospProtocol,
          ciospRegisteredAt: current.ciospRegisteredAt,
          closedBy: current.closedBy,
          closedByName: current.closedByName,
          victim: victim,
          version: current.version,
        );
        _victimNameCtrl.text = victim.name ?? '';
        _victimAgeCtrl.text = victim.age ?? '';
        _victimContactCtrl.text = victim.contact ?? '';
        _victimConditionCtrl.text = victim.condition ?? '';
      });
    } catch (error) {
      if (mounted) setState(() => _error = error.toString());
    }
  }

  Future<void> _closeOccurrence() async {
    if (_outcome == null) {
      setState(() => _error = 'Escolha o desfecho do atendimento.');
      return;
    }
    if (_summaryCtrl.text.trim().isEmpty) {
      setState(() => _error = 'Descreva o que aconteceu e como foi o atendimento.');
      return;
    }
    setState(() {
      _saving = true;
      _error = null;
      _feedback = null;
    });
    try {
      await widget.api.closeOccurrence(widget.occurrenceId, {
        'outcome': _outcome!.apiValue,
        if (_nature != null) 'nature': _nature!.apiValue,
        'summary': _summaryCtrl.text.trim(),
        if (_notesCtrl.text.trim().isNotEmpty)
          'outcomeNotes': _notesCtrl.text.trim(),
        if (_referenceCtrl.text.trim().isNotEmpty)
          'referenceText': _referenceCtrl.text.trim(),
        if (_externalProtocolCtrl.text.trim().isNotEmpty)
          'externalProtocol': _externalProtocolCtrl.text.trim(),
        if (_ciospProtocolCtrl.text.trim().isNotEmpty)
          'ciospProtocol': _ciospProtocolCtrl.text.trim(),
        if (_victimNameCtrl.text.trim().isNotEmpty)
          'victimName': _victimNameCtrl.text.trim(),
        if (_victimAgeCtrl.text.trim().isNotEmpty)
          'victimAge': _victimAgeCtrl.text.trim(),
        if (_victimContactCtrl.text.trim().isNotEmpty)
          'victimContact': _victimContactCtrl.text.trim(),
        if (_victimConditionCtrl.text.trim().isNotEmpty)
          'victimCondition': _victimConditionCtrl.text.trim(),
      });
      if (!mounted) return;
      Navigator.of(context).pop(true);
    } catch (error) {
      if (mounted) {
        setState(() {
          _error = _occurrenceErrorMessage(error);
          _saving = false;
        });
      }
    }
  }

  Future<void> _saveChanges() async {
    if (_summaryCtrl.text.trim().isEmpty) {
      setState(() => _error = 'O relato do atendimento não pode ficar vazio.');
      return;
    }
    setState(() {
      _saving = true;
      _error = null;
      _feedback = null;
    });
    try {
      final detail = await widget.api.updateOccurrence(widget.occurrenceId, {
        if (_nature != null) 'nature': _nature!.apiValue,
        'summary': _summaryCtrl.text.trim(),
        'outcomeNotes': _notesCtrl.text.trim(),
        'referenceText': _referenceCtrl.text.trim(),
        'externalProtocol': _externalProtocolCtrl.text.trim(),
        'ciospProtocol': _ciospProtocolCtrl.text.trim(),
        if (_ciospStatus != null) 'ciospStatus': _ciospStatus!.apiValue,
        'victimName': _victimNameCtrl.text.trim(),
        'victimAge': _victimAgeCtrl.text.trim(),
        'victimContact': _victimContactCtrl.text.trim(),
        'victimCondition': _victimConditionCtrl.text.trim(),
      });
      if (!mounted) return;
      _applyDetail(detail);
      setState(() {
        _saving = false;
        _feedback = 'Ficha atualizada.';
      });

    } catch (error) {
      if (mounted) {
        setState(() {
          _error = _occurrenceErrorMessage(error);
          _saving = false;
        });
      }
    }
  }

  static String _occurrenceErrorMessage(Object error) {
    final text = error.toString();
    if (text.contains('409')) {
      return 'A ocorrência mudou no servidor. Feche a ficha e abra novamente para ver o estado atual.';
    }
    if (text.contains('404')) {
      return 'Ocorrência não encontrada ou fora do seu escopo de atendimento.';
    }
    return text;
  }

  @override
  Widget build(BuildContext context) {
    if (_loading) {
      return const SizedBox(height: 220, child: LoadingBlock());
    }
    if (_detail == null) {
      return SizedBox(
        height: 260,
        child: EmptyState(
          icon: Icons.search_off_rounded,
          title: 'Não foi possível abrir a ficha',
          message: _error ?? 'Tente novamente em instantes.',
        ),
      );
    }

    final occurrence = _detail!.occurrence;
    return FractionallySizedBox(
      heightFactor: 0.94,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 12, 8),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'Ocorrência #${occurrence.number}',
                        style: const TextStyle(
                          fontSize: 20,
                          fontWeight: FontWeight.w800,
                          color: AppColors.ocean950,
                          letterSpacing: -0.4,
                        ),
                      ),
                      const SizedBox(height: 4),
                      Wrap(
                        spacing: 6,
                        runSpacing: 6,
                        children: [
                          StatusChip(
                            label: occurrence.status.label,
                            color: occurrence.status.color,
                          ),
                          StatusChip(
                            label: occurrence.ciospStatus.label,
                            color: occurrence.ciospStatus == CiospStatus.pending
                                ? const Color(0xFFB45309)
                                : const Color(0xFF047857),
                          ),
                          StatusChip(
                            label: occurrence.origin.label,
                            color: AppColors.ocean700,
                          ),
                        ],
                      ),
                    ],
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
              padding: const EdgeInsets.fromLTRB(20, 4, 20, 20),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (_error != null) ...[
                    InfoBanner(message: _error!, tone: BannerTone.error),
                    const SizedBox(height: 10),
                  ],
                  if (_feedback != null) ...[
                    InfoBanner(message: _feedback!, tone: BannerTone.success),
                    const SizedBox(height: 10),
                  ],
                  Panel(
                    title: 'Atendimento',
                    child: Column(
                      children: [
                        KeyValue(
                          label: 'Natureza',
                          value: occurrence.nature.label,
                        ),
                        KeyValue(
                          label: 'Fato',
                          value: formatFullDateTime(occurrence.occurredAt),
                        ),
                        KeyValue(
                          label: 'Assumido',
                          value: formatFullDateTime(occurrence.acknowledgedAt),
                        ),
                        if (occurrence.closedAt != null)
                          KeyValue(
                            label: 'Encerrado',
                            value: formatFullDateTime(occurrence.closedAt),
                          ),
                        KeyValue(
                          label: 'Local',
                          value: [
                            occurrence.beachName ?? 'Área não identificada',
                            if (occurrence.sectorLabel != null)
                              occurrence.sectorLabel!,
                          ].join(' · '),
                        ),
                        if (occurrence.latitude != null)
                          KeyValue(
                            label: 'Coordenada',
                            value:
                                '${formatCoordinate(occurrence.latitude)}, ${formatCoordinate(occurrence.longitude)}',
                          ),
                        if (_detail!.referenceText != null)
                          KeyValue(
                            label: 'Referência',
                            value: _detail!.referenceText!,
                          ),
                        KeyValue(
                          label: 'Responsável',
                          value: occurrence.responderName ?? '—',
                        ),
                        if (_detail!.closedByName != null)
                          KeyValue(
                            label: 'Encerrado por',
                            value: _detail!.closedByName!,
                          ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 12),
                  _buildVictimSection(),
                  const SizedBox(height: 12),
                  if (_isActive) _buildCloseForm() else _buildEditForm(),
                ],
              ),
            ),
          ),
          Container(
            padding: const EdgeInsets.fromLTRB(20, 12, 20, 16),
            decoration: BoxDecoration(
              color: Colors.white,
              border: const Border(top: BorderSide(color: AppColors.ocean100)),
              boxShadow: [
                BoxShadow(
                  blurRadius: 12,
                  offset: const Offset(0, -4),
                  color: Colors.black.withValues(alpha: 0.05),
                ),
              ],
            ),
            child: SafeArea(
              top: false,
              child: SizedBox(
                height: 50,
                child: FilledButton.icon(
                  onPressed: _saving
                      ? null
                      : (_isActive ? _closeOccurrence : _saveChanges),
                  icon: _saving
                      ? const SizedBox(
                          width: 16,
                          height: 16,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : Icon(
                          _isActive
                              ? Icons.check_circle_rounded
                              : Icons.save_rounded,
                          size: 18,
                        ),
                  label: Text(
                    _isActive ? 'Encerrar atendimento' : 'Salvar alterações',
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildCloseForm() {
    return Panel(
      title: 'Encerrar atendimento',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          FieldGroup(
            label: 'Desfecho *',
            child: DropdownButtonFormField<OccurrenceOutcome>(
              initialValue: _outcome,
              isExpanded: true,
              decoration: const InputDecoration(hintText: 'Selecione o desfecho'),
              items: OccurrenceOutcome.values
                  .map(
                    (outcome) => DropdownMenuItem(
                      value: outcome,
                      child: Text(outcome.label, overflow: TextOverflow.ellipsis),
                    ),
                  )
                  .toList(),
              onChanged: (value) => setState(() => _outcome = value),
            ),
          ),
          const SizedBox(height: 12),
          FieldGroup(
            label: 'Natureza',
            child: DropdownButtonFormField<OccurrenceNature>(
              initialValue: _nature,
              isExpanded: true,
              items: OccurrenceNature.values
                  .map(
                    (nature) => DropdownMenuItem(
                      value: nature,
                      child: Text(nature.label, overflow: TextOverflow.ellipsis),
                    ),
                  )
                  .toList(),
              onChanged: (value) => setState(() => _nature = value),
            ),
          ),
          const SizedBox(height: 12),
          FieldGroup(
            label: 'Relato do atendimento *',
            child: TextField(
              controller: _summaryCtrl,
              minLines: 3,
              maxLines: 6,
              maxLength: 2000,
              decoration: const InputDecoration(
                hintText: 'O que aconteceu e como foi o atendimento',
              ),
            ),
          ),
          const SizedBox(height: 4),
          FieldGroup(
            label: 'Observações do desfecho',
            child: TextField(
              controller: _notesCtrl,
              minLines: 2,
              maxLines: 4,
              maxLength: 2000,
              decoration: const InputDecoration(
                hintText: 'Encaminhamento, orientação, pendências',
              ),
            ),
          ),
          const SizedBox(height: 4),
          Row(
            children: [
              Expanded(
                child: FieldGroup(
                  label: 'Protocolo 193/origem',
                  child: TextField(
                    controller: _externalProtocolCtrl,
                    maxLength: 40,
                  ),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: FieldGroup(
                  label: 'Protocolo CIOSP',
                  child: TextField(
                    controller: _ciospProtocolCtrl,
                    maxLength: 40,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 4),
          FieldGroup(
            label: 'Ponto de referência',
            child: TextField(
              controller: _referenceCtrl,
              maxLength: 160,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildEditForm() {
    return Panel(
      title: 'Completar ou corrigir a ficha',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          FieldGroup(
            label: 'Natureza',
            child: DropdownButtonFormField<OccurrenceNature>(
              initialValue: _nature,
              isExpanded: true,
              items: OccurrenceNature.values
                  .map(
                    (nature) => DropdownMenuItem(
                      value: nature,
                      child: Text(nature.label, overflow: TextOverflow.ellipsis),
                    ),
                  )
                  .toList(),
              onChanged: (value) => setState(() => _nature = value),
            ),
          ),
          const SizedBox(height: 12),
          FieldGroup(
            label: 'Relato do atendimento *',
            child: TextField(
              controller: _summaryCtrl,
              minLines: 3,
              maxLines: 6,
              maxLength: 2000,
            ),
          ),
          FieldGroup(
            label: 'Observações do desfecho',
            child: TextField(
              controller: _notesCtrl,
              minLines: 2,
              maxLines: 4,
              maxLength: 2000,
            ),
          ),
          Row(
            children: [
              Expanded(
                child: FieldGroup(
                  label: 'Protocolo 193/origem',
                  child: TextField(
                    controller: _externalProtocolCtrl,
                    maxLength: 40,
                  ),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: FieldGroup(
                  label: 'Protocolo CIOSP',
                  child: TextField(
                    controller: _ciospProtocolCtrl,
                    maxLength: 40,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 4),
          FieldGroup(
            label: 'Pendência do CIOSP',
            child: DropdownButtonFormField<CiospStatus>(
              initialValue: _ciospStatus,
              isExpanded: true,
              items: CiospStatus.values
                  .map(
                    (status) => DropdownMenuItem(
                      value: status,
                      child: Text(status.label),
                    ),
                  )
                  .toList(),
              onChanged: (value) => setState(() => _ciospStatus = value),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildVictimSection() {
    final victim = _detail!.victim;
    return Panel(
      title: 'Vítima',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (!victim.revealed && victim.recorded)
            InfoBanner(
              message:
                  'Os dados da vítima estão mascarados. A revelação fica registrada na auditoria.',
              tone: BannerTone.info,
              actionLabel: 'Revelar',
              onAction: _revealVictim,
            )
          else ...[
            Row(
              children: [
                Expanded(
                  child: FieldGroup(
                    label: 'Nome',
                    child: TextField(
                      controller: _victimNameCtrl,
                      maxLength: 120,
                    ),
                  ),
                ),
                const SizedBox(width: 10),
                SizedBox(
                  width: 100,
                  child: FieldGroup(
                    label: 'Idade',
                    child: TextField(
                      controller: _victimAgeCtrl,
                      maxLength: 20,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 4),
            FieldGroup(
              label: 'Contato',
              child: TextField(
                controller: _victimContactCtrl,
                maxLength: 80,
              ),
            ),
            const SizedBox(height: 4),
            FieldGroup(
              label: 'Condição e atendimento',
              child: TextField(
                controller: _victimConditionCtrl,
                minLines: 2,
                maxLines: 4,
                maxLength: 500,
              ),
            ),
          ],
        ],
      ),
    );
  }
}
