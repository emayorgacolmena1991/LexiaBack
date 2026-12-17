package com.lexia.api.modules.notary;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotaryEscrituraCompartidaRepository
    extends JpaRepository<NotaryEscrituraCompartida, UUID> {

  Optional<NotaryEscrituraCompartida> findByEscrituraId(UUID escrituraId);

  List<NotaryEscrituraCompartida> findByRemisionIdOrderByCompartidaEnDesc(UUID remisionId);
}
