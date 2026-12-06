package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.web.SquareActivity.Comment;
import com.community.portal.web.SquareActivity.Snapshot;
import com.community.portal.web.SquarePosts.Post;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/resident/square")
class SquareController {
  private final SquarePosts posts;
  private final SquareActivity activity;
  private final SquareCommunity community;
  private final SquareEvents events;
  private final ZoneId portalZone;
  private final ImageStorage images;

  SquareController(
      SquarePosts posts,
      SquareActivity activity,
      SquareCommunity community,
      SquareEvents events,
      ZoneId portalZone,
      ImageStorage images) {
    this.posts = posts;
    this.activity = activity;
    this.community = community;
    this.events = events;
    this.portalZone = portalZone;
    this.images = images;
  }

  public record Person(String name, String initial, long accountId, String avatar) {}

  public record Tag(String value) {
    public String label() {
      int limit = SquarePosts.TAG_LENGTH;
      return value.codePointCount(0, value.length()) > limit
          ? value.substring(0, value.offsetByCodePoints(0, limit)) + "…"
          : value;
    }
  }

  public record TopicInput(String title, String body, String category, String tags) {}

  public record Reply(
      String id,
      Person author,
      String date,
      boolean pinned,
      long likes,
      boolean liked,
      String body,
      List<Reply> children,
      long recordId,
      int depth) {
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
      int votes,
      String excerpt,
      String body,
      List<Reply> replies,
      Post post,
      boolean liked,
      List<Long> imageIds) {
    public long replyCount() {
      return replies.stream().flatMap(Reply::tree).count();
    }

    public long heat() {
      return 2L * votes + replyCount();
    }

    public List<Tag> displayTags() {
      return tags.stream().map(Tag::new).toList();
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
    String tagQuery = FormText.trimWhitespace(tag);
    String tagTerm = tagQuery.toLowerCase(Locale.ROOT);
    Comparator<Topic> order = Comparator.comparing(Topic::date).reversed();
    if (tab.equals("popular")) {
      order = Comparator.comparingLong(Topic::heat).reversed().thenComparing(order);
    }
    model.addAttribute(
        "topics",
        available.stream()
            .filter(topic -> category.isBlank() || topic.category().equals(category))
            .filter(
                topic ->
                    tagTerm.isEmpty()
                        || topic.tags().stream()
                            .anyMatch(label -> label.toLowerCase(Locale.ROOT).contains(tagTerm)))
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
    model.addAttribute("tag", tagQuery);
    model.addAttribute("selectedTag", new Tag(tagQuery));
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
      @RequestParam(required = false) String squareBack,
      @RequestParam(defaultValue = "latest") String replySort,
      @RequestParam(defaultValue = "false") boolean replyPanel,
      @RequestParam(defaultValue = "false") boolean draft,
      @ModelAttribute("currentActor") Actor actor,
      HttpServletRequest request,
      RedirectAttributes redirect,
      Model model) {
    if (!slug.matches("post-[0-9]{1,19}")) {
      SquareActivityController.preserveFilters(request, redirect);
      return "redirect:/resident/square/topics/post-" + posts.demoId(slug, actor);
    }
    Snapshot snapshot = activity.snapshot(actor);
    Post post = posts.residentPost(postId(slug), draft, actor);
    String order = replySort.equals("hot") ? "hot" : "latest";
    Topic selected =
        live(
            post,
            snapshot,
            order,
            posts.imagesFor(post.id(), post.version()).stream()
                .map(SquarePosts.PostImage::id)
                .toList());
    model.addAttribute("topic", selected);
    model.addAttribute("replyKey", UUID.randomUUID());
    model.addAttribute("replySort", order);
    model.addAttribute("squareBack", squareBack);
    model.addAttribute("sort", sort);
    model.addAttribute("q", q);
    model.addAttribute("category", category);
    model.addAttribute("tag", tag);
    boolean owner = post.authorId() == actor.accountId();
    model.addAttribute("owner", owner);
    if (replyPanel) {
      if (!post.published()) throw SquarePosts.notFound();
      return "square/thread-replies :: panel";
    }
    List<Topic> available = available(actor, snapshot);
    rail(model, available, actor);
    model.addAttribute(
        "timeline",
        selected.replies().stream()
            .flatMap(Reply::tree)
            .sorted(Comparator.comparing(Reply::date))
            .toList());
    model.addAttribute(
        "history",
        owner && (draft || !post.published()) ? posts.history(post.id(), actor) : List.of());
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
    model.addAttribute("tagLength", SquarePosts.TAG_LENGTH);
    model.addAttribute("tagFieldLength", SquarePosts.TAG_FIELD_LENGTH);
    return "square/publish";
  }

  @GetMapping("/topics/{slug}/edit")
  String editor(
      @PathVariable String slug, @ModelAttribute("currentActor") Actor actor, Model model) {
    if (slug.matches("post-[0-9]{1,19}")) {
      var draft = posts.ownerPost(postId(slug), actor);
      model.addAttribute("draft", draft);
      model.addAttribute("draftImages", posts.imagesFor(draft.id(), draft.version()));
      return compose(model);
    }
    return "redirect:/resident/square/topics/post-" + posts.demoId(slug, actor);
  }

  @PostMapping("/topics/{slug}/edit")
  String revise(
      @PathVariable String slug,
      @RequestParam int version,
      @RequestParam(value = "photos", required = false) List<MultipartFile> photos,
      @RequestParam(value = "clearPhotos", defaultValue = "false") boolean clearPhotos,
      @ModelAttribute("topicInput") TopicInput input,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect,
      Model model,
      HttpServletResponse response) {
    if (!slug.matches("post-[0-9]{1,19}")) throw SquarePosts.notFound();
    long id = postId(slug);
    try {
      posts.revise(
          id,
          version,
          input.title(),
          input.body(),
          input.category(),
          input.tags(),
          photos,
          !clearPhotos,
          actor);
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() != HttpStatus.BAD_REQUEST) throw failure;
      var draft = posts.ownerPost(id, actor);
      model.addAttribute("draft", draft);
      model.addAttribute("draftImages", posts.imagesFor(draft.id(), draft.version()));
      model.addAttribute("submittedVersion", version);
      return invalidTopic(failure, model, response);
    }
    redirect.addFlashAttribute("posted", "已提交新版本，等待管理员审核");
    return "redirect:/resident/square/mine";
  }

  @PostMapping("/new")
  String publish(
      @RequestParam(value = "photos", required = false) List<MultipartFile> photos,
      @ModelAttribute("topicInput") TopicInput input,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect,
      Model model,
      HttpServletResponse response) {
    try {
      posts.publish(input.title(), input.body(), input.category(), input.tags(), photos, actor);
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() != HttpStatus.BAD_REQUEST) throw failure;
      return invalidTopic(failure, model, response);
    }
    redirect.addFlashAttribute("posted", "已提交，等待管理员审核");
    return "redirect:/resident/square/mine";
  }

