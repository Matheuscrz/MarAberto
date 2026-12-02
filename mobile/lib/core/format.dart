/// Formatação pt-BR compartilhada pelo console do guarda-vidas.
library;

String _two(int value) => value.toString().padLeft(2, '0');

/// `dd/MM HH:mm` (mesmo padrão do painel web).
String formatDateTime(String? iso) {
  final date = DateTime.tryParse(iso ?? '')?.toLocal();
  if (date == null) return '—';
  return '${_two(date.day)}/${_two(date.month)} ${_two(date.hour)}:${_two(date.minute)}';
}

/// `dd/MM/yyyy HH:mm` para fichas e detalhes.
String formatFullDateTime(String? iso) {
  final date = DateTime.tryParse(iso ?? '')?.toLocal();
  if (date == null) return '—';
  return '${_two(date.day)}/${_two(date.month)}/${date.year} '
      '${_two(date.hour)}:${_two(date.minute)}';
}

String formatTime(String? iso) {
  final date = DateTime.tryParse(iso ?? '')?.toLocal();
  if (date == null) return '—';
  return '${_two(date.hour)}:${_two(date.minute)}';
}

/// `N m` até 1 km; depois `N,N km` com vírgula.
String formatDistance(double? meters) {
  if (meters == null) return '—';
  if (meters < 1000) return '${meters.round()} m';
  final km = meters / 1000;
  return '${km.toStringAsFixed(1).replaceAll('.', ',')} km';
}

String formatAccuracy(double? meters) {
  if (meters == null || meters <= 0) return 'precisão desconhecida';
  return '±${meters.round()} m';
}

/// Duração de plantão: `2h 15min` ou `45min`.
String formatDuration(Duration duration) {
  if (duration.isNegative) return '0min';
  final hours = duration.inHours;
  final minutes = duration.inMinutes.remainder(60);
  if (hours == 0) return '${minutes}min';
  return '${hours}h ${_two(minutes)}min';
}

/// "há 3 min" para badges de atualização.
String formatAgo(String? iso) {
  final date = DateTime.tryParse(iso ?? '')?.toLocal();
  if (date == null) return '—';
  final diff = DateTime.now().difference(date);
  if (diff.inSeconds < 60) return 'agora';
  if (diff.inMinutes < 60) return 'há ${diff.inMinutes} min';
  if (diff.inHours < 24) return 'há ${diff.inHours} h';
  return 'há ${diff.inDays} d';
}

/// Coordenada com 5 casas, no padrão do painel web.
String formatCoordinate(double? value) {
  if (value == null) return '—';
  return value.toStringAsFixed(5);
}

String formatIsoForApi(DateTime dateTime) =>
    dateTime.toUtc().toIso8601String();
