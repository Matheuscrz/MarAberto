import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/network/api_client.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/auth/auth_controller.dart';
import 'package:mobile/features/auth/login_page.dart';
import 'package:mobile/features/auth/session_storage.dart';

String _buildJwt({required DateTime exp}) {
  String encode(Map<String, dynamic> map) =>
      base64Url.encode(utf8.encode(jsonEncode(map))).replaceAll('=', '');
  final header = encode({'alg': 'HS256', 'typ': 'JWT'});
  final payload = encode({
    'sub': 'user-1',
    'exp': exp.toUtc().millisecondsSinceEpoch ~/ 1000,
  });
  return '$header.$payload.sig';
}

class _MemorySessionStorage implements SessionStorage {
  StoredSession? data;
  int clearCount = 0;

  @override
  Future<void> clear() async {
    data = null;
    clearCount++;
  }

  @override
  Future<StoredSession?> read() async => data;

  @override
  Future<void> write(StoredSession session) async {
    data = session;
  }
}

class _MemoryBiometricAccess implements BiometricAccess {
  bool enabled = false;
  bool succeeds = true;
  int authenticateCount = 0;

  @override
  Future<bool> isAvailable() async => true;

  @override
  Future<bool> isEnabled() async => enabled;

  @override
  Future<void> setEnabled(bool value) async {
    enabled = value;
  }

  @override
  Future<bool> authenticate({required String reason}) async {
    authenticateCount++;
    return succeeds;
  }
}

class _FakeAuthApi extends OperatorApi {
  _FakeAuthApi() : super(client: ApiClient(baseUrl: 'http://localhost:8080'));

  bool requireMfa = false;
  bool throwOnMe401 = false;
  String role = 'LIFEGUARD';
  String? lastResetEmail;
  bool lastTrustDevice = false;

  @override
  Future<bool> passwordResetEnabled() async => true;

  @override
  Future<Map<String, dynamic>> login({
    required String identifier,
    required String password,
  }) async {
    if (requireMfa) {
      return {'mfaRequired': true, 'mfaChallengeToken': 'challenge-123'};
    }
    return {
      'accessToken': _buildJwt(
        exp: DateTime.now().toUtc().add(const Duration(hours: 2)),
      ),
      'user': {
        'id': 'op-1',
        'name': 'Ana Costa',
        'role': role,
        'badgeNumber': 'GV-101',
        'mustChangePassword': false,
        'email': 'ana@maraberto.org',
        'mfaEnabled': false,
      },
    };
  }

  @override
  Future<Map<String, dynamic>> verifyMfa({
    required String challengeToken,
    required String code,
    bool trustDevice = false,
  }) async {
    lastTrustDevice = trustDevice;
    return {
      'accessToken': _buildJwt(
        exp: DateTime.now().toUtc().add(const Duration(hours: 2)),
      ),
      'user': {
        'id': 'op-1',
        'name': 'Ana Costa',
        'role': 'LIFEGUARD',
        'badgeNumber': 'GV-101',
        'mustChangePassword': false,
        'email': 'ana@maraberto.org',
        'mfaEnabled': true,
      },
    };
  }

  @override
  Future<OperatorUser> me() async {
    if (throwOnMe401) {
      client.onUnauthorized?.call();
      throw ApiException(statusCode: 401, message: 'Sessão expirada');
    }
    return const OperatorUser(
      id: 'op-1',
      name: 'Ana Costa',
      role: 'LIFEGUARD',
      badgeNumber: 'GV-101',
      mustChangePassword: false,
      email: 'ana@maraberto.org',
      mfaEnabled: true,
    );
  }

  @override
  Future<void> requestPasswordReset(String email) async {
    lastResetEmail = email;
  }

  @override
  Future<void> logout() async {}
}

