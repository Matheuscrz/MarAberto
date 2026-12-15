import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/app.dart';
import 'package:mobile/core/notifications/push_service.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const MarAbertoApp());
  WidgetsBinding.instance.addPostFrameCallback((_) {
    unawaited(PushService.instance.bootstrap());
  });
}
