import 'dart:async';
import 'dart:math';

import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/location/shift_lease_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/core/offline/offline_sync_service.dart';
import 'package:mobile/features/operator/occurrence_sheet.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Registro manual de ocorrência do 193, rádio ou de campo.
Future<void> showManualOccurrenceSheet(
  BuildContext context, {
  required OperatorApi api,
  required LocationService locationService,
  required List<BeachOption> beaches,
  OfflineSyncService? syncService,
  VoidCallback? onCreated,
}) {
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    showDragHandle: true,
    useSafeArea: true,
    builder: (_) => _ManualOccurrenceSheet(
      api: api,
      locationService: locationService,
      beaches: beaches,
      syncService: syncService,
      onCreated: onCreated,
    ),
  );
}

class _ManualOccurrenceSheet extends StatefulWidget {
  const _ManualOccurrenceSheet({
    required this.api,
    required this.locationService,
    required this.beaches,
    this.syncService,
    this.onCreated,
  });

  final OperatorApi api;
  final LocationService locationService;
  final List<BeachOption> beaches;
  final OfflineSyncService? syncService;
  final VoidCallback? onCreated;

  @override
  State<_ManualOccurrenceSheet> createState() => _ManualOccurrenceSheetState();
}

class _ManualOccurrenceSheetState extends State<_ManualOccurrenceSheet> {
  OccurrenceOrigin _origin = OccurrenceOrigin.fieldAttended;
  OccurrenceNature _nature = OccurrenceNature.firstAid;
  OccurrenceOutcome? _outcome;
  DateTime _occurredAt = DateTime.now();
  String? _beachId;
  double? _latitude;
  double? _longitude;
  double? _accuracy;
  bool _readingPosition = false;
  bool _saving = false;
  String? _error;
  final _referenceCtrl = TextEditingController();
  final _summaryCtrl = TextEditingController();
  final _externalProtocolCtrl = TextEditingController();
  final _ciospProtocolCtrl = TextEditingController();
  final _victimNameCtrl = TextEditingController();
  final _victimAgeCtrl = TextEditingController();
  final _victimConditionCtrl = TextEditingController();

  @override
  void initState() {
    super.initState();
    unawaited(WindowSecurity.setSecure(true));
  }

  @override
  void dispose() {
    unawaited(WindowSecurity.setSecure(false));
    _referenceCtrl.dispose();
    _summaryCtrl.dispose();
    _externalProtocolCtrl.dispose();
    _ciospProtocolCtrl.dispose();
    _victimNameCtrl.dispose();
    _victimAgeCtrl.dispose();
    _victimConditionCtrl.dispose();
    super.dispose();
  }

  Future<void> _pickDateTime() async {
    final date = await showDatePicker(
      context: context,
      initialDate: _occurredAt,
      firstDate: DateTime.now().subtract(const Duration(days: 30)),
      lastDate: DateTime.now(),
    );
    if (date == null || !mounted) return;
    final time = await showTimePicker(
      context: context,
      initialTime: TimeOfDay.fromDateTime(_occurredAt),
    );
    if (time == null) return;
    setState(() {
      _occurredAt = DateTime(
        date.year,
        date.month,
        date.day,
        time.hour,
        time.minute,
      );
    });
  }

  Future<void> _readPosition() async {
    setState(() => _readingPosition = true);
    final result = await widget.locationService.readCurrentPosition(
      requestIfDenied: true,
    );
    if (!mounted) return;
    setState(() {
      _readingPosition = false;
      _latitude = result.position?.latitude;
      _longitude = result.position?.longitude;
      _accuracy = result.position?.accuracyMeters;
      if (result.position == null) {
        _error = 'Não foi possível ler a posição. Informe a praia e a referência.';
      } else {
        _error = null;
      }
    });
  }