void main() {
  group('JWT e SessionStorage', () {
    test('parseJwtExpiry e isJwtActive validam expiração', () {
      final valid = _buildJwt(
        exp: DateTime.now().toUtc().add(const Duration(minutes: 10)),
      );
      final expired = _buildJwt(
        exp: DateTime.now().toUtc().subtract(const Duration(minutes: 1)),
      );

      expect(parseJwtExpiry(valid), isNotNull);
      expect(isJwtActive(valid), isTrue);
      expect(isJwtActive(expired), isFalse);
      expect(isJwtActive('token-invalido'), isFalse);
    });

    test(
      'AuthController salva login no storage e restaura sessão válida',
      () async {
        final storage = _MemorySessionStorage();
        final api = _FakeAuthApi();
        final auth = AuthController(api: api, storage: storage);

        final logged = await auth.login(
          identifier: 'ana@maraberto.org',
          password: 'secret',
        );
        expect(logged, isTrue);
        expect(auth.isAuthenticated, isTrue);
        expect(storage.data, isNotNull);

        // Simula reabertura do app com novo AuthController
        final restoredAuth = AuthController(api: api, storage: storage);
        final ok = await restoredAuth.restoreSession();
        expect(ok, isTrue);
        expect(restoredAuth.isAuthenticated, isTrue);
        expect(restoredAuth.user?.name, 'Ana Costa');
      },
    );

    test(
      'biometria cancelada mantém sessão salva e permite tentar de novo',
      () async {
        final storage = _MemorySessionStorage()
          ..data = StoredSession(
            accessToken: _buildJwt(
              exp: DateTime.now().toUtc().add(const Duration(hours: 1)),
            ),
            user: const OperatorUser(
              id: 'op-1',
              name: 'Ana Costa',
              role: 'LIFEGUARD',
              badgeNumber: 'GV-101',
              mustChangePassword: false,
              email: 'ana@maraberto.org',
              mfaEnabled: false,
            ),
          );
        final biometric = _MemoryBiometricAccess()
          ..enabled = true
          ..succeeds = false;
        final auth = AuthController(
          api: _FakeAuthApi(),
          storage: storage,
          biometricAccess: biometric,
        );

        expect(await auth.restoreSession(), isFalse);
        expect(auth.biometricLocked, isTrue);
        expect(storage.data, isNotNull);

        biometric.succeeds = true;
        expect(await auth.restoreSession(), isTrue);
        expect(auth.biometricLocked, isFalse);
        expect(auth.session?.displayName, 'Ana Costa');
        expect(biometric.authenticateCount, 2);
      },
    );

    test('ativar biometria exige confirmação e pode ser desativada', () async {
      final biometric = _MemoryBiometricAccess();
      final auth = AuthController(
        api: _FakeAuthApi(),
        storage: _MemorySessionStorage(),
        biometricAccess: biometric,
      );
      await auth.login(identifier: 'ana@maraberto.org', password: 'secret');

      expect(await auth.setBiometricEnabled(true), isTrue);
      expect(auth.biometricEnabled, isTrue);
      expect(biometric.authenticateCount, 1);

      expect(await auth.setBiometricEnabled(false), isTrue);
      expect(auth.biometricEnabled, isFalse);
      expect(biometric.authenticateCount, 1);
    });

    test('AuthController descarta sessão expirada ou revogada (401)', () async {
      final storage = _MemorySessionStorage();
      storage.data = StoredSession(
        accessToken: _buildJwt(
          exp: DateTime.now().toUtc().subtract(const Duration(minutes: 5)),
        ),
        user: const OperatorUser(
          id: 'op-1',
          name: 'Ana',
          role: 'LIFEGUARD',
          badgeNumber: null,
          mustChangePassword: false,
          email: null,
          mfaEnabled: false,
        ),
      );
      final api = _FakeAuthApi();
      final auth = AuthController(api: api, storage: storage);
      expect(await auth.restoreSession(), isFalse);
      expect(storage.data, isNull);

      // Token válido localmente, porém revogado no backend (401 em /me)
      storage.data = StoredSession(
        accessToken: _buildJwt(
          exp: DateTime.now().toUtc().add(const Duration(hours: 1)),
        ),
        user: const OperatorUser(
          id: 'op-1',
          name: 'Ana',
          role: 'LIFEGUARD',
          badgeNumber: null,
          mustChangePassword: false,
          email: null,
          mfaEnabled: false,
        ),
      );
      api.throwOnMe401 = true;
      expect(await auth.restoreSession(), isFalse);
      expect(auth.isAuthenticated, isFalse);
      expect(storage.data, isNull);
    });
  });

  group('LoginPage', () {
    testWidgets('sessão biométrica permite tentar novamente ou usar senha', (
      tester,
    ) async {
      final storage = _MemorySessionStorage()
        ..data = StoredSession(
          accessToken: _buildJwt(
            exp: DateTime.now().toUtc().add(const Duration(hours: 1)),
          ),
          user: const OperatorUser(
            id: 'op-1',
            name: 'Ana Costa',
            role: 'LIFEGUARD',
            badgeNumber: 'GV-101',
            mustChangePassword: false,
            email: 'ana@maraberto.org',
            mfaEnabled: false,
          ),
        );
      final biometric = _MemoryBiometricAccess()
        ..enabled = true
        ..succeeds = false;
      final auth = AuthController(
        api: _FakeAuthApi(),
        storage: storage,
        biometricAccess: biometric,
      );
      await auth.restoreSession();

      await tester.pumpWidget(MaterialApp(home: LoginPage(auth: auth)));
      await tester.pumpAndSettle();
      expect(find.text('Sessão salva neste aparelho'), findsOneWidget);

      await tester.tap(find.text('Entrar com senha'));
      await tester.pumpAndSettle();
      expect(find.text('Entrar na operação'), findsOneWidget);
      expect(find.text('Entrar'), findsOneWidget);
    });

    testWidgets(
      'valida campos vazios e exibe etapa MFA com dispositivo confiável',
      (tester) async {
        final storage = _MemorySessionStorage();
        final api = _FakeAuthApi()..requireMfa = true;
        final auth = AuthController(api: api, storage: storage);

        await tester.pumpWidget(MaterialApp(home: LoginPage(auth: auth)));
        await tester.pumpAndSettle();

        // Submit vazio mostra erro
        await tester.tap(find.text('Entrar'));
        await tester.pump();
        expect(
          find.text('Informe usuário e senha para entrar.'),
          findsOneWidget,
        );

        // Preenche usuário/senha e avança para MFA
        await tester.enterText(
          find.byType(TextField).at(0),
          'ana@maraberto.org',
        );
        await tester.enterText(find.byType(TextField).at(1), 'SenhaForte123');
        await tester.tap(find.text('Entrar'));
        await tester.pumpAndSettle();

        expect(auth.mfaPending, isTrue);
        expect(find.text('000000'), findsOneWidget);

        // Marca dispositivo confiável e envia código
        await tester.tap(find.byType(CheckboxListTile));
        await tester.enterText(find.byType(TextField).first, '123456');
        await tester.tap(find.text('Confirmar código'));
        await tester.pumpAndSettle();

        expect(api.lastTrustDevice, isTrue);
        expect(auth.isAuthenticated, isTrue);
      },
    );

    testWidgets('abre diálogo de recuperação de senha e envia e-mail', (
      tester,
    ) async {
      final storage = _MemorySessionStorage();
      final api = _FakeAuthApi();
      final auth = AuthController(api: api, storage: storage);

      await tester.pumpWidget(MaterialApp(home: LoginPage(auth: auth)));
      await tester.pumpAndSettle();

      await tester.tap(find.text('Esqueci minha senha'));
      await tester.pumpAndSettle();

      expect(find.text('Recuperar senha'), findsOneWidget);
      await tester.enterText(
        find.descendant(
          of: find.byType(AlertDialog),
          matching: find.byType(TextField),
        ),
        'gv@maraberto.org',
      );
      await tester.tap(find.text('Enviar link'));
      await tester.pumpAndSettle();

      expect(api.lastResetEmail, 'gv@maraberto.org');
    });
  });
}
