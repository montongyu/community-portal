import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';

import '../../services/portal_api_client.dart';
import '../theme/portal_theme.dart';

/// Displays an authenticated photo fetched with session cookies via [PortalApiClient.fetchBytes].
class AuthPhotoView extends StatefulWidget {
  /// Creates an [AuthPhotoView].
  const AuthPhotoView({
    required this.api,
    required this.path,
    this.height = 200,
    this.placeholderText = '图片加载失败',
    super.key,
  });

  /// API client holding the authenticated session cookie.
  final PortalApiClient api;

  /// Relative API endpoint path (e.g. `/repairs/15/photos/10`).
  final String path;

  /// Target display height.
  final double height;

  /// Fallback text when loading fails.
  final String placeholderText;

  @override
  State<AuthPhotoView> createState() => _AuthPhotoViewState();
}

class _AuthPhotoViewState extends State<AuthPhotoView> {
  Future<Uint8List>? _future;

  @override
  void initState() {
    super.initState();
    _future = widget.api.fetchBytes(widget.path);
  }

  @override
  void didUpdateWidget(AuthPhotoView oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.path != widget.path) {
      _future = widget.api.fetchBytes(widget.path);
    }
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    return FutureBuilder<Uint8List>(
      future: _future,
      builder: (BuildContext context, AsyncSnapshot<Uint8List> snap) {
        if (snap.connectionState == ConnectionState.waiting) {
          return Container(
            height: widget.height,
            decoration: BoxDecoration(
              color: palette.surfaceSoft,
              border: Border.all(color: palette.border),
            ),
            child: const Center(child: CircularProgressIndicator(strokeWidth: 2)),
          );
        }
        if (snap.hasError || !snap.hasData || snap.data!.isEmpty) {
          return Container(
            height: 72,
            decoration: BoxDecoration(
              color: palette.surfaceSoft,
              border: Border.all(color: palette.border),
            ),
            child: Center(
              child: Text(widget.placeholderText, style: Theme.of(context).textTheme.bodySmall),
            ),
          );
        }
        return DecoratedBox(
          decoration: BoxDecoration(border: Border.all(color: palette.border)),
          child: Image.memory(
            snap.data!,
            height: widget.height,
            width: double.infinity,
            fit: BoxFit.contain,
            errorBuilder: (BuildContext context, Object error, StackTrace? stack) =>
                SizedBox(height: 72, child: Center(child: Text(widget.placeholderText))),
          ),
        );
      },
    );
  }
}
