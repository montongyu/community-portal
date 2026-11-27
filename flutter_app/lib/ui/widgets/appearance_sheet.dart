import 'dart:async';
import 'dart:typed_data';

import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../../config/portal_config.dart';
import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../theme/portal_theme.dart';

/// Opens the web-parity appearance modal sheet (Mode, Hue, 6 Fonts, Custom Background & Opacity).
Future<void> showAppearanceSheet(BuildContext context, AppController controller) =>
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      builder: (BuildContext sheetContext) => _AppearanceSheet(controller: controller),
    );

class _AppearanceSheet extends StatefulWidget {
  const _AppearanceSheet({required this.controller});

  final AppController controller;

  @override
  State<_AppearanceSheet> createState() => _AppearanceSheetState();
}

class _AppearanceSheetState extends State<_AppearanceSheet> {
  final ImagePicker _picker = ImagePicker();
  String _bgNotice = '';
  bool _picking = false;

  Future<void> _pickBackground() async {
    if (_picking) {
      return;
    }
    setState(() {
      _picking = true;
      _bgNotice = '正在读取背景图片…';
    });
    try {
      final XFile? picked = await _picker.pickImage(
        source: ImageSource.gallery,
        maxWidth: 1920,
        maxHeight: 1920,
        imageQuality: 82,
      );
      if (picked == null) {
        if (mounted) {
          setState(() => _bgNotice = '');
        }
        return;
      }
      final Uint8List bytes = await picked.readAsBytes();
      if (bytes.length > 3 * 1024 * 1024) {
        if (mounted) {
          setState(() => _bgNotice = '图片超过 3 MB，请换一张较小的图片。');
        }
        return;
      }
      await widget.controller.setCustomBackground(bytes);
      if (mounted) {
        setState(() => _bgNotice = '背景图已生效');
      }
    } on Exception {
      if (mounted) {
        setState(() => _bgNotice = '无法读取该图片，请重试。');
      }
    } finally {
      if (mounted) {
        setState(() => _picking = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);

    return AnimatedBuilder(
      animation: widget.controller,
      builder: (BuildContext context, Widget? child) {
        final AppearanceState state = widget.controller.appearance;
        final int hueValue = state.themeHue ?? 220;
        final Uint8List? bgBytes = widget.controller.backgroundBytes;

        return SingleChildScrollView(
          padding: EdgeInsets.fromLTRB(20, 16, 20, 20 + MediaQuery.viewInsetsOf(context).bottom),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  Text('调色盘与外观设置', style: theme.textTheme.titleLarge),
                  IconButton(
                    tooltip: '关闭外观设置',
                    onPressed: () => Navigator.of(context).pop(),
                    icon: const Icon(Icons.close),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              Text('显示模式', style: theme.textTheme.titleSmall),
              const SizedBox(height: 8),
              Row(
                children: PortalThemeMode.values.map((PortalThemeMode mode) {
                  final bool selected = state.mode == mode;
                  return Expanded(
                    child: Padding(
                      padding: const EdgeInsets.only(right: 6),
                      child: OutlinedButton.icon(
                        onPressed: () => unawaited(widget.controller.setThemeMode(mode)),
                        style: OutlinedButton.styleFrom(
                          backgroundColor: selected ? palette.accent : palette.surface,
                          foregroundColor: selected ? palette.onAccent : palette.ink,
                          side: BorderSide(color: selected ? palette.accent : palette.border),
                          padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 10),
                        ),
                        icon: Icon(switch (mode) {
                          PortalThemeMode.light => Icons.light_mode_outlined,
                          PortalThemeMode.dark => Icons.dark_mode_outlined,
                          PortalThemeMode.system => Icons.desktop_windows_outlined,
                        }, size: 16),
                        label: Text(mode.label, overflow: TextOverflow.ellipsis),
                      ),
                    ),
                  );
                }).toList(),
              ),
              const SizedBox(height: 16),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  Text('主题色相', style: theme.textTheme.titleSmall),
                  Text(
                    state.themeHue == null ? '默认' : '${state.themeHue}°',
                    style: theme.textTheme.bodySmall,
                  ),
                ],
              ),
              Slider(
                value: hueValue.toDouble(),
                max: 360,
                divisions: 360,
                onChanged: (double value) {
                  unawaited(widget.controller.setThemeHue(value.round(), syncRemote: false));
                },
                onChangeEnd: (double value) {
                  unawaited(widget.controller.setThemeHue(value.round()));
                },
              ),
              Align(
                alignment: Alignment.centerLeft,
                child: OutlinedButton(
                  onPressed: () => unawaited(widget.controller.setThemeHue(null)),
                  child: const Text('恢复默认色'),
                ),
              ),
              const Divider(height: 28),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  Text('字体风格', style: theme.textTheme.titleSmall),
                  Text(state.fontStyle.label, style: theme.textTheme.bodySmall),
                ],
              ),
              const SizedBox(height: 8),
              GridView.count(
                crossAxisCount: 2,
                shrinkWrap: true,
                physics: const NeverScrollableScrollPhysics(),
                mainAxisSpacing: 8,
                crossAxisSpacing: 8,
                childAspectRatio: 3.3,
                children: PortalFontStyle.values.map((PortalFontStyle preset) {
                  final bool selected = state.fontStyle == preset;
                  return OutlinedButton(
                    onPressed: () => unawaited(widget.controller.setFontStyle(preset)),
                    style: OutlinedButton.styleFrom(
                      backgroundColor: selected ? palette.accent : palette.surface,
                      foregroundColor: selected ? palette.onAccent : palette.ink,
                      side: BorderSide(color: selected ? palette.accent : palette.border),
                    ),
                    child: Text(
                      preset.label,
                      style: TextStyle(
                        fontFamily: preset.primaryFamily,
                        fontFamilyFallback: preset.fallbackFamilies,
                      ),
                    ),
                  );
                }).toList(),
              ),
              const Divider(height: 28),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  Text('自定义背景', style: theme.textTheme.titleSmall),
                  Text('${state.backgroundOpacity}%', style: theme.textTheme.bodySmall),
                ],
              ),
              const SizedBox(height: 8),
              Row(
                children: <Widget>[
                  OutlinedButton.icon(
                    onPressed: _picking ? null : _pickBackground,
                    icon: const Icon(Icons.image_outlined, size: 18),
                    label: const Text('上传背景图'),
                  ),
                  if (bgBytes != null) ...<Widget>[
                    const SizedBox(width: 8),
                    OutlinedButton(
                      onPressed: () async {
                        await widget.controller.clearCustomBackground();
                        if (mounted) {
                          setState(() => _bgNotice = '已恢复默认背景');
                        }
                      },
                      child: const Text('清除背景'),
                    ),
                  ],
                ],
              ),
              if (bgBytes != null) ...<Widget>[
                const SizedBox(height: 10),
                Container(
                  height: 72,
                  decoration: BoxDecoration(border: Border.all(color: palette.border)),
                  child: Image.memory(bgBytes, width: double.infinity, fit: BoxFit.cover),
                ),
              ],
              const SizedBox(height: 10),
              Text('背景透明度', style: theme.textTheme.bodySmall),
              Slider(
                value: state.backgroundOpacity.toDouble(),
                min: 5,
                max: 100,
                divisions: 95,
                onChanged: (double value) {
                  unawaited(widget.controller.setBackgroundOpacity(value.round(), persist: false));
                },
                onChangeEnd: (double value) {
                  unawaited(widget.controller.setBackgroundOpacity(value.round()));
                },
              ),
              if (_bgNotice.isNotEmpty) Text(_bgNotice, style: theme.textTheme.bodySmall),
            ],
          ),
        );
      },
    );
  }
}
