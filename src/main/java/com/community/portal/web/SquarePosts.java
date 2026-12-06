package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
class SquarePosts {
  static final int TAG_FIELD_LENGTH = 80;
  static final int TAG_LENGTH = 12;
  static final int MAX_IMAGES = 4;
  static final List<String> CATEGORIES = List.of("社区活动", "邻里交流", "邻里互助");
  private static final String SELECT =
      """
      SELECT p.id, p.author_id, p.latest_version, p.published_version, v.version, p.demo_key,
             v.title, v.body, v.category, v.tags, v.status, v.submitted_at AS created_at,
             a.display_name AS author, COALESCE('upload-' || av.storage_key, a.avatar_id) AS avatar,
             reviewer.display_name AS reviewer, r.reviewed_at, r.reason, p.deleted_at,
             remover.display_name AS remover, p.deletion_reason
      FROM square_post p JOIN portal_account a ON a.id = p.author_id
      LEFT JOIN account_avatar_image av ON av.account_id = a.id AND a.account_status = 'ENABLED'
      JOIN square_post_version v ON v.post_id = p.id
      LEFT JOIN square_post_review r ON r.post_id = p.id AND r.version = v.version
      LEFT JOIN portal_account reviewer ON reviewer.id = r.reviewer_id
      LEFT JOIN portal_account remover ON remover.id = p.deleted_by
      WHERE p.community_id = :community
      """;
  private static final String ACTIVE = " AND p.deleted_at IS NULL\n";
  private static final String ORDER = " ORDER BY v.submitted_at DESC, p.id DESC";
  private final JdbcClient jdbc;
  private final ZoneId zone;
  private final ImageStorage images;

  SquarePosts(JdbcClient jdbc, ZoneId zone, ImageStorage images) {
    this.jdbc = jdbc;
    this.zone = zone;
    this.images = images;
  }

  public record PostImage(
      long id, long postId, int version, UUID storageKey, String mediaType) {}

  public record Post(
      long id,
      long authorId,
      int latestVersion,
      Integer publishedVersion,
      int version,
      String demoKey,
      String title,
      String body,
      String category,
      String tags,
      Status status,
      OffsetDateTime createdAt,
      String author,
      String avatar,
      String reviewer,
      OffsetDateTime reviewedAt,
      String reason,
      OffsetDateTime deletedAt,
      String remover,
      String deletionReason) {
    public String slug() {
      return "post-" + id;
    }

    public boolean published() {
      return !deleted() && publishedVersion != null && publishedVersion == version;
    }

    public boolean deleted() {
      return deletedAt != null;
    }

    public List<String> tagList() {
      return tags.isEmpty() ? List.of() : List.of(tags.split("、"));
    }
  }

  long demoId(String key, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(
            """
        SELECT id FROM square_post WHERE community_id = :community
          AND demo_key = :demo AND published_version IS NOT NULL AND deleted_at IS NULL
        """,
            actor)
        .param("demo", key)
        .query(Long.class)
        .optional()
        .orElseThrow(SquarePosts::notFound);
  }

  public enum Status {
    PENDING("待审核"),
    APPROVED("已通过"),
    REJECTED("已驳回"),
    SUPERSEDED("已替换");
    private final String label;

    Status(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }
  }

  List<Post> published(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(SELECT + ACTIVE + " AND v.version = p.published_version" + ORDER, actor)
        .query(Post.class)
        .list();
  }

  List<Post> mine(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(
            SELECT + ACTIVE + " AND p.author_id = :author AND v.version = p.latest_version" + ORDER,
            actor)
        .param("author", actor.accountId())
        .query(Post.class)
        .list();
  }

  Post residentPost(long id, boolean draft, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (draft) return ownerPost(id, actor);
    return scoped(
            SELECT
                + ACTIVE
                + """
        AND p.id = :id AND (v.version = p.published_version OR
          (p.published_version IS NULL AND p.author_id = :author AND v.version = p.latest_version))
        """,
            actor)
        .param("id", id)
        .param("author", actor.accountId())
        .query(Post.class)
        .optional()
        .orElseThrow(SquarePosts::notFound);
  }

