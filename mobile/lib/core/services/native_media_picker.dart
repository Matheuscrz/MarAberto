import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mobile/app/theme.dart';

/// Seletor nativo de fotos (galeria e câmera) via MethodChannel no Android e iOS,
/// sem dependências externas.
class NativeMediaPicker {
  static const MethodChannel _channel =
      MethodChannel('org.maraberto.app/media_picker');

  static bool get _isSupportedPlatform =>
      !kIsWeb &&
      (defaultTargetPlatform == TargetPlatform.android ||
          defaultTargetPlatform == TargetPlatform.iOS);

  static Future<Uint8List?> pickFromGallery() async {
    if (!_isSupportedPlatform) return null;
    try {
      return await _channel.invokeMethod<Uint8List>('pickImage');
    } on MissingPluginException {
      return null;
    }
  }

  static Future<Uint8List?> capturePhoto() async {
    if (!_isSupportedPlatform) return null;
    try {
      return await _channel.invokeMethod<Uint8List>('capturePhoto');
    } on MissingPluginException {
      return null;
    }
  }
}

/// Campo reutilizável de anexo de fotos para sinalizações e postos/bases.
class PhotoAttachmentField extends StatelessWidget {
  const PhotoAttachmentField({
    super.key,
    required this.photos,
    required this.onAddPhoto,
    required this.onRemoveAt,
    this.maxPhotos = 3,
    this.disabled = false,
  });

  final List<Uint8List> photos;
  final ValueChanged<Uint8List> onAddPhoto;
  final ValueChanged<int> onRemoveAt;
  final int maxPhotos;
  final bool disabled;

  Future<void> _pick(BuildContext context, {required bool camera}) async {
    try {
      final bytes = camera
          ? await NativeMediaPicker.capturePhoto()
          : await NativeMediaPicker.pickFromGallery();
      if (bytes != null && bytes.isNotEmpty) {
        onAddPhoto(bytes);
      }
    } on PlatformException catch (error) {
      if (!context.mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(error.message ?? 'Não foi possível ler a imagem.'),
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final canAdd = !disabled && photos.length < maxPhotos;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Expanded(
              child: OutlinedButton.icon(
                onPressed: canAdd ? () => _pick(context, camera: false) : null,
                icon: const Icon(Icons.photo_library_rounded, size: 17),
                label: const Text('Galeria'),
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: OutlinedButton.icon(
                onPressed: canAdd ? () => _pick(context, camera: true) : null,
                icon: const Icon(Icons.photo_camera_rounded, size: 17),
                label: const Text('Câmera'),
              ),
            ),
          ],
        ),
        if (photos.isNotEmpty) ...[
          const SizedBox(height: 10),
          SizedBox(
            height: 76,
            child: ListView.separated(
              scrollDirection: Axis.horizontal,
              itemCount: photos.length,
              separatorBuilder: (_, _) => const SizedBox(width: 8),
              itemBuilder: (_, index) => Stack(
                children: [
                  ClipRRect(
                    borderRadius: BorderRadius.circular(12),
                    child: Image.memory(
                      photos[index],
                      width: 76,
                      height: 76,
                      fit: BoxFit.cover,
                      cacheWidth: 160,
                    ),
                  ),
                  Positioned(
                    top: 2,
                    right: 2,
                    child: GestureDetector(
                      onTap: disabled ? null : () => onRemoveAt(index),
                      child: Container(
                        padding: const EdgeInsets.all(3),
                        decoration: const BoxDecoration(
                          color: AppColors.ocean950,
                          shape: BoxShape.circle,
                        ),
                        child: const Icon(
                          Icons.close_rounded,
                          size: 14,
                          color: Colors.white,
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ],
    );
  }
}
