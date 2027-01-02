package br.eti.logos.repository;

import br.eti.logos.entity.landing.Pagamento;
import br.eti.logos.enums.PagamentoStatusEnum;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.UUID;

public interface PagamentoRepository extends JpaRepository<Pagamento, UUID> {

    Optional<Pagamento> findByPagbankInvoiceId(String pagbankInvoiceId);

    Page<Pagamento> findAllByAssinaturaLicencaIgrejaId(UUID igrejaId, Pageable pageable);

    /** Trava o registro: dois cliques, ou o aviso do PagBank no meio do estorno, não podem tratar o mesmo pagamento. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Pagamento p WHERE p.id = :id")
    Optional<Pagamento> travarPorId(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Pagamento p WHERE p.pagbankInvoiceId = :invoiceId")
    Optional<Pagamento> travarPorInvoiceId(@Param("invoiceId") String invoiceId);

    Optional<Pagamento> findTopByAssinaturaLicencaIdAndStatusInOrderByDataPagamentoDesc(UUID licencaId, Collection<PagamentoStatusEnum> status);

    Page<Pagamento> findAllByStatusInAndNfNumeroIsNull(Collection<PagamentoStatusEnum> status, Pageable pageable);

    Page<Pagamento> findAllByStatus(PagamentoStatusEnum status, Pageable pageable);

    List<Pagamento> findAllByAssinaturaIdAndStatus(UUID assinaturaId, PagamentoStatusEnum status);

    Optional<Pagamento> findTopByAssinaturaIdAndStatusInOrderByDataPagamentoDesc(UUID assinaturaId, Collection<PagamentoStatusEnum> status);

    @Query("SELECT COALESCE(SUM(p.valor), 0) FROM Pagamento p WHERE p.status = 'PAID' AND p.dataPagamento >= :desde")
    BigDecimal somaReceitaDesde(@Param("desde") OffsetDateTime desde);

    @Query("SELECT COALESCE(SUM(p.valor), 0) FROM Pagamento p WHERE p.status = 'PAID'")
    BigDecimal somaReceitaTotal();

    @Query("""
        SELECT COALESCE(SUM(p.valor), 0) FROM Pagamento p
        WHERE p.status = 'PAID'
        AND p.assinatura.licenca.plano.id = :planoId
    """)
    BigDecimal somaReceitaPorPlano(@Param("planoId") UUID planoId);
}
