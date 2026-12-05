package com.community.portal.careproof;

import com.community.portal.identity.Actor;
import com.community.portal.identity.SecurityConfig;
import com.community.portal.web.ImageStorage;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(SecurityConfig.MOBILE)
public class MobileCareVisitController {
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final CareProofs proofs;
  private final ImageStorage images;
  private final ZoneId zone;
  private final String publicBaseUrl;

  MobileCareVisitController(
      CareProofs proofs,
      ImageStorage images,
      ZoneId zone,
      @Value("${app.public-base-url:}") String publicBaseUrl) {
    this.proofs = proofs;
    this.images = images;
    this.zone = zone;
    this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.strip();
  }

  record SummaryView(
      long taskId,
      String petName,
      String address,
      String windowStart,
      String windowEnd,
      String stateLabel,
      int proofCount,
      String lastVisitedAt,
      boolean hasCode) {}

  record SummaryList(List<SummaryView> tasks) {}

  record CheckpointView(
      long id, long taskId, String token, String addressLabel, boolean active, String scanUrl) {}

  record ProofView(
      long id,
      int seq,
      String visitedAt,
      String carerName,
      BigDecimal latitude,
      BigDecimal longitude,
      Integer accuracy,
      String note,
      String entryHash,
      boolean linked,
      boolean hasPhoto) {}

  record TrailView(
      long taskId,
      String petName,
      String address,
      String windowStart,
      String windowEnd,
      String stateLabel,
      CheckpointView checkpoint,
      List<ProofView> proofs,
      boolean chainValid,
      Integer brokenSeq,
      boolean canCheckIn) {}

  @GetMapping("/care-visits")
  SummaryList residentList(@ModelAttribute("currentActor") Actor actor) {
    return new SummaryList(proofs.residentTasks(actor).stream().map(this::toSummary).toList());
  }

  @GetMapping("/staff/care-visits")
  SummaryList carerList(@ModelAttribute("currentActor") Actor actor) {
    return new SummaryList(proofs.carerTasks(actor).stream().map(this::toSummary).toList());
  }

  @GetMapping({"/care-visits/{taskId}", "/staff/care-visits/{taskId}"})
  TrailView trail(@PathVariable long taskId, @ModelAttribute("currentActor") Actor actor) {
    return toTrail(proofs.trail(taskId, actor));
  }

  @PostMapping("/care-visits/{taskId}/checkpoint")
  TrailView issueCheckpoint(@PathVariable long taskId, @ModelAttribute("currentActor") Actor actor) {
    proofs.issueCheckpoint(taskId, actor);
    return toTrail(proofs.trail(taskId, actor));
  }

  @GetMapping({"/care-visits/{taskId}/code.png", "/staff/care-visits/{taskId}/code.png"})
  ResponseEntity<byte[]> code(
      @PathVariable long taskId, @ModelAttribute("currentActor") Actor actor) {
    var trail = proofs.trail(taskId, actor);
    if (trail.checkpoint() == null || !trail.checkpoint().active()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该任务尚未生成门口核验码。");
    }
    String url = CareVisitController.scanUrl(publicBaseUrl, trail.checkpoint().token());
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .cacheControl(CacheControl.noStore())
        .body(CareVisitController.qrPng(url));
  }

  @PostMapping("/staff/care-visits/{taskId}/check-in")
  TrailView checkIn(
      @PathVariable long taskId,
      @RequestParam(required = false) String token,
      @RequestParam(required = false) String latitude,
      @RequestParam(required = false) String longitude,
      @RequestParam(required = false) String accuracy,
      @RequestParam(required = false) String note,
      @RequestParam(required = false) MultipartFile photo,
      @ModelAttribute("currentActor") Actor actor)
      throws IOException {
    if (token == null || token.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "核验码缺失，请填写或扫描门口核验码。");
    }
    var checkpoint = proofs.checkpoint(token.strip());
    if (checkpoint.taskId() != taskId) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "核验码与照护任务不一致。");
    }
    byte[] bytes = photo == null || photo.isEmpty() ? new byte[0] : photo.getBytes();
    proofs.checkIn(
        token.strip(),
        CareVisitController.decimal(latitude),
        CareVisitController.decimal(longitude),
        CareVisitController.integer(accuracy),
        note,
        bytes,
        actor);
    return toTrail(proofs.trail(taskId, actor));
  }

  @GetMapping({
    "/care-visits/{taskId}/proofs/{proofId}/photo",
    "/staff/care-visits/{taskId}/proofs/{proofId}/photo"
  })
  ResponseEntity<Resource> photo(
      @PathVariable long taskId,
      @PathVariable long proofId,
      @ModelAttribute("currentActor") Actor actor) {
    var stored = proofs.photoKey(taskId, proofId, actor);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(stored.mediaType()))
        .cacheControl(CacheControl.noCache())
        .body(images.read(stored.key()));
  }

  private SummaryView toSummary(CareProofs.Summary row) {
    return new SummaryView(
        row.taskId(),
        row.petName(),
        row.address() == null ? "" : row.address(),
        format(row.windowStart()),
        format(row.windowEnd()),
        row.stateLabel(),
        row.proofCount(),
        format(row.lastVisitedAt()),
        row.hasCode());
  }

  private TrailView toTrail(CareProofs.Trail trail) {
    CheckpointView cp =
        trail.checkpoint() == null
            ? null
            : new CheckpointView(
                trail.checkpoint().id(),
                trail.checkpoint().taskId(),
                trail.checkpoint().token(),
                trail.checkpoint().addressLabel() == null ? "" : trail.checkpoint().addressLabel(),
                trail.checkpoint().active(),
                CareVisitController.scanUrl(publicBaseUrl, trail.checkpoint().token()));
    List<ProofView> list =
        trail.proofs().stream()
            .map(
                p ->
                    new ProofView(
                        p.id(),
                        p.seq(),
                        format(p.visitedAt()),
                        p.carerName(),
                        p.latitude(),
                        p.longitude(),
                        p.accuracy(),
                        p.note() == null ? "" : p.note(),
                        p.entryHash(),
                        p.linked(),
                        p.photoKey() != null))
            .toList();
    return new TrailView(
        trail.taskId(),
        trail.petName(),
        trail.address() == null ? "" : trail.address(),
        format(trail.windowStart()),
        format(trail.windowEnd()),
        trail.stateLabel(),
        cp,
        list,
        trail.chainValid(),
        trail.brokenSeq(),
        trail.canCheckIn());
  }

  private String format(OffsetDateTime value) {
    return value == null ? "" : DATE_TIME.format(value.atZoneSameInstant(zone));
  }
}
