import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/notifications/push_service.dart';
import 'package:mobile/core/offline/offline_sync_service.dart';
import 'package:mobile/core/widgets/modern_nav_bar.dart';
import 'package:mobile/features/auth/auth_controller.dart';
import 'package:mobile/features/operator/pages/occurrences_page.dart';
import 'package:mobile/features/operator/pages/profile_page.dart';
import 'package:mobile/features/operator/pages/risk_zones_page.dart';
import 'package:mobile/features/operator/pages/signals_page.dart';
import 'package:mobile/features/operator/pages/sos_page.dart';
import 'package:mobile/features/operator/pages/stations_page.dart';
import 'package:mobile/features/operator/widgets/operator_widgets.dart';

/// Console do guarda-vidas: 5 abas operacionais + perfil (espelha `/operador`).
class OperatorShell extends StatefulWidget {
  const OperatorShell({
    super.key,
    required this.auth,
    required this.locationService,
    required this.onLoggedOut,
    this.offlineSync,
    this.onOpenPublicMap,
    this.onIncomingCall,
  });

  final AuthController auth;
  final LocationService locationService;
  final VoidCallback onLoggedOut;
  final OfflineSyncService? offlineSync;
  final VoidCallback? onOpenPublicMap;
  final VoidCallback? onIncomingCall;

  @override
  State<OperatorShell> createState() => _OperatorShellState();
}

class _OperatorShellState extends State<OperatorShell> {
  int _index = 0;
  final Set<int> _loadedTabs = {0};

  void _selectTab(int value) {
    setState(() {
      _index = value;
      _loadedTabs.add(value);
    });
  }

  @override
  void initState() {
    super.initState();
    PushService.instance.register(widget.auth.api);
  }

  void _openProfile() {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => Scaffold(
          backgroundColor: AppColors.surfaceCanvas,
          body: SafeArea(
            child: ProfilePage(
              auth: widget.auth,
              onLoggedOut: () {
                Navigator.of(context).pop();
                widget.onLoggedOut();
              },
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: widget.auth,
      builder: (context, _) {
        final session = widget.auth.session;
        if (session == null) {
          return Scaffold(
            backgroundColor: AppColors.surfaceCanvas,
            body: EmptyState(
              icon: Icons.lock_outline_rounded,
              title: 'Sessão encerrada',
              message: 'Entre novamente para continuar o atendimento.',
              action: FilledButton(
                onPressed: widget.onLoggedOut,
                child: const Text('Voltar'),
              ),
            ),
          );
        }

        if (session.mustChangePassword) {
          return _MustChangePasswordScreen(
            auth: widget.auth,
            onDone: widget.onLoggedOut,
          );
        }

        final pages = [
          SosPage(
            api: widget.auth.api,
            locationService: widget.locationService,
            initials: session.initials,
            onOpenProfile: _openProfile,
            onOpenPublicMap: widget.onOpenPublicMap,
            onOpenStations: () => _selectTab(4),
            onIncomingCall: () {
              if (mounted) _selectTab(0);
              widget.onIncomingCall?.call();
            },
          ),
          if (_loadedTabs.contains(1))
            SignalsPage(
              api: widget.auth.api,
              locationService: widget.locationService,
              initials: session.initials,
              onOpenProfile: _openProfile,
              onOpenPublicMap: widget.onOpenPublicMap,
            )
          else
            const SizedBox.shrink(),
          if (_loadedTabs.contains(2))
            RiskZonesPage(
              api: widget.auth.api,
              initials: session.initials,
              onOpenProfile: _openProfile,
              onOpenPublicMap: widget.onOpenPublicMap,
            )
          else
            const SizedBox.shrink(),
          if (_loadedTabs.contains(3))
            OccurrencesPage(
              api: widget.auth.api,
              locationService: widget.locationService,
              syncService: widget.offlineSync,
              isActive: _index == 3,
              initials: session.initials,
              onOpenProfile: _openProfile,
              onOpenPublicMap: widget.onOpenPublicMap,
            )
          else
            const SizedBox.shrink(),
          if (_loadedTabs.contains(4))
            StationsPage(
              api: widget.auth.api,
              locationService: widget.locationService,
              initials: session.initials,
              onOpenProfile: _openProfile,
              onOpenPublicMap: widget.onOpenPublicMap,
            )
          else
            const SizedBox.shrink(),
        ];

        return Scaffold(
          backgroundColor: AppColors.surfaceCanvas,
          body: IndexedStack(index: _index, children: pages),
          bottomNavigationBar: ModernNavBar(
            selectedIndex: _index,
            onSelected: _selectTab,
            items: const [
              ModernNavItem(
                icon: LucideIcons.siren,
                selectedIcon: LucideIcons.siren,
                label: 'SOS',
              ),
              ModernNavItem(
                icon: LucideIcons.flag,
                selectedIcon: LucideIcons.flag,
                label: 'Bandeira',
              ),
              ModernNavItem(
                icon: LucideIcons.triangleAlert,
                selectedIcon: LucideIcons.triangleAlert,
                label: 'Riscos',
              ),
              ModernNavItem(
                icon: LucideIcons.clipboardList,
                selectedIcon: LucideIcons.clipboardList,
                label: 'Ocorr.',
              ),
              ModernNavItem(
                icon: LucideIcons.lifeBuoy,
                selectedIcon: LucideIcons.lifeBuoy,
                label: 'Postos',
              ),
            ],
          ),
        );
      },
    );
  }
}

class _MustChangePasswordScreen extends StatefulWidget {
  const _MustChangePasswordScreen({required this.auth, required this.onDone});

  final AuthController auth;
  final VoidCallback onDone;

  @override
  State<_MustChangePasswordScreen> createState() =>
      _MustChangePasswordScreenState();
}

class _MustChangePasswordScreenState extends State<_MustChangePasswordScreen> {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _open());
  }

