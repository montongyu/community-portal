package com.community.portal.careproof;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.ImageStorage;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class CareProofs {
  static final String GENESIS = "0".repeat(64);

  private static final String TASK_FOR_VISIT =
      """
      SELECT t.id, t.pet_name, t.private_address, t.window_start, t.window_end, t.state,
        t.publisher_id, a.carer_id
      FROM pet_task t LEFT JOIN pet_agreement a ON a.task_id = t.id
      WHERE t.id = :task AND t.community_id = :community
      """;

  private static final String PROOFS =
      """
      SELECT p.id, p.seq, p.visited_at, p.carer_id, a.display_name, p.latitude, p.longitude,
        p.accuracy_m, p.note, p.photo_type, p.photo_sha256, p.prev_hash, p.entry_hash, p.photo_key
      FROM care_visit_proof p JOIN portal_account a ON a.id = p.carer_id
      WHERE p.task_id = :task ORDER BY p.seq
      """;

  private final JdbcClient jdbc;
  private final ImageStorage images;

  CareProofs(JdbcClient jdbc, ImageStorage images) {
    this.jdbc = jdbc;
    this.images = images;
  }

  public record Summary(
      long taskId,
      String petName,
      String address,
      OffsetDateTime windowStart,
      OffsetDateTime windowEnd,
      String stateLabel,
      int proofCount,
      OffsetDateTime lastVisitedAt,
      boolean hasCode) {}

  public record Checkpoint(long id, long taskId, String token, String addressLabel, boolean active) {}

  public record Proof(
      long id,
      int seq,
      OffsetDateTime visitedAt,
      long carerId,
      String carerName,
      BigDecimal latitude,
      BigDecimal longitude,
      Integer accuracy,
      String note,
      String photoType,
      String photoSha256,
      String prevHash,
      String entryHash,
      UUID photoKey,
      boolean linked) {}

  public record Trail(
      long taskId,
      String petName,
      String address,
      OffsetDateTime windowStart,
      OffsetDateTime windowEnd,
      String stateLabel,
      Checkpoint checkpoint,
      List<Proof> proofs,
      boolean chainValid,
      Integer brokenSeq,
      boolean canCheckIn) {
    public boolean empty() {
      return proofs.isEmpty();
    }
  }

  private record TaskRow(
      long id,
      String petName,
      String address,
      OffsetDateTime windowStart,
      OffsetDateTime windowEnd,
      String state,
      long publisherId,
      Long carerId) {}

  @Transactional(readOnly = true)
  public List<Summary> residentTasks(Actor actor) {
    actor.requireRole(Role.RESIDENT);
    return jdbc
        .sql(
            """
            SELECT t.id, t.pet_name, t.private_address, t.window_start, t.window_end, t.state,
              (SELECT count(*) FROM care_visit_proof p WHERE p.task_id = t.id) AS proof_count,
              (SELECT max(p.visited_at) FROM care_visit_proof p WHERE p.task_id = t.id) AS last_visited_at,
              EXISTS (SELECT 1 FROM care_visit_checkpoint c
                WHERE c.task_id = t.id AND c.revoked_at IS NULL) AS has_code
            FROM pet_task t
            WHERE t.community_id = :community AND t.publisher_id = :account
            ORDER BY t.window_start DESC, t.id DESC
            """)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .query(
            (rs, rowNum) ->
                new Summary(
                    rs.getLong("id"),
                    rs.getString("pet_name"),
                    rs.getString("private_address"),
                    rs.getObject("window_start", OffsetDateTime.class),
                    rs.getObject("window_end", OffsetDateTime.class),
                    stateLabel(rs.getString("state")),
                    rs.getInt("proof_count"),
                    rs.getObject("last_visited_at", OffsetDateTime.class),
                    rs.getBoolean("has_code")))
        .list();
  }

  @Transactional(readOnly = true)
  public List<Summary> carerTasks(Actor actor) {
    actor.requireRole(Role.CARER);
    return jdbc
        .sql(
            """
            SELECT t.id, t.pet_name, t.private_address, t.window_start, t.window_end, t.state,
              (SELECT count(*) FROM care_visit_proof p WHERE p.task_id = t.id) AS proof_count,
              (SELECT max(p.visited_at) FROM care_visit_proof p WHERE p.task_id = t.id) AS last_visited_at,
              EXISTS (SELECT 1 FROM care_visit_checkpoint c
                WHERE c.task_id = t.id AND c.revoked_at IS NULL) AS has_code
            FROM pet_task t JOIN pet_agreement a ON a.task_id = t.id
            WHERE t.community_id = :community AND a.carer_id = :account
            ORDER BY t.window_start DESC, t.id DESC
            """)
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .query(
            (rs, rowNum) ->
                new Summary(
                    rs.getLong("id"),
                    rs.getString("pet_name"),
                    rs.getString("private_address"),
                    rs.getObject("window_start", OffsetDateTime.class),
                    rs.getObject("window_end", OffsetDateTime.class),
                    stateLabel(rs.getString("state")),
                    rs.getInt("proof_count"),
                    rs.getObject("last_visited_at", OffsetDateTime.class),
                    rs.getBoolean("has_code")))
        .list();
  }

  @Transactional(readOnly = true)
  public Trail trail(long taskId, Actor actor) {
    TaskRow task = taskRow(taskId, actor.communityId());
    boolean residentOwner =
        actor.role() == Role.RESIDENT && task.publisherId == actor.accountId();
    boolean assignedCarer = actor.role() == Role.CARER && Long.valueOf(actor.accountId()).equals(task.carerId());
    if (actor.role() != Role.ADMIN && !residentOwner && !assignedCarer) {
      throw new AccessDeniedException("当前身份无权查看该照护任务的到场记录。");
    }
    Checkpoint checkpoint = checkpoint(taskId);
    List<Proof> proofs = proofs(taskId);
    int broken = firstBroken(task, proofs);
    boolean canCheckIn =
        actor.role() == Role.CARER && assignedCarer && checkpoint != null && checkpoint.active()
            && proofs.isEmpty();
    return new Trail(
        task.id,
        task.petName,
        task.address,
        task.windowStart,
        task.windowEnd,
        stateLabel(task.state),
        checkpoint,
        proofs,
        broken == 0,
        broken == 0 ? null : broken,
        canCheckIn);
  }

  @Transactional
  public Checkpoint issueCheckpoint(long taskId, Actor actor) {
    TaskRow task = taskRow(taskId, actor.communityId());
    if (actor.role() != Role.ADMIN
        && !(actor.role() == Role.RESIDENT && task.publisherId == actor.accountId())) {
      throw new AccessDeniedException("只有任务发布住户可以生成门口核验码。");
    }
    String token = UUID.randomUUID().toString().replace("-", "");
    jdbc.sql(
            """
            INSERT INTO care_visit_checkpoint
              (community_id, task_id, token, address_label, created_by, revoked_at)
            VALUES (:community, :task, :token, :address, :actor, NULL)
            ON CONFLICT (task_id) DO UPDATE
              SET token = EXCLUDED.token, address_label = EXCLUDED.address_label,
                created_by = EXCLUDED.created_by, created_at = clock_timestamp(), revoked_at = NULL
            """)
        .param("community", actor.communityId())
        .param("task", taskId)
        .param("token", token)
        .param("address", task.address)
        .param("actor", actor.accountId())
        .update();
    return checkpoint(taskId);
  }

  @Transactional(readOnly = true)
  public Checkpoint checkpoint(String token) {
    return jdbc
        .sql(
            """
            SELECT id, task_id, token, address_label, revoked_at
            FROM care_visit_checkpoint WHERE token = :token
            """)
        .param("token", token)
        .query(
            (rs, rowNum) -> checkpointRow(rs))
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "核验码不存在或已失效。"));
  }

  @Transactional
  public void checkIn(
      String token,
      BigDecimal latitude,
      BigDecimal longitude,
      Integer accuracy,
      String note,
      byte[] photo,
      Actor actor) {
    actor.requireRole(Role.CARER);
    Checkpoint checkpoint = checkpoint(token);
    if (!checkpoint.active()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该任务的核验码已重置，请向住户索取最新核验码。");
    }
    TaskRow task = taskRow(checkpoint.taskId(), actor.communityId());
    if (!Long.valueOf(actor.accountId()).equals(task.carerId())) {
      throw new AccessDeniedException("只有该任务选定的照护人员可以完成到场核验。");
    }
    if ((latitude == null) != (longitude == null)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "定位坐标需要同时提供经度与纬度。");
    }
    if (note != null && note.length() > 400) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "到场说明不超过 400 字。");
    }
    if (photo == null || photo.length == 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提交现场照片。");
    }
    List<Proof> existing = proofs(checkpoint.taskId());
    if (!existing.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "该任务已登记到场凭据，无需重复提交。");
    }
    String photoHash = sha256Hex(photo);
    ImageStorage.StoredPhoto stored = images.save(photo);
    OffsetDateTime visitedAt = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);
    String prev = existing.isEmpty() ? GENESIS : existing.get(existing.size() - 1).entryHash();
    int seq = existing.size() + 1;
    String normalizedNote = note == null ? "" : note.strip();
    String entry =
        entryHash(prev, checkpoint.taskId(), actor.accountId(), visitedAt, latitude, longitude, accuracy, photoHash, normalizedNote, seq);
    jdbc.sql(
            """
            INSERT INTO care_visit_proof
              (community_id, checkpoint_id, task_id, carer_id, seq, visited_at, latitude, longitude,
                accuracy_m, photo_key, photo_type, photo_sha256, note, prev_hash, entry_hash)
            VALUES (:community, :checkpoint, :task, :carer, :seq, :visited, :latitude, :longitude,
              :accuracy, :photo, :photoType, :photoHash, :note, :prev, :entry)
            """)
        .param("community", actor.communityId())
        .param("checkpoint", checkpoint.id())
        .param("task", checkpoint.taskId())
        .param("carer", actor.accountId())
        .param("seq", seq)
        .param("visited", visitedAt)
        .param("latitude", latitude)
        .param("longitude", longitude)
        .param("accuracy", accuracy)
        .param("photo", stored.key())
        .param("photoType", stored.mediaType())
        .param("photoHash", photoHash)
        .param("note", normalizedNote)
        .param("prev", prev)
        .param("entry", entry)
        .update();
  }

  @Transactional(readOnly = true)
  public ImageStorage.StoredPhoto photoKey(long taskId, long proofId, Actor actor) {
    trail(taskId, actor);
    return jdbc
        .sql(
            "SELECT photo_key, photo_type FROM care_visit_proof WHERE id = :id AND task_id = :task")
        .param("id", proofId)
        .param("task", taskId)
        .query(
            (rs, rowNum) ->
                new ImageStorage.StoredPhoto(
                    rs.getObject("photo_key", UUID.class), rs.getString("photo_type")))
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "该到场记录没有现场照片。"));
  }

  static String sha256Hex(byte[] bytes) {
    return HexFormat.of().formatHex(digest().digest(bytes));
  }

  static String entryHash(
      String prev,
      long taskId,
      long carerId,
      OffsetDateTime visitedAt,
      BigDecimal latitude,
      BigDecimal longitude,
      Integer accuracy,
      String photoHash,
      String note,
      int seq) {
    String payload =
        String.join(
            "|",
            prev,
            Long.toString(taskId),
            Long.toString(carerId),
            visitedAt.toInstant().toString(),
            latitude == null ? "-" : latitude.setScale(6, java.math.RoundingMode.HALF_UP).toPlainString(),
            longitude == null ? "-" : longitude.setScale(6, java.math.RoundingMode.HALF_UP).toPlainString(),
            accuracy == null ? "-" : Integer.toString(accuracy),
            photoHash,
            note,
            Integer.toString(seq));
    return sha256Hex(payload.getBytes(StandardCharsets.UTF_8));
  }

  private static MessageDigest digest() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException unavailable) {
      throw new IllegalStateException("SHA-256 unavailable", unavailable);
    }
  }

  private TaskRow taskRow(long taskId, long communityId) {
    return jdbc
        .sql(TASK_FOR_VISIT)
        .param("task", taskId)
        .param("community", communityId)
        .query(
            (rs, rowNum) ->
                new TaskRow(
                    rs.getLong("id"),
                    rs.getString("pet_name"),
                    rs.getString("private_address"),
                    rs.getObject("window_start", OffsetDateTime.class),
                    rs.getObject("window_end", OffsetDateTime.class),
                    rs.getString("state"),
                    rs.getLong("publisher_id"),
                    rs.getObject("carer_id", Long.class)))
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "照护任务不存在。"));
  }

  private Checkpoint checkpoint(long taskId) {
    return jdbc
        .sql(
            """
            SELECT id, task_id, token, address_label, revoked_at
            FROM care_visit_checkpoint WHERE task_id = :task
            """)
        .param("task", taskId)
        .query((rs, rowNum) -> checkpointRow(rs))
        .optional()
        .orElse(null);
  }

  private static Checkpoint checkpointRow(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new Checkpoint(
        rs.getLong("id"),
        rs.getLong("task_id"),
        rs.getString("token"),
        rs.getString("address_label"),
        rs.getObject("revoked_at", OffsetDateTime.class) == null);
  }

  private List<Proof> proofs(long taskId) {
    return jdbc
        .sql(PROOFS)
        .param("task", taskId)
        .query(
            (rs, rowNum) ->
                new Proof(
                    rs.getLong("id"),
                    rs.getInt("seq"),
                    rs.getObject("visited_at", OffsetDateTime.class),
                    rs.getLong("carer_id"),
                    rs.getString("display_name"),
                    rs.getBigDecimal("latitude"),
                    rs.getBigDecimal("longitude"),
                    rs.getObject("accuracy_m", Integer.class),
                    rs.getString("note"),
                    rs.getString("photo_type"),
                    rs.getString("photo_sha256"),
                    rs.getString("prev_hash"),
                    rs.getString("entry_hash"),
                    rs.getObject("photo_key", UUID.class),
                    true))
        .list();
  }

  private int firstBroken(TaskRow task, List<Proof> proofs) {
    String prev = GENESIS;
    int expectedSeq = 1;
    for (Proof proof : proofs) {
      if (proof.seq() != expectedSeq || !proof.prevHash().equals(prev)) {
        return proof.seq();
      }
      String recomputed =
          entryHash(
              prev,
              task.id,
              proof.carerId(),
              proof.visitedAt(),
              proof.latitude(),
              proof.longitude(),
              proof.accuracy(),
              proof.photoSha256(),
              proof.note(),
              proof.seq());
      if (!recomputed.equals(proof.entryHash())) {
        return proof.seq();
      }
      prev = proof.entryHash();
      expectedSeq++;
    }
    return 0;
  }

  static String stateLabel(String state) {
    return switch (state) {
      case "OPEN" -> "等待申请";
      case "SELECTED" -> "待双方确认";
      case "CONFIRMED" -> "已确认";
      case "ARRIVED" -> "已到达";
      case "LEFT" -> "待主人验收";
      case "VERIFIED" -> "已验收";
      case "TERMINATED" -> "已终止";
      default -> state;
    };
  }
}
