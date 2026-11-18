package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.web.SquareActivity.Comment;
import com.community.portal.web.SquareActivity.Snapshot;
import com.community.portal.web.SquarePosts.Post;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/resident/square")
class SquareController {
  private final SquarePosts posts;
  private final SquareActivity activity;
  private final SquareCommunity community;
  private final ZoneId portalZone;

  SquareController(
      SquarePosts posts, SquareActivity activity, SquareCommunity community, ZoneId portalZone) {
    this.posts = posts;
    this.activity = activity;
    this.community = community;
    this.portalZone = portalZone;
  }

  private static final Person LIN = new Person("林晓禾", "林", "green");
  private static final Person ZHOU = new Person("周小宁", "周", "gold");
  private static final Person GU = new Person("顾清", "顾", "blue");
  private static final Person CHEN = new Person("陈一", "陈", "lilac");

  private static final List<Topic> TOPICS =
      List.of(
          new Topic(
              "book-swap",
              "周六旧书交换，欢迎带一本喜欢的书来",
              LIN,
              "2026-11-16",
              "社区活动",
              List.of("旧书交换", "周末"),
              true,
              true,
              32,
              "活动室准备了一张交换桌。带一本书，留一张推荐卡，也可以坐下来聊聊读过的故事。",
              "本周六下午，样例社区的活动室将摆一张旧书交换桌。带一本适合分享的书，在推荐卡上写下你喜欢它的理由。\n\n"
                  + "儿童读物和成人读物分桌摆放。没有书可交换，也欢迎来读一读、聊一聊。这样的摆放方式是否方便大家？",
              List.of(
                  new Reply(
                      "reply-1",
                      ZHOU,
                      "2026-11-16",
                      true,
                      "可以先按儿童读物、小说和其他三类摆放，再在推荐卡上写建议年龄。这样带孩子来的邻居更容易找到合适的书。",
                      List.of(
                          new Reply(
                              "reply-2",
                              LIN,
                              "2026-11-17",
                              false,
                              "这个建议很好。我们把分类写在入口白板上，桌边再留一盒彩色推荐卡。",
                              List.of()))),
                  new Reply(
                      "reply-3",
                      GU,
                      "2026-11-17",
                      false,
                      "我想带两本自然科普绘本。活动结束后，没换走的书可以由原主人领回。",
                      List.of()))),
          new Topic(
              "garden-walk",
              "小花园步道观察，哪段适合亲子散步？",
              ZHOU,
              "2026-11-17",
              "邻里交流",
              List.of("亲子", "散步"),
              false,
              true,
              48,
              "想收集一个不用走太远的散步路线。大家更喜欢树荫多的内圈，还是开阔一些的外圈？",
              "最近想和孩子一起认识几种树。打算从小花园的入口走一圈，看看哪段好走、哪段有适合停下来的长椅。欢迎分享你喜欢的路段。",
              List.of(
                  new Reply(
                      "reply-1",
                      CHEN,
                      "2026-11-17",
                      false,
                      "内圈树荫更多，午后走起来比较舒服。可以在那里留出一个观察落叶的小停靠点。",
                      List.of()))),
          new Topic(
              "repair-tools",
              "共享工具角可以准备哪些常用工具？",
              GU,
              "2026-11-15",
              "邻里互助",
              List.of("互助", "工具"),
              false,
              false,
              19,
              "用样例清单看看卷尺、扳手和螺丝刀哪些更常用，也欢迎补充收纳建议。",
              "我们想先列一份共享工具角的基础清单。工具只在活动室现场使用，离开前按标识放回。你希望清单里先放哪些工具？",
              List.of()),
          new Topic(
              "autumn-table",
              "想在公共活动室办一次植物换盆交流",
              CHEN,
              "2026-11-13",
              "社区活动",
              List.of("周末", "绿植"),
              false,
              false,
              11,
              "如果大家有多余的花盆，可以带来交换。桌面铺旧报纸，活动结束后一起收拾。",
              "计划准备简单的换盆台，分享家里常见绿植的照料经验。希望参加的邻居可带一个空花盆和想交流的问题。",
              List.of()));

  public record Person(String name, String initial, String tone) {}