  Future<void> _open() async {
    final changed = await showChangePasswordSheet(context, widget.auth);
    if (changed == true && mounted) {
      await widget.auth.logout(callApi: false);
      widget.onDone();
    }
  }

  @override
  Widget build(BuildContext context) {
    final session = widget.auth.session;
    return Scaffold(
      backgroundColor: AppColors.surfaceCanvas,
      body: SafeArea(
        child: Center(
          child: Padding(
            padding: const EdgeInsets.all(24),
            child: Panel(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Container(
                    padding: const EdgeInsets.all(14),
                    decoration: BoxDecoration(
                      color: AppColors.sand100,
                      borderRadius: BorderRadius.circular(18),
                    ),
                    child: const Icon(
                      Icons.lock_clock_rounded,
                      size: 26,
                      color: Color(0xFFB45309),
                    ),
                  ),
                  const SizedBox(height: 14),
                  const Text(
                    'Defina sua senha definitiva',
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      fontSize: 17,
                      fontWeight: FontWeight.w600,
                      color: AppColors.ocean950,
                    ),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    'A senha temporária de ${session?.displayName ?? 'operador'} expira em 24 horas. Crie uma nova senha para acessar o console.',
                    textAlign: TextAlign.center,
                    style: const TextStyle(
                      fontSize: 12.5,
                      height: 1.45,
                      color: AppColors.ocean700,
                    ),
                  ),
                  const SizedBox(height: 16),
                  SizedBox(
                    width: double.infinity,
                    height: 48,
                    child: FilledButton.icon(
                      onPressed: _open,
                      icon: const Icon(Icons.password_rounded, size: 18),
                      label: const Text('Trocar senha agora'),
                    ),
                  ),
                  TextButton(
                    onPressed: () async {
                      await widget.auth.logout();
                      widget.onDone();
                    },
                    child: const Text('Sair'),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
