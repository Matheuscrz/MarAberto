import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/config.dart';
import 'package:mobile/app/theme.dart';
import 'package:url_launcher/url_launcher.dart';

/// Aba "Sobre" dedicada ao sistema MarAberto (versão, licença open source,
/// garantias de privacidade/segurança e aviso de apoio ao 193).
class SystemAboutPage extends StatelessWidget {
  const SystemAboutPage({super.key});

  Future<void> _call193() async {
    final uri = Uri(scheme: 'tel', path: AppConfig.emergencyNumber);
    await launchUrl(uri, mode: LaunchMode.externalApplication);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 24),
          children: [
            const Text(
              'Sobre o MarAberto',
              style: TextStyle(
                fontSize: 24,
                fontWeight: FontWeight.w600,
                color: AppColors.ocean950,
              ),
            ),
            const SizedBox(height: 2),
            const Text(
              'Plataforma open source de apoio à segurança balnear',
              style: TextStyle(fontSize: 13, color: AppColors.ocean700),
            ),
            const SizedBox(height: 18),

            // Card de identidade e versão
            Container(
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                color: Colors.white,
                borderRadius: BorderRadius.circular(16),
                border: Border.all(color: AppColors.ocean100),
              ),
              child: Row(
                children: [
                  Container(
                    width: 48,
                    height: 48,
                    decoration: BoxDecoration(
                      color: AppColors.ocean50,
                      borderRadius: BorderRadius.circular(10),
                    ),
                    child: const Icon(
                      Icons.waves_rounded,
                      color: AppColors.ocean700,
                      size: 24,
                    ),
                  ),
                  const SizedBox(width: 14),
                  const Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          'MarAberto',
                          style: TextStyle(
                            fontSize: 18,
                            fontWeight: FontWeight.w600,
                            color: AppColors.ocean950,
                          ),
                        ),
                        SizedBox(height: 2),
                        Text(
                          'Versão ${AppConfig.appVersion} · Licença MIT (Open Source)',
                          style: TextStyle(
                            fontSize: 12.5,
                            fontWeight: FontWeight.w600,
                            color: AppColors.ocean700,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),

            // O que é
            _InfoCard(
              icon: Icons.info_outline_rounded,
              iconColor: AppColors.ocean700,
              iconBg: AppColors.ocean50,
              title: 'O que é o sistema',
              child: Text(
                'O MarAberto reúne bandeiramento em tempo real, postos fixos e bases móveis, '
                'zonas de risco delimitadas, estimativa anônima de ocupação e acionamento '
                'de SOS cidadão. É uma ferramenta de apoio operacional e prevenção — não '
                'substitui o ${AppConfig.emergencyNumber} (Corpo de Bombeiros) nem a orientação '
                'presencial do guarda-vidas.',
                style: const TextStyle(
                  fontSize: 13,
                  height: 1.45,
                  color: AppColors.ocean900,
                ),
              ),
            ),
            const SizedBox(height: 12),

            // Segurança e SOS
            const _InfoCard(
              icon: Icons.verified_user_rounded,
              iconColor: AppColors.emerald500,
              iconBg: Color(0xFFECFDF5),
              title: 'Compromissos de segurança',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  _BulletRow(
                    'O SOS só confirma envio após resposta do servidor.',
                  ),
                  _BulletRow(
                    'Exige conexão ativa com a internet e localização.',
                  ),
                  _BulletRow(
                    'Sessão operacional cifrada em repouso no aparelho.',
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),

            // Código aberto e privacidade
            const _InfoCard(
              icon: Icons.code_rounded,
              iconColor: AppColors.ocean700,
              iconBg: AppColors.ocean50,
              title: 'Código aberto e privacidade',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  _BulletRow(
                    'Software livre distribuído sob licença MIT (Open Source).',
                  ),
                  _BulletRow(
                    'Sem rastreadores de terceiros e sem cadastro obrigatório para banhistas.',
                  ),
                  _BulletRow(
                    'Dados operacionais protegidos com criptografia AES-256-GCM no servidor.',
                  ),
                  _BulletRow(
                    'Indicador de ocupação exibe faixa apenas com mínimo k ≥ 5.',
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),

            SizedBox(
              height: 48,
              child: FilledButton.icon(
                onPressed: _call193,
                style: FilledButton.styleFrom(
                  backgroundColor: AppColors.coral600,
                  foregroundColor: Colors.white,
                ),
                icon: const Icon(Icons.call_rounded, size: 18),
                label: Text('Emergência: ligar ${AppConfig.emergencyNumber}'),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _InfoCard extends StatelessWidget {
  const _InfoCard({
    required this.icon,
    required this.iconColor,
    required this.iconBg,
    required this.title,
    required this.child,
  });

  final IconData icon;
  final Color iconColor;
  final Color iconBg;
  final String title;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: AppColors.ocean100),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Container(
                padding: const EdgeInsets.all(8),
                decoration: BoxDecoration(
                  color: iconBg,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Icon(icon, color: iconColor, size: 20),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  title,
                  style: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                    color: AppColors.ocean950,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          child,
        ],
      ),
    );
  }
}

class _BulletRow extends StatelessWidget {
  const _BulletRow(this.text);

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
