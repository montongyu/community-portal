import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_tabs.dart';

enum _SquareTab { posts, events, wishes }

/// Neighborhood square screen featuring topics, events signup, and wishlist.
class SquareScreen extends StatefulWidget {
  /// Creates a [SquareScreen].
  const SquareScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<SquareScreen> createState() => _SquareScreenState();
}

class _SquareScreenState extends State<SquareScreen> {
  final TextEditingController _titleController = TextEditingController();
  final TextEditingController _bodyController = TextEditingController();
  final TextEditingController _replyController = TextEditingController();
  final Uuid _uuid = const Uuid();

  _SquareTab _tab = _SquareTab.posts;
  String _sort = 'latest';
  bool _minePosts = false;
  bool _mineEvents = false;
  bool _loaded = false;
  bool _composing = false;

  List<Map<String, Object?>> _posts = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _events = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _wishes = const <Map<String, Object?>>[];
  Map<String, Object?>? _postDetail;
  int _selectedPostId = 0;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_load());
      }
    });
  }

  @override
  void dispose() {
    _titleController.dispose();
    _bodyController.dispose();
    _replyController.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    switch (_tab) {
      case _SquareTab.posts:
        final String path = _minePosts ? '/square/posts/mine' : '/square/posts?sort=$_sort';
        final Map<String, Object?>? data = await widget.module.runRead(
          () => widget.app.api.getJson(path),
        );
        if (mounted && data != null) {
          setState(() {
            _posts = asJsonMapList(data['posts'] ?? data['entries']);
            _loaded = true;
          });
        }
      case _SquareTab.events:
        final String path = '/square/events?mine=$_mineEvents';
        final Map<String, Object?>? data = await widget.module.runRead(
          () => widget.app.api.getJson(path),
        );
        if (mounted && data != null) {
          setState(() {
            _events = asJsonMapList(data['events'] ?? data['entries']);
            _loaded = true;
          });
        }
      case _SquareTab.wishes:
        final Map<String, Object?>? data = await widget.module.runRead(
          () => widget.app.api.getJson('/square/wishes'),
        );
        if (mounted && data != null) {
          setState(() {
            _wishes = asJsonMapList(data['wishes'] ?? data['entries']);
            _loaded = true;
          });
        }
    }
  }

  Future<void> _openPost(int id) async {
    setState(() => _selectedPostId = id);
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/square/posts/$id'),
    );
    if (mounted && data != null) {
      setState(() => _postDetail = data);
    }
  }

  Future<void> _submitPost() async {
    if (_titleController.text.trim().isEmpty || _bodyController.text.trim().isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/square/posts', <String, Object?>{
        'requestId': _uuid.v4(),
        'title': _titleController.text.trim(),
        'category': '邻里交流',
        'body': _bodyController.text.trim(),
      }),
      successNotice: '话题已提交。',
    );
    if (!mounted || res == null) {
      return;
    }
    _titleController.clear();
    _bodyController.clear();
    setState(() => _composing = false);
    await _load();
  }

  Future<void> _submitReply(int postId) async {
    if (_replyController.text.trim().isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/square/posts/$postId/replies', <String, Object?>{
        'body': _replyController.text.trim(),
      }),
      successNotice: '回复已发布。',
    );
    if (mounted && res != null) {
      _replyController.clear();
      await _openPost(postId);
    }
  }

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);
    final Map<String, Object?>? postDetail = _postDetail;

    if (_selectedPostId > 0 && postDetail != null) {
      final Map<String, Object?> post = asJsonMap(postDetail['post'] ?? postDetail);
      final List<Map<String, Object?>> replies = asJsonMapList(postDetail['replies']);
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => setState(() {
                  _selectedPostId = 0;
                  _postDetail = null;
                }),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回广场'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PlanCard(
            title: jsonString(post, 'title'),
            description: '${jsonString(post, 'author')} · ${jsonString(post, 'createdAt')}',
            badge: PortalStatusPill(label: jsonString(post, 'category', '话题')),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Text(jsonString(post, 'body', jsonString(post, 'excerpt'))),
                Divider(height: 24, color: palette.border),
                Text('回复 (${replies.length})', style: theme.textTheme.titleSmall),
                const SizedBox(height: 8),
                ...replies.map(
                  (Map<String, Object?> r) => Container(
                    padding: const EdgeInsets.symmetric(vertical: 8),
                    decoration: BoxDecoration(
                      border: Border(bottom: BorderSide(color: palette.border)),
                    ),
                    child: Text(
                      '${jsonString(r, 'author')}：${jsonString(r, 'body')}',
                      style: theme.textTheme.bodyMedium,
                    ),
                  ),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: _replyController,
                  decoration: const InputDecoration(labelText: '添加回复'),
                ),
                const SizedBox(height: 10),
                FilledButton(
                  onPressed: widget.module.saving
                      ? null
                      : () => unawaited(_submitReply(_selectedPostId)),
                  child: const Text('发送回复'),
                ),
              ],
            ),
          ),
        ],
      );
    }

    if (_composing) {
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => setState(() => _composing = false),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PlanCard(
            title: _tab == _SquareTab.wishes ? '提出社区建议 / 愿望' : '发布新帖',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                TextField(
                  controller: _titleController,
                  decoration: const InputDecoration(labelText: '标题'),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: _bodyController,
                  maxLines: 5,
                  decoration: const InputDecoration(labelText: '正文内容'),
                ),
                const SizedBox(height: 16),
                FilledButton(
                  onPressed: widget.module.saving
                      ? null
                      : () async {
                          if (_tab == _SquareTab.wishes) {
                            final Map<String, Object?>? ok = await widget.module.runWrite(
                              () => widget.app.api.postJson('/square/wishes', <String, Object?>{
                                'title': _titleController.text.trim(),
                                'description': _bodyController.text.trim(),
                              }),
                              successNotice: '建议已提交。',
                            );
                            if (mounted && ok != null) {
                              _titleController.clear();
                              _bodyController.clear();
                              setState(() => _composing = false);
                              await _load();
                            }
                          } else {
                            await _submitPost();
                          }
                        },
                  child: const Text('提交发布'),
                ),
              ],
            ),
          ),
        ],
      );
    }

    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 12,
            children: <Widget>[
              Text('邻里广场', style: theme.textTheme.headlineSmall),
              if (_tab != _SquareTab.events)
                FilledButton(
                  onPressed: () => setState(() => _composing = true),
                  child: Text(_tab == _SquareTab.wishes ? '＋ 提出建议' : '＋ 发帖'),
                ),
            ],
          ),
          const SizedBox(height: 12),
          PortalSegmentedTabs<_SquareTab>(
            options: const <PortalTabOption<_SquareTab>>[
              PortalTabOption<_SquareTab>(value: _SquareTab.posts, label: '话题广场'),
              PortalTabOption<_SquareTab>(value: _SquareTab.events, label: '社区活动'),
              PortalTabOption<_SquareTab>(value: _SquareTab.wishes, label: '愿望清单'),
            ],
            selected: _tab,
            onSelected: (_SquareTab next) {
              if (next == _tab) {
                return;
              }
              setState(() => _tab = next);
              unawaited(_load());
            },
          ),
          const SizedBox(height: 10),
          if (_tab == _SquareTab.posts)
            PortalSegmentedTabs<String>(
              options: const <PortalTabOption<String>>[
                PortalTabOption<String>(value: 'latest', label: '最新'),
                PortalTabOption<String>(value: 'popular', label: '热门'),
                PortalTabOption<String>(value: 'mine', label: '我的'),
              ],
              selected: _minePosts ? 'mine' : _sort,
              onSelected: (String value) {
                setState(() {
                  if (value == 'mine') {
                    _minePosts = true;
                  } else {
                    _minePosts = false;
                    _sort = value;
                  }
                });
                unawaited(_load());
              },
            ),
          if (_tab == _SquareTab.events)
            PortalSegmentedTabs<bool>(
              options: const <PortalTabOption<bool>>[
                PortalTabOption<bool>(value: false, label: '全部活动'),
                PortalTabOption<bool>(value: true, label: '我报名的'),
              ],
              selected: _mineEvents,
              onSelected: (bool next) {
                setState(() => _mineEvents = next);
                unawaited(_load());
              },
            ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_tab == _SquareTab.posts) ...<Widget>[
            if (_loaded && _posts.isEmpty) const PlanCard(title: '话题广场', child: Text('暂无符合条件的话题。')),
            ..._posts.map((Map<String, Object?> post) {
              final int id = jsonInt(post, 'id');
              return Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: Material(
                  color: palette.surface,
                  child: InkWell(
                    onTap: () => unawaited(_openPost(id)),
                    child: Container(
                      padding: const EdgeInsets.all(14),
                      decoration: BoxDecoration(border: Border.all(color: palette.border)),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Row(
                            children: <Widget>[
                              Expanded(
                                child: Text(
                                  jsonString(post, 'title'),
                                  style: theme.textTheme.titleSmall,
                                ),
                              ),
                              PortalStatusPill(label: jsonString(post, 'category', '话题')),
                            ],
                          ),
                          const SizedBox(height: 6),
                          Text(jsonString(post, 'excerpt'), style: theme.textTheme.bodyMedium),
                          const SizedBox(height: 6),
                          Text(
                            '${jsonString(post, 'author')} · 赞 ${jsonInt(post, 'votes')} · 回复 ${jsonInt(post, 'replyCount')}',
                            style: theme.textTheme.bodySmall,
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              );
            }),
          ],
          if (_tab == _SquareTab.events) ...<Widget>[
            if (_loaded && _events.isEmpty) const PlanCard(title: '社区活动', child: Text('暂无社区活动记录。')),
            ..._events.map((Map<String, Object?> ev) {
              final int id = jsonInt(ev, 'id');
              final bool joined = jsonBool(ev, 'joined');
              final bool open = jsonBool(ev, 'open');
              return Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: PlanCard(
                  title: jsonString(ev, 'name'),
                  description: jsonString(ev, 'location'),
                  badge: PortalStatusPill(label: jsonString(ev, 'status', '进行中')),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      Text(jsonString(ev, 'description')),
                      if (open) ...<Widget>[
                        const SizedBox(height: 10),
                        OutlinedButton(
                          onPressed: widget.module.saving
                              ? null
                              : () async {
                                  await widget.module.runWrite(
                                    () => widget.app.api.postJson(
                                      '/square/events/$id/${joined ? 'cancel' : 'signup'}',
                                      const <String, Object?>{},
                                    ),
                                    successNotice: joined ? '已取消报名。' : '活动报名成功。',
                                  );
                                  await _load();
                                },
                          child: Text(joined ? '取消报名' : '立即报名'),
                        ),
                      ],
                    ],
                  ),
                ),
              );
            }),
          ],
          if (_tab == _SquareTab.wishes) ...<Widget>[
            if (_loaded && _wishes.isEmpty)
              const PlanCard(title: '愿望清单', child: Text('暂无社区愿望清单记录。')),
            ..._wishes.map((Map<String, Object?> wish) {
              final int id = jsonInt(wish, 'id');
              final bool supported = jsonBool(wish, 'supported');
              return Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: PlanCard(
                  title: jsonString(wish, 'title'),
                  description: jsonString(wish, 'author'),
                  badge: PortalStatusPill(label: jsonString(wish, 'statusLabel', '收集反馈')),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      Text(jsonString(wish, 'description')),
                      const SizedBox(height: 10),
                      OutlinedButton(
                        onPressed: widget.module.saving
                            ? null
                            : () async {
                                await widget.module.runWrite(
                                  () => widget.app.api.postJson(
                                    '/square/wishes/$id/support',
                                    <String, Object?>{'support': !supported},
                                  ),
                                );
                                await _load();
                              },
                        child: Text('${supported ? '已支持' : '支持'} (${jsonInt(wish, 'supporters')})'),
                      ),
                    ],
                  ),
                ),
              );
            }),
          ],
        ],
      ),
    );
  }
}
