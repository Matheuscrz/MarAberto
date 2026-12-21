import 'dart:async';

import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';
import 'package:mobile/core/location/location_service.dart';
import 'package:mobile/core/models/public_models.dart';
import 'package:mobile/core/services/public_api.dart';
import 'package:mobile/core/widgets/modern_nav_bar.dart';
import 'package:mobile/features/about/about_page.dart';
import 'package:mobile/features/about/system_about_page.dart';
import 'package:mobile/features/auth/auth_controller.dart';
import 'package:mobile/features/auth/login_page.dart';
import 'package:mobile/features/beaches/beaches_page.dart';
import 'package:mobile/features/beaches/occupancy_sampler.dart';
import 'package:mobile/core/offline/offline_sync_service.dart';
import 'package:mobile/features/learn/learn_page.dart';
import 'package:mobile/features/map/map_controller.dart';
import 'package:mobile/features/map/map_focus.dart';
import 'package:mobile/features/map/map_page.dart';
import 'package:mobile/features/operator/operator_shell.dart';

/// Abre uma praia (ou setor) na aba Explorar, com a área em polígonos.
typedef OpenBeachOnMap = void Function(BeachSummary beach, {String? sectorId});

class MarAbertoApp extends StatefulWidget {
  const MarAbertoApp({super.key, this.authController});

  final AuthController? authController;

  @override
  State<MarAbertoApp> createState() => _MarAbertoAppState();
}

class _MarAbertoAppState extends State<MarAbertoApp>
    with WidgetsBindingObserver {
  final PublicApi _api = PublicApi();
  final LocationService _locationService = LocationService();
  late final AuthController _authController;
  late final bool _ownsAuth;
  late final PublicMapController _mapController;
  late final OfflineSyncService _offlineSync;
  late final OccupancySampler _occupancySampler;
  final ValueNotifier<MapFocusRequest?> _mapFocus = ValueNotifier(null);
  int _focusSeq = 0;
  int _tabIndex = 0;
  bool _showPublicView = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _ownsAuth = widget.authController == null;
    _authController = widget.authController ?? AuthController();
    _mapController = PublicMapController(
      api: _api,
      locationService: _locationService,
    )..initialize();
    _offlineSync = OfflineSyncService(
      publicApi: _api,
      operatorApi: _authController.api,
    );
    unawaited(
      _authController.restoreSession().whenComplete(() {
        if (!mounted) return;
        _syncMapPollingState();
        unawaited(_offlineSync.initialize(syncIfPending: true));
      }),
    );
    _authController.addListener(_syncMapPollingState);
    _occupancySampler = OccupancySampler(
      api: _api,
      locationService: _locationService,
      syncService: _offlineSync,
    );
  }

  void _syncMapPollingState() {
    final publicVisible = !_authController.isAuthenticated || _showPublicView;
    final mapTabVisible = _tabIndex == 0 || _tabIndex == 1;
    _mapController.setActive(publicVisible && mapTabVisible);
  }

  @override
  void dispose() {
    _authController.removeListener(_syncMapPollingState);
    WidgetsBinding.instance.removeObserver(this);
    _offlineSync.dispose();
    _occupancySampler.dispose();
    _mapController.dispose();
    if (_ownsAuth) {
      _authController.dispose();
    }
    _mapFocus.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      unawaited(_offlineSync.sync());
    }
  }

  void _openBeachOnMap(BeachSummary beach, {String? sectorId}) {
    setState(() => _tabIndex = 0);
    _mapFocus.value = MapFocusRequest(
      beach: beach,
      sectorId: sectorId,
      token: ++_focusSeq,
    );
  }

  void _openLogin(BuildContext context) {
    if (_authController.isAuthenticated) {
      setState(() => _showPublicView = false);
      return;
    }
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => LoginPage(auth: _authController),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'MarAberto',
      debugShowCheckedModeBanner: false,
      theme: buildMarAbertoTheme(),
      home: ListenableBuilder(
        listenable: _authController,
        builder: (context, _) {
          final publicShell = _RootShell(
            tabIndex: _tabIndex,
            onTabChanged: (i) {
              setState(() => _tabIndex = i);
              _syncMapPollingState();
            },
            mapController: _mapController,
            api: _api,
            locationService: _locationService,
            occupancySampler: _occupancySampler,
            authController: _authController,
            onOpenLogin: _openLogin,
            onOpenBeachOnMap: _openBeachOnMap,
            mapFocus: _mapFocus,
          );
          if (_authController.isAuthenticated) {
            return IndexedStack(
              index: _showPublicView ? 0 : 1,
              children: [
                publicShell,
                OperatorShell(
                  auth: _authController,
                  locationService: _locationService,
                  offlineSync: _offlineSync,
                  onOpenPublicMap: () {
                    setState(() => _showPublicView = true);
                    _syncMapPollingState();
                  },
                  onIncomingCall: () {
                    setState(() => _showPublicView = false);
                    _syncMapPollingState();
                  },
                  onLoggedOut: () {
                    setState(() => _showPublicView = false);
                    _syncMapPollingState();
                  },
                ),
              ],
            );
          }
          return publicShell;
        },
      ),
    );
  }
}

class _RootShell extends StatefulWidget {
  const _RootShell({
    required this.tabIndex,
    required this.onTabChanged,
    required this.mapController,
    required this.api,
    required this.locationService,
    required this.occupancySampler,
    required this.authController,
    required this.onOpenLogin,
    required this.onOpenBeachOnMap,
    required this.mapFocus,
  });

  final int tabIndex;
  final ValueChanged<int> onTabChanged;
  final PublicMapController mapController;
  final PublicApi api;
  final LocationService locationService;
  final OccupancySampler occupancySampler;
  final AuthController authController;
  final void Function(BuildContext) onOpenLogin;
  final OpenBeachOnMap onOpenBeachOnMap;
  final ValueNotifier<MapFocusRequest?> mapFocus;

