import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_avatar.dart';
import '../widgets/portal_motion.dart';
import '../widgets/portal_tabs.dart';

enum _SquareTab { posts, events, wishes }

/// Neighborhood square screen featuring author avatars, topic search, voting, reporting, events, and wishes.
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
  final TextEditingController _searchCtrl = TextEditingController();
  final TextEditingController _titleController = TextEditingController();
  final TextEditingController _bodyController = TextEditingController();
  final TextEditingController _replyController = TextEditingController();
  final TextEditingController _reportCtrl = TextEditingController();
  final Uuid _uuid = const Uuid();

  _SquareTab _tab = _SquareTab.posts;
  String _sort = 'latest';
  String _category = '';
  bool _minePosts = false;
  bool _mineEvents = false;
  bool _loaded = false;
  bool _composing = false;
  bool _showReport = false;

  List<String> _categories = const <String>[];
  List<Map<String, Object?>> _posts = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _events = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _wishes = const <Map<String, Object?>>[];
  Map<String, Object?>? _postDetail;
  Map<String, Object?>? _wishDetail;
  int _selectedPostId = 0;
  int _selectedWishId = 0;
  bool _selectedPostDraft = false;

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
    _searchCtrl.dispose();
    _titleController.dispose();
    _bodyController.dispose();
    _replyController.dispose();
    _reportCtrl.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    switch (_tab) {
      case _SquareTab.posts:
        final String encCat = Uri.encodeQueryComponent(_category);
        final String encQ = Uri.encodeQueryComponent(_searchCtrl.text.trim());
        final String path = '/square/posts?sort=$_sort&category=$encCat&q=$encQ&mine=$_minePosts';
        final Map<String, Object?>? data = await widget.module.runRead(
          () => widget.app.api.getJson(path),
        );
        if (mounted && data != null) {
          final List<String> cats = jsonStringList(data, 'categories');
          setState(() {
            _posts = asJsonMapList(data['posts'] ?? data['entries']);
            if (cats.isNotEmpty) {
              _categories = cats;
            }
            _loaded = true;
          });
        }
      case _SquareTab.events:
        final Map<String, Object?>? data = await widget.module.runRead(
          () => widget.app.api.getJson('/square/events?mine=$_mineEvents'),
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

  Future<void> _openPost(int id, {bool draft = false}) async {
    setState(() {
      _selectedPostId = id;
      _selectedPostDraft = draft;
      _showReport = false;
    });
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/square/posts/$id?draft=$draft'),
    );
    if (mounted && data != null) {
      setState(() => _postDetail = data);
    }
  }

  Future<void> _openWish(int id) async {
    setState(() => _selectedWishId = id);
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/square/wishes/$id'),
    );
    if (mounted && data != null) {
      setState(() => _wishDetail = data);
    }
  }

  Future<void> _submitPost() async {
    if (_titleController.text.trim().isEmpty || _bodyController.text.trim().isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/square/posts', <String, Object?>{
        'title': _titleController.text.trim(),
        'category': _categories.isNotEmpty ? _categories.first : '邻里交流',
        'tags': '',
        'body': _bodyController.text.trim(),
      }),
      successNotice: '帖子已提交，等待社区审核。',
    );
    if (!mounted || res == null) {
      return;
    }
    _titleController.clear();
    _bodyController.clear();
    setState(() => _composing = false);
    final int createdId = jsonInt(res, 'id');
    if (createdId > 0) {
      await _openPost(createdId, draft: true);
    } else {
      await _load();
    }
  }

  Future<void> _toggleVote(int postId, bool support) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/square/posts/$postId/vote', <String, Object?>{
        'support': support,
      }),
    );
    if (res != null && mounted) {
      await _openPost(postId, draft: _selectedPostDraft);
    }
  }

  Future<void> _submitReport(int postId, int version) async {
    final String evidence = _reportCtrl.text.trim();
    if (evidence.isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/square/posts/$postId/report', <String, Object?>{
        'version': version,
        'evidence': evidence,
      }),
      successNotice: '已提交举报记录。',
    );
    if (mounted && res != null) {
      _reportCtrl.clear();
      setState(() => _showReport = false);
    }
  }

  Future<void> _submitReply(int postId) async {
    if (_replyController.text.trim().isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/square/posts/$postId/replies', <String, Object?>{
        'body': _replyController.text.trim(),
        'submissionKey': _uuid.v4(),
      }),
      successNotice: '回复已发布。',
    );
    if (mounted && res != null) {
      _replyController.clear();
      setState(() => _postDetail = res);
    }
  }

  Widget _buildAuthorHeader(Map<String, Object?> row, ThemeData theme) {
    final String name = jsonString(row, 'author', '社区居民');
    return Row(
      children: <Widget>[
        PortalAvatar(
          api: widget.app.api,
          avatarId: jsonString(row, 'authorAvatarId', 'initial'),
          displayName: name,
          authorId: jsonInt(row, 'authorId'),
          size: 32,
        ),
        const SizedBox(width: 8),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(name, style: theme.textTheme.labelLarge, overflow: TextOverflow.ellipsis),
              if (jsonString(row, 'createdAt').isNotEmpty)
                Text(
                  jsonString(row, 'createdAt'),
                  style: theme.textTheme.bodySmall,
                  overflow: TextOverflow.ellipsis,
                ),
            ],
          ),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);
    final Map<String, Object?>? postDetail = _postDetail;
    final Map<String, Object?>? wishDetail = _wishDetail;

    final Widget activePage;
    if (_selectedPostId > 0 && postDetail != null) {
      activePage = _buildPostDetail(postDetail, theme, palette);
    } else if (_selectedWishId > 0 && wishDetail != null) {
      activePage = _buildWishDetail(wishDetail, theme);
    } else if (_composing) {
      activePage = _buildCompose(theme);
    } else {
      activePage = _buildHome(theme, palette);
    }

    final bool isSubPage =
        (_selectedPostId > 0 && postDetail != null) ||
        (_selectedWishId > 0 && wishDetail != null) ||
        _composing;

    return PortalPageSwitcher(
      forward: isSubPage,
      child: KeyedSubtree(
        key: ValueKey<String>(
          _selectedPostId > 0
              ? 'post-$_selectedPostId'
              : (_selectedWishId > 0
                    ? 'wish-$_selectedWishId'
                    : (_composing ? 'compose-${_tab.name}' : 'home')),
        ),
        child: activePage,
      ),
    );
  }

  Widget _buildPostDetail(Map<String, Object?> postDetail, ThemeData theme, PortalPalette palette) {
    final Map<String, Object?> post = asJsonMap(postDetail['post'] ?? postDetail);
    final List<Map<String, Object?>> replies = asJsonMapList(postDetail['replies']);
    final bool liked = jsonBool(post, 'liked');
    final bool published = jsonBool(post, 'published');
    final int version = jsonInt(post, 'version', 1);

    return ListView(
      padding: const EdgeInsets.all(20),
      children: <Widget>[
        Row(
          children: <Widget>[
            OutlinedButton.icon(
              onPressed: () {
                setState(() {
                  _selectedPostId = 0;
                  _postDetail = null;
                });
                unawaited(_load());
              },
              icon: const Icon(Icons.arrow_back, size: 17),
              label: const Text('返回广场'),
            ),
          ],
        ),
        const SizedBox(height: 12),
        PortalNoticeBanner(message: widget.module.error, isError: true),
        PortalNoticeBanner(message: widget.module.notice),
        PlanCard(
          title: jsonString(post, 'title'),
          badge: PortalStatusPill(label: jsonString(post, 'category', '话题')),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              _buildAuthorHeader(post, theme),
              const SizedBox(height: 10),
              Text(jsonString(post, 'body', jsonString(post, 'excerpt'))),
              if (published) ...<Widget>[
                const SizedBox(height: 12),
                Row(
                  children: <Widget>[
                    OutlinedButton(
                      onPressed: widget.module.saving
                          ? null
                          : () => unawaited(_toggleVote(_selectedPostId, !liked)),
                      child: Text('${liked ? '已点赞' : '点赞'} (${jsonInt(post, 'votes')})'),
                    ),
                    const SizedBox(width: 8),
                    TextButton(
                      onPressed: () => setState(() => _showReport = !_showReport),
                      child: Text(_showReport ? '收起举报' : '举报'),
                    ),
                  ],
                ),
                if (_showReport) ...<Widget>[
                  const SizedBox(height: 8),
                  TextField(
                    controller: _reportCtrl,
                    decoration: const InputDecoration(labelText: '举报原因与说明'),
                  ),
                  const SizedBox(height: 8),
                  PortalActionButton(
                    label: '提交举报',
                    loading: widget.module.saving,
                    onPressed: () => unawaited(_submitReport(_selectedPostId, version)),
                  ),
                ],
              ],
              Divider(height: 24, color: palette.border),
              Text('全部回复 (${replies.length})', style: theme.textTheme.titleSmall),
              const SizedBox(height: 8),
              ...replies.map(
                (Map<String, Object?> r) => Container(
                  padding: const EdgeInsets.symmetric(vertical: 10),
                  decoration: BoxDecoration(
                    border: Border(bottom: BorderSide(color: palette.border)),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      _buildAuthorHeader(r, theme),
                      const SizedBox(height: 6),
                      Text(jsonString(r, 'body'), style: theme.textTheme.bodyMedium),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: _replyController,
                decoration: const InputDecoration(labelText: '添加回复'),
              ),
              const SizedBox(height: 10),
              PortalActionButton(
                label: '发送回复',
                loading: widget.module.saving,
                onPressed: () => unawaited(_submitReply(_selectedPostId)),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildWishDetail(Map<String, Object?> data, ThemeData theme) {
    final Map<String, Object?> wish = asJsonMap(data['wish'] ?? data);
    final bool supported = jsonBool(wish, 'supported');
    return ListView(
      padding: const EdgeInsets.all(20),
      children: <Widget>[
        Row(
          children: <Widget>[
            OutlinedButton.icon(
              onPressed: () {
                setState(() {
                  _selectedWishId = 0;
                  _wishDetail = null;
                });
                unawaited(_load());
              },
              icon: const Icon(Icons.arrow_back, size: 17),
              label: const Text('返回愿望清单'),
            ),
          ],
        ),
        const SizedBox(height: 12),
        PlanCard(
          title: jsonString(wish, 'title'),
          description: '${jsonString(wish, 'author')} · ${jsonString(wish, 'createdAt')}',
          badge: PortalStatusPill(label: jsonString(wish, 'statusLabel', '收集反馈')),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              Text(jsonString(wish, 'description')),
              if (jsonString(wish, 'resolutionNote').isNotEmpty) ...<Widget>[
                const SizedBox(height: 10),
                Text(
                  '社区回复：${jsonString(wish, 'resolutionNote')}',
                  style: theme.textTheme.bodySmall,
                ),
              ],
              const SizedBox(height: 12),
              OutlinedButton(
                onPressed: widget.module.saving
                    ? null
                    : () async {
                        final Map<String, Object?>? updated = await widget.module.runWrite(
                          () => widget.app.api.postJson(
                            '/square/wishes/$_selectedWishId/support',
                            <String, Object?>{'support': !supported},
                          ),
                        );
                        if (mounted && updated != null) {
                          setState(() => _wishDetail = updated);
                        }
                      },
                child: Text('${supported ? '已支持' : '支持'} (${jsonInt(wish, 'supporters')})'),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildCompose(ThemeData theme) => ListView(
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
            PortalActionButton(
              label: '提交发布',
              loading: widget.module.saving,
              onPressed: () async {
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
            ),
          ],
        ),
      ),
    ],
  );

  Widget _buildHome(ThemeData theme, PortalPalette palette) => RefreshIndicator(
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
        if (_tab == _SquareTab.posts) ...<Widget>[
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
          const SizedBox(height: 10),
          Row(
            children: <Widget>[
              if (_categories.isNotEmpty) ...<Widget>[
                Expanded(
                  child: DropdownButtonFormField<String>(
                    initialValue: _category,
                    decoration: const InputDecoration(labelText: '分类'),
                    items: <DropdownMenuItem<String>>[
                      const DropdownMenuItem<String>(value: '', child: Text('全部分类')),
                      ..._categories.map(
                        (String c) => DropdownMenuItem<String>(value: c, child: Text(c)),
                      ),
                    ],
                    onChanged: (String? v) {
                      setState(() => _category = v ?? '');
                      unawaited(_load());
                    },
                  ),
                ),
                const SizedBox(width: 8),
              ],
              Expanded(
                flex: 2,
                child: TextField(
                  controller: _searchCtrl,
                  onSubmitted: (_) => unawaited(_load()),
                  decoration: InputDecoration(
                    labelText: '搜索话题',
                    suffixIcon: IconButton(
                      tooltip: '搜索',
                      onPressed: _load,
                      icon: const Icon(Icons.search, size: 19),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ],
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
        PortalFadeSwitcher(
          child: KeyedSubtree(
            key: ValueKey<String>(
              '${_tab.name}-${_minePosts ? 'mine' : _sort}-$_category-$_mineEvents',
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                if (_tab == _SquareTab.posts) ...<Widget>[
                  if (_loaded && _posts.isEmpty)
                    const PlanCard(title: '话题广场', child: Text('暂无符合条件的话题。')),
                  ..._posts.map((Map<String, Object?> post) {
                    final int id = jsonInt(post, 'id');
                    return Padding(
                      padding: const EdgeInsets.only(bottom: 10),
                      child: PortalPressable(
                        onTap: () => unawaited(_openPost(id, draft: _minePosts)),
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
                                    jsonString(post, 'title'),
                                    style: theme.textTheme.titleSmall,
                                  ),
                                ),
                                PortalStatusPill(label: jsonString(post, 'category', '话题')),
                              ],
                            ),
                            if (jsonString(post, 'excerpt').isNotEmpty) ...<Widget>[
                              const SizedBox(height: 6),
                              Text(jsonString(post, 'excerpt'), style: theme.textTheme.bodyMedium),
                            ],
                            const SizedBox(height: 10),
                            Row(
                              children: <Widget>[
                                Expanded(child: _buildAuthorHeader(post, theme)),
                                Text(
                                  '赞 ${jsonInt(post, 'votes')} · 回复 ${jsonInt(post, 'replyCount')}',
                                  style: theme.textTheme.bodySmall,
                                ),
                              ],
                            ),
                          ],
                        ),
                      ),
                    );
                  }),
                ],
                if (_tab == _SquareTab.events) ...<Widget>[
                  if (_loaded && _events.isEmpty)
                    const PlanCard(title: '社区活动', child: Text('暂无社区活动记录。')),
                  ..._events.map((Map<String, Object?> ev) {
                    final int id = jsonInt(ev, 'id');
                    final bool joined = jsonBool(ev, 'joined');
                    final bool open = jsonBool(ev, 'open');
                    final bool full = jsonBool(ev, 'full');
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
                            if (jsonString(ev, 'startsAt').isNotEmpty)
                              Text(
                                '时间：${jsonString(ev, 'startsAt')} 至 ${jsonString(ev, 'endsAt')}',
                                style: theme.textTheme.bodySmall,
                              ),
                            if (open) ...<Widget>[
                              const SizedBox(height: 10),
                              OutlinedButton(
                                onPressed: widget.module.saving || (full && !joined)
                                    ? null
                                    : () async {
                                        await widget.module.runWrite(
                                          () => widget.app.api.postJson(
                                            '/square/events/$id/signup',
                                            <String, Object?>{'join': !joined},
                                          ),
                                          successNotice: joined ? '已取消报名。' : '活动报名成功。',
                                        );
                                        await _load();
                                      },
                                child: Text(joined ? '取消报名' : (full ? '名额已满' : '立即报名')),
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
                      child: PortalPressable(
                        onTap: () => unawaited(_openWish(id)),
                        color: palette.surface,
                        border: Border.all(color: palette.border),
                        padding: const EdgeInsets.all(14),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: <Widget>[
                            Row(
                              children: <Widget>[
                                Expanded(
                                  child: Text(
                                    jsonString(wish, 'title'),
                                    style: theme.textTheme.titleSmall,
                                  ),
                                ),
                                PortalStatusPill(label: jsonString(wish, 'statusLabel', '收集反馈')),
                              ],
                            ),
                            const SizedBox(height: 6),
                            Text(jsonString(wish, 'description'), style: theme.textTheme.bodySmall),
                            const SizedBox(height: 8),
                            Row(
                              mainAxisAlignment: MainAxisAlignment.spaceBetween,
                              children: <Widget>[
                                Text(jsonString(wish, 'author'), style: theme.textTheme.bodySmall),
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
                                  child: Text(
                                    '${supported ? '已支持' : '支持'} (${jsonInt(wish, 'supporters')})',
                                  ),
                                ),
                              ],
                            ),
                          ],
                        ),
                      ),
                    );
                  }),
                ],
              ],
            ),
          ),
        ),
      ],
    ),
  );
}
