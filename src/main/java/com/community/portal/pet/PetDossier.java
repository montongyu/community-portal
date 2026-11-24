package com.community.portal.pet;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.FormText;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PetDossier {
  public record Qualification(
      long accountId,
      String displayName,
      String username,
      PetTypes.Kind petType,
      String experience,
      String status,
      OffsetDateTime submittedAt) {
    public boolean approvedFor(PetTypes.Kind kind) {
      return "APPROVED".equals(status) && petType == kind;
    }
  }

  public record Review(
      String label, String reason, String note, String reviewer, OffsetDateTime reviewedAt) {}

  private static final String QUALIFICATIONS =
      """
      SELECT q.account_id, a.display_name, a.username, q.pet_type, q.experience, q.status, q.submitted_at
      FROM pet_qualification q JOIN portal_account a ON a.id = q.account_id
      JOIN community_role r ON r.account_id = a.id AND r.community_id = q.community_id
      WHERE q.community_id = :community AND a.account_status = 'ENABLED' AND r.role = 'CARER'
      """;

  private final JdbcClient jdbc;

  PetDossier(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  Qualification qualification(long account, long community, PetTypes.Kind kind) {
    return jdbc.sql(QUALIFICATIONS + " AND q.account_id = :account AND q.pet_type = :kind")
        .param("community", community)
        .param("account", account)
        .param("kind", kind.name())
        .query(Qualification.class)
        .optional()
        .orElse(null);
  }

  void requireQualified(long account, long community, PetTypes.Kind kind) {
    Qualification qualification = qualification(account, community, kind);
    if (qualification == null || !qualification.approvedFor(kind)) {
      throw new AccessDeniedException("此宠物类型的照护接单资格须审核通过。");
    }
  }

  boolean verifiedResident(Actor actor) {
    return jdbc.sql(
            """
        SELECT 1 FROM pet_resident_verification WHERE account_id = :actor AND community_id = :community
        """)
        .param("actor", actor.accountId())
        .param("community", actor.communityId())
        .query(Integer.class)
        .optional()
        .isPresent();
  }

  @Transactional
  public void verify(String username, String evidence, Actor admin) {
    admin.requireRole(Role.ADMIN);
    long resident =
        jdbc.sql(
                """
        SELECT a.id FROM portal_account a JOIN community_role r ON r.account_id = a.id
        WHERE r.community_id = :community AND r.role = 'RESIDENT'
          AND a.account_status = 'ENABLED' AND a.username = :username
        """)
            .param("community", admin.communityId())
            .param("username", FormText.required(username, "居民账号", 64))
            .query(Long.class)
            .optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到本社区已启用的居民。"));
    jdbc.sql(
            """
        INSERT INTO pet_resident_verification (account_id, community_id, verified_by, evidence)
        VALUES (:resident, :community, :admin, :evidence)
        ON CONFLICT (community_id, account_id) DO NOTHING
        """)
        .param("resident", resident)
        .param("community", admin.communityId())
        .param("admin", admin.accountId())
        .param("evidence", FormText.required(evidence, "核验依据", 350))
        .update();
  }

  @Transactional
  public void apply(PetTypes.Kind kind, String experience, Actor actor) {
    actor.requireRole(Role.CARER);
    if (jdbc.sql(
                """
        INSERT INTO pet_qualification (account_id, community_id, pet_type, experience, status)
        VALUES (:actor, :community, :kind, :experience, 'PENDING')
        ON CONFLICT (account_id, community_id, pet_type) DO UPDATE SET experience = EXCLUDED.experience,
          status = 'PENDING', submitted_at = CURRENT_TIMESTAMP
        WHERE pet_qualification.status = 'REJECTED' AND pet_qualification.community_id = EXCLUDED.community_id
        """)
            .param("actor", actor.accountId())
            .param("community", actor.communityId())
            .param("kind", kind.name())
            .param("experience", FormText.required(experience, "申请理由", 800))
            .update()
        != 1) {
      throw PetCare.conflict("资格已提交或获准，请查看现有审核记录。");
    }
  }

  public List<Qualification> managed(Actor actor) {
    actor.requireRole(Role.ADMIN);
    return jdbc.sql(QUALIFICATIONS + " ORDER BY q.account_id")
        .param("community", actor.communityId())
        .query(Qualification.class)
        .list();
  }

  public List<Review> reviews(long account, PetTypes.Kind kind, Actor actor) {
    if (actor.role() != Role.ADMIN
        && (actor.role() != Role.CARER || actor.accountId() != account)) {
      return List.of();
    }
    return jdbc.sql(
            """
        SELECT CASE r.result WHEN 'APPROVED' THEN '通过' ELSE '未通过' END AS label,
          r.experience AS reason, r.note, a.display_name AS reviewer, r.reviewed_at
        FROM pet_qualification_review r JOIN portal_account a ON a.id = r.reviewed_by
        JOIN community_role carer ON carer.account_id = r.account_id AND carer.role = 'CARER'
          AND carer.community_id = :community
        WHERE r.account_id = :id AND r.pet_type = :kind ORDER BY r.id DESC
        """)
        .param("id", account)
        .param("kind", kind.name())
        .param("community", actor.communityId())
        .query(Review.class)
        .list();
  }

  @Transactional
  public void review(
      long account,
      PetTypes.Kind kind,
      PetTypes.QualificationDecision decision,
      String note,
      Actor actor) {
    actor.requireRole(Role.ADMIN);
    String reason =
        decision == PetTypes.QualificationDecision.REJECTED
            ? FormText.required(note, "驳回理由", 350)
            : FormText.optional(note, "审核意见", 350);
    if (qualification(account, actor.communityId(), kind) == null
        || jdbc.sql(
                    """
        UPDATE pet_qualification SET status = :status WHERE account_id = :account
          AND community_id = :community AND pet_type = :kind AND status = 'PENDING'
        """)
                .param("status", decision.name())
                .param("kind", kind.name())
                .param("account", account)
                .param("community", actor.communityId())
                .update()
            != 1) {
      throw PetCare.conflict("本社区没有该待审资格。");
    }
    jdbc.sql(
            """
        INSERT INTO pet_qualification_review (account_id, reviewed_by, result, note, experience, pet_type)
        SELECT account_id, :actor, status, :note, experience, pet_type FROM pet_qualification WHERE account_id = :id AND community_id = :community AND pet_type = :kind
        """)
        .param("actor", actor.accountId())
        .param("note", reason)
        .param("id", account)
        .param("community", actor.communityId())
        .param("kind", kind.name())
        .update();
  }
}
