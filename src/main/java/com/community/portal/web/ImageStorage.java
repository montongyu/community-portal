package com.community.portal.web;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Component
public class ImageStorage {
  private static final Logger LOG = LoggerFactory.getLogger(ImageStorage.class);
  private static final long MAX_BYTES = 5 * 1024 * 1024;
  private static final long MAX_PIXELS = 16_000_000;

  private final Path root;

  ImageStorage(@Value("${app.upload-dir}") String root) {
    this.root = Path.of(root).toAbsolutePath().normalize();
  }

  public record StoredPhoto(UUID key, String mediaType) {}

  public StoredPhoto save(MultipartFile photo) {
    return savePart(photo, false);
  }

  public StoredPhoto savePostPhoto(MultipartFile photo) {
    return savePart(photo, true, "请选择可读取的 JPG、PNG 或 WebP 图片（单张最大 5 MB）。");
  }

  StoredPhoto saveAvatar(MultipartFile photo) {
    return savePart(photo, true);
  }

  private StoredPhoto savePart(MultipartFile photo, boolean allowWebp) {
    return savePart(photo, allowWebp, null);
  }

  private StoredPhoto savePart(MultipartFile photo, boolean allowWebp, String customMessage) {
    if (photo == null || photo.isEmpty() || photo.getSize() > MAX_BYTES) {
      throw invalidPhoto(allowWebp, customMessage);
    }
    byte[] bytes;
    try {
      bytes = photo.getBytes();
    } catch (IOException failure) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取照片，请重新选择。", failure);
    }
    return save(bytes, allowWebp, customMessage);
  }

  public StoredPhoto save(byte[] bytes) {
    return save(bytes, false, null);
  }

  private StoredPhoto save(byte[] bytes, boolean allowWebp, String customMessage) {
    if (bytes.length == 0 || bytes.length > MAX_BYTES) {
      throw invalidPhoto(allowWebp, customMessage);
    }
    String mediaType = imageType(bytes, allowWebp, customMessage);
    UUID key = UUID.randomUUID();
    Path destination = root.resolve(key.toString());

    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            if (status == STATUS_ROLLED_BACK) {
              try {
                Files.deleteIfExists(destination);
              } catch (IOException failure) {
                LOG.warn("Unable to clean up rolled-back image attachment", failure);
              }
            }
          }
        });
    try {
      Files.createDirectories(root);
      Files.write(destination, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    } catch (IOException failure) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "照片保存失败，请稍后重试。", failure);
    }
    return new StoredPhoto(key, mediaType);
  }

  public Resource read(UUID key) {
    var resource = new FileSystemResource(root.resolve(key.toString()));
    if (!resource.isReadable()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "照片文件不可用。");
    }
    return resource;
  }

  public void removeAfterCommit(UUID key) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {
              Files.deleteIfExists(root.resolve(key.toString()));
            } catch (IOException failure) {
              LOG.warn("Unable to clean up unused image", failure);
            }
          }
        });
  }

  private String imageType(byte[] bytes, boolean allowWebp, String customMessage) {
    try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
      var readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) {
        throw invalidPhoto(allowWebp, customMessage);
      }
      var reader = readers.next();
      try {
        String type =
            switch (reader.getFormatName().toLowerCase(Locale.ROOT)) {
              case "jpeg" -> "image/jpeg";
              case "png" -> "image/png";
              case "webp" -> {
                if (!allowWebp) throw invalidPhoto(false, customMessage);
                yield "image/webp";
              }
              default -> throw invalidPhoto(allowWebp, customMessage);
            };
        reader.setInput(input);
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请上传不超过 1600 万像素的照片。");
        }
        var decoding = reader.getDefaultReadParam();
        decoding.setSourceSubsampling(2, 2, 0, 0);
        reader.read(0, decoding);
        return type;
      } finally {
        reader.dispose();
      }
    } catch (IOException invalidImage) {
      throw invalidPhoto(allowWebp, customMessage);
    }
  }

  private ResponseStatusException invalidPhoto(boolean allowWebp, String customMessage) {
    String fallback =
        allowWebp ? "请选择可读取的 JPEG、PNG 或 WebP 头像（最大 5 MB）。" : "请选择可读取的 JPG 或 PNG 照片（最大 5 MB）。";
    return new ResponseStatusException(
        HttpStatus.BAD_REQUEST, customMessage != null ? customMessage : fallback);
  }
}
