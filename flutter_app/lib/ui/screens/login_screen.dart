import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../state/app_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';

/// Web-aligned login view featuring an embedded password-visibility eye icon flush-aligned with inputs.
class LoginScreen extends StatefulWidget {
  /// Creates a [LoginScreen].
  const LoginScreen({required this.controller, required this.onOpenRegister, super.key});

  /// Root application controller.
  final AppController controller;

  /// Callback to navigate to the registration form.
  final VoidCallback onOpenRegister;

  @override
  State<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends State<LoginScreen> {
  final TextEditingController _usernameController = TextEditingController();
  final TextEditingController _passwordController = TextEditingController();
  late final TextEditingController _endpointController;
  bool _obscurePassword = true;
  bool _editingEndpoint = false;

  @override
  void initState() {
    super.initState();
    _endpointController = TextEditingController(text: widget.controller.endpoint);
  }

  @override
  void dispose() {
    _usernameController.dispose();
    _passwordController.dispose();
    _endpointController.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    await widget.controller.login(
      username: _usernameController.text,
      password: _passwordController.text,
    );
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);

    return Scaffold(
      backgroundColor: palette.canvas,
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(20),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 480),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  Container(
                    padding: const EdgeInsets.all(20),
                    decoration: BoxDecoration(
                      color: const Color(0xFF1F273B),
                      border: Border.all(color: palette.border),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text(
                          '社区一站式服务平台',
                          style: theme.textTheme.titleSmall?.copyWith(color: Colors.white70),
                        ),
                        const SizedBox(height: 10),
                        Text(
                          '智慧社区\n一站通办',
                          style: theme.textTheme.headlineSmall?.copyWith(
                            color: Colors.white,
                            fontSize: 28,
                            height: 1.2,
                          ),
                        ),
                      ],
                    ),
                  ),
                  Container(
                    padding: const EdgeInsets.all(24),
                    decoration: BoxDecoration(
                      color: palette.surface,
                      border: Border(
                        left: BorderSide(color: palette.border),
                        right: BorderSide(color: palette.border),
                        bottom: BorderSide(color: palette.border),
                      ),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: <Widget>[
                        Text('登录社区服务', style: theme.textTheme.titleLarge),
                        const SizedBox(height: 14),
                        if (widget.controller.errorMessage.isNotEmpty) ...<Widget>[
                          PortalNoticeBanner(
                            message: widget.controller.errorMessage,
                            isError: true,
                          ),
                          const SizedBox(height: 12),
                        ],
                        if (widget.controller.noticeMessage.isNotEmpty) ...<Widget>[
                          PortalNoticeBanner(message: widget.controller.noticeMessage),
                          const SizedBox(height: 12),
                        ],
                        Text('账号', style: theme.textTheme.labelLarge),
                        const SizedBox(height: 6),
                        TextField(
                          controller: _usernameController,
                          enabled: !widget.controller.busy,
                          textInputAction: TextInputAction.next,
                          decoration: const InputDecoration(hintText: '输入社区账号'),
                        ),
                        const SizedBox(height: 14),
                        Text('密码', style: theme.textTheme.labelLarge),
                        const SizedBox(height: 6),
                        TextField(
                          controller: _passwordController,
                          enabled: !widget.controller.busy,
                          obscureText: _obscurePassword,
                          textInputAction: TextInputAction.done,
                          onSubmitted: (_) => unawaited(_submit()),
                          decoration: InputDecoration(
                            hintText: '输入密码',
                            suffixIcon: IconButton(
                              tooltip: _obscurePassword ? '显示密码' : '隐藏密码',
                              onPressed: () => setState(() => _obscurePassword = !_obscurePassword),
                              icon: Icon(
                                _obscurePassword
                                    ? Icons.visibility_outlined
                                    : Icons.visibility_off_outlined,
                                size: 20,
                              ),
                            ),
                          ),
                        ),
                        const SizedBox(height: 18),
                        FilledButton(
                          onPressed: widget.controller.busy ? null : () => unawaited(_submit()),
                          child: Text(widget.controller.busy ? '正在登录…' : '登录'),
                        ),
                        const SizedBox(height: 14),
                        Wrap(
                          crossAxisAlignment: WrapCrossAlignment.center,
                          spacing: 8,
                          children: <Widget>[
                            Text('没有账号？', style: theme.textTheme.bodyMedium),
                            OutlinedButton(
                              onPressed: widget.controller.busy ? null : widget.onOpenRegister,
                              child: const Text('选择身份注册'),
                            ),
                          ],
                        ),
                        const SizedBox(height: 10),
                        Align(
                          alignment: Alignment.centerLeft,
                          child: TextButton.icon(
                            onPressed: () => setState(() => _editingEndpoint = !_editingEndpoint),
                            icon: const Icon(Icons.dns_outlined, size: 17),
                            label: Text('服务端：${widget.controller.endpoint}'),
                          ),
                        ),
                        if (_editingEndpoint) ...<Widget>[
                          const SizedBox(height: 8),
                          TextField(
                            controller: _endpointController,
                            decoration: const InputDecoration(
                              labelText: '服务端地址',
                              hintText: 'https://47.111.92.135',
                            ),
                          ),
                          const SizedBox(height: 8),
                          OutlinedButton(
                            onPressed: widget.controller.busy
                                ? null
                                : () => unawaited(
                                    widget.controller.updateEndpoint(_endpointController.text),
                                  ),
                            child: const Text('保存服务端地址'),
                          ),
                        ],
                      ],
                    ),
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
