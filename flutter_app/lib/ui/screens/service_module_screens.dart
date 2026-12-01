import 'dart:async';
import 'dart:typed_data';

import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/appearance_sheet.dart';
import '../widgets/auth_photo_view.dart';
import '../widgets/plan_card.dart';

/// Profile, preset/custom avatar upload, password change, and visual appearance screen.
class ProfileScreen extends StatefulWidget {
  /// Creates a [ProfileScreen].
  const ProfileScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<ProfileScreen> createState() => _ProfileScreenState();
}

class _ProfileScreenState extends State<ProfileScreen> {
  static const List<(String, String)> _presetAvatars = <(String, String)>[
    ('initial', '默认首字'),
    ('av-01', '晨曦绿'),
    ('av-02', '晴空蓝'),
    ('av-03', '暖阳橙'),
    ('av-04', '暮紫'),
    ('av-05', '松烟灰'),
    ('av-06', '珊瑚红'),
  ];

  final TextEditingController _nameController = TextEditingController();
  final TextEditingController _phoneController = TextEditingController();
  final TextEditingController _emailController = TextEditingController();
  final TextEditingController _oldPwdController = TextEditingController();
  final TextEditingController _newPwdController = TextEditingController();
  final ImagePicker _picker = ImagePicker();

  bool _obscureOldPwd = true;
  bool _obscureNewPwd = true;

  @override
  void initState() {
    super.initState();
    final UserProfile? p = widget.app.profile;
    _nameController.text = p?.displayName ?? '';
    _phoneController.text = p?.phone ?? '';
    _emailController.text = p?.email ?? '';
  }

  @override
  void dispose() {
    _nameController.dispose();
    _phoneController.dispose();
    _emailController.dispose();
    _oldPwdController.dispose();
    _newPwdController.dispose();
    super.dispose();
  }

