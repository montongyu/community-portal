import 'dart:async';
import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';

import '../../services/portal_api_client.dart';
import '../theme/portal_theme.dart';

/// Ordered preset avatar options aligned with the web and Spring Boot backend avatar catalog.
const List<(String, String)> kPortalPresetAvatars = <(String, String)>[
  ('initial', '默认首字'),
  ('mountain', '青山'),
  ('moon', '明月'),
  ('flower', '繁花'),
  ('book', '书卷'),
  ('cloud', '流云'),
  ('cat', '萌猫'),
];

/// Sharp-cornered avatar rendering uploaded photos (with memory cache), backend presets, or initials.
class PortalAvatar extends StatefulWidget {
  /// Creates a [PortalAvatar].
  const PortalAvatar({
    required this.api,
    required this.avatarId,
    required this.displayName,
    this.authorId,
    this.isSelf = false,
    this.size = 34,
    super.key,
  });

  /// API client used to fetch authenticated uploaded avatar bytes.
  final PortalApiClient api;

  /// Avatar identifier (`initial`, preset name, or `upload-<uuid>`).
  final String avatarId;

  /// User display name used to derive initial character fallback.
  final String displayName;

  /// Square post/reply author account ID when rendering another user's avatar.
  final int? authorId;

  /// Whether this avatar belongs to the currently authenticated user.
  final bool isSelf;

  /// Square edge dimension in logical pixels.
  final double size;

  @override
  State<PortalAvatar> createState() => _PortalAvatarState();
}

class _PortalAvatarState extends State<PortalAvatar> {
  static final Map<String, Uint8List> _avatarCache = <String, Uint8List>{};

  Uint8List? _bytes;

  String? _resolveUploadPath() {
    if (!widget.avatarId.startsWith('upload-')) {
      return null;
    }
    if (widget.isSelf) {
      return '/profile/avatar?v=${widget.avatarId}';
    }
    final int? uid = widget.authorId;
    if (uid == null || uid <= 0) {
      return null;
    }
    final String key = widget.avatarId.substring('upload-'.length);
    if (key.isEmpty) {
      return null;
    }
    return '/square/avatars/$uid/$key';
  }

  @override
  void initState() {
    super.initState();
    _syncAvatar();
  }

  @override
  void didUpdateWidget(PortalAvatar oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.avatarId != widget.avatarId ||
        oldWidget.authorId != widget.authorId ||
        oldWidget.isSelf != widget.isSelf) {
      _bytes = null;
      _syncAvatar();
    }
  }

  void _syncAvatar() {
    final String? path = _resolveUploadPath();
    if (path == null) {
      return;
    }
    final Uint8List? cached = _avatarCache[path];
    if (cached != null) {
      _bytes = cached;
      return;
    }
    unawaited(_loadRemote(path));
  }

  Future<void> _loadRemote(String path) async {
    try {
      final Uint8List data = await widget.api.fetchBytes(path);
      if (data.isEmpty) {
        return;
      }
      if (_avatarCache.length > 120) {
        _avatarCache.remove(_avatarCache.keys.first);
      }
      _avatarCache[path] = data;
      if (mounted && _resolveUploadPath() == path) {
        setState(() => _bytes = data);
      }
    } on Exception {
      // Keep crisp initial avatar fallback when image cannot be fetched.
    }
  }

  String _initialChar() {
    final String trimmed = widget.displayName.trim();
    if (trimmed.isEmpty) {
      return '邻';
    }
    return String.fromCharCode(trimmed.runes.first);
  }

  static (IconData, Color, Color)? _presetStyle(String id) => switch (id) {
    'mountain' => (Icons.terrain_outlined, const Color(0xFFE6F4EE), const Color(0xFF185A3F)),
    'moon' => (Icons.nightlight_outlined, const Color(0xFFECE9FA), const Color(0xFF42307D)),
    'flower' => (Icons.local_florist_outlined, const Color(0xFFFDEBF3), const Color(0xFF9E1F59)),
    'book' => (Icons.menu_book_outlined, const Color(0xFFEAF2FA), const Color(0xFF1A4B7C)),
    'cloud' => (Icons.cloud_outlined, const Color(0xFFE8F6F8), const Color(0xFF135D66)),
    'cat' => (Icons.pets_outlined, const Color(0xFFFFF3E0), const Color(0xFF8C4A00)),
    _ => null,
  };

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    final (IconData, Color, Color)? preset = _presetStyle(widget.avatarId);
    final Uint8List? bytes = _bytes;

    final Widget inner;
    Color bg = palette.surfaceSoft;

    if (bytes != null && bytes.isNotEmpty) {
      inner = Image.memory(
        bytes,
        key: ValueKey<String>('img-${widget.avatarId}'),
        width: widget.size,
        height: widget.size,
        fit: BoxFit.cover,
        errorBuilder: (BuildContext context, Object err, StackTrace? stack) =>
            Center(child: Text(_initialChar(), style: theme.textTheme.titleSmall)),
      );
    } else if (preset != null) {
      bg = preset.$2;
      inner = Icon(
        preset.$1,
        key: ValueKey<String>('preset-${widget.avatarId}'),
        size: widget.size * 0.56,
        color: preset.$3,
      );
    } else {
      inner = Text(
        _initialChar(),
        key: ValueKey<String>('init-${widget.avatarId}-${_initialChar()}'),
        style: theme.textTheme.titleSmall?.copyWith(fontSize: widget.size * 0.42),
      );
    }

    return Container(
      width: widget.size,
      height: widget.size,
      decoration: BoxDecoration(
        color: bg,
        border: Border.all(color: palette.border),
      ),
      alignment: Alignment.center,
      child: AnimatedSwitcher(
        duration: const Duration(milliseconds: 160),
        switchInCurve: Curves.easeOutCubic,
        child: inner,
      ),
    );
  }
}
