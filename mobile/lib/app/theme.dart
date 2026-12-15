import 'package:material_ui/material_ui.dart';

/// Official MarAberto color tokens mirroring `web/src/app/index.css`.
class AppColors {
  AppColors._();

  // Ocean (brand identity and primary surfaces)
  static const Color ocean50 = Color(0xFFEEF8FB);
  static const Color ocean100 = Color(0xFFD6EFF6);
  static const Color ocean200 = Color(0xFFB0DFEC);
  static const Color ocean300 = Color(0xFF7AC7DD);
  static const Color ocean400 = Color(0xFF3DA6C4);
  static const Color ocean500 = Color(0xFF228AA8);
  static const Color ocean600 = Color(0xFF1C6F8D);
  static const Color ocean700 = Color(0xFF1C5B73);
  static const Color ocean800 = Color(0xFF1D4B5E);
  static const Color ocean900 = Color(0xFF1C3F50);
  static const Color ocean950 = Color(0xFF0D2836);

  // Neutral coastal canvas & hairlines (2026 unslop surface ramp)
  static const Color surfaceCanvas = Color(0xFFF6F8F9);
  static const Color surfaceMuted = Color(0xFFEFF3F5);
  static const Color inkMuted = Color(0xFF5A717E);
  static final Color hairline = ocean950.withValues(alpha: 0.08);
  static final Color hairlineStrong = ocean950.withValues(alpha: 0.14);

  // Sand (warm page backgrounds — kept for backward compatibility)
  static const Color sand50 = Color(0xFFFDF9F1);
  static const Color sand100 = Color(0xFFF9F0DD);
  static const Color sand200 = Color(0xFFF2DFBA);

  // Coral (exclusively for emergency SOS and error states)
  static const Color coral50 = Color(0xFFFFF1F0);
  static const Color coral100 = Color(0xFFFFDFDD);
  static const Color coral200 = Color(0xFFFFC5C1);
  static const Color coral500 = Color(0xFFF83A2C);
  static const Color coral600 = Color(0xFFE51F11);
  static const Color coral700 = Color(0xFFC11409);
  static const Color coral900 = Color(0xFF83170F);

  // Emerald (active shift / online / safe status)
  static const Color emerald50 = Color(0xFFECFDF5);
  static const Color emerald500 = Color(0xFF10B981);
  static const Color emerald700 = Color(0xFF047857);

  static const LinearGradient oceanHeroGradient = LinearGradient(
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
    colors: [ocean950, ocean800, ocean700],
  );

  static const LinearGradient coralAlertGradient = LinearGradient(
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
    colors: [coral500, coral600, coral700],
  );

  static List<BoxShadow> get softShadow => [
        BoxShadow(
          blurRadius: 20,
          offset: const Offset(0, 6),
          color: ocean950.withValues(alpha: 0.06),
        ),
        BoxShadow(
          blurRadius: 4,
          offset: const Offset(0, 1),
          color: ocean950.withValues(alpha: 0.03),
        ),
      ];

  static List<BoxShadow> get elevatedShadow => [
        BoxShadow(
          blurRadius: 28,
          offset: const Offset(0, 10),
          color: ocean950.withValues(alpha: 0.14),
        ),
        BoxShadow(
          blurRadius: 8,
          offset: const Offset(0, 2),
          color: ocean950.withValues(alpha: 0.06),
        ),
      ];
}

ThemeData buildMarAbertoTheme() {
  final scheme = ColorScheme.fromSeed(
    seedColor: AppColors.ocean600,
    primary: AppColors.ocean950,
    onPrimary: Colors.white,
    secondary: AppColors.ocean600,
    onSecondary: Colors.white,
    surface: Colors.white,
    onSurface: AppColors.ocean950,
    error: AppColors.coral600,
    onError: Colors.white,
  );

  return ThemeData(
    useMaterial3: true,
    colorScheme: scheme,
    fontFamily: 'IBMPlexSans',
    scaffoldBackgroundColor: AppColors.surfaceCanvas,
    appBarTheme: const AppBarTheme(
      backgroundColor: AppColors.surfaceCanvas,
      foregroundColor: AppColors.ocean950,
      elevation: 0,
      scrolledUnderElevation: 0,
      centerTitle: false,
      titleTextStyle: TextStyle(
        fontFamily: 'IBMPlexSans',
        fontSize: 22,
        fontWeight: FontWeight.w600,
        letterSpacing: -0.3,
        color: AppColors.ocean950,
      ),
    ),
    cardTheme: CardThemeData(
      color: Colors.white,
      elevation: 0,
      margin: EdgeInsets.zero,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: AppColors.hairline),
      ),
    ),
    bottomSheetTheme: const BottomSheetThemeData(
      backgroundColor: Colors.white,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: Colors.white,
      contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      hintStyle: const TextStyle(color: AppColors.inkMuted, fontSize: 14),
      labelStyle: const TextStyle(color: AppColors.ocean800, fontSize: 14),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: BorderSide(color: AppColors.hairlineStrong),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: BorderSide(color: AppColors.hairlineStrong),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: const BorderSide(color: AppColors.ocean700, width: 1.5),
      ),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        backgroundColor: AppColors.ocean950,
        foregroundColor: Colors.white,
        elevation: 0,
        minimumSize: const Size(0, 44),
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
        textStyle: const TextStyle(fontWeight: FontWeight.w600, fontSize: 14),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        foregroundColor: AppColors.ocean950,
        side: BorderSide(color: AppColors.hairlineStrong),
        minimumSize: const Size(0, 44),
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
        textStyle: const TextStyle(fontWeight: FontWeight.w600, fontSize: 14),
      ),
    ),
    navigationBarTheme: NavigationBarThemeData(
      backgroundColor: Colors.white,
      elevation: 0,
      height: 70,
      indicatorColor: AppColors.ocean50,
      indicatorShape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(12),
      ),
      iconTheme: WidgetStateProperty.resolveWith((states) {
        final selected = states.contains(WidgetState.selected);
        return IconThemeData(
          color: selected ? AppColors.ocean950 : AppColors.ocean500,
          size: 24,
        );
      }),
      labelTextStyle: WidgetStateProperty.resolveWith((states) {
        final selected = states.contains(WidgetState.selected);
        return TextStyle(
          fontSize: 12,
          fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
          color: selected ? AppColors.ocean950 : AppColors.ocean500,
        );
      }),
    ),
  );
}
