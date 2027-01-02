package br.eti.logos.service.licenca.impl;

import br.eti.logos.dto.pagbank.InvoicesListDto;
import br.eti.logos.dto.pagbank.PagBankSubscriptionResponseDto;
import br.eti.logos.entity.landing.Assinatura;
import br.eti.logos.entity.landing.Licenca;
import br.eti.logos.enums.AssinaturaStatusEnum;
import br.eti.logos.enums.LicencaStatusEnum;
import br.eti.logos.repository.*;
import br.eti.logos.service.licenca.AvisoCancelamento;
import br.eti.logos.service.licenca.VigenciaLicenca;
import br.eti.logos.service.pagbank.PagBankService;
import br.eti.logos.service.saga.OnboardingSagaPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Cancelar encerra a renovação; o acesso só cai no fim do período pago. */
class LicencaServiceImplTest {

    private final LicencaRepository licencas = mock(LicencaRepository.class);
    private final AssinaturaRepository assinaturas = mock(AssinaturaRepository.class);
    private final PagBankService pagBank = mock(PagBankService.class);
    private final OnboardingSagaPublisher saga = mock(OnboardingSagaPublisher.class);
    private final AvisoCancelamento aviso = mock(AvisoCancelamento.class);
    private final LicencaServiceImpl service = new LicencaServiceImpl(licencas, assinaturas, mock(IgrejaRepository.class),
            mock(LeadRepository.class), mock(PlanoRepository.class), pagBank, saga,
            new VigenciaLicenca(assinaturas, licencas, mock(PagamentoRepository.class), aviso));

    private final Licenca licenca = Licenca.builder().id(UUID.randomUUID()).igrejaId("IGREJA")
            .status(LicencaStatusEnum.ATIVA).dataExpiracao(OffsetDateTime.now().plusMonths(6)).build();
    private final Assinatura assinatura = Assinatura.builder().id(UUID.randomUUID()).licenca(licenca)
            .pagbankSubscriptionId("SUBS_1").status(AssinaturaStatusEnum.ACTIVE).build();

    @BeforeEach
    void setUp() {
        when(licencas.findById(licenca.getId())).thenReturn(Optional.of(licenca));
        when(licencas.findByIgrejaId("IGREJA")).thenReturn(Optional.of(licenca));
        when(assinaturas.findByLicencaId(licenca.getId())).thenReturn(Optional.of(assinatura));
    }

    @Test
    void cancelarEncerraARenovacaoEMantemOAcesso() {
        service.cancelar(licenca.getId(), "pedido do cliente", true);
        service.cancelar(licenca.getId(), "clique repetido", true);
        verify(pagBank, times(1)).cancelarAssinatura("SUBS_1");
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.ATIVA);
        assertThat(licenca.getMotivoCancelamento()).isEqualTo("pedido do cliente");
        verify(aviso, times(1)).renovacaoCancelada(assinatura, licenca.getDataExpiracao());
        verifyNoInteractions(saga);
    }

    @Test
    void cancelarLiberacaoManualSemAssinaturaBloqueia() {
        when(assinaturas.findByLicencaId(licenca.getId())).thenReturn(Optional.empty());
        service.cancelar(licenca.getId(), "fim da cortesia", true);
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.CANCELADA);
        verify(saga).publicarSuspensao(eq("IGREJA"), any(), any());
    }

    @Test
    void inativarIgrejaCortaNaHoraMesmoComPeriodoPago() {
        service.inativarIgreja("IGREJA", "fraude");
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.CANCELADA);
        verify(saga).publicarSuspensao(eq("IGREJA"), any(), eq("fraude"));
        verifyNoInteractions(aviso);
    }

    @Test
    void fimDoPeriodoDeQuemCancelouBloqueia() {
        assinatura.setStatus(AssinaturaStatusEnum.CANCELED);
        expirou();
        service.verificarLicencasExpiradas();
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.EXPIRADA);
        verify(saga).publicarSuspensao(eq("IGREJA"), any(), any());
        verifyNoInteractions(pagBank);
    }

    @Test
    void quemRenovouNaoEBloqueadoMesmoSemOAviso() {
        expirou();
        var emissao = OffsetDateTime.now().minusHours(3);
        noPagBank("ACTIVE");
        when(pagBank.listarFaturasAdmin("SUBS_1")).thenReturn(InvoicesListDto.builder().invoices(List.of(
                InvoicesListDto.InvoiceDetail.builder().id("I2").status("PAID").createdAt(emissao.toString()).build())).build());
        service.verificarLicencasExpiradas();
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.ATIVA);
        assertThat(licenca.getDataExpiracao()).isEqualTo(emissao.plusYears(1));
        verifyNoInteractions(saga);
    }

    @Test
    void renovacaoRecusadaBloqueia() {
        expirou();
        noPagBank("OVERDUE");
        service.verificarLicencasExpiradas();
        verify(saga).publicarSuspensao(eq("IGREJA"), any(), any());
    }

    @Test
    void pagBankForaDoArNaoBloqueiaNinguem() {
        expirou();
        when(pagBank.buscarAssinaturaPorId("SUBS_1")).thenThrow(new IllegalStateException("fora do ar"));
        service.verificarLicencasExpiradas();
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.ATIVA);
        verifyNoInteractions(saga);
    }

    @Test
    void suspenderEReativarQuemCancelouNaoMexeNoPagBank() {
        assinatura.setStatus(AssinaturaStatusEnum.CANCELED);
        service.suspender(licenca.getId(), "motivo");
        service.reativar(licenca.getId());
        assertThat(licenca.getStatus()).isEqualTo(LicencaStatusEnum.ATIVA);
        assertThat(assinatura.getStatus()).isEqualTo(AssinaturaStatusEnum.CANCELED);
        verifyNoInteractions(pagBank);
    }

    @Test
    void reativarDepoisDoFimDoPeriodoCanceladoPedeNovaLicenca() {
        assinatura.setStatus(AssinaturaStatusEnum.CANCELED);
        expirou();
        assertThatThrownBy(() -> service.reativar(licenca.getId())).isInstanceOf(IllegalStateException.class);
    }

    private void expirou() {
        licenca.setDataExpiracao(OffsetDateTime.now().minusHours(1));
        when(licencas.findExpiradas()).thenReturn(List.of(licenca));
    }

    private void noPagBank(String status) {
        when(pagBank.buscarAssinaturaPorId("SUBS_1"))
                .thenReturn(PagBankSubscriptionResponseDto.builder().id("SUBS_1").status(status).build());
    }
}