  Post ownerPost(long id, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return scoped(
            SELECT
                + ACTIVE
                + " AND p.id = :id AND p.author_id = :author AND v.version = p.latest_version",
            actor)
        .param("id", id)
        .param("author", actor.accountId())
        .query(Post.class)
        .optional()
        .orElseThrow(SquarePosts::notFound);
  }

  List<Post> history(long id, Actor actor) {
    if (actor.role() == Role.RESIDENT) ownerPost(id, actor);
    else reviewPost(id, null, actor);
    return scoped(SELECT + " AND p.id = :id ORDER BY v.version DESC", actor)
        .param("id", id)
        .query(Post.class)
        .list();
  }

  @org.springframework.transaction.annotation.Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  BusinessList.Page<Post> reviewQueue(boolean archived, BusinessList.Request browse, Actor actor) {
    actor.requireRole(Role.ADMIN);
    var source =
        SELECT
            + (archived ? " AND p.deleted_at IS NOT NULL" : ACTIVE)
            + " AND v.version = p.latest_version";
    return BusinessList.read(
        sql -> scoped(sql, actor).param("browseZone", zone.getId()),
        source,
        null,
        new BusinessList.Fields(
            "concat(id,' ',title,' ',author,' ',tags)",
            "timezone(:browseZone,created_at)::date",
            "提交日期",
            "status",
            java.util.Arrays.stream(Status.values())
                .map(s -> new BusinessList.Option(s.name(), s.label()))
                .toList(),
            archived ? null : "status='PENDING'",
            "(status='PENDING') DESC,created_at DESC,id DESC",
            "搜索帖子编号、标题、作者或标签"),
        browse,
        Post.class);
  }

  Post reviewPost(long id, Integer version, Actor actor) {
    actor.requireRole(Role.ADMIN);
    return scoped(
            SELECT + " AND p.id = :id AND v.version = COALESCE(:version, p.latest_version)", actor)
        .param("id", id)
        .param("version", version, Types.INTEGER)
        .query(Post.class)
        .optional()
        .orElseThrow(SquarePosts::notFound);
  }

  @Transactional
  public long publish(String title, String body, String category, String tags, Actor actor) {
    return publish(title, body, category, tags, List.of(), actor);
  }

  @Transactional
  public long publish(
      String title,
      String body,
      String category,
      String tags,
      List<MultipartFile> photos,
      Actor actor) {
    actor.requireRole(Role.RESIDENT);
    List<MultipartFile> validPhotos = sanitizePhotos(photos);
    long id =
        jdbc.sql(
                """
        INSERT INTO square_post (community_id, author_id) VALUES (:community, :author) RETURNING id
        """)
            .param("community", actor.communityId())
            .param("author", actor.accountId())
            .query(Long.class)
            .single();
    insertVersion(id, 1, title, body, category, tags);
    savePostImages(id, 1, validPhotos);
    return id;
  }

  @Transactional
  public void revise(
      long id, int version, String title, String body, String category, String tags, Actor actor) {
    revise(id, version, title, body, category, tags, List.of(), true, actor);
  }

  @Transactional
  public void revise(
      long id,
      int version,
      String title,
      String body,
      String category,
      String tags,
      List<MultipartFile> photos,
      boolean keepExisting,
      Actor actor) {
    actor.requireRole(Role.RESIDENT);
    List<MultipartFile> validPhotos = sanitizePhotos(photos);
    lock(id, actor, actor.accountId());
    Post latest = ownerPost(id, actor);
    if (latest.version() != version) throw changed();
    int nextVersion = version + 1;
    insertVersion(id, nextVersion, title, body, category, tags);
    if (!validPhotos.isEmpty()) {
      savePostImages(id, nextVersion, validPhotos);
    } else if (keepExisting) {
      copyPostImages(id, version, nextVersion);
    }
    jdbc.sql(
            """
        UPDATE square_post_version SET status = 'SUPERSEDED'
        WHERE post_id = :id AND version = :version AND status = 'PENDING'
        """)
        .param("id", id)
        .param("version", version)
        .update();
    jdbc.sql("UPDATE square_post SET latest_version = :version WHERE id = :id")
        .param("version", nextVersion)
        .param("id", id)
        .update();
  }

