package com.community.portal.web;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HexFormat;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.WebRequest;

@Component
public class ImageThumbnails {
  private record Preview(byte[] bytes, String mediaType, String etag) {}

  private static final int EDGE = 480;
  private static final int MAX_BYTES = 5 * 1024 * 1024;
  private static final int MAX_PIXELS = 16_000_000;
  private final Map<String, Preview> cache =
      java.util.Collections.synchronizedMap(
          new java.util.LinkedHashMap<>(32, .75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Preview> eldest) {
              return size() > 32;
            }
          });

  public ResponseEntity<Resource> response(Resource original, String type, WebRequest request) {
    String key = original.getDescription();
    var preview = cache.get(key);
    if (preview == null) {
      preview = render(original, type);
      if (preview != null) cache.put(key, preview);
    }
    var policy = CacheControl.noCache().cachePrivate();
    if (preview == null) {
      return ResponseEntity.ok()
          .cacheControl(policy)
          .contentType(MediaType.parseMediaType(type))
          .body(original);
    }
    if (request.checkNotModified(preview.etag)) {
      return ResponseEntity.status(304).cacheControl(policy).eTag(preview.etag).build();
    }
    return ResponseEntity.ok()
        .cacheControl(policy)
        .eTag(preview.etag)
        .contentType(MediaType.parseMediaType(preview.mediaType))
        .body(new ByteArrayResource(preview.bytes));
  }

  private static Preview render(Resource original, String type) {
    try (var stream = original.getInputStream()) {
      byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
      if (bytes.length > MAX_BYTES) return null;
      int orientation = type.equals("image/jpeg") ? orientation(bytes) : 1;
      try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
        var readers = ImageIO.getImageReaders(input);
        if (!readers.hasNext()) return null;
        var reader = readers.next();
        try {
          reader.setInput(input, true, true);
          int w = reader.getWidth(0);
          int h = reader.getHeight(0);
          if (w < 1 || h < 1 || (long) w * h > MAX_PIXELS) return null;
          int largest = Math.max(w, h);
          if (largest <= EDGE) return null;
          int sampling = Math.max(1, largest / (EDGE * 2));
          var param = reader.getDefaultReadParam();
          param.setSourceSubsampling(sampling, sampling, 0, 0);
          var source = reader.read(0, param);
          var scaled =
              scale(
                  source,
                  Math.max(1, w * EDGE / largest),
                  Math.max(1, h * EDGE / largest),
                  orientation);
          var output = new ByteArrayOutputStream();
          boolean alpha = scaled.getColorModel().hasAlpha();
          if (!ImageIO.write(scaled, alpha ? "png" : "jpeg", output)) return null;
          var preview = output.toByteArray();
          if (preview.length >= bytes.length) return null;
          return new Preview(
              preview,
              alpha ? "image/png" : "image/jpeg",
              "\""
                  + HexFormat.of()
                      .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(preview))
                  + "\"");
        } finally {
          reader.dispose();
        }
      }
    } catch (IOException | RuntimeException | java.security.NoSuchAlgorithmException failure) {
      return null;
    }
  }

  private static BufferedImage scale(BufferedImage image, int w, int h, int orientation) {
    int type =
        image.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
    var scaled = new BufferedImage(w, h, type);
    var graphics = scaled.createGraphics();
    try {
      graphics.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      graphics.drawImage(image, 0, 0, w, h, null);
    } finally {
      graphics.dispose();
    }
    if (orientation == 1) return scaled;
    var rotated = new BufferedImage(orientation >= 5 ? h : w, orientation >= 5 ? w : h, type);
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++) {
        int tx =
            switch (orientation) {
              case 2, 3 -> w - x - 1;
              case 5, 8 -> y;
              case 6, 7 -> h - y - 1;
              default -> x;
            };
        int ty =
            switch (orientation) {
              case 3, 4 -> h - y - 1;
              case 5, 6 -> x;
              case 7, 8 -> w - x - 1;
              default -> y;
            };
        rotated.setRGB(tx, ty, scaled.getRGB(x, y));
      }
    }
    return rotated;
  }

  static int orientation(byte[] jpeg) {
    int index = 2;
    try {
      while (index + 4 <= jpeg.length && (jpeg[index] & 255) == 255) {
        int marker = jpeg[index + 1] & 255;
        if (marker == 0xda || marker == 0xd9) break;
        int size = ((jpeg[index + 2] & 255) << 8) | (jpeg[index + 3] & 255);
        if (size < 2 || index + 2 + size > jpeg.length) break;
        int data = index + 4;
        if (marker == 0xe1
            && size >= 16
            && java.util.Arrays.equals(
                jpeg, data, data + 6, new byte[] {'E', 'x', 'i', 'f', 0, 0}, 0, 6)) {
          var tiff = ByteBuffer.wrap(jpeg, data + 6, size - 8).slice();
          tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
          if (tiff.getShort(2) != 42) return 1;
          int directory = tiff.getInt(4);
          int entries = Short.toUnsignedInt(tiff.getShort(directory));
          for (int item = 0; item < entries && item < 512; item++) {
            int tag = directory + 2 + item * 12;
            if (Short.toUnsignedInt(tiff.getShort(tag)) == 0x112
                && tiff.getShort(tag + 2) == 3
                && tiff.getInt(tag + 4) == 1) {
              int value = Short.toUnsignedInt(tiff.getShort(tag + 8));
              return value >= 1 && value <= 8 ? value : 1;
            }
          }
        }
        index += 2 + size;
      }
    } catch (IndexOutOfBoundsException invalidMetadata) {
      return 1;
    }
    return 1;
  }
}
