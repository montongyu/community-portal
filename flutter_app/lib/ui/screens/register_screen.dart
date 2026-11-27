import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../services/portal_api_client.dart';
import '../../state/app_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';

/// Registration screen mirroring the web identity selector and flush password eye toggles.
class RegisterScreen extends StatefulWidget {
  /// Creates a [RegisterScreen].
  const RegisterScreen({required this.controller, required this.onBackToLogin, super.key});

  /// Root application controller.
  final AppController controller;

  /// Callback to return to [LoginScreen].
  final VoidCallback onBackToLogin;

  @override
  State<RegisterScreen> createState() => _RegisterScreenState();
}

class _RegisterScreenState extends State<RegisterScreen> {
  final TextEditingController _usernameController = TextEditingController();
  final TextEditingController _displayNameController = TextEditingController();
  final TextEditingController _invitationController = TextEditingController();
  final TextEditingController _passwordController = TextEditingController();
  final TextEditingController _confirmController = TextEditingController();

  List<Map<String, Object?>> _communities = const <Map<String, Object?>>[];
  String _role = PortalRole.resident.apiName;
  int? _communityId;
  bool _loading = false;
  bool _submitting = false;
  bool _obscurePassword = true;
  bool _obscureConfirm = true;
  String _error = '';

  @override
  void initState() {
    super.initState();
    unawaited(_loadOptions());
  }

  @override
  void dispose() {
    _usernameController.dispose();
    _displayNameController.dispose();
    _invitationController.dispose();
    _passwordController.dispose();
    _confirmController.dispose();
    super.dispose();
  }

  Future<void> _loadOptions() async {
    setState(() {
      _loading = true;
      _error = '';
    });
    try {
      final Map<String, Object?> opts = await widget.controller.api.fetchRegistrationOptions();
      final List<Map<String, Object?>> list = asJsonMapList(opts['communities']);
      if (!mounted) {
        return;
      }
      setState(() {
        _communities = list;
        if (list.isNotEmpty) {
          _communityId = jsonInt(list.first, 'id');
        }
      });
    } on ApiException catch (failure) {
      if (mounted) {
        setState(() => _error = failure.message);
      }
    } finally {
      if (mounted) {
        setState(() => _loading = false);
      }
    }
  }

  Future<void> _submit() async {
    if (_submitting) {
      return;
    }
    setState(() {
      _submitting = true;
      _error = '';
    });
    try {
      final Map<String, Object?> payload = <String, Object?>{
        'identity': _role,
        'username': _usernameController.text.trim(),
        'displayName': _displayNameController.text.trim(),
        'communityId': _communityId ?? 1,
        'password': _passwordController.text,
        'confirmPassword': _confirmController.text,
        if (_role == 'ADMIN') 'invitation': _invitationController.text.trim(),
      };
      await widget.controller.api.register(payload);
      if (!mounted) {
        return;
      }
      await widget.controller.logout(
        notice: _role == 'RESIDENT' ? '注册成功，请使用新账号登录。' : '注册申请已提交，请等待管理员审核通过后登录。',
      );
      if (mounted) {
        widget.onBackToLogin();
      }
    } on ApiException catch (failure) {
      if (mounted) {
        setState(() => _error = failure.message);
      }
    } finally {
      if (mounted) {
        setState(() => _submitting = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);

    return Scaffold(
      backgroundColor: palette.canvas,
      appBar: AppBar(
        backgroundColor: palette.surface,
        elevation: 0,
        title: const Text('注册社区账号'),
        leading: IconButton(
          tooltip: '返回登录',
          onPressed: widget.onBackToLogin,
          icon: const Icon(Icons.arrow_back),
        ),
      ),
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(20),
          child: Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 540),
              child: PlanCard(
                title: '选择身份注册',
                description: '居民可自助注册，工作人员由社区审核，管理员须持邀请码。',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: <Widget>[
                    if (_error.isNotEmpty) ...<Widget>[
                      PortalNoticeBanner(message: _error, isError: true),
                      const SizedBox(height: 12),
                    ],
                    if (_loading) ...<Widget>[
                      const LinearProgressIndicator(),
                      const SizedBox(height: 12),
                    ],
                    DropdownButtonFormField<String>(
                      initialValue: _role,
                      decoration: const InputDecoration(labelText: '注册身份'),
                      items: PortalRole.values
                          .map(
                            (PortalRole role) => DropdownMenuItem<String>(
                              value: role.apiName,
                              child: Text(role.identityName),
                            ),
                          )
                          .toList(),
                      onChanged: (String? next) {
                        if (next != null) {
                          setState(() => _role = next);
                        }
                      },
                    ),
                    const SizedBox(height: 12),
                    if (_communities.isNotEmpty) ...<Widget>[
                      DropdownButtonFormField<int>(
                        initialValue: _communityId,
                        decoration: const InputDecoration(labelText: '所属社区'),
                        items: _communities
                            .map(
                              (Map<String, Object?> item) => DropdownMenuItem<int>(
                                value: jsonInt(item, 'id'),
                                child: Text(jsonString(item, 'name')),
                              ),
                            )
                            .toList(),
                        onChanged: (int? next) => setState(() => _communityId = next),
                      ),
                      const SizedBox(height: 12),
                    ],
                    TextField(
                      controller: _usernameController,
                      decoration: const InputDecoration(labelText: '账号'),
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: _displayNameController,
                      decoration: const InputDecoration(labelText: '显示名称'),
                    ),
                    if (_role == 'ADMIN') ...<Widget>[
                      const SizedBox(height: 12),
                      TextField(
                        controller: _invitationController,
                        decoration: const InputDecoration(labelText: '管理员邀请码'),
                      ),
                    ],
                    const SizedBox(height: 12),
                    TextField(
                      controller: _passwordController,
                      obscureText: _obscurePassword,
                      decoration: InputDecoration(
                        labelText: '密码（至少 8 位）',
                        suffixIcon: IconButton(
                          tooltip: _obscurePassword ? '显示密码' : '隐藏密码',
                          onPressed: () => setState(() => _obscurePassword = !_obscurePassword),
                          icon: Icon(
                            _obscurePassword
                                ? Icons.visibility_outlined
                                : Icons.visibility_off_outlined,
                          ),
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: _confirmController,
                      obscureText: _obscureConfirm,
                      decoration: InputDecoration(
                        labelText: '确认密码',
                        suffixIcon: IconButton(
                          tooltip: _obscureConfirm ? '显示确认密码' : '隐藏确认密码',
                          onPressed: () => setState(() => _obscureConfirm = !_obscureConfirm),
                          icon: Icon(
                            _obscureConfirm
                                ? Icons.visibility_outlined
                                : Icons.visibility_off_outlined,
                          ),
                        ),
                      ),
                    ),
                    const SizedBox(height: 18),
                    FilledButton(
                      onPressed: _submitting ? null : () => unawaited(_submit()),
                      child: Text(_submitting ? '正在提交…' : '提交注册'),
                    ),
                    const SizedBox(height: 10),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: TextButton(
                        onPressed: widget.onBackToLogin,
                        child: Text('‹ 返回登录', style: theme.textTheme.labelLarge),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