  public record Reply(
      String id,
      Person author,
      String date,
      boolean best,
      String body,
      List<Reply> children,
      Long recordId,
      int depth) {
    Reply(String id, Person author, String date, boolean best, String body, List<Reply> children) {
      this(id, author, date, best, body, children, null, 0);
    }

    Stream<Reply> tree() {
      return Stream.concat(Stream.of(this), children.stream().flatMap(Reply::tree));
    }
  }

  public record Topic(
      String slug,
      String title,
      Person author,
      String date,
      String category,
      List<String> tags,
      boolean pinned,
      boolean related,
      int votes,
      String excerpt,
      String body,
      List<Reply> replies,
      Post post) {
    Topic(
        String slug,
        String title,
        Person author,
        String date,
        String category,
        List<String> tags,
        boolean pinned,
        boolean related,
        int votes,
        String excerpt,
        String body,
        List<Reply> replies) {
      this(
          slug, title, author, date, category, tags, pinned, related, votes, excerpt, body, replies,
          null);
    }

    public long replyCount() {
      return replies.stream().flatMap(Reply::tree).count();
    }

    public long heat() {
      return 2L * votes + replyCount();
    }
  }

  public record Recent(Topic topic, Reply reply) {}

  public record Ranking(Person person, int points) {}

  @GetMapping
  String index(
      @RequestParam(defaultValue = "latest") String sort,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String category,
      @RequestParam(defaultValue = "") String tag,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    List<Topic> available = available(actor);
    String tab = sort.equals("popular") || sort.equals("related") ? sort : "latest";
    String query = q.strip();
    String term = query.toLowerCase(Locale.ROOT);
    Comparator<Topic> order = Comparator.comparing(Topic::date).reversed();
    if (tab.equals("popular")) {
      order =
          Comparator.comparing((Topic topic) -> topic.post() == null)
              .thenComparing(Comparator.comparingLong(Topic::heat).reversed())
              .thenComparing(order);
    } else {
      order = Comparator.comparing(Topic::pinned).reversed().thenComparing(order);
    }
    model.addAttribute(
        "topics",
        available.stream()
            .filter(topic -> !tab.equals("related") || topic.related())
            .filter(topic -> category.isBlank() || topic.category().equals(category))
            .filter(topic -> tag.isBlank() || topic.tags().contains(tag))
            .filter(
                topic ->
                    String.join(
                            " ",
                            topic.title(),
                            topic.excerpt(),
                            topic.body(),
                            topic.category(),
                            String.join(" ", topic.tags()))
                        .toLowerCase(Locale.ROOT)
                        .contains(term))
            .sorted(order)
            .toList());
    model.addAttribute("sort", tab);
    model.addAttribute("q", query);
    model.addAttribute("category", category);
    model.addAttribute("tag", tag);
    model.addAttribute(
        "tags", available.stream().flatMap(topic -> topic.tags().stream()).distinct().toList());
    rail(model, available, actor);
    return "square/index";
  }

  @GetMapping("/topics/{slug}")
  String topic(
      @PathVariable String slug,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String category,
      @RequestParam(required = false) String tag,
      @RequestParam(defaultValue = "false") boolean draft,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    Snapshot snapshot = activity.snapshot(actor);
    Topic selected =
        slug.matches("post-[0-9]{1,19}")
            ? live(posts.residentPost(postId(slug), draft, actor), snapshot)
            : find(slug);
    List<Topic> available = available(actor, snapshot);
    rail(model, available, actor);
    model.addAttribute("topic", selected);
    model.addAttribute(
        "timeline",
        selected.replies().stream()
            .flatMap(Reply::tree)
            .sorted(Comparator.comparing(Reply::date))
            .toList());
    model.addAttribute("sort", sort);
    model.addAttribute("q", q);
    model.addAttribute("category", category);
    model.addAttribute("tag", tag);
    if (selected.post() != null) {
      Post post = selected.post();
      boolean owner = post.authorId() == actor.accountId();
      model.addAttribute("owner", owner);
      model.addAttribute(
          "history",
          owner && (draft || !post.published()) ? posts.history(post.id(), actor) : List.of());
      model.addAttribute(
          "voted",
          snapshot.votes().stream()
              .anyMatch(vote -> vote.postId() == post.id() && vote.voterId() == actor.accountId()));
    }
    model.addAttribute(
        "related",
        available.stream()
            .filter(topic -> !topic.slug().equals(selected.slug()))
            .sorted(
                Comparator.comparing((Topic topic) -> topic.category().equals(selected.category()))
                    .reversed())
            .limit(3)
            .toList());
    return "square/topic";
  }

