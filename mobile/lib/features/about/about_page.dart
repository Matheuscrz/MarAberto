import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/config.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/features/auth/auth_controller.dart';
import 'package:mobile/features/beaches/occupancy_sampler.dart';
import 'package:url_launcher/url_launcher.dart';

/// Account, operator login entry, occupancy consent toggle, and legal notices.
class AboutPage extends StatelessWidget {
  const AboutPage({
    super.key,
    required this.authController,
    required this.occupancySampler,
    required this.onOpenLogin,
  });

  final AuthController authController;
  final OccupancySampler occupancySampler;
  final VoidCallback onOpenLogin;

  Future<void> _call193() async {
    final uri = Uri(scheme: 'tel', path: AppConfig.emergencyNumber);
    await launchUrl(uri, mode: LaunchMode.externalApplication);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsets.fromLTRB(20, 16, 20, 28),
          children: [
            const Text(
              'Conta e ajustes',
              style: TextStyle(
                fontSize: 26,
                fontWeight: FontWeight.w800,
                color: AppColors.ocean950,
                letterSpacing: -0.6,
              ),
            ),
            const SizedBox(height: 2),
            const Text(
              'Acesso operacional, privacidade e emergência',
              style: TextStyle(fontSize: 13, color: AppColors.ocean700),
            ),
            const SizedBox(height: 18),

            // Operator login / profile card
            ListenableBuilder(
              listenable: authController,
              builder: (context, _) {
                final session = authController.session;
                return Container(
                  decoration: BoxDecoration(
                    color: Colors.white,
                    borderRadius: BorderRadius.circular(22),
                    boxShadow: AppColors.softShadow,
                  ),
                  child: Material(
                    color: Colors.transparent,
                    borderRadius: BorderRadius.circular(22),
                    child: InkWell(
                      borderRadius: BorderRadius.circular(22),
                      onTap: onOpenLogin,
                      child: Padding(
                        padding: const EdgeInsets.all(18),
                        child: Row(
                          children: [
                            CircleAvatar(
                              radius: 24,
                              backgroundColor: session != null
                                  ? AppColors.ocean950
                                  : AppColors.ocean50,
                              child: session != null
                                  ? Text(
                                      session.initials,
                                      style: const TextStyle(
                                        fontWeight: FontWeight.w800,
                                        color: Colors.white,
                                      ),
                                    )
                                  : const Icon(
                                      Icons.login_rounded,
                                      color: AppColors.ocean700,
                                    ),
                            ),
                            const SizedBox(width: 14),
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    session != null
                                        ? session.displayName
                                        : 'Entrar na operação',
                                    style: const TextStyle(
                                      fontSize: 16,
                                      fontWeight: FontWeight.w800,
                                      color: AppColors.ocean950,
                                    ),
                                  ),
                                  const SizedBox(height: 2),
                                  Text(
                                    session != null
                                        ? '${session.roleLabel} · @${session.username}'
                                        : 'Acesso para guarda-vidas (central e admin via web)',
                                    style: const TextStyle(
                                      fontSize: 13,
                                      color: AppColors.ocean700,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                            const Icon(
                              Icons.chevron_right_rounded,
                              color: AppColors.ocean500,
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                );
              },
            ),
            const SizedBox(height: 14),

            // Occupancy auto-collection toggle
            ListenableBuilder(
              listenable: occupancySampler,
              builder: (context, _) {
                return Container(
                  padding: const EdgeInsets.all(18),
                  decoration: BoxDecoration(
                    color: Colors.white,
                    borderRadius: BorderRadius.circular(22),
                    boxShadow: AppColors.softShadow,
                  ),
                  child: Row(
                    children: [
                      Container(
                        padding: const EdgeInsets.all(10),
                        decoration: BoxDecoration(
                          color: AppColors.ocean50,
                          borderRadius: BorderRadius.circular(14),
                        ),
                        child: const Icon(
                          Icons.groups_rounded,
                          color: AppColors.ocean700,
                          size: 22,
                        ),
                      ),
                      const SizedBox(width: 14),
                      const Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'Coleta anônima de ocupação',
                              style: TextStyle(
                                fontSize: 15,
                                fontWeight: FontWeight.w800,
                                color: AppColors.ocean950,
                              ),
                            ),
                            SizedBox(height: 2),
                            Text(
                              'Envia 1 amostra automática a cada 15 min enquanto o app estiver aberto.',
                              style: TextStyle(
                                fontSize: 12,
                                color: AppColors.ocean700,
                              ),
                            ),
                          ],
                        ),
                      ),
                      Switch.adaptive(
                        value: occupancySampler.consentGranted,
                        activeTrackColor: AppColors.ocean600,
                        onChanged: (v) => occupancySampler.setConsent(v),
                      ),
                    ],
                  ),
                );
              },
            ),
            const SizedBox(height: 14),

            // 193 emergency notice
            Container(
              padding: const EdgeInsets.all(18),
              decoration: BoxDecoration(
                color: AppColors.coral50,
                borderRadius: BorderRadius.circular(22),
                border: Border.all(color: AppColors.coral200),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Container(
                        padding: const EdgeInsets.all(8),
                        decoration: BoxDecoration(
                          color: AppColors.coral100,
                          borderRadius: BorderRadius.circular(12),
                        ),
                        child: const Icon(
                          Icons.emergency_rounded,
                          color: AppColors.coral600,
                          size: 20,
                        ),
                      ),
                      const SizedBox(width: 10),
                      const Expanded(
                        child: Text(
                          'Aviso importante de emergência',
                          style: TextStyle(
                            fontSize: 15,
                            fontWeight: FontWeight.w800,
                            color: AppColors.coral900,
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 10),
                  Text(
                    'O MarAberto é uma ferramenta de apoio operacional e prevenção. '
                    'Ele NÃO substitui o acionamento oficial pelo ${AppConfig.emergencyNumber} (Corpo de Bombeiros).',
                    style: const TextStyle(
                      fontSize: 13,
                      height: 1.45,
                      color: AppColors.coral900,
                    ),
                  ),
                  const SizedBox(height: 14),
                  SizedBox(
                    height: 46,
                    child: FilledButton.icon(
                      onPressed: _call193,
                      style: FilledButton.styleFrom(
                        backgroundColor: AppColors.coral600,
                        foregroundColor: Colors.white,
                      ),
                      icon: const Icon(Icons.call_rounded, size: 18),
                      label: Text('Ligar ${AppConfig.emergencyNumber} agora'),
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 14),

            // Privacy summary
            Container(
              padding: const EdgeInsets.all(18),
              decoration: BoxDecoration(
                color: Colors.white,
                borderRadius: BorderRadius.circular(22),
                boxShadow: AppColors.softShadow,
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Container(
                        padding: const EdgeInsets.all(8),
                        decoration: BoxDecoration(
                          color: AppColors.ocean50,
                          borderRadius: BorderRadius.circular(12),
                        ),
                        child: const Icon(
                          Icons.verified_user_rounded,
                          color: AppColors.ocean700,
                          size: 20,
                        ),
                      ),
                      const SizedBox(width: 10),
                      const Expanded(
                        child: Text(
                          'Privacidade por padrão (LGPD)',
                          style: TextStyle(
                            fontSize: 15,
                            fontWeight: FontWeight.w800,
                            color: AppColors.ocean950,
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  const _PrivacyRow(
                    text: 'Não exigimos cadastro nem CPF do banhista.',
                  ),
                  const _PrivacyRow(
                    text: 'Não armazenamos histórico de deslocamento.',
                  ),
                  const _PrivacyRow(
                    text:
                        'Sua posição é usada apenas no SOS ou para listar áreas próximas (30 km).',
                  ),
                  const _PrivacyRow(
                    text:
                        'A ocupação anônima só é exibida com k ≥ 5 pessoas.',
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _PrivacyRow extends StatelessWidget {
  const _PrivacyRow({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Padding(
            padding: EdgeInsets.only(top: 2),
            child: Icon(
              Icons.check_circle_outline_rounded,
              size: 16,
              color: AppColors.ocean600,
            ),
          ),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              text,
              style: const TextStyle(
                fontSize: 13,
                height: 1.4,
                color: AppColors.ocean900,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
