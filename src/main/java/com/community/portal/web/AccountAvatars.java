package com.community.portal.web;

import com.community.portal.identity.Actor;
import com.community.portal.identity.Role;
import com.community.portal.web.ImageStorage.StoredPhoto;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
class AccountAvatars {
  private final JdbcClient jdbc;
  private final ImageStorage images;

  AccountAvatars(JdbcClient jdbc, ImageStorage images) {
    this.jdbc = jdbc;
    this.images = images;
  }

  @Transactional
  public void upload(Actor actor, MultipartFile image) {
    actor.requireRole(Role.RESIDENT);
    var previous = lock(actor);
    var saved = images.saveAvatar(image);
    jdbc.sql(
            """
        INSERT INTO account_avatar_image (account_id, storage_key, media_type) VALUES (:id, :key, :type)
        ON CONFLICT (account_id) DO UPDATE SET storage_key = EXCLUDED.storage_key, media_type = EXCLUDED.media_type
        """)
        .param("id", actor.accountId())
        .param("key", saved.key())
        .param("type", saved.mediaType())
        .update();
    previous.ifPresent(images::removeAfterCommit);
  }

  @Transactional
  public void choose(Actor actor, String preset) {
    var previous = lock(actor);
    jdbc.sql("UPDATE portal_account SET avatar_id = :preset WHERE id = :id")
        .param("id", actor.accountId())
        .param("preset", preset)
        .update();
    jdbc.sql("DELETE FROM account_avatar_image WHERE account_id = :id")
        .param("id", actor.accountId())
        .update();
    previous.ifPresent(images::removeAfterCommit);
  }

  StoredPhoto visible(long accountId, UUID key, Actor actor) {
    return jdbc.sql(
            """
        SELECT av.storage_key AS key, av.media_type FROM account_avatar_image av
        JOIN portal_account a ON a.id = av.account_id AND a.account_status = 'ENABLED'
        WHERE av.account_id = :id AND av.storage_key = :key AND (
          av.account_id = :actor OR (
            :resident
            AND EXISTS (SELECT 1 FROM community_role r WHERE r.account_id = av.account_id
                AND r.community_id = :community AND r.role = 'RESIDENT')
            AND EXISTS (
              SELECT 1 FROM square_post p WHERE p.community_id = :community
                AND p.published_version IS NOT NULL AND p.deleted_at IS NULL AND (
                  p.author_id = av.account_id OR EXISTS (
                    SELECT 1 FROM square_reply r WHERE r.post_id = p.id AND r.author_id = av.account_id
                  )
                )
            )
          )
        )
        """)
        .param("id", accountId)
        .param("key", key)
        .param("actor", actor.accountId())
        .param("resident", actor.role() == Role.RESIDENT)
        .param("community", actor.communityId())
        .query(StoredPhoto.class)
        .optional()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "头像不可查看。"));
  }

  private Optional<UUID> lock(Actor actor) {
    jdbc.sql(
            "SELECT id FROM portal_account WHERE id = :id AND account_status = 'ENABLED' FOR UPDATE")
        .param("id", actor.accountId())
        .query(Long.class)
        .optional()
        .orElseThrow(() -> new AccessDeniedException("当前账号无法保存头像。"));
    return jdbc.sql("SELECT storage_key FROM account_avatar_image WHERE account_id = :id")
        .param("id", actor.accountId())
        .query(UUID.class)
        .optional();
  }
}
