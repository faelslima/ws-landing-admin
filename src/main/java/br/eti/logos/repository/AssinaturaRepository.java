package br.eti.logos.repository;

import br.eti.logos.entity.landing.Assinatura;
import br.eti.logos.enums.AssinaturaStatusEnum;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AssinaturaRepository extends JpaRepository<Assinatura, UUID> {

    @EntityGraph(attributePaths = {"licenca", "licenca.plano"})
    Optional<Assinatura> findByPagbankSubscriptionId(String pagbankSubscriptionId);

    /** Trava o registro: webhook e conferência agendada não podem liberar a mesma igreja duas vezes. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Assinatura a WHERE a.pagbankSubscriptionId = :subscriptionId")
    Optional<Assinatura> travarPorSubscriptionId(@Param("subscriptionId") String subscriptionId);

    @Query("SELECT a.pagbankSubscriptionId FROM Assinatura a WHERE a.status = :status AND a.criadoEm >= :desde "
            + "AND a.pagbankSubscriptionId IS NOT NULL ORDER BY a.criadoEm")
    List<String> findSubscriptionIdsPorStatusDesde(@Param("status") AssinaturaStatusEnum status,
                                                   @Param("desde") OffsetDateTime desde);

    Optional<Assinatura> findByLicencaId(UUID licencaId);

    @EntityGraph(attributePaths = {"licenca", "licenca.plano"})
    Page<Assinatura> findAllByStatus(AssinaturaStatusEnum status, Pageable pageable);

    @EntityGraph(attributePaths = {"licenca", "licenca.plano"})
    Page<Assinatura> findAll(Pageable pageable);

    Long countByStatus(AssinaturaStatusEnum status);
}