  @GetMapping("/new")
  String compose(Model model) {
    model.addAttribute("categories", SquarePosts.CATEGORIES);
    return "square/publish";
  }

  @GetMapping("/topics/{slug}/edit")
  String editor(
      @PathVariable String slug, @ModelAttribute("currentActor") Actor actor, Model model) {
    if (slug.matches("post-[0-9]{1,19}")) {
      model.addAttribute("draft", posts.ownerPost(postId(slug), actor));
      return compose(model);
    }
    model.addAttribute("topic", find(slug));
    model.addAttribute("categories", SquarePosts.CATEGORIES);
    return "square/editor";
  }

  @PostMapping("/topics/{slug}/edit")
  String revise(
      @PathVariable String slug,
      @RequestParam int version,
      @RequestParam String title,
      @RequestParam String body,
      @RequestParam String category,
      @RequestParam(defaultValue = "") String tags,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    if (!slug.matches("post-[0-9]{1,19}")) throw SquarePosts.notFound();
    posts.revise(postId(slug), version, title, body, category, tags, actor);
    redirect.addFlashAttribute("posted", "已提交新版本，等待管理员审核");
    return "redirect:/resident/square/mine";
  }

  @PostMapping("/new")
  String publish(
      @RequestParam(defaultValue = "") String title,
      @RequestParam(defaultValue = "") String body,
      @RequestParam(defaultValue = "") String category,
      @RequestParam(defaultValue = "") String tags,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    posts.publish(title, body, category, tags, actor);
    redirect.addFlashAttribute("posted", "已提交，等待管理员审核");
    return "redirect:/resident/square/mine";
  }

  @GetMapping("/mine")
  String mine(
      @RequestParam(defaultValue = "posts") String tab,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute(
        "tab",
        switch (tab) {
          case "related", "replies" -> tab;
          default -> "posts";
        });
    List<Post> mine = posts.mine(actor);
    Snapshot snapshot = activity.snapshot(actor);
    List<Topic> available = available(actor, snapshot);
    Set<Long> ownPosts = mine.stream().map(Post::id).collect(Collectors.toSet());
    Set<Long> ownReplies =
        snapshot.comments().stream()
            .filter(reply -> reply.authorId() == actor.accountId())
            .map(Comment::id)
            .collect(Collectors.toSet());
    Set<Long> activityPosts =
        snapshot.comments().stream()
            .filter(reply -> ownReplies.contains(reply.id()))
            .map(Comment::postId)
            .collect(Collectors.toSet());
    snapshot.votes().stream()
        .filter(vote -> vote.voterId() == actor.accountId())
        .forEach(vote -> activityPosts.add(vote.postId()));
    Set<String> categories = mine.stream().map(Post::category).collect(Collectors.toSet());
    available.stream()
        .filter(topic -> topic.post() != null && activityPosts.contains(topic.post().id()))
        .map(Topic::category)
        .forEach(categories::add);
    model.addAttribute("posts", mine);
    model.addAttribute(
        "myRelated",
        available.stream()
            .filter(
                topic ->
                    topic.post() != null
                        && !ownPosts.contains(topic.post().id())
                        && (activityPosts.contains(topic.post().id())
                            || categories.contains(topic.category())))
            .toList());
    var published =
        available.stream()
            .filter(topic -> topic.post() != null)
            .collect(Collectors.toMap(topic -> topic.post().id(), topic -> topic));
    model.addAttribute(
        "received",
        snapshot.comments().reversed().stream()
            .filter(
                reply ->
                    reply.authorId() != actor.accountId()
                        && (ownPosts.contains(reply.postId())
                            || ownReplies.contains(reply.parentId())))
            .filter(reply -> published.containsKey(reply.postId()))
            .map(reply -> new Recent(published.get(reply.postId()), reply(reply, List.of())))
            .toList());
    rail(model, available, actor);
    return "square/mine";
  }

  @GetMapping("/groups")
  String groups(
      @RequestParam(defaultValue = "false") boolean mine,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("mine", mine);
    model.addAttribute("groups", community.groups(mine, actor));
    rail(model, available(actor), actor);
    return "square/groups";
  }

