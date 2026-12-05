package com.community.portal.careproof;

import com.community.portal.identity.Actor;
import com.community.portal.web.ImageStorage;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Map;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@Controller
class CareVisitController {
  private final CareProofs proofs;
  private final ImageStorage images;
  private final String publicBaseUrl;

  CareVisitController(
      CareProofs proofs, ImageStorage images, @Value("${app.public-base-url:}") String publicBaseUrl) {
    this.proofs = proofs;
    this.images = images;
    this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.strip();
  }

  @GetMapping("/resident/care-visits")
  String residentList(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("tasks", proofs.residentTasks(actor));
    model.addAttribute("base", "/resident/care-visits");
    model.addAttribute("role", "RESIDENT");
    return "careproof/list";
  }

  @GetMapping("/staff/carer/care-visits")
  String carerList(@ModelAttribute("currentActor") Actor actor, Model model) {
    model.addAttribute("tasks", proofs.carerTasks(actor));
    model.addAttribute("base", "/staff/carer/care-visits");
    model.addAttribute("role", "CARER");
    return "careproof/list";
  }

  @GetMapping("/resident/care-visits/{taskId}")
  String residentTrail(
      @PathVariable long taskId, @ModelAttribute("currentActor") Actor actor, Model model) {
    var trail = proofs.trail(taskId, actor);
    model.addAttribute("trail", trail);
    model.addAttribute("base", "/resident/care-visits/" + taskId);
    addScanUrl(trail, model);
    return "careproof/trail";
  }

  @GetMapping("/staff/carer/care-visits/{taskId}")
  String carerTrail(
      @PathVariable long taskId, @ModelAttribute("currentActor") Actor actor, Model model) {
    var trail = proofs.trail(taskId, actor);
    model.addAttribute("trail", trail);
    model.addAttribute("base", "/staff/carer/care-visits/" + taskId);
    addScanUrl(trail, model);
    return "careproof/trail";
  }

  private void addScanUrl(CareProofs.Trail trail, Model model) {
    if (trail.checkpoint() == null) {
      return;
    }
    String url = scanUrl(trail.checkpoint().token());
    model.addAttribute("scanUrl", url);
    model.addAttribute("scanUrlLocalOnly", isLoopback(url));
  }

  /**
   * 核验码以扫码方手机能访问的地址为准。配置了对外地址时优先使用，否则取当前请求的上下文地址。
   */
  private String scanUrl(String token) {
    return scanUrl(publicBaseUrl, token);
  }

  static String scanUrl(String publicBaseUrl, String token) {
    String base =
        publicBaseUrl == null || publicBaseUrl.isEmpty()
            ? ServletUriComponentsBuilder.fromCurrentContextPath().toUriString()
            : publicBaseUrl;
    if (base.endsWith("/")) {
      base = base.substring(0, base.length() - 1);
    }
    return base + "/staff/carer/care-visits/scan/" + token;
  }

  private static boolean isLoopback(String url) {
    return url.contains("//127.0.0.1") || url.contains("//localhost") || url.contains("//[::1]");
  }

  @PostMapping("/resident/care-visits/{taskId}/checkpoint")
  String issue(
      @PathVariable long taskId,
      @ModelAttribute("currentActor") Actor actor) {
    proofs.issueCheckpoint(taskId, actor);
    return "redirect:/resident/care-visits/" + taskId;
  }

  @GetMapping("/staff/carer/care-visits/scan/{token}")
  String scan(@PathVariable String token, @ModelAttribute("currentActor") Actor actor) {
    var checkpoint = proofs.checkpoint(token);
    return "redirect:/staff/carer/care-visits/" + checkpoint.taskId();
  }

  @PostMapping("/staff/carer/care-visits/{taskId}/check-in")
  String checkIn(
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
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "核验码缺失，请重新扫描门口二维码。");
    }
    var checkpoint = proofs.checkpoint(token.strip());
    if (checkpoint.taskId() != taskId) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "核验码与照护任务不一致。");
    }
    byte[] bytes = photo == null || photo.isEmpty() ? new byte[0] : photo.getBytes();
    proofs.checkIn(
        token.strip(),
        decimal(latitude),
        decimal(longitude),
        integer(accuracy),
        note,
        bytes,
        actor);
    return "redirect:/staff/carer/care-visits/" + taskId;
  }

  @GetMapping({
    "/resident/care-visits/{taskId}/code.png",
    "/staff/carer/care-visits/{taskId}/code.png"
  })
  ResponseEntity<byte[]> code(
      @PathVariable long taskId, @ModelAttribute("currentActor") Actor actor) {
    var trail = proofs.trail(taskId, actor);
    if (trail.checkpoint() == null || !trail.checkpoint().active()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该任务尚未生成门口核验码。");
    }
    String url = scanUrl(trail.checkpoint().token());
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .cacheControl(CacheControl.noStore())
        .body(qrPng(url));
  }

  @GetMapping({
    "/resident/care-visits/{taskId}/proofs/{proofId}/photo",
    "/staff/carer/care-visits/{taskId}/proofs/{proofId}/photo"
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

  static BigDecimal decimal(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return new BigDecimal(value.strip());
    } catch (NumberFormatException invalid) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "定位坐标格式不正确。");
    }
  }

  static Integer integer(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      int parsed = Integer.parseInt(value.strip());
      return parsed < 0 ? null : parsed;
    } catch (NumberFormatException invalid) {
      return null;
    }
  }

  static byte[] qrPng(String content) {
    try {
      BitMatrix matrix =
          new QRCodeWriter()
              .encode(
                  content,
                  BarcodeFormat.QR_CODE,
                  320,
                  320,
                  Map.of(EncodeHintType.MARGIN, 2, EncodeHintType.CHARACTER_SET, "UTF-8"));
      BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
      for (int x = 0; x < matrix.getWidth(); x++) {
        for (int y = 0; y < matrix.getHeight(); y++) {
          image.setRGB(x, y, matrix.get(x, y) ? 0x000000 : 0xFFFFFF);
        }
      }
      var out = new ByteArrayOutputStream();
      ImageIO.write(image, "png", out);
      return out.toByteArray();
    } catch (WriterException | IOException failure) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "核验码图像生成失败。", failure);
    }
  }
}
