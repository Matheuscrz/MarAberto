import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/features/map/map_controller.dart';

/// Lists bathing areas within 30 km in a modern Nubank/Mercado Pago card layout.
class BeachesPage extends StatefulWidget {
  const BeachesPage({
    super.key,
    required this.mapController,
    required this.onOpenOnMap,
  });

  final PublicMapController mapController;

  /// Abre a praia (ou o setor) na aba Explorar com os polígonos destacados.
  final void Function(BeachSummary beach, {String? sectorId}) onOpenOnMap;

  @override
  State<BeachesPage> createState() => _BeachesPageState();
}

class _BeachesPageState extends State<BeachesPage> {
  String _query = '';

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        child: ListenableBuilder(
          listenable: widget.mapController,
          builder: (context, _) {
            final beaches = widget.mapController.nearbyBeaches.where((b) {
              if (_query.trim().isEmpty) return true;
              final q = _query.trim().toLowerCase();
              return b.name.toLowerCase().contains(q) ||
                  b.municipality.toLowerCase().contains(q);
            }).toList();

            return Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Padding(
                  padding: const EdgeInsets.fromLTRB(20, 16, 20, 12),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      const Text(
                        'Áreas de banho',
                        style: TextStyle(
                          fontSize: 26,
                          fontWeight: FontWeight.w800,
                          color: AppColors.ocean950,
                          letterSpacing: -0.6,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        'Praias, rios e barragens num raio de 30 km',
                        style: const TextStyle(
                          fontSize: 13,
                          color: AppColors.ocean700,
                        ),
                      ),
                      const SizedBox(height: 14),
                      Container(
                        decoration: BoxDecoration(
                          borderRadius: BorderRadius.circular(18),
                          boxShadow: AppColors.softShadow,
                        ),
                        child: TextField(
                          decoration: const InputDecoration(
                            prefixIcon: Icon(
                              Icons.search_rounded,
                              color: AppColors.ocean600,
                            ),
                            hintText: 'Buscar praia, rio ou município...',
                          ),
                          onChanged: (value) => setState(() => _query = value),
                        ),
                      ),
                    ],
                  ),
                ),
                Expanded(
                  child: widget.mapController.position == null
                      ? Center(
                          child: Padding(
                            padding: const EdgeInsets.all(20),
                            child: Container(
                              padding: const EdgeInsets.all(24),
                              decoration: BoxDecoration(
                                color: Colors.white,
                                borderRadius: BorderRadius.circular(24),
                                boxShadow: AppColors.softShadow,
                              ),
                              child: Column(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Container(
                                    padding: const EdgeInsets.all(14),
                                    decoration: BoxDecoration(
                                      color: AppColors.ocean50,
                                      borderRadius: BorderRadius.circular(18),
                                    ),
                                    child: const Icon(
                                      Icons.my_location_rounded,
                                      color: AppColors.ocean700,
                                      size: 28,
                                    ),
                                  ),
                                  const SizedBox(height: 14),
                                  const Text(
                                    'Ative a localização',
                                    style: TextStyle(
                                      fontSize: 17,
                                      fontWeight: FontWeight.w800,
                                      color: AppColors.ocean950,
                                    ),
                                  ),
                                  const SizedBox(height: 6),
                                  const Text(
                                    'Sua posição é usada apenas para listar áreas próximas num raio de 30 km.',
                                    textAlign: TextAlign.center,
                                    style: TextStyle(
                                      fontSize: 13,
                                      height: 1.4,
                                      color: AppColors.ocean700,
                                    ),
                                  ),
                                  const SizedBox(height: 18),
                                  SizedBox(
                                    height: 48,
                                    child: FilledButton.icon(
                                      onPressed: () => widget.mapController
                                          .refresh(requestPermission: true),
                                      icon: const Icon(
                                        Icons.my_location_rounded,
                                        size: 18,
                                      ),
                                      label: const Text('Permitir localização'),
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        )
                      : beaches.isEmpty
                          ? const Center(
                              child: Padding(
                                padding: EdgeInsets.all(24),
                                child: Text(
                                  'Nenhuma área de banho encontrada neste raio.',
                                  textAlign: TextAlign.center,
                                  style: TextStyle(
                                    color: AppColors.ocean700,
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                              ),
                            )
                          : RefreshIndicator(
                              onRefresh: () => widget.mapController.refresh(),
                              child: ListView.separated(
                                padding:
                                    const EdgeInsets.fromLTRB(20, 4, 20, 24),
                                itemCount: beaches.length,
                                separatorBuilder: (_, _) =>
                                    const SizedBox(height: 12),
                                itemBuilder: (context, index) {
                                  final b = beaches[index];
                                  return _BeachCard(
                                    beach: b,
                                    onTap: () => widget.onOpenOnMap(b),
                                  );
                                },
                              ),
                            ),
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}

class _BeachCard extends StatelessWidget {
  const _BeachCard({required this.beach, required this.onTap});

  final BeachSummary beach;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final km = (beach.distanceMeters / 1000).toStringAsFixed(1);
    return Container(
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(20),
        boxShadow: AppColors.softShadow,
      ),
      child: Material(
        color: Colors.transparent,
        borderRadius: BorderRadius.circular(20),
        child: InkWell(
          borderRadius: BorderRadius.circular(20),
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Row(
              children: [
                Container(
                  width: 46,
                  height: 46,
                  decoration: BoxDecoration(
                    color: AppColors.ocean50,
                    borderRadius: BorderRadius.circular(14),
                  ),
                  child: const Icon(
                    Icons.waves_rounded,
                    color: AppColors.ocean700,
                    size: 24,
                  ),
                ),
                const SizedBox(width: 14),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        beach.name,
                        style: const TextStyle(
                          fontSize: 15,
                          fontWeight: FontWeight.w800,
                          color: AppColors.ocean950,
                        ),
                      ),
                      const SizedBox(height: 3),
                      Text(
                        '${beach.kindLabel} · ${beach.municipality}/${beach.stateCode}',
                        style: const TextStyle(
                          fontSize: 13,
                          color: AppColors.ocean700,
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(width: 8),
                Column(
                  crossAxisAlignment: CrossAxisAlignment.end,
                  children: [
                    Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 10,
                        vertical: 6,
                      ),
                      decoration: BoxDecoration(
                        color: AppColors.ocean50,
                        borderRadius: BorderRadius.circular(12),
                      ),
                      child: Text(
                        '$km km',
                        style: const TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w800,
                          color: AppColors.ocean800,
                        ),
                      ),
                    ),
                    const SizedBox(height: 4),
                    const Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(
                          Icons.map_outlined,
                          size: 13,
                          color: AppColors.ocean600,
                        ),
                        SizedBox(width: 3),
                        Text(
                          'Ver no mapa',
                          style: TextStyle(
                            fontSize: 10,
                            fontWeight: FontWeight.w700,
                            color: AppColors.ocean600,
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
