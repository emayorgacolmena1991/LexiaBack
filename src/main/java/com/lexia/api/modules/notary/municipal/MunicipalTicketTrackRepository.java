package com.lexia.api.modules.notary.municipal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MunicipalTicketTrackRepository extends JpaRepository<MunicipalTicketTrack, UUID> {

  Optional<MunicipalTicketTrack> findByRemisionId(UUID remisionId);

  List<MunicipalTicketTrack> findByNotaryTenantIdOrderByUpdatedAtDesc(UUID notaryTenantId);

  @Query(
      """
      select t from MunicipalTicketTrack t
      where t.notaryTenantId = :notaryTenantId
        and t.notifiedAt is null
        and t.nextCheckAt <= :now
        and t.estado not in :terminal
      order by t.nextCheckAt asc
      """)
  List<MunicipalTicketTrack> findDueForSweep(
      @Param("notaryTenantId") UUID notaryTenantId,
      @Param("now") Instant now,
      @Param("terminal") Collection<String> terminal);

  @Query(
      """
      select t.remisionId from MunicipalTicketTrack t
      where t.notaryTenantId = :notaryTenantId
      """)
  List<UUID> listRemisionIdsTracked(@Param("notaryTenantId") UUID notaryTenantId);
}