  @override
  State<_RootShell> createState() => _RootShellState();
}

class _RootShellState extends State<_RootShell> {
  final Set<int> _loadedTabs = {0};

  @override
  void initState() {
    super.initState();
    _loadedTabs.add(widget.tabIndex);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _maybePromptOccupancyConsent();
    });
  }

  @override
  void didUpdateWidget(covariant _RootShell oldWidget) {
    super.didUpdateWidget(oldWidget);
    _loadedTabs.add(widget.tabIndex);
  }

  Future<void> _maybePromptOccupancyConsent() async {
    if (!mounted || widget.occupancySampler.promptShownThisSession) return;
    final alreadyDecided = await widget.occupancySampler.loadSavedConsent();
    if (!mounted || alreadyDecided || widget.occupancySampler.promptShownThisSession) {
      return;
    }
    widget.occupancySampler.markPromptShown();
    await Future<void>.delayed(const Duration(milliseconds: 1800));
    if (!mounted || widget.occupancySampler.hasDecided) return;

    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (sheetCtx) => _OccupancyConsentSheet(
        onAccept: () async {
          Navigator.of(sheetCtx).pop();
          await widget.occupancySampler.setConsent(true);
        },
        onDecline: () {
          Navigator.of(sheetCtx).pop();
          widget.occupancySampler.setConsent(false);
        },
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final pages = [
      PublicMapPage(
        controller: widget.mapController,
        api: widget.api,
        locationService: widget.locationService,
        occupancySampler: widget.occupancySampler,
        authController: widget.authController,
        onOpenLogin: () => widget.onOpenLogin(context),
        focusRequests: widget.mapFocus,
      ),
      if (_loadedTabs.contains(1))
        BeachesPage(
          mapController: widget.mapController,
          onOpenOnMap: widget.onOpenBeachOnMap,
        )
      else
        const SizedBox.shrink(),
      if (_loadedTabs.contains(2))
        LearnPage(api: widget.api)
      else
        const SizedBox.shrink(),
      if (_loadedTabs.contains(3))
        const SystemAboutPage()
      else
        const SizedBox.shrink(),
      if (_loadedTabs.contains(4))
        AboutPage(
          authController: widget.authController,
          occupancySampler: widget.occupancySampler,
          onOpenLogin: () => widget.onOpenLogin(context),
        )
      else
        const SizedBox.shrink(),
    ];

    return Scaffold(
      backgroundColor: AppColors.surfaceCanvas,
      body: IndexedStack(index: widget.tabIndex, children: pages),
      bottomNavigationBar: ModernNavBar(
        selectedIndex: widget.tabIndex,
        onSelected: widget.onTabChanged,
        items: const [
          ModernNavItem(
            icon: LucideIcons.compass,
            selectedIcon: LucideIcons.compass,
            label: 'Explorar',
          ),
          ModernNavItem(
            icon: LucideIcons.waves,
            selectedIcon: LucideIcons.waves,
            label: 'Praias',
          ),
          ModernNavItem(
            icon: LucideIcons.bookOpen,
            selectedIcon: LucideIcons.bookOpen,
            label: 'Aprender',
          ),
          ModernNavItem(
            icon: LucideIcons.info,
            selectedIcon: LucideIcons.info,
            label: 'Sobre',
          ),
          ModernNavItem(
            icon: LucideIcons.user,
            selectedIcon: LucideIcons.user,
            label: 'Conta',
          ),
        ],
      ),
    );
  }
}

class _OccupancyConsentSheet extends StatelessWidget {
  const _OccupancyConsentSheet({
    required this.onAccept,
    required this.onDecline,
  });

  final VoidCallback onAccept;
  final VoidCallback onDecline;

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      child: SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(24, 4, 24, 24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: AppColors.ocean50,
                  borderRadius: BorderRadius.circular(16),
                ),
                child: const Icon(
                  Icons.groups_rounded,
                  color: AppColors.ocean700,
                  size: 26,
                ),
              ),
              const SizedBox(width: 14),
              const Expanded(
                child: Text(
                  'Ajudar a estimar lotação das praias?',
                  style: TextStyle(
                    fontSize: 18,
                    fontWeight: FontWeight.w600,
                    color: AppColors.ocean950,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 14),
          const Text(
            'Com sua autorização, o app envia automaticamente uma amostra anônima a cada 15 minutos enquanto estiver aberto para estimar a lotação dos setores.',
            style: TextStyle(
              fontSize: 14,
              height: 1.45,
              color: AppColors.ocean800,
            ),
          ),
          const SizedBox(height: 10),
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: AppColors.ocean50,
              borderRadius: BorderRadius.circular(14),
            ),
            child: const Row(
              children: [
                Icon(
                  Icons.verified_user_rounded,
                  size: 18,
                  color: AppColors.ocean700,
                ),
                SizedBox(width: 10),
                Expanded(
                  child: Text(
                    '100% anônimo: sem cadastro e sem histórico de localização.',
                    style: TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w600,
                      color: AppColors.ocean900,
                    ),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 20),
          SizedBox(
            height: 50,
            child: FilledButton(
              onPressed: onAccept,
              child: const Text('Ativar coleta automática'),
            ),
          ),
          const SizedBox(height: 8),
          TextButton(
            onPressed: onDecline,
            style: TextButton.styleFrom(
              foregroundColor: AppColors.ocean700,
            ),
            child: const Text(
              'Agora não',
              style: TextStyle(fontWeight: FontWeight.w600),
            ),
          ),
        ],
      ),
      ),
    );
  }
}
