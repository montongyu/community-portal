package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.SquareActivity.Comment;
import com.community.portal.web.SquareActivity.Engagement;
import com.community.portal.web.SquareActivity.Snapshot;
import com.community.portal.web.SquareCommunity.Wish;
import com.community.portal.web.SquareCommunity.WishEvent;
import com.community.portal.web.SquareEvents.Event;
import com.community.portal.web.SquarePosts.Post;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE + "/square")
public class MobileSquareController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final SquarePosts posts;
  private final SquareActivity activity;
  private final SquareEvents events;
  private final SquareCommunity community;
  private final ZoneId zone;
  private final ImageStorage images;

  MobileSquareController(
      SquarePosts posts,
      SquareActivity activity,
      SquareEvents events,
      SquareCommunity community,
      ZoneId zone) {
    this(posts, activity, events, community, zone, null);
  }

  @Autowired
  MobileSquareController(
      SquarePosts posts,
      SquareActivity activity,
      SquareEvents events,
      SquareCommunity community,
      ZoneId zone,
      ImageStorage images) {
    this.posts = posts;
    this.activity = activity;
    this.events = events;
    this.community = community;
    this.zone = zone;
    this.images = images;
  }

  record PostSummary(
      long id,
      String title,
      String excerpt,
      String body,
      String category,
      List<String> tags,
      String author,
      long authorId,
      String authorAvatarId,
      String createdAt,
      int votes,
      boolean liked,
      long replyCount,
      int version,
      String status,
      String statusLabel,
      boolean published,
      boolean owner,
      List<Long> imageIds) {}

  record ReplyView(
      long id,
      Long parentId,
      int depth,
      String author,
      long authorId,
      String authorAvatarId,
      String body,
      String createdAt,
      long likes,
      boolean liked,
      boolean pinned) {}

  record PostList(List<String> categories, List<PostSummary> posts) {}

  record PostDetail(PostSummary post, List<ReplyView> replies, boolean canReply, boolean canPin) {}

  record PostInput(String title, String body, String category, String tags, Integer version) {}

  record VoteInput(boolean support) {}

  record ReplyInput(Long parentId, String body, UUID submissionKey) {}

  record PinInput(boolean pinned) {}

  record ReportInput(int version, Long replyId, String evidence) {}

  record EventView(
      long id,
      String name,
      String description,
      String location,
      String startsAt,
      String endsAt,
      Integer capacity,
      long signedCount,
      boolean joined,
      boolean open,
      boolean full,
      String status) {}

  record EventList(List<EventView> events) {}

  record SignupInput(boolean join) {}

  record WishView(
      long id,
      String title,
      String description,
      String status,
      String statusLabel,
      int revision,
      String createdAt,
      String author,
      long supporters,
      boolean supported) {}

  record WishEventView(
      int revision, String statusLabel, String note, String editor, String createdAt) {}

  record WishList(List<WishView> wishes) {}

  record WishDetail(WishView wish, List<WishEventView> events) {}

  record WishInput(String title, String description) {}

  record Saved(long id) {}

  @GetMapping("/posts")
  PostList posts(
      @RequestParam(defaultValue = "latest") String sort,
      @RequestParam(defaultValue = "") String category,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "false") boolean mine,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    Snapshot snapshot = activity.snapshot(actor);
    var votesByPost =
        snapshot.votes().stream().collect(Collectors.toMap(SquareActivity.Vote::postId, v -> v));
    var repliesByPost =
        snapshot.comments().stream()
            .collect(Collectors.groupingBy(Comment::postId, Collectors.counting()));
    String term = q.strip().toLowerCase(Locale.ROOT);
    List<Post> source = mine ? posts.mine(actor) : posts.published(actor);
    var imgsByPost = posts.imagesForPosts(source);
    var list =
        source.stream()
            .filter(p -> category.isBlank() || p.category().equals(category))
            .filter(
                p ->
                    term.isEmpty()
                        || (p.title() + " " + p.body() + " " + p.category() + " " + p.tags())
                            .toLowerCase(Locale.ROOT)
                            .contains(term))
            .map(
                p -> {
                  List<Long> imageIds =
                      imgsByPost != null
                          ? imgsByPost.getOrDefault(p.id(), List.of()).stream()
                              .map(SquarePosts.PostImage::id)
                              .toList()
                          : List.of();
                  return toSummary(
                      p,
                      votesByPost.get(p.id()),
                      repliesByPost.getOrDefault(p.id(), 0L),
                      actor,
                      imageIds);
                })
            .toList();
    if ("popular".equals(sort)) {
      list =
          list.stream()
              .sorted(
                  Comparator.comparingLong((PostSummary s) -> 2L * s.votes() + s.replyCount())
                      .reversed()
                      .thenComparing(PostSummary::createdAt, Comparator.reverseOrder()))
              .toList();
    } else if ("related".equals(sort) || "relevant".equals(sort)) {
      list =
          list.stream()
              .sorted(
                  Comparator.comparingLong(
                          (PostSummary s) -> relevanceScore(s, term) * 100L + 2L * s.votes() + s.replyCount())
                      .reversed()
                      .thenComparing(PostSummary::createdAt, Comparator.reverseOrder()))
              .toList();
    }
    return new PostList(SquarePosts.CATEGORIES, list);
  }

  private static long relevanceScore(PostSummary s, String term) {
    if (term.isEmpty()) {
      return 0L;
    }
    long score = 0L;
    if (s.title().toLowerCase(Locale.ROOT).contains(term)) score += 3L;
    if (s.tags().stream().anyMatch(t -> t.toLowerCase(Locale.ROOT).contains(term))) score += 2L;
    if (s.body().toLowerCase(Locale.ROOT).contains(term)) score += 1L;
    return score;
  }

  PostDetail postDetail(long id, boolean draft, Actor actor) {
    return postDetail(id, draft, "latest", actor);
  }

  @GetMapping("/posts/{id}")
  PostDetail postDetail(
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean draft,
      @RequestParam(defaultValue = "latest") String replySort,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return loadPostDetail(id, draft, replySort, actor);
  }

  @PostMapping(value = "/posts", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  Saved createPost(@RequestBody PostInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写发帖内容。");
    long id = posts.publish(input.title(), input.body(), input.category(), input.tags(), actor);
    return new Saved(id);
  }

  @PostMapping(value = "/posts", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  Saved createPostWithPhotos(
      @RequestParam String title,
      @RequestParam String body,
      @RequestParam String category,
      @RequestParam(defaultValue = "") String tags,
      @RequestParam(value = "photos", required = false) List<MultipartFile> photos,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    long id = posts.publish(title, body, category, tags, photos, actor);
    return new Saved(id);
  }

  @PostMapping(value = "/posts/{id}/revise", consumes = MediaType.APPLICATION_JSON_VALUE)
  PostDetail revisePost(
      @PathVariable long id,
      @RequestBody PostInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null || input.version() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供原版本号与修改内容。");
    }
    posts.revise(
        id, input.version(), input.title(), input.body(), input.category(), input.tags(), actor);
    return loadPostDetail(id, true, "latest", actor);
  }

  @PostMapping(value = "/posts/{id}/revise", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  PostDetail revisePostWithPhotos(
      @PathVariable long id,
      @RequestParam int version,
      @RequestParam String title,
      @RequestParam String body,
      @RequestParam String category,
      @RequestParam(defaultValue = "") String tags,
      @RequestParam(defaultValue = "true") boolean keepExisting,
      @RequestParam(value = "photos", required = false) List<MultipartFile> photos,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    posts.revise(id, version, title, body, category, tags, photos, keepExisting, actor);
    return loadPostDetail(id, true, "latest", actor);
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

  @PostMapping("/posts/{id}/vote")
  Engagement votePost(
      @PathVariable long id,
      @RequestBody VoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return activity.vote(id, input != null && input.support(), actor);
  }

  @PostMapping("/posts/{id}/replies")
  PostDetail reply(
      @PathVariable long id,
      @RequestBody ReplyInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写回复内容。");
    UUID key = input.submissionKey() != null ? input.submissionKey() : UUID.randomUUID();
    activity.reply(id, input.parentId(), input.body(), key, actor);
    return loadPostDetail(id, false, "latest", actor);
  }

  @PostMapping("/posts/{id}/replies/{replyId}/vote")
  Engagement voteReply(
      @PathVariable long id,
      @PathVariable long replyId,
      @RequestBody VoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return activity.replyVote(id, replyId, input != null && input.support(), actor);
  }

  @PostMapping("/posts/{id}/replies/{replyId}/pin")
  PostDetail pinReply(
      @PathVariable long id,
      @PathVariable long replyId,
      @RequestBody PinInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    activity.pin(id, replyId, input != null && input.pinned(), actor);
    return loadPostDetail(id, false, "latest", actor);
  }

  @PostMapping("/posts/{id}/report")
  Map<String, String> reportPost(
      @PathVariable long id,
      @RequestBody ReportInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写举报说明。");
    activity.report(id, input.version(), input.replyId(), input.evidence(), actor);
    return Map.of("message", "举报已登记，可由本社区管理员处理。");
  }

  @GetMapping("/events")
  EventList events(
      @RequestParam(defaultValue = "false") boolean mine,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    OffsetDateTime now = events.now();
    return new EventList(
        events.residentList(mine, actor).stream().map(e -> toEvent(e, now)).toList());
  }

  @GetMapping("/events/{id}")
  EventView eventDetail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return toEvent(events.residentDetail(id, actor), events.now());
  }

  @PostMapping("/events/{id}/signup")
  EventView signupEvent(
      @PathVariable long id,
      @RequestBody SignupInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    events.signup(id, input != null && input.join(), actor);
    return toEvent(events.residentDetail(id, actor), events.now());
  }

  @GetMapping("/wishes")
  WishList wishes(@ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return new WishList(community.wishes(actor).stream().map(this::toWish).toList());
  }

  @GetMapping("/wishes/{id}")
  WishDetail wishDetail(@PathVariable long id, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return loadWishDetail(id, actor);
  }

  @PostMapping("/wishes")
  @ResponseStatus(HttpStatus.CREATED)
  Saved createWish(@RequestBody WishInput input, @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (input == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写建议标题与内容。");
    return new Saved(community.submitWish(input.title(), input.description(), actor));
  }

  @PostMapping("/wishes/{id}/support")
  WishDetail supportWish(
      @PathVariable long id,
      @RequestBody VoteInput input,
      @ModelAttribute("currentActor") Actor actor) {
    actor.requireRole(Role.RESIDENT);
    community.support(id, input != null && input.support(), actor);
    return loadWishDetail(id, actor);
  }

  private PostDetail loadPostDetail(long id, boolean draft, String replySort, Actor actor) {
    Snapshot snapshot = activity.snapshot(actor);
    Post post = posts.residentPost(id, draft, actor);
    var vote = snapshot.votes().stream().filter(v -> v.postId() == id).findFirst().orElse(null);
    Comparator<Comment> replyOrder =
        Comparator.comparing((Comment c) -> c.pinnedAt() == null);
    if ("hot".equals(replySort)) {
      replyOrder = replyOrder.thenComparing(Comparator.comparingLong(Comment::likes).reversed());
    }
    replyOrder = replyOrder.thenComparing(Comparator.comparing(Comment::createdAt).reversed());
    var replies =
        snapshot.comments().stream()
            .filter(c -> c.postId() == id)
            .sorted(replyOrder)
            .map(
                c ->
                    new ReplyView(
                        c.id(),
                        c.parentId(),
                        c.depth(),
                        c.author(),
                        c.authorId(),
                        c.avatar(),
                        c.body(),
                        format(c.createdAt()),
                        c.likes(),
                        c.liked(),
                        c.pinnedAt() != null))
            .toList();
    boolean owner = post.authorId() == actor.accountId();
    List<SquarePosts.PostImage> postImgs = posts.imagesFor(post.id(), post.version());
    List<Long> imageIds =
        postImgs != null
            ? postImgs.stream().map(SquarePosts.PostImage::id).toList()
            : List.of();
    return new PostDetail(
        toSummary(post, vote, replies.size(), actor, imageIds),
        replies,
        post.published(),
        owner && post.published());
  }

  private PostSummary toSummary(
      Post post, SquareActivity.Vote vote, long replyCount, Actor actor, List<Long> imageIds) {
    String body = post.body() == null ? "" : post.body();
    String excerpt = body.length() > 90 ? body.substring(0, 90) + "…" : body;
    return new PostSummary(
        post.id(),
        post.title(),
        excerpt,
        body,
        post.category(),
        post.tagList(),
        post.author(),
        post.authorId(),
        post.avatar(),
        format(post.createdAt()),
        vote == null ? 0 : vote.amount(),
        vote != null && vote.liked(),
        replyCount,
        post.version(),
        post.status().name(),
        post.status().label(),
        post.published(),
        post.authorId() == actor.accountId(),
        imageIds);
  }

  private EventView toEvent(Event e, OffsetDateTime now) {
    return new EventView(
        e.id(),
        e.name(),
        e.description(),
        e.location(),
        format(e.startsAt()),
        format(e.endsAt()),
        e.capacity(),
        e.signedCount(),
        e.joined(),
        e.open(now),
        e.full(),
        e.status(now));
  }

  private WishDetail loadWishDetail(long id, Actor actor) {
    Wish wish = community.wish(id, actor);
    List<WishEventView> history =
        community.wishHistory(id, actor).stream()
            .map(
                (WishEvent ev) ->
                    new WishEventView(
                        ev.revision(),
                        ev.status().label(),
                        ev.note(),
                        ev.editor(),
                        format(ev.createdAt())))
            .toList();
    return new WishDetail(toWish(wish), history);
  }

  private WishView toWish(Wish w) {
    return new WishView(
        w.id(),
        w.title(),
        w.description(),
        w.status().name(),
        w.status().label(),
        w.revision(),
        format(w.createdAt()),
        w.author(),
        w.supporters(),
        w.supported());
  }

  private String format(OffsetDateTime value) {
    return value == null ? null : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