  Future<void> _saveProfile() async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.putJson('/profile', <String, Object?>{
        'displayName': _nameController.text.trim(),
        'phone': _phoneController.text.trim(),
        'email': _emailController.text.trim(),
      }),
      successNotice: '个人资料已更新。',
    );
    if (res != null && mounted) {
      await widget.app.refreshProfile();
    }
  }

  Future<void> _choosePresetAvatar(String avatarId) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.putJson('/profile/avatar', <String, Object?>{'avatarId': avatarId}),
      successNotice: '头像预设已更新。',
    );
    if (res != null && mounted) {
      await widget.app.refreshProfile();
    }
  }

  Future<void> _uploadAvatar() async {
    final XFile? file = await _picker.pickImage(
      source: ImageSource.gallery,
      maxWidth: 1024,
      maxHeight: 1024,
      imageQuality: 85,
    );
    if (file == null) {
      return;
    }
    final Uint8List bytes = await file.readAsBytes();
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postMultipart(
        path: '/profile/avatar',
        fields: const <String, String>{},
        fileField: 'image',
        filename: 'avatar.jpg',
        fileBytes: bytes,
      ),
      successNotice: '头像已上传更新。',
    );
    if (res != null && mounted) {
      await widget.app.refreshProfile();
    }
  }

  Future<void> _changePassword() async {
    if (_oldPwdController.text.isEmpty || _newPwdController.text.length < 8) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/profile/password', <String, Object?>{
        'currentPassword': _oldPwdController.text,
        'newPassword': _newPwdController.text,
        'confirmPassword': _newPwdController.text,
      }),
      successNotice: '密码已修改。',
    );
    if (res != null && mounted) {
      _oldPwdController.clear();
      _newPwdController.clear();
    }
  }

  @override
  Widget build(BuildContext context) {
    final UserProfile? profile = widget.app.profile;
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    final bool hasCustomAvatar = (profile?.avatarId ?? 'initial') != 'initial';

    return ListView(
      padding: const EdgeInsets.all(20),
      children: <Widget>[
        Text('个人信息与账号设置', style: theme.textTheme.headlineSmall),
        const SizedBox(height: 12),
        PortalNoticeBanner(message: widget.module.error, isError: true),
        PortalNoticeBanner(message: widget.module.notice),
        const SizedBox(height: 10),
        PlanCard(
          title: profile?.displayName ?? '当前用户',
          description: '${profile?.role.identityName ?? ''} · ${profile?.communityName ?? ''}',
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              Row(
                children: <Widget>[
                  Container(
                    width: 72,
                    height: 72,
                    decoration: BoxDecoration(
                      color: palette.surfaceSoft,
                      border: Border.all(color: palette.border),
                    ),
                    alignment: Alignment.center,
                    child: hasCustomAvatar
                        ? AuthPhotoView(
                            api: widget.app.api,
                            path: '/profile/avatar?v=${profile?.avatarId ?? ''}',
                            height: 72,
                            placeholderText: profile?.initialLetter ?? '邻',
                          )
                        : Text(profile?.initialLetter ?? '邻', style: theme.textTheme.headlineSmall),
                  ),
                  const SizedBox(width: 14),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text('账号：${profile?.username ?? ''}', style: theme.textTheme.titleSmall),
                        const SizedBox(height: 4),
                        Text(
                          '头像标识：${profile?.avatarId ?? 'initial'}',
                          style: theme.textTheme.bodySmall,
                        ),
                        const SizedBox(height: 8),
                        OutlinedButton(
                          onPressed: widget.module.saving ? null : () => unawaited(_uploadAvatar()),
                          child: const Text('上传新头像'),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              Text('快捷头像预设', style: theme.textTheme.labelMedium),
              const SizedBox(height: 6),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: _presetAvatars.map(((String, String) entry) {
                  final bool selected = profile?.avatarId == entry.$1;
                  return OutlinedButton(
                    onPressed: widget.module.saving
                        ? null
                        : () => unawaited(_choosePresetAvatar(entry.$1)),
                    style: OutlinedButton.styleFrom(
                      backgroundColor: selected ? palette.accent : palette.surface,
                      foregroundColor: selected ? palette.onAccent : palette.ink,
                      side: BorderSide(color: selected ? palette.accent : palette.border),
                    ),
                    child: Text(entry.$2),
                  );
                }).toList(),
              ),
              const SizedBox(height: 14),
              TextField(
                controller: _nameController,
                decoration: const InputDecoration(labelText: '姓名'),
              ),
              const SizedBox(height: 10),
              TextField(
                controller: _phoneController,
                decoration: const InputDecoration(labelText: '手机号'),
              ),
              const SizedBox(height: 10),
              TextField(
                controller: _emailController,
                decoration: const InputDecoration(labelText: '邮箱'),
              ),
              const SizedBox(height: 14),
              Wrap(
                spacing: 10,
                runSpacing: 10,
                children: <Widget>[
                  FilledButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_saveProfile()),
                    child: const Text('保存资料'),
                  ),
                  OutlinedButton(
                    onPressed: () => unawaited(showAppearanceSheet(context, widget.app)),
                    child: const Text('调色盘 / 字体 / 背景'),
                  ),
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),
        PlanCard(
          title: '修改密码',
          collapsible: true,
          initiallyExpanded: false,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              TextField(
                controller: _oldPwdController,
                obscureText: _obscureOldPwd,
                decoration: InputDecoration(
                  labelText: '当前密码',
                  suffixIcon: IconButton(
                    tooltip: _obscureOldPwd ? '显示密码' : '隐藏密码',
                    onPressed: () => setState(() => _obscureOldPwd = !_obscureOldPwd),
                    icon: Icon(
                      _obscureOldPwd ? Icons.visibility_outlined : Icons.visibility_off_outlined,
                      size: 20,
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 10),
              TextField(
                controller: _newPwdController,
                obscureText: _obscureNewPwd,
                decoration: InputDecoration(
                  labelText: '新密码（至少 8 位）',
                  suffixIcon: IconButton(
                    tooltip: _obscureNewPwd ? '显示密码' : '隐藏密码',
                    onPressed: () => setState(() => _obscureNewPwd = !_obscureNewPwd),
                    icon: Icon(
                      _obscureNewPwd ? Icons.visibility_outlined : Icons.visibility_off_outlined,
                      size: 20,
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 12),
              OutlinedButton(
                onPressed: widget.module.saving ? null : () => unawaited(_changePassword()),
                child: const Text('确认修改密码'),
              ),
            ],
          ),
        ),
        const SizedBox(height: 14),
        OutlinedButton(
          onPressed: widget.app.busy ? null : () => unawaited(widget.app.logout()),
          child: const Text('退出登录'),
        ),
      ],
    );
  }
}
