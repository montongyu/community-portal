package com.community.portal.repair;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import java.util.function.LongSupplier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MobileRepairSubmissions {
  private final JdbcClient jdbc;
  private final RepairService repairs;
  private final ObjectMapper json;

  MobileRepairSubmissions(JdbcClient jdbc, RepairService repairs, ObjectMapper json) {
    this.jdbc = jdbc;
    this.repairs = repairs;
    this.json = json;
  }

  public record Submission(long id, RepairStatus status, String statusLabel) {}

  @Transactional
  public Submission submit(
      UUID token, String location, String description, MultipartFile photo, Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (photo.isEmpty() || photo.getSize() > 5L * 1024 * 1024) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择可读取的 JPG 或 PNG 照片（最大 5 MB）。");
    }
    long id =
        once(
            token,
            fingerprint(location, description, photo),
            actor,
            () ->
                repairs.submit(
                    RepairCategory.LIGHTING, null, location, description, null, photo, actor));
    RepairStatus status =
        jdbc.sql("SELECT status FROM repair_order WHERE id=:order")
            .param("order", id)
            .query(RepairStatus.class)
            .single();
    return new Submission(id, status, status.label);
  }

  @Transactional
  public long book(
      UUID token,
      RepairCategory category,
      RepairBookings.Form form,
      BigDecimal expected,
      Actor actor) {
    actor.requireRole(Role.RESIDENT);
    if (token == null || form == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少预约资料或提交标识。");
    }
    byte[] fingerprint;
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      // The public-repair payload begins with two SHA-256 digests. Use a distinct input format
      // here.
      digest.update("convenience-booking/v1\0".getBytes(StandardCharsets.UTF_8));
      digest.update(category.name().getBytes(StandardCharsets.UTF_8));
      digest.update((byte) 0);
      digest.update(json.writeValueAsBytes(form));
      fingerprint =
          digest.digest(
              json.writeValueAsBytes(expected == null ? null : expected.stripTrailingZeros()));
    } catch (NoSuchAlgorithmException | JsonProcessingException failure) {
      throw new IllegalStateException(failure);
    }
    return once(token, fingerprint, actor, () -> repairs.book(category, form, expected, actor));
  }

  private long once(UUID token, byte[] fingerprint, Actor actor, LongSupplier save) {
    int claimed =
        scope(
                jdbc.sql(
                    """
        INSERT INTO mobile_repair_submission (community_id, account_id, submission_id, fingerprint)
        VALUES (:community, :account, :token, :fingerprint)
        ON CONFLICT (community_id, account_id, submission_id) DO NOTHING
        """),
                token,
                actor)
            .param("fingerprint", fingerprint)
            .update();

    long id;
    if (claimed == 0) {
      id =
          scope(
                  jdbc.sql(
                      """
          SELECT order_id FROM mobile_repair_submission
          WHERE community_id=:community AND account_id=:account AND submission_id=:token
            AND fingerprint=:fingerprint
          """),
                  token,
                  actor)
              .param("fingerprint", fingerprint)
              .query(Long.class)
              .optional()
              .orElseThrow(
                  () ->
                      new ResponseStatusException(HttpStatus.CONFLICT, "此提交标识已用于另一份工单，请先刷新工单列表。"));
    } else {
      id = save.getAsLong();
      scope(
              jdbc.sql(
                  """
          UPDATE mobile_repair_submission SET order_id=:order
          WHERE community_id=:community AND account_id=:account AND submission_id=:token
          """),
              token,
              actor)
          .param("order", id)
          .update();
    }
    return id;
  }

  private JdbcClient.StatementSpec scope(
      JdbcClient.StatementSpec statement, UUID token, Actor actor) {
    return statement
        .param("community", actor.communityId())
        .param("account", actor.accountId())
        .param("token", token);
  }

  private static byte[] fingerprint(String location, String description, MultipartFile photo) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      digest.update(location.getBytes(StandardCharsets.UTF_8));
      // Hash each part separately to distinguish boundaries even when the input contains
      // separators.
      byte[] locationHash = digest.digest();
      byte[] descriptionHash = digest.digest(description.getBytes(StandardCharsets.UTF_8));
      digest.update(locationHash);
      digest.update(descriptionHash);
      return digest.digest(photo.getBytes());
    } catch (IOException failure) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取照片，请重新选择。", failure);
    } catch (NoSuchAlgorithmException failure) {
      throw new IllegalStateException(failure);
    }
  }
}
