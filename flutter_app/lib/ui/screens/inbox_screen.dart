import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';
import '../widgets/portal_tabs.dart';

/// Unified inbox screen with segmented filters (`全部` / `未读` / `已读`), read-all, and feedback.
class InboxScreen extends StatefulWidget {
  /// Creates an [InboxScreen].
  const InboxScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<InboxScreen> createState() => _InboxScreenState();
}

class _InboxScreenState extends State<InboxScreen> {
  final TextEditingController _noteController = TextEditingController();
  String _filter = 'ALL';
  int _page = 1;
  int _lastPage = 1;
  int _unreadCount = 0;
  List<Map<String, Object?>> _entries = const <Map<String, Object?>>[];
  Map<String, Object?>? _detail;
  int _selectedId = 0;
  bool _loaded = false;
  String _outcome = '';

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
    _noteController.dispose();
    super.dispose();
  }

  Future<void> _loadList() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/messages?filter=$_filter&page=$_page'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _entries = asJsonMapList(data['entries']);
      _lastPage = jsonInt(data, 'lastPage', 1).clamp(1, 9999);
      _unreadCount = jsonInt(data, 'unreadCount');
      _loaded = true;
    });
    unawaited(widget.app.refreshUnreadCount());
  }

  Future<void> _openDetail(int id) async {
    setState(() => _selectedId = id);
    Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/messages/$id'),
    );
    if (!mounted || data == null) {
      return;
    }
    if (jsonBool(data, 'unread') && !jsonBool(data, 'expired')) {
      final Map<String, Object?>? updated = await widget.module.runWrite(
        () => widget.app.api.postJson('/messages/$id/read', const <String, Object?>{}),
      );
      if (mounted && updated != null) {
        data = updated;
        unawaited(widget.app.refreshUnreadCount());
      }
    }
    final List<Map<String, Object?>> outcomes = asJsonMapList(data['outcomes']);
    if (!mounted) {
      return;
    }
    setState(() {
      _detail = data;
      _outcome = outcomes.isNotEmpty ? jsonString(outcomes.first, 'id') : '';
    });
  }

  Future<void> _markAllRead() async {
    final Map<String, Object?>? ok = await widget.module.runWrite(
      () => widget.app.api.postJson('/messages/read-all', const <String, Object?>{}),
      successNotice: '已将全部未读消息标为已读。',
    );
    if (ok != null) {
      await _loadList();
    }
  }

  Future<void> _markRead(int id) async {
    final Map<String, Object?>? next = await widget.module.runWrite(
      () => widget.app.api.postJson('/messages/$id/read', const <String, Object?>{}),
      successNotice: '已标为已读。',
    );
    if (mounted && next != null) {
      setState(() => _detail = next);
      unawaited(widget.app.refreshUnreadCount());
    }
  }

  Future<void> _submitFeedback(int id) async {
    if (_outcome.isEmpty || _noteController.text.trim().isEmpty) {
      return;
    }
    final Map<String, Object?>? next = await widget.module.runWrite(
      () => widget.app.api.postJson('/messages/$id/feedback', <String, Object?>{
        'outcome': _outcome,
        'note': _noteController.text.trim(),
      }),
      successNotice: '提醒反馈已提交。',
    );
    if (mounted && next != null) {
      _noteController.clear();
      setState(() => _detail = next);
    }
  }

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);
    final Map<String, Object?>? detail = _detail;
    final bool inDetail = _selectedId > 0 && detail != null;

    final Widget view = inDetail
        ? _buildDetailView(detail, theme, palette)
        : _buildListView(theme, palette);

    return PortalPageSwitcher(
      forward: inDetail,
      child: KeyedSubtree(
        key: ValueKey<String>(inDetail ? 'inbox-detail-$_selectedId' : 'inbox-list'),
        child: view,
      ),
    );
  }

  Widget _buildDetailView(Map<String, Object?> detail, ThemeData theme, PortalPalette palette) {
    final List<Map<String, Object?>> outcomes = asJsonMapList(detail['outcomes']);
    final bool unread = jsonBool(detail, 'unread');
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
              label: const Text('返回消息列表'),
            ),
          ],
        ),
        const SizedBox(height: 12),
        PortalNoticeBanner(message: widget.module.error, isError: true),
        PortalNoticeBanner(message: widget.module.notice),
        const SizedBox(height: 10),
        PlanCard(
          title: jsonString(detail, 'title'),
          description: jsonString(detail, 'deliveredAt'),
          badge: PortalStatusPill(
            label: unread ? '未读' : '已读',
            tone: unread ? PortalStatusTone.warning : PortalStatusTone.success,
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              Text(jsonString(detail, 'body', jsonString(detail, 'summary'))),
              if (unread) ...<Widget>[
                const SizedBox(height: 14),
                OutlinedButton(
                  onPressed: widget.module.saving ? null : () => unawaited(_markRead(_selectedId)),
                  child: const Text('标为已读'),
                ),
              ],
              if (outcomes.isNotEmpty) ...<Widget>[
                Divider(height: 28, color: palette.border),
                DropdownButtonFormField<String>(
                  initialValue: _outcome.isEmpty ? null : _outcome,
                  decoration: const InputDecoration(labelText: '反馈结果'),
                  items: outcomes
                      .map(
                        (Map<String, Object?> item) => DropdownMenuItem<String>(
                          value: jsonString(item, 'id'),
                          child: Text(jsonString(item, 'label', jsonString(item, 'id'))),
                        ),
                      )
                      .toList(),
                  onChanged: (String? next) => setState(() => _outcome = next ?? ''),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: _noteController,
                  maxLines: 3,
                  decoration: const InputDecoration(labelText: '反馈说明'),
                ),
                const SizedBox(height: 12),
                PortalActionButton(
                  label: '提交反馈',
                  loading: widget.module.saving,
                  onPressed: () => unawaited(_submitFeedback(_selectedId)),
                ),
              ],
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildListView(ThemeData theme, PortalPalette palette) => RefreshIndicator(
    onRefresh: _loadList,
    child: ListView(
      padding: const EdgeInsets.all(20),
      children: <Widget>[
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: 12,
          runSpacing: 10,
          children: <Widget>[
            Text('站内消息', style: theme.textTheme.headlineSmall),
            Row(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                if (_unreadCount > 0)
                  OutlinedButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_markAllRead()),
                    child: Text('全部已读（$_unreadCount）'),
                  ),
                const SizedBox(width: 8),
                OutlinedButton.icon(
                  onPressed: _loadList,
                  icon: const Icon(Icons.refresh, size: 17),
                  label: const Text('刷新'),
                ),
              ],
            ),
          ],
        ),
        const SizedBox(height: 12),
        PortalSegmentedTabs<String>(
          options: const <PortalTabOption<String>>[
            PortalTabOption<String>(value: 'ALL', label: '全部'),
            PortalTabOption<String>(value: 'UNREAD', label: '未读'),
            PortalTabOption<String>(value: 'READ', label: '已读'),
          ],
          selected: _filter,
          onSelected: (String next) {
            if (widget.module.saving || next == _filter) {
              return;
            }
            setState(() {
              _filter = next;
              _page = 1;
            });
            unawaited(_loadList());
          },
        ),
        const SizedBox(height: 12),
        PortalNoticeBanner(message: widget.module.error, isError: true),
        PortalNoticeBanner(message: widget.module.notice),
        PortalFadeSwitcher(
          child: Column(
            key: ValueKey<String>('inbox-$_filter-$_page'),
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              if (_loaded && _entries.isEmpty)
                const PlanCard(title: '消息列表', child: Text('暂无符合条件的站内消息。')),
              ..._entries.map((Map<String, Object?> row) {
                final int id = jsonInt(row, 'id');
                final bool unread = jsonBool(row, 'unread');
                final String statusLabel = jsonBool(row, 'expired')
                    ? '已失效'
                    : (unread ? '未读' : '已读');
                return Padding(
                  padding: const EdgeInsets.only(bottom: 10),
                  child: PortalPressable(
                    onTap: () => unawaited(_openDetail(id)),
                    color: palette.surface,
                    border: Border.all(color: palette.border),
                    padding: const EdgeInsets.all(14),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Row(
                          children: <Widget>[
                            Expanded(
                              child: Text(
                                jsonString(row, 'title'),
                                style: theme.textTheme.titleSmall,
                              ),
                            ),
                            PortalStatusPill(
                              label: statusLabel,
                              tone: PortalStatusPill.inferTone(statusLabel),
                            ),
                          ],
                        ),
                        const SizedBox(height: 6),
                        Text(jsonString(row, 'summary'), style: theme.textTheme.bodyMedium),
                        const SizedBox(height: 4),
                        Text(jsonString(row, 'deliveredAt'), style: theme.textTheme.bodySmall),
                      ],
                    ),
                  ),
                );
              }),
            ],
          ),
        ),
        if (_lastPage > 1)
          Row(
            mainAxisAlignment: MainAxisAlignment.end,
            children: <Widget>[
              OutlinedButton(
                onPressed: _page > 1
                    ? () {
                        setState(() => _page--);
                        unawaited(_loadList());
                      }
                    : null,
                child: const Text('上一页'),
              ),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 12),
                child: Text('$_page / $_lastPage'),
              ),
              OutlinedButton(
                onPressed: _page < _lastPage
                    ? () {
                        setState(() => _page++);
                        unawaited(_loadList());
                      }
                    : null,
                child: const Text('下一页'),
              ),
            ],
          ),
      ],
    ),
  );
}
