import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/app.dart';
import 'package:mobile/core/notifications/push_service.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await PushService.instance.bootstrap();
  runApp(const MarAbertoApp());
}