  @GetMapping("/posts/{postId}/images/{imageId}")
  ResponseEntity<Resource> postImage(
      @PathVariable long postId,
      @PathVariable long imageId,
      @ModelAttribute("currentActor") Actor actor) {
    var img = posts.visibleImage(postId, imageId, actor);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(img.mediaType()))
        .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
        .body(images.read(img.storageKey()));
  }

  @PostMapping("/posts/{id}/delete")
  String remove(
      @PathVariable long id,
      @ModelAttribute("currentActor") Actor actor,
      RedirectAttributes redirect) {
    boolean removed = posts.remove(id, null, actor);
    redirect.addFlashAttribute("posted", removed ? "帖子已删除。" : "帖子已删除，无需重复操作。");
    return "redirect:/resident/square/mine?tab=posts";
  }

  private String invalidTopic(
      ResponseStatusException failure, Model model, HttpServletResponse response) {
    response.setStatus(HttpStatus.BAD_REQUEST.value());
    model.addAttribute("topicError", failure.getReason());
    return compose(model);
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
        .filter(SquareActivity.Vote::liked)
        .forEach(vote -> activityPosts.add(vote.postId()));
    Set<String> categories = mine.stream().map(Post::category).collect(Collectors.toSet());
    available.stream()
        .filter(topic -> activityPosts.contains(topic.post().id()))
        .map(Topic::category)
        .forEach(categories::add);
    model.addAttribute("posts", mine);
    model.addAttribute(
        "myRelated",
        available.stream()
            .filter(
                topic ->
                    !ownPosts.contains(topic.post().id())
                        && (activityPosts.contains(topic.post().id())
                            || categories.contains(topic.category())))
            .toList());
    var published =
        available.stream().collect(Collectors.toMap(topic -> topic.post().id(), topic -> topic));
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

  @GetMapping("/events")
  String events(
      @RequestParam(defaultValue = "false") boolean mine,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("mine", mine);
    model.addAttribute("events", events.residentList(mine, actor));
    model.addAttribute("now", events.now());
    rail(model, available(actor), actor);
    return "square/events";
  }

  @GetMapping("/events/{id}")
  String event(
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean mine,
      @ModelAttribute("currentActor") Actor actor,
      Model model) {
    model.addAttribute("event", events.residentDetail(id, actor));
    model.addAttribute("now", events.now());
    model.addAttribute("mine", mine);
    rail(model, available(actor), actor);
    return "square/event";
  }

  @PostMapping("/events/{id}/signup")
  String eventSignup(
      @PathVariable long id,
      @RequestParam boolean join,
      @RequestParam(defaultValue = "false") boolean mine,
      @ModelAttribute("currentActor") Actor actor,
      Model model,
      HttpServletResponse response) {
    try {
      events.signup(id, join, actor);
    } catch (ResponseStatusException failure) {
      if (failure.getStatusCode() != HttpStatus.CONFLICT) throw failure;
      response.setStatus(HttpStatus.CONFLICT.value());
      model.addAttribute("eventError", failure.getReason());
      return event(id, mine, actor, model);
    }
    return "redirect:/resident/square/events/" + id + (mine ? "?mine=true" : "");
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

  private static long postId(String slug) {
    try {
      return Long.parseLong(slug.substring(5));
    } catch (NumberFormatException invalid) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到可查看的帖子。");
    }
  }

  private Topic live(Post post, Snapshot snapshot, String replySort, List<Long> imageIds) {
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
    var vote =
        post.published()
            ? snapshot.votes().stream()
                .filter(entry -> entry.postId() == post.id())
                .findFirst()
                .orElse(null)
            : null;
    return new Topic(
        post.slug(),
        post.title(),
        person(post.author(), post.authorId(), post.avatar()),
        post.createdAt().atZoneSameInstant(portalZone).toLocalDate().toString(),
        post.category(),
        post.tagList(),
        vote == null ? 0 : vote.amount(),
        excerpt,
        post.body(),
        replies(0L, byParent, replyOrder(replySort)),
        post,
        vote != null && vote.liked(),
        imageIds);
  }

  private List<Topic> available(Actor actor) {
    return available(actor, activity.snapshot(actor));
  }

  private List<Topic> available(Actor actor, Snapshot snapshot) {
    List<Post> published = posts.published(actor);
    Map<Long, List<SquarePosts.PostImage>> byPost = posts.imagesForPosts(published);
    return published.stream()
        .map(
            post ->
                live(
                    post,
                    snapshot,
                    "latest",
                    byPost.getOrDefault(post.id(), List.of()).stream()
                        .map(SquarePosts.PostImage::id)
                        .toList()))
        .toList();
  }

  private static Comparator<Comment> replyOrder(String sort) {
    Comparator<Comment> order =
        Comparator.comparing(Comment::pinnedAt, Comparator.nullsLast(Comparator.reverseOrder()));
    if (sort.equals("hot"))
      order = order.thenComparing(Comparator.comparingLong(Comment::likes).reversed());
    return order
        .thenComparing(Comparator.comparing(Comment::createdAt).reversed())
        .thenComparing(Comparator.comparingLong(Comment::id).reversed());
  }

  private List<Reply> replies(
      long parent, java.util.Map<Long, List<Comment>> byParent, Comparator<Comment> order) {
    return byParent.getOrDefault(parent, List.of()).stream()
        .sorted(order)
        .map(comment -> reply(comment, replies(comment.id(), byParent, order)))
        .toList();
  }

  private Reply reply(Comment comment, List<Reply> children) {
    return new Reply(
        "reply-" + comment.id(),
        person(comment.author(), comment.authorId(), comment.avatar()),
        comment
            .createdAt()
            .atZoneSameInstant(portalZone)
            .toLocalDateTime()
            .toString()
            .replace('T', ' '),
        comment.pinnedAt() != null,
        comment.likes(),
        comment.liked(),
        comment.body(),
        children,
        comment.id(),
        comment.depth());
  }

  private static Person person(String name, long accountId, String avatar) {
    return new Person(
        name,
        name.isEmpty() ? "邻" : name.substring(0, name.offsetByCodePoints(0, 1)),
        accountId,
        avatar);
  }

  private void rail(Model model, List<Topic> available, Actor actor) {
    model.addAttribute("categories", SquarePosts.CATEGORIES);
    model.addAttribute("topicCount", available.size());
    model.addAttribute("replyCount", available.stream().mapToLong(Topic::replyCount).sum());
    model.addAttribute("recommended", available.stream().limit(3).toList());
    model.addAttribute(
        "recent",
        available.stream()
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
            .map(
                score ->
                    new Ranking(
                        person(score.name(), score.accountId(), score.avatar()), score.points()))
            .toList());
    model.addAttribute("rankingDays", SquareActivity.COURSE_RANKING_DAYS);
  }
}
