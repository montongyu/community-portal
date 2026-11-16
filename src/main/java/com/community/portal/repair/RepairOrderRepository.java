package com.community.portal.repair;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface RepairOrderRepository extends JpaRepository<RepairOrder, Long> {
  Optional<RepairOrder> findByIdAndCommunityId(long id, long communityId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from RepairOrder r where r.id = :id and r.communityId = :communityId")
  Optional<RepairOrder> lockInCommunity(
      @Param("id") long id, @Param("communityId") long communityId);
}