  Future<void> _submit() async {
    if (_summaryCtrl.text.trim().isEmpty) {
      setState(() => _error = 'Informe o resumo do atendimento.');
      return;
    }
    if (_latitude == null && _longitude == null) {
      if (_beachId == null || _referenceCtrl.text.trim().isEmpty) {
        setState(() => _error =
            'Sem coordenada GPS, informe a praia e o ponto de referência.');
        return;
      }
    }
    setState(() {
      _saving = true;
      _error = null;
    });
    final clientRequestId = _uuidV4();
    try {

      final body = <String, dynamic>{
        'clientRequestId': clientRequestId,
        'origin': _origin.apiValue,
        'nature': _nature.apiValue,
        'occurredAt': formatIsoForApi(_occurredAt),
        if (_latitude != null) 'latitude': _latitude,
        if (_longitude != null) 'longitude': _longitude,
        if (_accuracy != null) 'accuracyMeters': _accuracy,
        if (_beachId != null) 'beachId': _beachId,
        if (_referenceCtrl.text.trim().isNotEmpty)
          'referenceText': _referenceCtrl.text.trim(),
        'summary': _summaryCtrl.text.trim(),
        if (_outcome != null) 'outcome': _outcome!.apiValue,
        if (_externalProtocolCtrl.text.trim().isNotEmpty)
          'externalProtocol': _externalProtocolCtrl.text.trim(),
        if (_ciospProtocolCtrl.text.trim().isNotEmpty)
          'ciospProtocol': _ciospProtocolCtrl.text.trim(),
        if (_victimNameCtrl.text.trim().isNotEmpty)
          'victimName': _victimNameCtrl.text.trim(),
        if (_victimAgeCtrl.text.trim().isNotEmpty)
          'victimAge': _victimAgeCtrl.text.trim(),
        if (_victimConditionCtrl.text.trim().isNotEmpty)
          'victimCondition': _victimConditionCtrl.text.trim(),
      };
      final result = await widget.api.createOccurrence(body);
      if (!mounted) return;
      widget.onCreated?.call();
      if (result.possibleDuplicates.isNotEmpty) {
        await _warnDuplicates(result.possibleDuplicates);
      }
      if (!mounted) return;
      Navigator.of(context).pop();
    } catch (error) {
      if (!mounted) return;
      if (OfflineSyncService.isNetworkUnavailable(error) &&
          widget.syncService != null) {
        final body = <String, dynamic>{
          'clientRequestId': clientRequestId,
          'origin': _origin.apiValue,
          'nature': _nature.apiValue,
          'occurredAt': formatIsoForApi(_occurredAt),
          if (_latitude != null) 'latitude': _latitude,
          if (_longitude != null) 'longitude': _longitude,
          if (_accuracy != null) 'accuracyMeters': _accuracy,
          if (_beachId != null) 'beachId': _beachId,
          if (_referenceCtrl.text.trim().isNotEmpty)
            'referenceText': _referenceCtrl.text.trim(),
          'summary': _summaryCtrl.text.trim(),
          if (_outcome != null) 'outcome': _outcome!.apiValue,
          if (_externalProtocolCtrl.text.trim().isNotEmpty)
            'externalProtocol': _externalProtocolCtrl.text.trim(),
          if (_ciospProtocolCtrl.text.trim().isNotEmpty)
            'ciospProtocol': _ciospProtocolCtrl.text.trim(),
          if (_victimNameCtrl.text.trim().isNotEmpty)
            'victimName': _victimNameCtrl.text.trim(),
          if (_victimAgeCtrl.text.trim().isNotEmpty)
            'victimAge': _victimAgeCtrl.text.trim(),
          if (_victimConditionCtrl.text.trim().isNotEmpty)
            'victimCondition': _victimConditionCtrl.text.trim(),
        };
        await widget.syncService!.enqueueOccurrence(body);
        if (!mounted) return;
        widget.onCreated?.call();
        Navigator.of(context).pop();
        return;
      }
      setState(() {
        _saving = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _warnDuplicates(List<DuplicateCandidate> duplicates) async {
    if (!mounted) return;
    await showDialog<void>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: Colors.white,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
        title: const Text(
          'Possível duplicidade',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'A ocorrência foi registrada. Encontrei registros próximos que podem ser o mesmo atendimento:',
              style: TextStyle(fontSize: 13, height: 1.4),
            ),
            const SizedBox(height: 10),
            for (final duplicate in duplicates)
              Padding(
                padding: const EdgeInsets.only(bottom: 6),
                child: Text(
                  '${duplicate.number == null ? duplicate.kind : '#${duplicate.number}'}'
                  ' · ${duplicate.origin} · ${formatDistance(duplicate.distanceMeters)}',
                  style: const TextStyle(fontSize: 12.5, fontWeight: FontWeight.w600),
                ),
              ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(),
            child: const Text('Entendi'),
          ),
        ],
      ),
    );
  }

  static String _uuidV4() {
    final random = Random.secure();
    final bytes = List<int>.generate(16, (_) => random.nextInt(256));
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    final hex = bytes.map((b) => b.toRadixString(16).padLeft(2, '0')).join();
    return '${hex.substring(0, 8)}-${hex.substring(8, 12)}-'
        '${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}';
  }

  @override
  Widget build(BuildContext context) {
    return FractionallySizedBox(
      heightFactor: 0.94,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 12, 8),
            child: Row(
              children: [
                const Expanded(
                  child: Text(
                    'Registrar ocorrência',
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
              padding: const EdgeInsets.fromLTRB(20, 4, 20, 28),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const Text(
                    'Use este formulário para chamados do 193, avisos de rádio ou atendimentos feitos sem chamado do SOS.',
                    style: TextStyle(
                      fontSize: 12.5,
                      height: 1.4,
                      color: AppColors.ocean700,
                    ),
                  ),
                  const SizedBox(height: 14),
                  if (_error != null) ...[
                    InfoBanner(message: _error!, tone: BannerTone.error),
                    const SizedBox(height: 10),
                  ],
                  FieldGroup(
                    label: 'Origem *',
                    child: DropdownButtonFormField<OccurrenceOrigin>(
                      initialValue: _origin,
                      isExpanded: true,
                      items: OccurrenceOrigin.manualOptions
                          .map(
                            (origin) => DropdownMenuItem(
                              value: origin,
                              child: Text(
                                origin.label,
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                          )
                          .toList(),
                      onChanged: (value) =>
                          setState(() => _origin = value ?? _origin),
                    ),
                  ),
                  const SizedBox(height: 12),
                  FieldGroup(
                    label: 'Natureza *',
                    child: DropdownButtonFormField<OccurrenceNature>(
                      initialValue: _nature,
                      isExpanded: true,
                      items: OccurrenceNature.values
                          .map(
                            (nature) => DropdownMenuItem(
                              value: nature,
                              child: Text(nature.label,
                                  overflow: TextOverflow.ellipsis),
                            ),
                          )
                          .toList(),
                      onChanged: (value) =>
                          setState(() => _nature = value ?? _nature),
                    ),
                  ),
                  const SizedBox(height: 12),
                  FieldGroup(
                    label: 'Data e hora do fato *',
                    child: OutlinedButton.icon(
                      onPressed: _pickDateTime,
                      style: OutlinedButton.styleFrom(
                        alignment: Alignment.centerLeft,
                        padding: const EdgeInsets.symmetric(
                            horizontal: 14, vertical: 14),
                      ),
                      icon: const Icon(Icons.event_rounded, size: 18),
                      label: Text(formatFullDateTime(_occurredAt.toIso8601String())),
                    ),
                  ),
                  const SizedBox(height: 12),
                  if (widget.beaches.isNotEmpty)
                    FieldGroup(
                      label: 'Praia (obrigatória sem GPS)',
                      child: DropdownButtonFormField<String>(
                        initialValue: _beachId,
                        isExpanded: true,
                        items: [
                          const DropdownMenuItem(
                              value: null, child: Text('Não informar')),
                          ...widget.beaches.map(
                            (beach) => DropdownMenuItem(
                              value: beach.id,
                              child: Text(
                                '${beach.name} · ${beach.municipality}',
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                          ),
                        ],
                        onChanged: (value) => setState(() => _beachId = value),
                      ),
                    ),
                  const SizedBox(height: 12),
                  FieldGroup(
                    label: 'Ponto de referência',
                    child: TextField(
                      controller: _referenceCtrl,
                      maxLength: 160,
                      decoration: const InputDecoration(
                        hintText: 'Ex.: em frente ao quiosque 3',
                      ),
                    ),
                  ),
                  const SizedBox(height: 4),
                  Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: AppColors.sand50,
                      borderRadius: BorderRadius.circular(14),
                      border: Border.all(color: AppColors.sand200),
                    ),
                    child: Row(
                      children: [
                        const Icon(Icons.place_rounded,
                            size: 18, color: AppColors.ocean700),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            _latitude == null
                                ? 'Sem coordenada do aparelho'
                                : '${formatCoordinate(_latitude)}, '
                                    '${formatCoordinate(_longitude)}'
                                    ' · ${formatAccuracy(_accuracy)}',
                            style: const TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w600,
                              color: AppColors.ocean900,
                            ),
                          ),
                        ),
                        TextButton(
                          onPressed: _readingPosition ? null : _readPosition,
                          child: Text(_readingPosition ? 'Lendo…' : 'Usar GPS'),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 12),
                  FieldGroup(
                    label: 'Resumo do atendimento *',
                    child: TextField(
                      controller: _summaryCtrl,
                      minLines: 3,
                      maxLines: 6,
                      maxLength: 2000,
                      decoration: const InputDecoration(
                        hintText: 'O que aconteceu, quem atendeu e como terminou',
                      ),
                    ),
                  ),
                  const SizedBox(height: 4),
                  if (_origin != OccurrenceOrigin.fieldAttended) ...[
                    FieldGroup(
                      label: 'Protocolo do 193 / rádio',
                      child: TextField(
                        controller: _externalProtocolCtrl,
                        maxLength: 40,
                      ),
                    ),
                    const SizedBox(height: 4),
                  ],
                  FieldGroup(
                    label: 'Protocolo CIOSP',
                    child: TextField(
                      controller: _ciospProtocolCtrl,
                      maxLength: 40,
                    ),
                  ),
                  const SizedBox(height: 12),
                  FieldGroup(
                    label: 'Desfecho (deixe vazio se ainda em campo)',
                    child: DropdownButtonFormField<OccurrenceOutcome>(
                      initialValue: _outcome,
                      isExpanded: true,
                      items: [
                        const DropdownMenuItem(
                            value: null, child: Text('Ainda em atendimento')),
                        ...OccurrenceOutcome.values.map(
                          (outcome) => DropdownMenuItem(
                            value: outcome,
                            child: Text(outcome.label,
                                overflow: TextOverflow.ellipsis),
                          ),
                        ),
                      ],
                      onChanged: (value) => setState(() => _outcome = value),
                    ),
                  ),
                  const SizedBox(height: 14),
                  const SectionTitle('Vítima (opcional, dados sensíveis)'),
                  FieldGroup(
                    label: 'Nome',
                    child: TextField(
                      controller: _victimNameCtrl,
                      maxLength: 120,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Row(
                    children: [
                      SizedBox(
                        width: 110,
                        child: FieldGroup(
                          label: 'Idade',
                          child: TextField(
                            controller: _victimAgeCtrl,
                            maxLength: 20,
                          ),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: FieldGroup(
                          label: 'Condição',
                          child: TextField(
                            controller: _victimConditionCtrl,
                            maxLength: 500,
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 18),
                  SizedBox(
                    height: 50,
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
                      label: const Text('Registrar ocorrência'),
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

/// Compatibilidade: abre a ficha de uma ocorrência existente.
Future<void> openOccurrence(
  BuildContext context, {
  required OperatorApi api,
  required String occurrenceId,
}) {
  return showOccurrenceSheet(context, api: api, occurrenceId: occurrenceId);
}
