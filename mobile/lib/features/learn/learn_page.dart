import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:url_launcher/url_launcher.dart';

/// Educational hub with backend CMS content + offline prevention guides (RF05 / RNF02).
class LearnPage extends StatefulWidget {
  const LearnPage({super.key, required this.api});

  final PublicApi api;

  @override
  State<LearnPage> createState() => _LearnPageState();
}

class _LearnPageState extends State<LearnPage> {
  List<EducationalContentItem> _items = const [];
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final loaded = await widget.api.fetchPublicContent();
      if (!mounted) return;
      setState(() => _items = loaded);
    } catch (_) {
      // Offline fallback: embedded safety guides remain visible.
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  static final RegExp _youtubeIdPattern = RegExp(r'^[a-zA-Z0-9_-]{11}$');

  Future<void> _openYoutube(String youtubeId) async {
    if (!_youtubeIdPattern.hasMatch(youtubeId)) return;
    final uri = Uri.https('www.youtube.com', '/watch', {'v': youtubeId});
    await launchUrl(uri, mode: LaunchMode.externalApplication);
  }

  Future<void> _openExternal(String url) async {
    final uri = Uri.tryParse(url);
    if (uri != null && uri.scheme == 'https') {
      await launchUrl(uri, mode: LaunchMode.externalApplication);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        child: RefreshIndicator(
          onRefresh: _load,
          child: ListView(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 24),
            children: [
              const Text(
                'Aprender e prevenir',
                style: TextStyle(
                  fontSize: 24,
                  fontWeight: FontWeight.w600,
                  color: AppColors.ocean950,
                ),
              ),
              const SizedBox(height: 2),
              const Text(
                'Orientações práticas e guias offline de segurança',
                style: TextStyle(fontSize: 13, color: AppColors.ocean700),
              ),
              const SizedBox(height: 16),
              Container(
                padding: const EdgeInsets.all(16),
                decoration: BoxDecoration(
                  color: Colors.white,
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(color: AppColors.ocean100),
                ),
                child: Row(
                  children: [
                    Container(
                      width: 40,
                      height: 40,
                      decoration: BoxDecoration(
                        color: AppColors.ocean50,
                        borderRadius: BorderRadius.circular(10),
                      ),
                      child: const Icon(
                        Icons.health_and_safety_rounded,
                        color: AppColors.ocean700,
                        size: 22,
                      ),
                    ),
                    const SizedBox(width: 12),
                    const Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            'Guias offline',
                            style: TextStyle(
                              fontSize: 15,
                              fontWeight: FontWeight.w600,
                              color: AppColors.ocean950,
                            ),
                          ),
                          SizedBox(height: 2),
                          Text(
                            'Acesse as orientações mesmo sem sinal na praia.',
                            style: TextStyle(
                              fontSize: 13,
                              height: 1.35,
                              color: AppColors.ocean700,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 16),
              if (_loading)
                const Padding(
                  padding: EdgeInsets.symmetric(vertical: 16),
                  child: Center(child: CircularProgressIndicator()),
                ),
              if (_items.isNotEmpty) ...[
                const Text(
                  'Vídeos e orientações',
                  style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                    color: AppColors.ocean900,
                  ),
                ),
                const SizedBox(height: 10),
                ..._items.map(
                  (item) => _ContentCard(
                    item: item,
                    onWatchVideo: item.youtubeId != null
                        ? () => _openYoutube(item.youtubeId!)
                        : null,
                    onOpenLink: item.externalUrl != null
                        ? () => _openExternal(item.externalUrl!)
                        : null,
                  ),
                ),
                const SizedBox(height: 16),
              ],
              const Text(
                'Guia rápido offline',
                style: TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                  color: AppColors.ocean900,
                ),
              ),
              const SizedBox(height: 10),
              const _OfflineGuideCard(
                icon: Icons.waves_rounded,
                title: 'Corrente de retorno (valas)',
                body: 'Se for puxado para o fundo, não nade contra a correnteza. Flutue, mantenha a calma e nade paralelamente à faixa de areia até sair da corrente.',
              ),
              const _OfflineGuideCard(
                icon: Icons.water_rounded,
                title: 'Foz de rio e pedrais',
                body: 'Áreas com mudança brusca de profundidade e repuxo forte. Evite entrar próximo a encontros de rio com o mar e pedras molhadas.',
              ),
              const _OfflineGuideCard(
                icon: Icons.flag_rounded,
                title: 'Significado das bandeiras',
                body: 'Verde: mar calmo · Amarela: atenção · Vermelha: alto risco · Roxa: presença de água-viva/fauna · Preta: área interditada.',
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _ContentCard extends StatelessWidget {
  const _ContentCard({required this.item, this.onWatchVideo, this.onOpenLink});

  final EducationalContentItem item;
  final VoidCallback? onWatchVideo;
  final VoidCallback? onOpenLink;

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      clipBehavior: Clip.antiAlias,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (item.youtubeId != null &&
              _LearnPageState._youtubeIdPattern.hasMatch(item.youtubeId!))
            InkWell(
              onTap: onWatchVideo,
              child: Stack(
                alignment: Alignment.center,
                children: [
                  Image.network(
                    'https://i.ytimg.com/vi/${item.youtubeId}/hqdefault.jpg',
                    height: 170,
                    cacheHeight: 340,
                    width: double.infinity,
                    fit: BoxFit.cover,
                    errorBuilder: (_, _, _) => Container(
                      height: 170,
                      color: const Color(0xFF0A2540),
                      alignment: Alignment.center,
                      child: const Icon(
                        Icons.play_circle_outline_rounded,
                        color: Colors.white,
                        size: 56,
                      ),
                    ),
                  ),
                  Container(
                    padding: const EdgeInsets.all(10),
                    decoration: const BoxDecoration(
                      color: Colors.black54,
                      shape: BoxShape.circle,
                    ),
                    child: const Icon(
                      Icons.play_arrow_rounded,
                      color: Colors.white,
                      size: 36,
                    ),
                  ),
                ],
              ),
            ),
          Padding(
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  item.title,
                  style: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                  ),
                ),
                if (item.summary != null && item.summary!.isNotEmpty) ...[
                  const SizedBox(height: 4),
                  Text(
                    item.summary!,
                    style: const TextStyle(fontSize: 13, color: Colors.black87),
                  ),
                ],
                if (onOpenLink != null) ...[
                  const SizedBox(height: 8),
                  TextButton.icon(
                    onPressed: onOpenLink,
                    icon: const Icon(Icons.open_in_new_rounded, size: 16),
                    label: const Text('Abrir material'),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _OfflineGuideCard extends StatelessWidget {
  const _OfflineGuideCard({
    required this.icon,
    required this.title,
    required this.body,
  });

  final IconData icon;
  final String title;
  final String body;

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: const EdgeInsets.only(bottom: 10),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Container(
              padding: const EdgeInsets.all(9),
              decoration: BoxDecoration(
                color: AppColors.ocean50,
                borderRadius: BorderRadius.circular(12),
              ),
              child: Icon(icon, size: 20, color: AppColors.ocean700),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    title,
                    style: const TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w600,
                      color: AppColors.ocean950,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    body,
                    style: const TextStyle(
                      fontSize: 13,
                      height: 1.4,
                      color: AppColors.ocean800,
                    ),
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
