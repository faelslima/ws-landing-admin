package br.eti.logos.service.pagbank;

import br.eti.logos.dto.pagbank.*;

public interface PagBankService {

    // Plans
    PagBankPlanDto criarPlano(PagBankPlanDto planDto);

    PagBankPlanDto consultarPlano(String planId);

    // Coupons
    PagBankCouponDto criarCupom(PagBankCouponDto coupon);

    PagBankCouponDto.Lista listarCupons(String referenceId, int pagina, int limite);

    void ativarCupom(String couponId);

    void inativarCupom(String couponId);

    // Subscriptions (métodos antigos - mantidos para compatibilidade)
    PagBankSubscriptionDto criarAssinatura(PagBankSubscriptionDto subscriptionDto);

    PagBankSubscriptionDto consultarAssinatura(String subscriptionId);

    void cancelarAssinatura(String subscriptionId);

    void suspenderAssinatura(String subscriptionId);

    void reativarAssinatura(String subscriptionId);

    // Subscriptions (novos métodos para AdminPagSeguroApi)
    SubscriptionsListDto listarAssinaturas(
            String searchQuery,
            String status,
            String paymentMethodType,
            String createdAtStart,
            String createdAtEnd,
            String planId,
            String customerId,
            String referenceId,
            Integer offset,
            Integer limit);

    PagBankSubscriptionResponseDto buscarAssinaturaPorId(String subscriptionId);

    PagBankSubscriptionResponseDto suspenderAssinaturaAdmin(String subscriptionId);

    PagBankSubscriptionResponseDto reativarAssinaturaAdmin(String subscriptionId);

    PagBankSubscriptionResponseDto cancelarAssinaturaAdmin(String subscriptionId);

    // Invoices
    InvoicesListDto listarFaturasAdmin(String subscriptionId);

    // Customers
    CustomersListDto listarClientes(String searchQuery, Integer offset, Integer limit);

    CustomersListDto.Customer buscarCliente(String customerId);

    CustomersListDto.Customer atualizarCliente(String customerId, UpdateCustomerRequestDto request);

    void atualizarBillingInfo(String customerId, java.util.List<UpdateBillingInfoRequestDto> billingInfo);

    void retentarFatura(String subscriptionId);

    // Orders
    /** Devolve o valor integral. Lança exceção se o PagBank não confirmar. */
    void estornarFatura(String invoiceId, Integer valorCentavos);

    // Webhooks
    PagBankNotificationPreferencesDto consultarPreferenciasNotificacao();

    void atualizarPreferenciasNotificacao(PagBankNotificationPreferencesDto preferences);
}
