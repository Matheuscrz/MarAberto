import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/core/location/shift_lease_service.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('org.maraberto.app/window_security');
  final calls = <MethodCall>[];

  setUp(() {
    calls.clear();
    debugDefaultTargetPlatformOverride = TargetPlatform.android;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          calls.add(call);
          return true;
        });
  });

  tearDown(() async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
    debugDefaultTargetPlatformOverride = null;
  });

  test('WindowSecurity.setSecure mantém FLAG_SECURE ativo até fechar todos os escopos', () async {
    await WindowSecurity.setSecure(true);
    await WindowSecurity.setSecure(true);
    await WindowSecurity.setSecure(false);
    await WindowSecurity.setSecure(false);

    expect(calls.length, 4);
    expect(calls[0].method, 'setSecure');
    expect(calls[0].arguments, {'enabled': true});
    expect(calls[1].arguments, {'enabled': true});
    // Enquanto o primeiro escopo ainda estiver aberto, permanece true.
    expect(calls[2].arguments, {'enabled': true});
    // Só desativa quando o último escopo fecha.
    expect(calls[3].arguments, {'enabled': false});
  });

  test('WindowSecurity.copySensitive invoca canal nativo com label e texto', () async {
    await WindowSecurity.copySensitive(
      'JBSWY3DPEHPK3PXP',
      label: 'Chave secreta MFA',
    );

    expect(calls.length, 1);
    expect(calls.single.method, 'copySensitive');
    expect(calls.single.arguments, {
      'text': 'JBSWY3DPEHPK3PXP',
      'label': 'Chave secreta MFA',
    });
  });
}