  @GetMapping("/groups/{id}")
  String group(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("group", community.group(id, actor));
    rail(model, available(actor), actor);
    return "square/group";
  }

  @GetMapping("/wishlist")
  String wishlist(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("wishes", community.wishes(actor));
    rail(model, available(actor), actor);
    return "square/wishes";
  }

  @GetMapping("/wishlist/{id}")
  String wish(@PathVariable long id, @ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("wish", community.wish(id, actor));
    model.addAttribute("events", community.wishHistory(id, actor));
    rail(model, available(actor), actor);
    return "square/wish";
  }

  private static Topic find(String slug) {
    return TOPICS.stream()
        .filter(topic -> topic.slug().equals(slug))
        .findFirst()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到这个样例话题。"));
  }

  private static long postId(String slug) {
    try {
      return Long.parseLong(slug.substring(5));
    } catch (NumberFormatException invalid) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到可查看的帖子。");
    }
  }

  private Topic live(Post post, Snapshot snapshot) {
    String text = post.body().replaceAll("\\s+", " ");
    int length = text.codePointCount(0, text.length());
    String excerpt =
        length <= 110 ? text : text.substring(0, text.offsetByCodePoints(0, 110)) + "…";
    List<Comment> comments =
        post.published()
            ? snapshot.comments().stream().filter(comment -> comment.postId() == post.id()).toList()
            : List.of();
    var byParent =
        comments.stream()
            .collect(
                Collectors.groupingBy(
                    comment -> comment.parentId() == null ? 0L : comment.parentId()));
    int votes =
        post.published()
            ? (int) snapshot.votes().stream().filter(vote -> vote.postId() == post.id()).count()
            : 0;
    return new Topic(
        post.slug(),
        post.title(),
        person(post.author()),
        post.createdAt().atZoneSameInstant(portalZone).toLocalDate().toString(),
        post.category(),
        post.tagList(),
        false,
        true,
        votes,
        excerpt,
        post.body(),
        replies(0L, byParent),
        post);
  }

  private List<Topic> available(Actor actor) {
    return available(actor, activity.snapshot(actor));
  }

  private List<Topic> available(Actor actor, Snapshot snapshot) {
    return Stream.concat(
            posts.published(actor).stream().map(post -> live(post, snapshot)), TOPICS.stream())
        .toList();
  }

  private List<Reply> replies(long parent, java.util.Map<Long, List<Comment>> byParent) {
    return byParent.getOrDefault(parent, List.of()).stream()
        .map(comment -> reply(comment, replies(comment.id(), byParent)))
        .toList();
  }

  private Reply reply(Comment comment, List<Reply> children) {
    return new Reply(
        "reply-" + comment.id(),
        person(comment.author()),
        comment
            .createdAt()
            .atZoneSameInstant(portalZone)
            .toLocalDateTime()
            .toString()
            .replace('T', ' '),
        comment.best(),
        comment.body(),
        children,
        comment.id(),
        comment.depth());
  }

  private static Person person(String name) {
    return new Person(
        name, name.isEmpty() ? "邻" : name.substring(0, name.offsetByCodePoints(0, 1)), "blue");
  }

  private void rail(Model model, List<Topic> available, Actor actor) {
    model.addAttribute("categories", SquarePosts.CATEGORIES);
    model.addAttribute(
        "topicCount", available.stream().filter(topic -> topic.post() != null).count());
    model.addAttribute(
        "replyCount",
        available.stream()
            .filter(topic -> topic.post() != null)
            .mapToLong(Topic::replyCount)
            .sum());
    model.addAttribute("recommended", available.stream().limit(3).toList());
    model.addAttribute(
        "recent",
        available.stream()
            .filter(topic -> topic.post() != null)
            .flatMap(
                topic ->
                    topic.replies().stream()
                        .flatMap(Reply::tree)
                        .map(reply -> new Recent(topic, reply)))
            .sorted(Comparator.comparing((Recent item) -> item.reply().date()).reversed())
            .limit(3)
            .toList());
    model.addAttribute(
        "rankings",
        activity.ranking(actor).stream()
            .map(score -> new Ranking(person(score.name()), score.points()))
            .toList());
    model.addAttribute("rankingDays", SquareActivity.COURSE_RANKING_DAYS);
  }
}
