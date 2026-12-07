import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/config.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:url_launcher/url_launcher.dart';

/// Emergency SOS modal sheet with idempotent submission and mandatory 193 fallback (P3).
class SosSheet extends StatefulWidget {
  const SosSheet({super.key, required this.api, required this.locationService});

  final PublicApi api;
  final LocationService locationService;

  @override
  State<SosSheet> createState() => _SosSheetState();
}

class _SosSheetState extends State<SosSheet> {
  final String _clientRequestId = PublicApi.generateClientRequestId();
  bool _sending = false;
  SosResult? _sent;
  String? _error;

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
      final loc = await widget.locationService.readCurrentPosition(
        requestIfDenied: true,
      );
      if (!mounted) return;
      if (loc.position == null) {
        setState(() {
          _error =
              'Não foi possível obter sua localização. Ligue imediatamente para ${AppConfig.emergencyNumber}.';
        });
        return;
      }

      final result = await widget.api.createEmergencyCall(
        clientRequestId: _clientRequestId,
        latitude: loc.position!.latitude,
        longitude: loc.position!.longitude,
        accuracyMeters: loc.position!.accuracyMeters,
      );
      if (!mounted) return;
      setState(() {
        _sent = result;
      });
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

  @override
  Widget build(BuildContext context) {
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
                          fontWeight: FontWeight.w800,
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
            if (_sent != null) ...[
              Container(
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(
                  color: const Color(0xFFECFDF5),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: const Color(0xFFA7F3D0)),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      'Alerta enviado aos guarda-vidas próximos',
                      style: TextStyle(
                        fontWeight: FontWeight.w700,
                        color: Color(0xFF065F46),
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      'Protocolo: ${_sent!.callId.length >= 8 ? _sent!.callId.substring(0, 8) : _sent!.callId} · Status: ${_sent!.status}',
                      style: const TextStyle(
                        fontSize: 12,
                        color: Color(0xFF047857),
                      ),
                    ),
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
                  style: const TextStyle(fontWeight: FontWeight.w700),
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
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
