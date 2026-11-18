package com.community.portal.pet;

import com.community.portal.bill.IncidentCases;
import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.pet.PetTypes.State;
import com.community.portal.web.FormText;
import com.community.portal.web.ImageStorage;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
class PetCaseRecords {
  public enum Kind {
    REPORT("举报"),
    DISPUTE("争议");
    public final String label;

    Kind(String label) {
      this.label = label;
    }
  }

  public enum EntryKind {
    REPORT("原提交"),
    EVIDENCE("补充材料"),
    APPEAL("申诉"),
    REVIEW("复核结论");
    public final String label;

    EntryKind(String label) {
      this.label = label;
    }
  }

  public record Review(int rating, String note, String writer, OffsetDateTime writtenAt) {}

  public record Report(
      long id,
      long taskId,
      long incidentId,
      long reporterId,
      Kind kind,
      String status,
      String result,
      boolean canAppeal) {
    public boolean resolved() {
      return "RESOLVED".equals(status) || "CLOSED".equals(status);
    }
  }

  public record Entry(
      long id,
      EntryKind kind,
      String author,
      String note,
      OffsetDateTime recordedAt,
      boolean hasPhoto,
      boolean reviewed) {}

  public record Thread(Report report, List<Entry> entries) {}

  public record Page(
      long taskId,
      List<Thread> reports,
      List<Review> reviews,
      boolean canWrite,
      boolean canReview,
      String receipt,
      boolean hasReceiptPhoto) {}

  private static final String REPORTS =
      """
      SELECT p.id, p.task_id, p.incident_id, p.reporter_id, p.kind, i.status, i.result,
        NOT EXISTS (SELECT 1 FROM pet_case_record x WHERE x.report_id = p.id AND x.author_id = :actor
          AND x.kind = 'APPEAL') AS can_appeal
      FROM pet_case_report p JOIN incident_case i ON i.id = p.incident_id
      WHERE i.community_id = :community
      """;
  private final JdbcClient jdbc;
  private final PetCare pets;
  private final IncidentCases incidents;
  private final ImageStorage images;

  PetCaseRecords(JdbcClient jdbc, PetCare pets, IncidentCases incidents, ImageStorage images) {
    this.jdbc = jdbc;
    this.pets = pets;
    this.incidents = incidents;
    this.images = images;
  }

  @Transactional(readOnly = true)
  public Page page(long taskId, Actor actor) {
    var task = pets.task(taskId, actor, false);
    if (!pets.caseParticipant(taskId, actor)) {
      throw pets.missing();
    }
    boolean owner =
        actor.role() == Role.RESIDENT
            && pets.allowed(
                task, com.community.portal.household.FamilyPermission.Action.CONFIRM, actor);
    return page(
        task,
        scoped(REPORTS + " AND p.task_id = :task ORDER BY p.id", actor)
            .param("task", taskId)
            .query(Report.class)
            .list(),
        (owner || actor.role() == Role.CARER) && eligible(task),
        owner);
  }

  @Transactional(readOnly = true)
  public Page admin(long incident, Actor actor) {
    actor.requireRole(Role.ADMIN);
    long id =
        jdbc.sql(
                "SELECT pet_task_id FROM incident_case WHERE id = :id AND community_id = :community AND source = 'PET'")
            .param("id", incident)
            .param("community", actor.communityId())
            .query(Long.class)
            .optional()
            .orElseThrow(pets::missing);
    return page(
        pets.task(id, actor, false),
        scoped(REPORTS + " AND p.incident_id = :case ORDER BY p.id", actor)
            .param("case", incident)
            .query(Report.class)
            .list(),
        false,
        false);
  }

