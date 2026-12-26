package br.eti.logos.service.cupom.impl;

import br.eti.logos.core.exception.CupomInvalidoException;
import br.eti.logos.core.util.MoneyUtil;
import br.eti.logos.dto.pagbank.PagBankCouponDto;
import br.eti.logos.dto.request.CupomRequestDto;
import br.eti.logos.dto.request.CupomValidarRequestDto;
import br.eti.logos.dto.response.CupomAplicadoDto;
import br.eti.logos.dto.response.CupomPaginaDto;
import br.eti.logos.dto.response.CupomResponseDto;
import br.eti.logos.enums.CupomDuracaoEnum;
import br.eti.logos.enums.CupomErroEnum;
import br.eti.logos.enums.CupomTipoDescontoEnum;
import br.eti.logos.repository.PlanoRepository;
import br.eti.logos.service.cupom.CupomLimiteService;
import br.eti.logos.service.cupom.CupomService;
import br.eti.logos.service.pagbank.PagBankService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Os cupons vivem somente no PagBank, que aplica o desconto e controla os usos.
 * O código digitado pelo cliente é o reference_id do cupom, sempre em maiúsculas
 * (a busca do PagBank diferencia maiúsculas de minúsculas).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CupomServiceImpl implements CupomService {

    private static final Pattern CODIGO = Pattern.compile("[A-Z0-9_-]{3,30}");
    private static final ZoneId FUSO_PAGBANK = ZoneId.of("America/Sao_Paulo");
    private static final BigDecimal CEM = new BigDecimal("100");
    private static final long CENTESIMOS_DE_CEM_POR_CENTO = 10_000L;
    private static final String ATIVO = "ACTIVE";

    private final PagBankService pagBankService;
    private final PlanoRepository planoRepository;
    private final CupomLimiteService limiteService;

    @Override
    public CupomPaginaDto listar(String codigo, int pagina, int limite) {
        var filtro = codigo == null || codigo.isBlank() ? null : normalizar(codigo);
        var cupons = buscar(filtro, pagina, limite);
        return new CupomPaginaDto(cupons.stream().map(this::toDto).toList(), pagina, cupons.size() == limite);
    }

    @Override
    public CupomResponseDto criar(CupomRequestDto request) {
        var codigo = normalizar(request.getCodigo());
        validar(request);
        // O PagBank aceita reference_id repetido; a unicidade do código é garantida aqui
        if (!buscar(codigo, 0, 1).isEmpty()) {
            throw new IllegalStateException("Já existe um cupom com o código " + codigo);
        }

        var criado = pagBankService.criarCupom(PagBankCouponDto.builder()
                .referenceId(codigo)
                .name(request.getNome().strip())
                .discount(PagBankCouponDto.Discount.builder()
                        .type(request.getTipo().getPagbank())
                        // Centésimos nos dois tipos: ver PagBankCouponDto.Discount.value
                        .value(MoneyUtil.reaisParaCentavos(request.getValor()))
                        .build())
                .duration(PagBankCouponDto.Duration.builder()
                        .type(request.getDuracao().getPagbank())
                        .occurrences(request.getDuracao() == CupomDuracaoEnum.REPETIR ? request.getCiclos() : null)
                        .build())
                .redemptionLimit(request.getLimiteUsos())
                .expAt(request.getValidade() == null || request.getValidade().isBlank() ? null : request.getValidade())
                .build());
        log.info("Cupom {} criado no PagBank: {}", codigo, criado.getId());
        return toDto(criado);
    }

    @Override
    public void ativar(String cupomId) {
        pagBankService.ativarCupom(cupomId);
    }

    @Override
    public void inativar(String cupomId) {
        pagBankService.inativarCupom(cupomId);
    }

    @Override
    public CupomAplicadoDto simular(CupomValidarRequestDto request, String ip) {
        limiteService.consumir(ip);
        var plano = planoRepository.findById(request.getPlanoId())
                .orElseThrow(() -> new IllegalArgumentException("Plano não encontrado"));
        var cupom = buscarUtilizavel(request.getCodigo());

        var tipo = CupomTipoDescontoEnum.dePagbank(cupom.getDiscount().getType());
        long original = MoneyUtil.reaisParaCentavos(plano.getValorAnual());
        long desconto = calcularDesconto(tipo, cupom.getDiscount().getValue(), original);

        return CupomAplicadoDto.builder()
                .codigo(cupom.getReferenceId())
                .tipo(tipo)
                .valor(MoneyUtil.centavosParaReais(cupom.getDiscount().getValue()))
                .duracao(CupomDuracaoEnum.dePagbank(cupom.getDuration().getType()))
                .ciclos(cupom.getDuration().getOccurrences())
                .valorOriginal(plano.getValorAnual())
                .valorDesconto(MoneyUtil.centavosParaReais(desconto))
                .valorFinal(MoneyUtil.centavosParaReais(original - desconto))
                .build();
    }

    @Override
    public String resolverId(String codigo) {
        return codigo == null || codigo.isBlank() ? null : buscarUtilizavel(codigo).getId();
    }

    /** Mesma conta do PagBank: percentual truncado no centavo e desconto limitado ao valor da fatura. */
    private long calcularDesconto(CupomTipoDescontoEnum tipo, int valor, long original) {
        return tipo == CupomTipoDescontoEnum.PERCENTUAL
                ? original * valor / CENTESIMOS_DE_CEM_POR_CENTO
                : Math.min(valor, original);
    }

    private PagBankCouponDto buscarUtilizavel(String codigoDigitado) {
        var codigo = normalizar(codigoDigitado);
        if (!CODIGO.matcher(codigo).matches()) {
            throw new CupomInvalidoException(CupomErroEnum.NAO_ENCONTRADO);
        }
        var cupom = buscar(codigo, 0, 1).stream().findFirst()
                .orElseThrow(() -> new CupomInvalidoException(CupomErroEnum.NAO_ENCONTRADO));
        if (cupom.getExpAt() != null && LocalDate.now(FUSO_PAGBANK).isAfter(LocalDate.parse(cupom.getExpAt()))) {
            throw new CupomInvalidoException(CupomErroEnum.EXPIRADO);
        }
        if (!ATIVO.equals(cupom.getStatus())) {
            throw new CupomInvalidoException(CupomErroEnum.INATIVO);
        }
        // O limite de usos só o PagBank conhece: ele recusa a assinatura com coupon_above_limit
        return cupom;
    }

    private List<PagBankCouponDto> buscar(String codigo, int pagina, int limite) {
        var lista = pagBankService.listarCupons(codigo, pagina, limite);
        return lista == null || lista.getCoupons() == null ? List.of() : lista.getCoupons();
    }

    private void validar(CupomRequestDto request) {
        if (request.getTipo() == CupomTipoDescontoEnum.PERCENTUAL && request.getValor().compareTo(CEM) > 0) {
            throw new IllegalArgumentException("O percentual de desconto não pode passar de 100%");
        }
        if (request.getDuracao() == CupomDuracaoEnum.REPETIR && request.getCiclos() == null) {
            throw new IllegalArgumentException("Informe em quantas anuidades o desconto se aplica");
        }
        if (request.getValidade() != null && !request.getValidade().isBlank()) {
            try {
                // O PagBank recusa a data de hoje
                if (!LocalDate.parse(request.getValidade()).isAfter(LocalDate.now(FUSO_PAGBANK))) {
                    throw new IllegalArgumentException("A validade deve ser posterior a hoje");
                }
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("Validade inválida: use o formato AAAA-MM-DD");
            }
        }
    }

    private String normalizar(String codigo) {
        return codigo.strip().toUpperCase(Locale.ROOT);
    }

    private CupomResponseDto toDto(PagBankCouponDto c) {
        return CupomResponseDto.builder()
                .id(c.getId())
                .codigo(c.getReferenceId())
                .nome(c.getName())
                .tipo(CupomTipoDescontoEnum.dePagbank(c.getDiscount().getType()))
                .valor(MoneyUtil.centavosParaReais(c.getDiscount().getValue()))
                .duracao(CupomDuracaoEnum.dePagbank(c.getDuration().getType()))
                .ciclos(c.getDuration().getOccurrences())
                .limiteUsos(c.getRedemptionLimit())
                .validade(c.getExpAt())
                .ativo(ATIVO.equals(c.getStatus()))
                .emUso(Boolean.TRUE.equals(c.getInUse()))
                .criadoEm(c.getCreatedAt())
                .build();
    }
}
