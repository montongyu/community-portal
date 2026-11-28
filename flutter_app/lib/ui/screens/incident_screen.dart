import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/auth_photo_view.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';

/// Resident incident center supporting case detail, attachment inspection, and revision-safe feedback.
class IncidentScreen extends StatefulWidget {
  /// Creates an [IncidentScreen].
  const IncidentScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<IncidentScreen> createState() => _IncidentScreenState();
}

class _IncidentScreenState extends State<IncidentScreen> {
  final TextEditingController _noteCtrl = TextEditingController();

  List<Map<String, Object?>> _incidents = const <Map<String, Object?>>[];
  Map<String, Object?>? _detail;
  int _selectedId = 0;
  String _outcome = '';
  bool _loaded = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_loadList());
      }
    });
  }

  @override
  void dispose() {
    _noteCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadList() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/incidents'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _incidents = asJsonMapList(data['incidents'] ?? data['entries']);
      _loaded = true;
    });
  }

  Future<void> _openDetail(int id) async {
    setState(() => _selectedId = id);
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/incidents/$id'),
    );
    if (!mounted || data == null) {
      return;
    }
    final List<Map<String, Object?>> outcomes = asJsonMapList(data['outcomes']);
    setState(() {
      _detail = data;
      _outcome = outcomes.isNotEmpty ? jsonString(outcomes.first, 'id') : '';
    });
  }

  Future<void> _submitFeedback(int revision) async {
    final String note = _noteCtrl.text.trim();
    if (_outcome.isEmpty || note.isEmpty) {
      return;
    }
    final Map<String, Object?>? updated = await widget.module.runWrite(
      () => widget.app.api.postJson('/incidents/$_selectedId/feedback', <String, Object?>{
        'revision': revision,
        'outcome': _outcome,
        'note': note,
      }),
      successNotice: '已提交异常反馈。',
    );
    if (mounted && updated != null) {
      _noteCtrl.clear();
      setState(() => _detail = updated);
    }
  }

  @override
  Widget build(BuildContext context) {
    final bool inDetail = _selectedId > 0 && _detail != null;
    return PortalPageSwitcher(
      forward: inDetail,
      child: KeyedSubtree(
        key: ValueKey<String>(inDetail ? 'inc-$_selectedId' : 'inc-list'),
        child: _buildBody(context),
      ),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);

    if (_selectedId > 0 && _detail != null) {
      final Map<String, Object?> inc = asJsonMap(_detail!['incident']);
      final List<Map<String, Object?>> outcomes = asJsonMapList(_detail!['outcomes']);
      final List<Map<String, Object?>> events = asJsonMapList(_detail!['events']);
      final int revision = jsonInt(_detail!, 'revision');

      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () {
                  setState(() {
                    _selectedId = 0;
                    _detail = null;
                  });
                  unawaited(_loadList());
                },
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回异常列表'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          PlanCard(
            title: '异常 #$_selectedId · ${jsonString(inc, 'categoryLabel')}',
            description: '${jsonString(inc, 'sourceLabel')} · ${jsonString(inc, 'severityLabel')}',
            badge: PortalStatusPill(
              label: jsonString(inc, 'statusLabel'),
              tone: PortalStatusPill.inferTone(jsonString(inc, 'statusLabel')),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Text(jsonString(inc, 'description')),
                const SizedBox(height: 8),
                Text(
                  '当前负责人：${jsonString(inc, 'handler', '待分派')}',
                  style: theme.textTheme.bodySmall,
                ),
                if (jsonBool(inc, 'hasAttachment')) ...<Widget>[
                  const SizedBox(height: 10),
                  AuthPhotoView(api: widget.app.api, path: '/incidents/$_selectedId/attachment'),
                ],
                if (outcomes.isNotEmpty) ...<Widget>[
                  const Divider(height: 24),
                  Text('居民反馈', style: theme.textTheme.titleSmall),
                  const SizedBox(height: 8),
                  DropdownButtonFormField<String>(
                    initialValue: _outcome,
                    decoration: const InputDecoration(labelText: '反馈结果'),
                    items: outcomes
                        .map(
                          (Map<String, Object?> o) => DropdownMenuItem<String>(
                            value: jsonString(o, 'id'),
                            child: Text(jsonString(o, 'label')),
                          ),
                        )
                        .toList(),
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _outcome = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _noteCtrl,
                    maxLines: 3,
                    decoration: const InputDecoration(labelText: '反馈说明'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: widget.module.saving
                        ? null
                        : () => unawaited(_submitFeedback(revision)),
                    child: const Text('提交异常反馈'),
                  ),
                ],
                if (events.isNotEmpty) ...<Widget>[
                  const Divider(height: 24),
                  Text('处理时间线', style: theme.textTheme.titleSmall),
                  ...events.map(
                    (Map<String, Object?> e) => Padding(
                      padding: const EdgeInsets.only(top: 6),
                      child: Text(
                        '${jsonString(e, 'actorName')} · ${jsonString(e, 'actionLabel')} · ${jsonString(e, 'happenedAt')}',
                        style: theme.textTheme.bodySmall,
                      ),
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      );
    }

    return RefreshIndicator(
      onRefresh: _loadList,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text('异常中心', style: theme.textTheme.headlineSmall)),
              OutlinedButton(onPressed: _loadList, child: const Text('刷新')),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_loaded && _incidents.isEmpty)
            const PlanCard(title: '异常记录', child: Text('暂无与您相关的异常记录。')),
          ..._incidents.map((Map<String, Object?> row) {
            final int id = jsonInt(row, 'id');
            final String status = jsonString(row, 'statusLabel');
            return Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Material(
                color: palette.surface,
                child: InkWell(
                  onTap: () => unawaited(_openDetail(id)),
                  child: Container(
                    padding: const EdgeInsets.all(14),
                    decoration: BoxDecoration(border: Border.all(color: palette.border)),
                    child: Row(
                      children: <Widget>[
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: <Widget>[
                              Text(
                                '异常 #$id · ${jsonString(row, 'categoryLabel')}',
                                style: theme.textTheme.titleSmall,
                              ),
                              Text(
                                '${jsonString(row, 'sourceLabel')} · ${jsonString(row, 'severityLabel')}',
                                style: theme.textTheme.bodySmall,
                              ),
                              if (jsonString(row, 'description').isNotEmpty)
                                Text(
                                  jsonString(row, 'description'),
                                  style: theme.textTheme.bodySmall,
                                ),
                            ],
                          ),
                        ),
                        PortalStatusPill(label: status, tone: PortalStatusPill.inferTone(status)),
                      ],
                    ),
                  ),
                ),
              ),
            );
          }),
        ],
      ),
    );
  }
}