  private Page page(PetCare.Task task, List<Report> reports, boolean write, boolean owner) {
    var reviews =
        jdbc.sql(
                """
        SELECT r.rating,r.note,a.display_name AS writer,r.written_at FROM pet_review r
          JOIN portal_account a ON a.id = r.writer_id WHERE r.task_id = :task ORDER BY r.id
        """)
            .param("task", task.id())
            .query(Review.class)
            .list();
    return new Page(
        task.id(),
        reports.stream().map(report -> new Thread(report, entries(report.id()))).toList(),
        reviews,
        write,
        owner && task.state() == State.VERIFIED && reviews.isEmpty(),
        task.receiptNote(),
        task.photoKey() != null);
  }

  private List<Entry> entries(long report) {
    return jdbc.sql(
            """
        SELECT r.id,r.kind,a.display_name AS author,r.note,r.recorded_at,r.photo_key IS NOT NULL AS has_photo,
          EXISTS (SELECT 1 FROM pet_case_record next WHERE next.parent_id = r.id) AS reviewed
        FROM pet_case_record r JOIN portal_account a ON a.id = r.author_id
        WHERE r.report_id = :report ORDER BY r.id
        """)
        .param("report", report)
        .query(Entry.class)
        .list();
  }

  @Transactional
  public void evaluate(long id, int rating, String note, Actor actor) {
    var task = pets.task(id, actor, true);
    actor.requireRole(Role.RESIDENT);
    pets.requireCaseAction(task, actor);
    if (task.state() != State.VERIFIED) {
      throw PetCare.conflict("照护验收后可以评价。");
    }
    if (rating < 1 || rating > 5) {
      throw PetCare.conflict("评价分数应为 1 至 5 分。");
    }
    if (jdbc.sql(
                """
        INSERT INTO pet_review (task_id,writer_id,rating,note)
        SELECT :task,:actor,:rating,:note WHERE NOT EXISTS (SELECT 1 FROM pet_review WHERE task_id = :task)
        """)
            .param("task", id)
            .param("actor", actor.accountId())
            .param("rating", rating)
            .param("note", FormText.required(note, "评价", 1000))
            .update()
        != 1) {
      throw PetCare.conflict("任务已有验收评价。");
    }
    pets.event(id, actor, "登记验收后的服务评价。");
  }

  @Transactional
  public void report(long id, Kind kind, String note, MultipartFile attachment, Actor actor) {
    var task = caseAction(id, actor);
    if (kind == null) {
      throw PetCare.conflict("请选择举报或争议。");
    }
    long incident = incidents.reportPet(task.id(), actor);
    long report =
        jdbc.sql(
                """
        INSERT INTO pet_case_report (task_id,incident_id,reporter_id,kind) VALUES (:task,:case,:actor,:kind)
        ON CONFLICT DO NOTHING RETURNING id
        """)
            .param("task", id)
            .param("case", incident)
            .param("actor", actor.accountId())
            .param("kind", kind.name())
            .query(Long.class)
            .optional()
            .orElseThrow(() -> PetCare.conflict("已有同类材料，请从原举报或争议补充。"));
    append(report, EntryKind.REPORT, null, note, attachment, actor);
  }

  @Transactional
  public void submit(
      long taskId,
      long reportId,
      EntryKind kind,
      String note,
      MultipartFile attachment,
      Actor actor) {
    caseAction(taskId, actor);
    var report =
        scoped(REPORTS + " AND p.task_id = :task AND p.id = :id FOR UPDATE OF i", actor)
            .param("task", taskId)
            .param("id", reportId)
            .query(Report.class)
            .optional()
            .orElseThrow(pets::missing);
    if ((kind == EntryKind.EVIDENCE && !report.resolved())
        || (kind == EntryKind.APPEAL && report.resolved() && report.canAppeal())) {
      append(reportId, kind, null, note, attachment, actor);
      return;
    }
    throw PetCare.conflict("当前核查状态无法提交此材料，或本方已提交申诉。");
  }

