import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:url_launcher/url_launcher.dart';

Future<void> _openRoute(double lat, double lon) async {
  final uri = Uri.parse(
    'https://www.google.com/maps/search/?api=1&query=$lat,$lon',
  );
  await launchUrl(uri, mode: LaunchMode.externalApplication);
}

void showStationSheet(
  BuildContext context, {
  required PublicStation station,
  required PublicApi api,
}) {
  showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    isScrollControlled: true,
    builder: (ctx) => _PinDetailScaffold(
      title: station.name,
      subtitle: station.isMobile
          ? 'Base móvel ativa'
          : 'Posto fixo${station.beachName != null ? ' · ${station.beachName}' : ''}',
      badgeColor: AppColors.ocean950,
      badgeLabel: station.isMobile ? 'Base móvel' : 'Posto fixo',
      photoUrls: station.photoUrls,
      api: api,
      onOpenRoute: () => _openRoute(station.latitude, station.longitude),
    ),
  );
}

void showFlagSheet(
  BuildContext context, {
  required BeachFlagSignal signal,
  required PublicApi api,
}) {
  final subtitle = signal.sectorLabel != null
      ? '${signal.beachName} · ${signal.sectorLabel}'
      : signal.beachName;
  showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    isScrollControlled: true,
    builder: (ctx) => _PinDetailScaffold(
      title: signal.flag.label,
      subtitle: subtitle,
      badgeColor: signal.flag.color,
      badgeLabel: signal.isExpired ? 'Desatualizada' : 'Bandeira vigente',
      notes: signal.notes,
      extraInfo: signal.stationName != null
          ? 'Lançada por: ${signal.stationName}'
          : null,
      photoUrls: signal.photoUrls,
      api: api,
      onOpenRoute: () => _openRoute(signal.latitude, signal.longitude),
    ),
  );
}

void showUnmappedSignalSheet(
  BuildContext context, {
  required UnmappedSignal signal,
  required PublicApi api,
}) {
  showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    isScrollControlled: true,
    builder: (ctx) => _PinDetailScaffold(
      title: signal.flag.label,
      subtitle: 'Alerta em área ainda não mapeada',
      badgeColor: signal.flag.color,
      badgeLabel: 'Área não mapeada',
      notes: signal.notes,
      photoUrls: signal.photoUrls,
      api: api,
      onOpenRoute: () => _openRoute(signal.latitude, signal.longitude),
    ),
  );
}

