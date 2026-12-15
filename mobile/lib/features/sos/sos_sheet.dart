import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/config.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:url_launcher/url_launcher.dart';

/// Emergency SOS modal sheet with fast-path GPS dispatch (<= 3 s),
/// background GPS refinement, status feedback via capability token,
/// and mandatory 193 fallback (ADR-001, RNF01).
class SosSheet extends StatefulWidget {
  const SosSheet({super.key, required this.api, required this.locationService});

  final PublicApi api;
  final LocationService locationService;

  @override
  State<SosSheet> createState() => _SosSheetState();
}

class _SosSheetState extends State<SosSheet> with WidgetsBindingObserver {
  final String _clientRequestId = PublicApi.generateClientRequestId();
  bool _sending = false;
  bool _refiningGps = false;
  SosResult? _sent;
  String? _error;
  Timer? _statusTimer;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void dispose() {
    _statusTimer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      if (_sent != null && !_sent!.isClosed) {
        _pollStatus();
        _startStatusPolling();
      }
    } else {
      _statusTimer?.cancel();
    }
  }

  Future<void> _call193() async {
    final uri = Uri(scheme: 'tel', path: AppConfig.emergencyNumber);
    await launchUrl(uri, mode: LaunchMode.externalApplication);
  }

  Future<void> _sendSos() async {
    if (_sending) return;
    setState(() {
      _sending = true;
      _error = null;
    });

    try {
      final loc = await widget.locationService.readFastPosition(
        requestIfDenied: true,
      );
      if (!mounted) return;
      if (loc.position == null) {
        setState(() {
          _error =
              'Não foi possível obter sua localização rapidamente. Ligue imediatamente para ${AppConfig.emergencyNumber}.';
        });
        return;
      }

      final initialPos = loc.position!;
      final result = await widget.api.createEmergencyCall(
        clientRequestId: _clientRequestId,
        latitude: initialPos.latitude,
        longitude: initialPos.longitude,
        accuracyMeters: initialPos.accuracyMeters,
      );
      if (!mounted) return;
      setState(() {
        _sent = result;
      });
      _startStatusPolling();
      unawaited(_refineLocationInBackground(initialPos.accuracyMeters));
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _error =
            'Falha ao enviar o alerta (${error.toString()}). Ligue imediatamente para ${AppConfig.emergencyNumber}.';
      });
    } finally {
      if (mounted) {
        setState(() {
          _sending = false;
        });
      }
    }
  }

  void _startStatusPolling() {
    _statusTimer?.cancel();
    if (_sent == null || _sent!.isClosed) return;
    _statusTimer = Timer.periodic(
      const Duration(seconds: 5),
      (_) => _pollStatus(),
    );
  }

  Future<void> _pollStatus() async {
    if (!mounted || _sent == null || _sent!.isClosed) {
      _statusTimer?.cancel();
      return;
    }
    try {
      final updated = await widget.api.fetchEmergencyCallStatus(_clientRequestId);
      if (!mounted) return;
      setState(() {
        _sent = updated;
      });
      if (updated.isClosed) {
        _statusTimer?.cancel();
      }
    } catch (_) {
      // Transient network errors will be retried on the next polling tick.
    }
  }

  Future<void> _refineLocationInBackground(double? initialAccuracy) async {
    if (!mounted || _sent == null || _sent!.isClosed) return;
    setState(() => _refiningGps = true);
    try {
      final highFix = await widget.locationService.readCurrentPosition(
        requestIfDenied: false,
      );
      if (!mounted || _sent == null || _sent!.isClosed) return;
      final refined = highFix.position;
      if (refined == null) return;
      final shouldSend = initialAccuracy == null ||
          (refined.accuracyMeters != null &&
              refined.accuracyMeters! < initialAccuracy);
      if (!shouldSend) return;

      final updated = await widget.api.refineEmergencyCallLocation(
        clientRequestId: _clientRequestId,
        latitude: refined.latitude,
        longitude: refined.longitude,
        accuracyMeters: refined.accuracyMeters,
      );
      if (!mounted) return;
      setState(() {
        _sent = updated;
      });
    } catch (_) {
      // Best-effort refinement; initial SOS is already registered.
    } finally {
      if (mounted) {
        setState(() => _refiningGps = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final sent = _sent;
    final isAcknowledged = sent?.isAcknowledged ?? false;
    final isClosed = sent?.isClosed ?? false;

    return SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(20, 16, 20, 24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                const CircleAvatar(
                  backgroundColor: Color(0xFFFEE2E2),
                  child: Icon(Icons.sos_rounded, color: Color(0xFFB91C1C)),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      const Text(
                        'Emergência na praia',
                        style: TextStyle(
                          fontSize: 18,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      Text(
                        'O MarAberto é apoio e não substitui o ${AppConfig.emergencyNumber}.',
                        style: const TextStyle(fontSize: 12, color: Colors.black54),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 16),
            if (sent != null) ...[
              Container(
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(
                  color: isAcknowledged
                      ? const Color(0xFFDCFCE7)
                      : isClosed
                          ? const Color(0xFFF1F5F9)
                          : const Color(0xFFECFDF5),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(
                    color: isAcknowledged
                        ? const Color(0xFF4ADE80)
                        : isClosed
                            ? const Color(0xFFCBD5E1)
                            : const Color(0xFFA7F3D0),
                  ),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      isAcknowledged
                          ? 'Guarda-vidas assumiu seu chamado!'
                          : isClosed
                              ? 'Atendimento encerrado'
                              : 'Alerta enviado aos guarda-vidas próximos',
                      style: TextStyle(
                        fontWeight: FontWeight.w600,
                        color: isClosed
                            ? const Color(0xFF334155)
                            : const Color(0xFF065F46),
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      'Protocolo: ${sent.callId.length >= 8 ? sent.callId.substring(0, 8) : sent.callId} · ${sent.statusLabel}',
                      style: TextStyle(
                        fontSize: 12,
                        color: isClosed
                            ? const Color(0xFF475569)
                            : const Color(0xFF047857),
                      ),
                    ),
                    if (_refiningGps) ...[
                      const SizedBox(height: 6),
                      const Text(
                        'Refinando precisão do GPS…',
                        style: TextStyle(
                          fontSize: 11.5,
                          color: Color(0xFF047857),
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(height: 12),
            ] else ...[
              if (_error != null) ...[
                Container(
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(
                    color: const Color(0xFFFEF2F2),
                    borderRadius: BorderRadius.circular(12),
                    border: Border.all(color: const Color(0xFFFECACA)),
                  ),
                  child: Text(
                    _error!,
                    style: const TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                      color: Color(0xFF991B1B),
                    ),
                  ),
                ),
                const SizedBox(height: 12),
              ],
              FilledButton.icon(
                onPressed: _sending ? null : _sendSos,
                style: FilledButton.styleFrom(
                  backgroundColor: const Color(0xFFDC2626),
                  minimumSize: const Size.fromHeight(52),
                ),
                icon: _sending
                    ? const SizedBox(
                        width: 18,
                        height: 18,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: Colors.white,
                        ),
                      )
                    : const Icon(Icons.campaign_rounded),
                label: Text(
                  _sending ? 'Enviando localização...' : 'Confirmar envio de SOS',
                  style: const TextStyle(fontWeight: FontWeight.w600),
                ),
              ),
              const SizedBox(height: 10),
            ],
            OutlinedButton.icon(
              onPressed: _call193,
              style: OutlinedButton.styleFrom(
                minimumSize: const Size.fromHeight(48),
                side: const BorderSide(color: Color(0xFF0A2540)),
              ),
              icon: const Icon(Icons.phone_in_talk_rounded),
              label: Text(
                'Ligar ${AppConfig.emergencyNumber} (Bombeiros)',
                style: const TextStyle(fontWeight: FontWeight.w600),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