  @Transactional
  public void reconsider(long incident, long appeal, String note, Actor actor) {
    actor.requireRole(Role.ADMIN);
    long report =
        jdbc.sql(
                """
        SELECT p.id FROM pet_case_record e JOIN pet_case_report p ON p.id = e.report_id
          JOIN incident_case i ON i.id = p.incident_id
        WHERE e.id = :appeal AND e.kind = 'APPEAL' AND i.id = :case AND i.community_id = :community
          AND NOT EXISTS (SELECT 1 FROM pet_case_record r WHERE r.parent_id = e.id)
        FOR UPDATE OF i
        """)
            .param("appeal", appeal)
            .param("case", incident)
            .param("community", actor.communityId())
            .query(Long.class)
            .optional()
            .orElseThrow(pets::missing);
    append(report, EntryKind.REVIEW, appeal, note, null, actor);
  }

  private PetCare.Task caseAction(long taskId, Actor actor) {
    var task = pets.task(taskId, actor, true);
    pets.requireCaseAction(task, actor);
    if (!eligible(task)) {
      throw PetCare.conflict("只有已有双方照护约定的任务可登记举报或争议。");
    }
    return task;
  }

  private boolean eligible(PetCare.Task task) {
    return task.ownerConfirmedAt() != null && task.carerConfirmedAt() != null;
  }

  private void append(
      long report, EntryKind kind, Long parent, String note, MultipartFile image, Actor actor) {
    String text = FormText.required(note, kind.label, 1000);
    var stored = image == null || image.isEmpty() ? null : images.save(image);
    if (jdbc.sql(
                """
        INSERT INTO pet_case_record (report_id,author_id,kind,parent_id,note,photo_key,photo_type)
        VALUES (:report,:actor,:kind,:parent,:note,:key,:type) ON CONFLICT DO NOTHING
        """)
            .param("report", report)
            .param("actor", actor.accountId())
            .param("kind", kind.name())
            .param("parent", parent, Types.BIGINT)
            .param("note", text)
            .param("key", stored == null ? null : stored.key(), Types.OTHER)
            .param("type", stored == null ? null : stored.mediaType(), Types.VARCHAR)
            .update()
        != 1) {
      throw PetCare.conflict("该材料已处理。");
    }
  }

  @Transactional(readOnly = true)
  public PetCare.Attachment attachment(long target, long entry, Actor actor) {
    boolean admin = actor.role() == Role.ADMIN;
    if (!admin && !pets.caseParticipant(target, actor)) {
      throw pets.missing();
    }
    String scope = admin ? "p.incident_id = :id" : "p.task_id = :id";
    var image =
        jdbc.sql(
                """
        SELECT r.photo_key AS key,r.photo_type AS media_type FROM pet_case_record r
          JOIN pet_case_report p ON p.id = r.report_id JOIN incident_case i ON i.id = p.incident_id
        WHERE r.id = :entry AND r.photo_key IS NOT NULL AND i.community_id = :community AND
        """
                    + scope)
            .param("entry", entry)
            .param("community", actor.communityId())
            .param("id", target)
            .query(ImageStorage.StoredPhoto.class)
            .optional()
            .orElseThrow(pets::missing);
    return new PetCare.Attachment(images.read(image.key()), image.mediaType());
  }

  @Transactional(readOnly = true)
  public PetCare.Attachment receipt(long incident, Actor actor) {
    actor.requireRole(Role.ADMIN);
    record Photo(UUID key, String type) {}
    var photo =
        jdbc.sql(
                """
        SELECT t.photo_key AS key,t.photo_type AS type FROM incident_case i JOIN pet_task t ON t.id = i.pet_task_id
        WHERE i.id = :id AND i.community_id = :community AND i.source = 'PET' AND t.photo_key IS NOT NULL
        """)
            .param("id", incident)
            .param("community", actor.communityId())
            .query(Photo.class)
            .optional()
            .orElseThrow(pets::missing);
    return new PetCare.Attachment(images.read(photo.key()), photo.type());
  }

  private JdbcClient.StatementSpec scoped(String sql, Actor actor) {
    return jdbc.sql(sql).param("actor", actor.accountId()).param("community", actor.communityId());
  }
}
