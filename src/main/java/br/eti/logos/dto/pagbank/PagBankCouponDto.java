package br.eti.logos.dto.pagbank;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PagBankCouponDto {

    private String id;

    @JsonProperty("reference_id")
    private String referenceId;

    private String name;
    private Discount discount;
    private Duration duration;
    private String status;

    @JsonProperty("redemption_limit")
    private Integer redemptionLimit;

    /** YYYY-MM-DD */
    @JsonProperty("exp_at")
    private String expAt;

    @JsonProperty("in_use")
    private Boolean inUse;

    @JsonProperty("created_at")
    private String createdAt;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Discount {
        private String type;
        /**
         * Sempre em centésimos: AMOUNT em centavos e PERCENT com 2 decimais implícitos (10% = 1000).
         * A documentação do PagBank diz "1 a 100" para PERCENT, mas a API cobra 0,10% quando recebe 10
         * e só recusa acima de 10000 (verificado no sandbox em 2026-12-26).
         */
        private Integer value;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Duration {
        private String type;
        private Integer occurrences;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Lista {
        private List<PagBankCouponDto> coupons;
    }
}