  List<PostImage> imagesFor(long postId, int version) {
    return jdbc.sql(
            """
        SELECT id, post_id, version, storage_key, media_type
        FROM square_post_image
        WHERE post_id = :postId AND version = :version
        ORDER BY sort_order ASC, id ASC
        """)
        .param("postId", postId)
        .param("version", version)
        .query(PostImage.class)
        .list();
  }

  Map<Long, List<PostImage>> imagesForPosts(List<Post> list) {
    if (list == null || list.isEmpty()) return Map.of();
    Map<Long, Integer> versionByPost = new LinkedHashMap<>();
    for (Post post : list) {
      versionByPost.put(post.id(), post.version());
    }
    List<PostImage> rows =
        jdbc.sql(
                """
        SELECT id, post_id, version, storage_key, media_type
        FROM square_post_image
        WHERE post_id IN (:postIds)
        ORDER BY sort_order ASC, id ASC
        """)
            .param("postIds", new ArrayList<>(versionByPost.keySet()))
            .query(PostImage.class)
            .list();
    Map<Long, List<PostImage>> grouped = new LinkedHashMap<>();
    for (PostImage img : rows) {
      Integer targetVersion = versionByPost.get(img.postId());
      if (targetVersion != null && targetVersion == img.version()) {
        grouped.computeIfAbsent(img.postId(), ignored -> new ArrayList<>()).add(img);
      }
    }
    return grouped;
  }

  PostImage visibleImage(long postId, long imageId, Actor actor) {
    record Row(
        long id,
        long postId,
        int version,
        UUID storageKey,
        String mediaType,
        long authorId,
        Integer publishedVersion,
        OffsetDateTime deletedAt) {}
    Row row =
        jdbc.sql(
                """
        SELECT i.id, i.post_id, i.version, i.storage_key, i.media_type,
               p.author_id, p.published_version, p.deleted_at
        FROM square_post_image i
        JOIN square_post p ON p.id = i.post_id
        WHERE p.community_id = :community AND i.post_id = :postId AND i.id = :imageId
        """)
            .param("community", actor.communityId())
            .param("postId", postId)
            .param("imageId", imageId)
            .query(Row.class)
            .optional()
            .orElseThrow(SquarePosts::notFound);
    boolean allowed =
        actor.role() == Role.ADMIN
            || (actor.role() == Role.RESIDENT
                && row.deletedAt() == null
                && ((row.publishedVersion() != null && row.publishedVersion() == row.version())
                    || row.authorId() == actor.accountId()));
    if (!allowed) throw notFound();
    return new PostImage(row.id(), row.postId(), row.version(), row.storageKey(), row.mediaType());
  }

