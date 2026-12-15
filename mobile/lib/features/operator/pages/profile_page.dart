import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/format.dart';
import 'package:mobile/core/location/shift_lease_service.dart';
import 'package:mobile/core/models/operator_models.dart';
import 'package:mobile/core/services/operator_api.dart';
import 'package:mobile/features/auth/auth_controller.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Perfil e segurança do operador (espelha `/perfil`).
class ProfilePage extends StatefulWidget {
  const ProfilePage({super.key, required this.auth, required this.onLoggedOut});

  final AuthController auth;
  final VoidCallback onLoggedOut;

  @override
  State<ProfilePage> createState() => _ProfilePageState();
}

class _ProfilePageState extends State<ProfilePage> {
  OperatorApi get _api => widget.auth.api;

  List<ActiveSession> _sessions = const [];
  bool _loadingSessions = true;
  bool _busy = false;
  String? _error;
  String? _feedback;

  @override
  void initState() {
    super.initState();
    _loadSessions();
    _refreshProfile();
    unawaited(widget.auth.refreshBiometricSettings());
  }

  Future<void> _refreshProfile() async {
    try {
      await widget.auth.refreshProfile();
    } catch (_) {
      // Perfil já carregado do login; a falha não bloqueia a tela.
    }
  }

  Future<void> _loadSessions() async {
    setState(() => _loadingSessions = true);
    try {
      final sessions = await _api.sessions();
      if (!mounted) return;
      setState(() {
        _sessions = sessions;
        _loadingSessions = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _loadingSessions = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _toggleBiometricAccess(bool enabled) async {
    setState(() {
      _busy = true;
      _error = null;
      _feedback = null;
    });
    try {
      final changed = await widget.auth.setBiometricEnabled(enabled);
      if (!mounted) return;
      setState(() {
        _busy = false;
        if (changed) {
          _feedback = enabled
              ? 'O app pedirá biometria ao restaurar esta sessão neste aparelho.'
              : 'O desbloqueio biométrico foi desativado.';
        } else {
          _error = 'Biometria não confirmada. A sessão continua salva com segurança.';
        }
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = 'Não foi possível alterar o desbloqueio biométrico: $error';
      });
    }
  }

  Future<void> _setupMfa() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final setup = await _api.setupMfa();
      if (!mounted) return;
      setState(() => _busy = false);
      final codes = await showDialog<List<String>>(
        context: context,
        barrierDismissible: false,
        builder: (_) => _MfaSetupDialog(api: _api, setup: setup),
      );
      if (codes != null && codes.isNotEmpty && mounted) {
        setState(() => _feedback = 'MFA ativado neste operador.');
        await widget.auth.refreshProfile();
      }
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _disableMfa() async {
    final credentials = await showDialog<({String password, String code})>(
      context: context,
      builder: (_) => const _MfaCredentialsDialog(
        title: 'Desativar MFA',
        message: 'Confirme a senha atual e um código do autenticador. Todas as sessões serão encerradas.',
        confirmLabel: 'Desativar MFA',
        destructive: true,
      ),
    );
    if (credentials == null || !mounted) return;
    setState(() => _busy = true);
    try {
      await _api.disableMfa(
        currentPassword: credentials.password,
        code: credentials.code,
      );
      if (!mounted) return;
      await widget.auth.logout(callApi: false);
      widget.onLoggedOut();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _regenerateCodes() async {
    final credentials = await showDialog<({String password, String code})>(
      context: context,
      builder: (_) => const _MfaCredentialsDialog(
        title: 'Regenerar códigos',
        message: 'Os códigos antigos deixam de funcionar. Confirme a senha atual e um código.',
        confirmLabel: 'Regenerar',
      ),
    );
    if (credentials == null || !mounted) return;
    setState(() => _busy = true);
    try {
      final codes = await _api.regenerateRecoveryCodes(
        currentPassword: credentials.password,
        code: credentials.code,
      );
      if (!mounted) return;
      setState(() => _busy = false);
      await _showRecoveryCodes(codes);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _showRecoveryCodes(List<String> codes) async {
    await WindowSecurity.setSecure(true);
    try {
      if (!mounted) return;
      await showDialog<void>(
        context: context,
        builder: (ctx) => AlertDialog(
          backgroundColor: Colors.white,
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
          title: const Text(
            'Códigos de recuperação',
            style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
          ),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const Text(
                'Guarde estes códigos em local seguro. Cada um funciona uma única vez e não serão exibidos novamente.',
                style: TextStyle(fontSize: 13, height: 1.4),
              ),
              const SizedBox(height: 12),
              Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: AppColors.sand50,
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(color: AppColors.sand200),
                ),
                child: Text(
                  codes.join('\n'),
                  style: const TextStyle(
                    fontSize: 13,
                    height: 1.6,
                    fontWeight: FontWeight.w600,
                    fontFamily: 'monospace',
                  ),
                ),
              ),
            ],
          ),
          actions: [
            TextButton.icon(
              onPressed: () async {
                await WindowSecurity.copySensitive(
                  codes.join('\n'),
                  label: 'Códigos de recuperação MFA',
                );
                if (ctx.mounted) Navigator.of(ctx).pop();
              },
              icon: const Icon(Icons.copy_rounded, size: 16),
              label: const Text('Copiar'),
            ),
            FilledButton(
              onPressed: () => Navigator.of(ctx).pop(),
              child: const Text('Guardei os códigos'),
            ),
          ],
        ),
      );
    } finally {
      await WindowSecurity.setSecure(false);
    }
  }

  Future<void> _revokeTrustedDevices() async {
    setState(() => _busy = true);
    try {
      await _api.revokeTrustedDevices();
      if (!mounted) return;
      setState(() {
        _busy = false;
        _feedback = 'Dispositivos confiáveis revogados. O próximo login exigirá o código.';
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _revokeSession(ActiveSession session) async {
    setState(() => _busy = true);
    try {
      await _api.revokeSession(session.id);
      if (!mounted) return;
      if (session.current) {
        await widget.auth.logout(callApi: false);
        widget.onLoggedOut();
        return;
      }
      setState(() => _busy = false);
      await _loadSessions();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _revokeOthers() async {
    setState(() => _busy = true);
    try {
      await _api.revokeOtherSessions();
      if (!mounted) return;
      setState(() {
        _busy = false;
        _feedback = 'Outras sessões desconectadas.';
      });
      await _loadSessions();
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = error.toString();
      });
    }
  }

  Future<void> _changePassword() async {
    final result = await showChangePasswordSheet(context, widget.auth);
    if (result == true && mounted) {
      widget.onLoggedOut();
    }
  }

  Future<void> _logout() async {
    final confirmed = await confirmAction(
      context,
      title: 'Sair da conta',
      message: 'O plantão aberto será encerrado e você deixará de receber chamados do SOS.',
      confirmLabel: 'Sair',
      destructive: true,
    );
    if (!confirmed) return;
    try {
      await _api.closeShift();
    } catch (_) {
      // Sem plantão aberto ou já encerrado por inatividade.
    }
    await widget.auth.logout();
    widget.onLoggedOut();
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: widget.auth,
      builder: (context, _) {
        final session = widget.auth.session;
        if (session == null) {
          return const Scaffold(
            backgroundColor: AppColors.sand50,
            body: Center(child: CircularProgressIndicator()),
          );
        }
        final user = session.user;
        return OperatorPageScaffold(
          title: 'Perfil e segurança',
          subtitle: 'Conta, segundo fator e dispositivos conectados.',
          initials: session.initials,
          onOpenProfile: () {},
          onRefresh: _loadSessions,
          child: ListView(
            padding: const EdgeInsets.fromLTRB(16, 0, 16, 28),
            children: [
              if (_error != null) ...[
                InfoBanner(
                  message: _error!,
                  tone: BannerTone.error,
                  onClose: () => setState(() => _error = null),
                ),
                const SizedBox(height: 10),
              ],
              if (_feedback != null) ...[
                InfoBanner(
                  message: _feedback!,
                  tone: BannerTone.success,
                  onClose: () => setState(() => _feedback = null),
                ),
                const SizedBox(height: 10),
              ],
              Panel(
                child: Column(
                  children: [
                    CircleAvatar(
                      radius: 32,
                      backgroundColor: AppColors.ocean950,
                      child: Text(
                        session.initials,
                        style: const TextStyle(
                          fontSize: 21,
                          fontWeight: FontWeight.w600,
                          color: Colors.white,
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                    Text(
                      user.name,
                      textAlign: TextAlign.center,
                      style: const TextStyle(
                        fontSize: 18,
                        fontWeight: FontWeight.w600,
                        color: AppColors.ocean950,
                      ),
                    ),
                    const SizedBox(height: 6),
                    Wrap(
                      spacing: 6,
                      runSpacing: 6,
                      alignment: WrapAlignment.center,
                      children: [
                        StatusChip(
                          label: user.roleLabel,
                          color: AppColors.ocean700,
                        ),
                        if (user.badgeNumber != null)
                          StatusChip(
                            label: 'Matrícula ${user.badgeNumber}',
                            color: AppColors.ocean600,
                          ),
                        StatusChip(
                          label: user.mfaEnabled
                              ? 'MFA ativo'
                              : 'MFA desativado',
                          color: user.mfaEnabled
                              ? const Color(0xFF047857)
                              : const Color(0xFFB45309),
                          icon: Icons.security_rounded,
                        ),
                      ],
                    ),
                    if (user.email != null) ...[
                      const SizedBox(height: 10),
                      Text(
                        user.email!,
                        style: const TextStyle(
                          fontSize: 12.5,
                          color: AppColors.ocean700,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(height: 12),
              Panel(
                title: 'Acesso neste aparelho',
                child: SwitchListTile.adaptive(
                  value: widget.auth.biometricEnabled,
                  onChanged: _busy || !widget.auth.biometricAvailable
                      ? null
                      : _toggleBiometricAccess,
                  contentPadding: EdgeInsets.zero,
                  secondary: const Icon(
                    Icons.fingerprint_rounded,
                    color: AppColors.ocean700,
                  ),
                  title: const Text(
                    'Desbloqueio biométrico',
                    style: TextStyle(fontWeight: FontWeight.w500),
                  ),
                  subtitle: Text(
                    widget.auth.biometricAvailable
                        ? 'Usa a biometria cadastrada no Android. A sessão ainda expira no servidor.'
                        : 'Requer Android 9+ e biometria configurada no aparelho.',
                    style: const TextStyle(fontSize: 12),
                  ),
                ),
              ),
              const SizedBox(height: 12),
              Panel(
                title: 'Verificação em duas etapas (MFA)',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    if (!user.mfaEnabled) ...[
                      const Text(
                        'Proteja a conta com um código do autenticador (Google Authenticator, Authy, 1Password). Recomendado para quem usa o aparelho em campo.',
                        style: TextStyle(
                          fontSize: 12.5,
                          height: 1.4,
                          color: AppColors.ocean800,
                        ),
                      ),
                      const SizedBox(height: 12),
                      SizedBox(
                        height: 46,
                        child: FilledButton.icon(
                          onPressed: _busy ? null : _setupMfa,
                          icon: const Icon(Icons.security_rounded, size: 18),
                          label: const Text('Ativar MFA'),
                        ),
                      ),
                    ] else ...[
                      const Text(
                        'MFA ativo. Se perder o aparelho, use um código de recuperação ou o link enviado por e-mail.',
                        style: TextStyle(
                          fontSize: 12.5,
                          height: 1.4,
                          color: AppColors.ocean800,
                        ),
                      ),
                      const SizedBox(height: 12),
                      OutlinedButton.icon(
                        onPressed: _busy ? null : _revokeTrustedDevices,
                        icon: const Icon(
                          Icons.phonelink_erase_rounded,
                          size: 17,
                        ),
                        label: const Text('Revogar dispositivos confiáveis'),
                      ),
                      const SizedBox(height: 8),
                      OutlinedButton.icon(
                        onPressed: _busy ? null : _regenerateCodes,
                        icon: const Icon(Icons.refresh_rounded, size: 17),
                        label: const Text('Regenerar códigos de recuperação'),
                      ),
                      const SizedBox(height: 8),
                      OutlinedButton.icon(
                        onPressed: _busy ? null : _disableMfa,
                        style: OutlinedButton.styleFrom(
                          foregroundColor: AppColors.coral700,
                          side: const BorderSide(color: AppColors.coral200),
                        ),
                        icon: const Icon(Icons.lock_open_rounded, size: 17),
                        label: const Text('Desativar MFA'),
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(height: 12),
              Panel(
                title: 'Dispositivos conectados',
                trailing: _sessions.length > 1
                    ? TextButton(
                        onPressed: _busy ? null : _revokeOthers,
                        child: Text(
                          'Desconectar outros (${_sessions.length - 1})',
                          style: const TextStyle(fontSize: 11.5),
                        ),
                      )
                    : null,
                child: _loadingSessions
                    ? const SizedBox(
                        height: 60,
                        child: LoadingBlock(message: 'Carregando sessões…'),
                      )
                    : Column(
                        children: _sessions
                            .map(
                              (session) => _SessionTile(
                                session: session,
                                busy: _busy,
                                onRevoke: () => _revokeSession(session),
                              ),
                            )
                            .toList(),
                      ),
              ),
              const SizedBox(height: 12),
              Panel(
                title: 'Senha',
                child: OutlinedButton.icon(
                  onPressed: _changePassword,
                  icon: const Icon(Icons.password_rounded, size: 17),
                  label: const Text('Alterar senha'),
                ),
              ),
              const SizedBox(height: 16),
              SizedBox(
                height: 50,
                child: OutlinedButton.icon(
                  onPressed: _logout,
                  style: OutlinedButton.styleFrom(
                    foregroundColor: AppColors.coral700,
                    side: const BorderSide(color: AppColors.coral200),
                  ),
                  icon: const Icon(Icons.logout_rounded, size: 18),
                  label: const Text('Sair da conta'),
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}

class _SessionTile extends StatelessWidget {
  const _SessionTile({
    required this.session,
    required this.busy,
    required this.onRevoke,
  });

  final ActiveSession session;
  final bool busy;
  final VoidCallback onRevoke;

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: session.current ? AppColors.ocean50 : Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(
          color: session.current ? AppColors.ocean300 : AppColors.ocean100,
        ),
      ),
      child: Row(
        children: [
          Icon(
            session.deviceLabel.contains('Android') ||
                    session.deviceLabel.contains('iPhone')
                ? Icons.smartphone_rounded
                : Icons.computer_rounded,
            size: 20,
            color: AppColors.ocean700,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  session.current
                      ? '${session.deviceLabel} · Este dispositivo'
                      : session.deviceLabel,
                  style: TextStyle(
                    fontSize: 12.5,
                    fontWeight: FontWeight.w600,
                    color: session.current
                        ? AppColors.ocean900
                        : AppColors.ocean950,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  'Última atividade ${formatAgo(session.lastUsedAt)}',
                  style: const TextStyle(
                    fontSize: 11,
                    color: AppColors.ocean600,
                  ),
                ),
              ],
            ),
          ),
          TextButton(
            onPressed: busy ? null : onRevoke,
            style: TextButton.styleFrom(
              foregroundColor: AppColors.coral700,
              visualDensity: VisualDensity.compact,
            ),
            child: Text(session.current ? 'Sair' : 'Desconectar'),
          ),
        ],
      ),
    );
  }
}

class _MfaSetupDialog extends StatefulWidget {
  const _MfaSetupDialog({required this.api, required this.setup});

  final OperatorApi api;
  final MfaSetup setup;

  @override
  State<_MfaSetupDialog> createState() => _MfaSetupDialogState();
}

class _MfaSetupDialogState extends State<_MfaSetupDialog> {
  final _codeCtrl = TextEditingController();
  bool _busy = false;
  String? _error;
  List<String>? _codes;

  @override
  void initState() {
    super.initState();
    WindowSecurity.setSecure(true);
  }

  @override
  void dispose() {
    WindowSecurity.setSecure(false);
    _codeCtrl.dispose();
    super.dispose();
  }

  Future<void> _confirm() async {
    if (_codeCtrl.text.trim().length < 6) {
      setState(() => _error = 'Digite o código de 6 dígitos do autenticador.');
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final codes = await widget.api.confirmMfa(_codeCtrl.text);
      if (!mounted) return;
      setState(() {
        _busy = false;
        _codes = codes;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error =
            'Código inválido. Confira o relógio do aparelho e tente de novo.';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final codes = _codes;
    return AlertDialog(
      backgroundColor: Colors.white,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
      title: Text(
        codes == null ? 'Ativar MFA' : 'Códigos de recuperação',
        style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
      ),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (codes == null) ...[
              const Text(
                'Cadastre esta chave no seu autenticador:',
                style: TextStyle(fontSize: 13, color: AppColors.ocean800),
              ),
              const SizedBox(height: 10),
              Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: AppColors.sand50,
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: AppColors.sand200),
                ),
                child: SelectableText(
                  widget.setup.secret,
                  style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                    letterSpacing: 1.2,
                    fontFamily: 'monospace',
                  ),
                ),
              ),
              TextButton.icon(
                onPressed: () => WindowSecurity.copySensitive(
                  widget.setup.secret,
                  label: 'Chave secreta MFA',
                ),
                icon: const Icon(Icons.copy_rounded, size: 15),
                label: const Text('Copiar chave'),
              ),
              const SizedBox(height: 6),
              const Text(
                'Depois digite o código de 6 dígitos gerado pelo aplicativo.',
                style: TextStyle(fontSize: 12.5, height: 1.4),
              ),
              const SizedBox(height: 10),
              if (_error != null) ...[
                InfoBanner(message: _error!, tone: BannerTone.error),
                const SizedBox(height: 8),
              ],
              TextField(
                controller: _codeCtrl,
                keyboardType: TextInputType.number,
                maxLength: 6,
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 22,
                  fontWeight: FontWeight.w600,
                  letterSpacing: 6,
                ),
                decoration: const InputDecoration(
                  hintText: '000000',
                  counterText: '',
                ),
              ),
            ] else ...[
              const Text(
                'Guarde os códigos abaixo. Cada um funciona uma única vez e não serão exibidos novamente.',
                style: TextStyle(fontSize: 13, height: 1.4),
              ),
              const SizedBox(height: 10),
              Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: AppColors.sand50,
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: AppColors.sand200),
                ),
                child: Text(
                  codes.join('\n'),
                  style: const TextStyle(
                    fontSize: 13,
                    height: 1.6,
                    fontWeight: FontWeight.w600,
                    fontFamily: 'monospace',
                  ),
                ),
              ),
            ],
          ],
        ),
      ),
      actions: [
        if (codes == null) ...[
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: _busy ? null : _confirm,
            child: const Text('Confirmar código'),
          ),
        ] else ...[
          TextButton.icon(
            onPressed: () async {
              await WindowSecurity.copySensitive(
                codes.join('\n'),
                label: 'Códigos de recuperação MFA',
              );
            },
            icon: const Icon(Icons.copy_rounded, size: 15),
            label: const Text('Copiar'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(context).pop(codes),
            child: const Text('Concluir'),
          ),
        ],
      ],
    );
  }
}

class _MfaCredentialsDialog extends StatefulWidget {
  const _MfaCredentialsDialog({
    required this.title,
    required this.message,
    required this.confirmLabel,
    this.destructive = false,
  });

  final String title;
  final String message;
  final String confirmLabel;
  final bool destructive;

  @override
  State<_MfaCredentialsDialog> createState() => _MfaCredentialsDialogState();
}

class _MfaCredentialsDialogState extends State<_MfaCredentialsDialog> {
  final _passCtrl = TextEditingController();
  final _codeCtrl = TextEditingController();

  @override
  void dispose() {
    _passCtrl.dispose();
    _codeCtrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      backgroundColor: Colors.white,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
      title: Text(
        widget.title,
        style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
      ),
      content: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            widget.message,
            style: const TextStyle(fontSize: 13, height: 1.4),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _passCtrl,
            obscureText: true,
            decoration: const InputDecoration(labelText: 'Senha atual'),
          ),
          const SizedBox(height: 10),
          TextField(
            controller: _codeCtrl,
            maxLength: 32,
            decoration: const InputDecoration(
              labelText: 'Código do autenticador',
              counterText: '',
            ),
          ),
        ],
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('Cancelar'),
        ),
        FilledButton(
          onPressed: () {
            if (_passCtrl.text.isEmpty || _codeCtrl.text.trim().isEmpty) return;
            Navigator.of(context)
                .pop((password: _passCtrl.text, code: _codeCtrl.text.trim()));
          },
          style: widget.destructive
              ? FilledButton.styleFrom(backgroundColor: AppColors.coral600)
              : null,
          child: Text(widget.confirmLabel),
        ),
      ],
    );
  }
}

class ChangePasswordSheet extends StatefulWidget {
  const ChangePasswordSheet({super.key, required this.auth});

  final AuthController auth;

  @override
  State<ChangePasswordSheet> createState() => ChangePasswordSheetState();
}

class ChangePasswordSheetState extends State<ChangePasswordSheet> {
  final _currentCtrl = TextEditingController();
  final _newCtrl = TextEditingController();
  final _confirmCtrl = TextEditingController();
  bool _busy = false;
  bool _obscure = true;
  String? _error;

  @override
  void dispose() {
    _currentCtrl.dispose();
    _newCtrl.dispose();
    _confirmCtrl.dispose();
    super.dispose();
  }

  String? _validate() {
    if (_currentCtrl.text.isEmpty) return 'Informe a senha atual.';
    if (_newCtrl.text.length < 12) {
      return 'A nova senha precisa ter pelo menos 12 caracteres.';
    }
    if (!RegExp(r'[A-Za-z]').hasMatch(_newCtrl.text) ||
        !RegExp(r'\d').hasMatch(_newCtrl.text)) {
      return 'A nova senha precisa combinar letras e números.';
    }
    if (_newCtrl.text == _currentCtrl.text) {
      return 'A nova senha precisa ser diferente da atual.';
    }
    if (_newCtrl.text != _confirmCtrl.text) {
      return 'As senhas não coincidem.';
    }
    return null;
  }

  Future<void> _submit() async {
    final problem = _validate();
    if (problem != null) {
      setState(() => _error = problem);
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await widget.auth.changePassword(
        currentPassword: _currentCtrl.text,
        newPassword: _newCtrl.text,
      );
      if (!mounted) return;
      Navigator.of(context).pop(true);
    } catch (error) {
      if (!mounted) return;
      final text = error.toString();
      setState(() {
        _busy = false;
        _error = text.contains('401')
            ? 'Senha atual incorreta.'
            : text.contains('12')
            ? 'A nova senha precisa ter pelo menos 12 caracteres.'
            : text;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final pending = widget.auth.session?.mustChangePassword ?? false;
    return Padding(
      padding: EdgeInsets.only(
        bottom: MediaQuery.of(context).viewInsets.bottom,
      ),
      child: SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(20, 0, 20, 24),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const Text(
              'Alterar senha',
              style: TextStyle(
                fontSize: 20,
                fontWeight: FontWeight.w600,
                color: AppColors.ocean950,
              ),
            ),
            const SizedBox(height: 6),
            Text(
              pending
                  ? 'Sua senha é temporária e expira em 24 horas. Defina uma senha definitiva para continuar.'
                  : 'Ao trocar a senha, todas as sessões são encerradas, inclusive este aparelho.',
              style: const TextStyle(
                fontSize: 12.5,
                height: 1.4,
                color: AppColors.ocean700,
              ),
            ),
            const SizedBox(height: 14),
            if (_error != null) ...[
              InfoBanner(message: _error!, tone: BannerTone.error),
              const SizedBox(height: 10),
            ],
            TextField(
              controller: _currentCtrl,
              obscureText: _obscure,
              decoration: const InputDecoration(labelText: 'Senha atual'),
            ),
            const SizedBox(height: 10),
            TextField(
              controller: _newCtrl,
              obscureText: _obscure,
              decoration: const InputDecoration(
                labelText: 'Nova senha',
                helperText: 'Mínimo 12 caracteres, com letras e números.',
              ),
            ),
            const SizedBox(height: 10),
            TextField(
              controller: _confirmCtrl,
              obscureText: _obscure,
              decoration: const InputDecoration(
                labelText: 'Confirmar nova senha',
              ),
            ),
            const SizedBox(height: 6),
            CheckboxListTile(
              value: _obscure,
              onChanged: (value) => setState(() => _obscure = value ?? true),
              contentPadding: EdgeInsets.zero,
              controlAffinity: ListTileControlAffinity.leading,
              title: const Text(
                'Ocultar senhas',
                style: TextStyle(fontSize: 12.5),
              ),
            ),
            const SizedBox(height: 8),
            SizedBox(
              height: 50,
              child: FilledButton.icon(
                onPressed: _busy ? null : _submit,
                icon: _busy
                    ? const SizedBox(
                        width: 16,
                        height: 16,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: Colors.white,
                        ),
                      )
                    : const Icon(Icons.lock_reset_rounded, size: 18),
                label: const Text('Salvar nova senha'),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Abre o formulário de troca de senha. Retorna `true` quando a senha mudou
/// (o backend revoga as sessões, então o app deve voltar ao login).
Future<bool?> showChangePasswordSheet(
  BuildContext context,
  AuthController auth,
) {
  return showModalBottomSheet<bool>(
    context: context,
    isScrollControlled: true,
    showDragHandle: true,
    builder: (_) => ChangePasswordSheet(auth: auth),
  );
}