void showRiskZoneSheet(
  BuildContext context, {
  required RiskZoneFeature zone,
}) {
  showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    isScrollControlled: true,
    builder: (ctx) => SafeArea(
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.of(ctx).size.height * 0.75,
        ),
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(22, 4, 22, 24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Align(
                alignment: Alignment.centerLeft,
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 10,
                    vertical: 4,
                  ),
                  decoration: BoxDecoration(
                    color: zone.strokeColor,
                    borderRadius: BorderRadius.circular(6),
                  ),
                  child: Text(
                    '${zone.severity} · ${zone.kind == 'PERMANENT' ? 'Permanente' : 'Temporária'}',
                    style: const TextStyle(
                      color: Colors.white,
                      fontWeight: FontWeight.w600,
                      fontSize: 11,
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 12),
              Text(
                zone.name,
                style: const TextStyle(
                  fontSize: 19,
                  fontWeight: FontWeight.w600,
                  color: AppColors.ocean950,
                ),
              ),
              if (zone.description != null && zone.description!.isNotEmpty) ...[
                const SizedBox(height: 8),
                Text(
                  zone.description!,
                  style: const TextStyle(
                    fontSize: 14,
                    height: 1.45,
                    color: AppColors.ocean800,
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    ),
  );
}

class _PinDetailScaffold extends StatelessWidget {
  const _PinDetailScaffold({
    required this.title,
    required this.subtitle,
    required this.badgeColor,
    required this.badgeLabel,
    required this.photoUrls,
    required this.api,
    required this.onOpenRoute,
    this.notes,
    this.extraInfo,
  });

  final String title;
  final String subtitle;
  final Color badgeColor;
  final String badgeLabel;
  final String? notes;
  final String? extraInfo;
  final List<String> photoUrls;
  final PublicApi api;
  final VoidCallback onOpenRoute;

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      child: SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Align(
              alignment: Alignment.centerLeft,
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                decoration: BoxDecoration(
                  color: badgeColor,
                  borderRadius: BorderRadius.circular(6),
                ),
                child: Text(
                  badgeLabel,
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 11,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ),
            const SizedBox(height: 10),
            Text(
              title,
              style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w600),
            ),
            const SizedBox(height: 4),
            Text(
              subtitle,
              style: const TextStyle(fontSize: 13, color: Colors.black54),
            ),
            if (extraInfo != null) ...[
              const SizedBox(height: 6),
              Text(extraInfo!, style: const TextStyle(fontSize: 12)),
            ],
            if (notes != null && notes!.trim().isNotEmpty) ...[
              const SizedBox(height: 10),
              Text(notes!, style: const TextStyle(fontSize: 14)),
            ],
            if (photoUrls.isNotEmpty) ...[
              const SizedBox(height: 14),
              SizedBox(
                height: 170,
                child: ListView.separated(
                  scrollDirection: Axis.horizontal,
                  itemCount: photoUrls.length,
                  separatorBuilder: (_, _) => const SizedBox(width: 10),
                  itemBuilder: (_, index) {
                    final url = api.resolveMediaUrl(photoUrls[index]).toString();
                    return GestureDetector(
                      onTap: () => showDialog<void>(
                        context: context,
                        builder: (dCtx) => Dialog.fullscreen(
                          backgroundColor: Colors.black,
                          child: Stack(
                            children: [
                              Center(
                                child: InteractiveViewer(
                                  child: Image.network(
                                    url,
                                    fit: BoxFit.contain,
                                    cacheWidth: (MediaQuery.sizeOf(dCtx).width *
                                            MediaQuery.devicePixelRatioOf(dCtx))
                                        .round()
                                        .clamp(1080, 2048),
                                    errorBuilder: (_, _, _) => const Icon(
                                      Icons.broken_image_outlined,
                                      color: Colors.white54,
                                      size: 48,
                                    ),
                                  ),
                                ),
                              ),
                              Positioned(
                                top: 16,
                                right: 16,
                                child: IconButton(
                                  onPressed: () => Navigator.of(dCtx).pop(),
                                  style: IconButton.styleFrom(
                                    backgroundColor: Colors.black54,
                                  ),
                                  icon: const Icon(
                                    Icons.close_rounded,
                                    color: Colors.white,
                                  ),
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                      child: ClipRRect(
                        borderRadius: BorderRadius.circular(18),
                        child: Image.network(
                          url,
                          width: 240,
                          height: 170,
                          cacheWidth: 480,
                          cacheHeight: 340,
                          fit: BoxFit.cover,
                          loadingBuilder: (context, child, progress) {
                            if (progress == null) return child;
                            return Container(
                              width: 240,
                              height: 170,
                              color: AppColors.ocean50,
                              alignment: Alignment.center,
                              child: const CircularProgressIndicator(
                                strokeWidth: 2,
                              ),
                            );
                          },
                          errorBuilder: (_, _, _) => Container(
                            width: 240,
                            height: 170,
                            color: AppColors.ocean50,
                            alignment: Alignment.center,
                            child: const Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                Icon(
                                  Icons.broken_image_outlined,
                                  color: AppColors.ocean500,
                                ),
                                SizedBox(height: 4),
                                Text(
                                  'Imagem indisponível',
                                  style: TextStyle(
                                    fontSize: 11,
                                    color: AppColors.ocean600,
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    );
                  },
                ),
              ),
            ],
            const SizedBox(height: 16),
            FilledButton.icon(
              onPressed: onOpenRoute,
              style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(48)),
              icon: const Icon(Icons.directions_rounded),
              label: const Text('Abrir rota no mapa'),
            ),
          ],
        ),
      ),
    );
  }
}