  private List<MultipartFile> sanitizePhotos(List<MultipartFile> photos) {
    if (photos == null || photos.isEmpty()) return List.of();
    List<MultipartFile> valid =
        photos.stream().filter(file -> file != null && !file.isEmpty()).toList();
    if (valid.size() > MAX_IMAGES) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "最多上传 " + MAX_IMAGES + " 张图片。");
    }
    return valid;
  }

  private void savePostImages(long postId, int version, List<MultipartFile> validPhotos) {
    for (int i = 0; i < validPhotos.size(); i++) {
      var stored = images.savePostPhoto(validPhotos.get(i));
      jdbc.sql(
              """
          INSERT INTO square_post_image (post_id, version, sort_order, storage_key, media_type)
          VALUES (:postId, :version, :sortOrder, :key, :mediaType)
          """)
          .param("postId", postId)
          .param("version", version)
          .param("sortOrder", i)
          .param("key", stored.key())
          .param("mediaType", stored.mediaType())
          .update();
    }
  }

  private void copyPostImages(long postId, int fromVersion, int toVersion) {
    jdbc.sql(
            """
        INSERT INTO square_post_image (post_id, version, sort_order, storage_key, media_type)
        SELECT post_id, :toVersion, sort_order, storage_key, media_type
        FROM square_post_image
        WHERE post_id = :postId AND version = :fromVersion
        ORDER BY sort_order ASC, id ASC
        """)
        .param("toVersion", toVersion)
        .param("postId", postId)
        .param("fromVersion", fromVersion)
        .update();
  }

  private void insertVersion(
      long id, int version, String title, String body, String category, String tags) {
    if (!CATEGORIES.contains(category)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效分类。");
    }
    var labels =
        Arrays.stream(FormText.optional(tags, "标签", TAG_FIELD_LENGTH).split("[、,，]"))
            .map(FormText::trimWhitespace)
            .filter(tag -> !tag.isEmpty())
            .distinct()
            .toList();
    var longLabels =
        labels.stream()
            .filter(tag -> tag.codePointCount(0, tag.length()) > TAG_LENGTH)
            .map(tag -> "「" + tag + "」")
            .toList();
    if (!longLabels.isEmpty()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "每个标签最多 " + TAG_LENGTH + " 个字。请修改" + String.join("、", longLabels) + "。");
    }
    jdbc.sql(
            """
        INSERT INTO square_post_version (post_id, version, title, body, category, tags)
        VALUES (:id, :version, :title, :body, :category, :tags)
        """)
        .param("id", id)
        .param("version", version)
        .param("title", FormText.required(title, "标题", 100))
        .param("body", FormText.required(body, "正文", 1500))
        .param("category", category)
        .param("tags", String.join("、", labels))
        .update();
  }

  @Transactional
  public void review(long id, Integer version, Status decision, String reason, Actor actor) {
    actor.requireRole(Role.ADMIN);
    lock(id, actor, null);
    Post latest = reviewPost(id, null, actor);
    if (latest.deleted()) throw notFound();
    if (version == null || latest.version() != version || latest.status() != Status.PENDING)
      throw changed();
    if (decision != Status.APPROVED && decision != Status.REJECTED) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择通过或驳回。");
    }
    String explanation =
        decision == Status.REJECTED
            ? FormText.required(reason, "驳回原因", 500)
            : FormText.optional(reason, "审核说明", 500);
    jdbc.sql(
            "UPDATE square_post_version SET status = :status WHERE post_id = :id AND version = :version")
        .param("status", decision.name())
        .param("id", id)
        .param("version", version)
        .update();
    jdbc.sql(
            """
        INSERT INTO square_post_review (post_id, version, reviewer_id, decision, reason)
        VALUES (:id, :version, :reviewer, :decision, :reason)
        """)
        .param("id", id)
        .param("version", version)
        .param("reviewer", actor.accountId())
        .param("decision", decision.name())
        .param("reason", explanation)
        .update();
    if (decision == Status.APPROVED)
      jdbc.sql("UPDATE square_post SET published_version = :version WHERE id = :id")
          .param("id", id)
          .param("version", version)
          .update();
  }

  @Transactional
  public boolean remove(long id, String reason, Actor actor) {
    boolean admin = actor.role() == Role.ADMIN;
    if (!admin) actor.requireRole(Role.RESIDENT);
    lock(id, actor, admin ? null : actor.accountId());
    String explanation = admin ? FormText.optional(reason, "删除说明", 500) : "";
    return jdbc.sql(
                """
        UPDATE square_post SET deleted_at = clock_timestamp(), deleted_by = :actor, deletion_reason = :reason
        WHERE id = :id AND deleted_at IS NULL
        """)
            .param("actor", actor.accountId())
            .param("reason", explanation)
            .param("id", id)
            .update()
        == 1;
  }

  private void lock(long id, Actor actor, Long author) {
    scoped(
            """
        SELECT id FROM square_post WHERE id = :id AND community_id = :community
          AND (:author IS NULL OR author_id = :author) FOR UPDATE
        """,
            actor)
        .param("id", id)
        .param("author", author, Types.BIGINT)
        .query(Long.class)
        .optional()
        .orElseThrow(SquarePosts::notFound);
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    return jdbc.sql(sql).param("community", actor.communityId());
  }

  static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到可查看的帖子。");
  }

  private static ResponseStatusException changed() {
    return new ResponseStatusException(HttpStatus.CONFLICT, "帖子已更新或完成审核，请返回详情查看当前版本。");
  }
}
