import 'package:mobile/core/models/public_models.dart';

/// Pedido de foco vindo de outra aba (Praias, busca ou ficha da praia).
///
/// O `token` garante que o mapa reaja a pedidos repetidos para a mesma praia
/// (ex.: tocar duas vezes no mesmo setor).
class MapFocusRequest {
  const MapFocusRequest({
    required this.beach,
    this.sectorId,
    required this.token,
  });

  final BeachSummary beach;
  final String? sectorId;
  final int token;
}
