package br.eti.logos.feign;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@FeignClient(name = "pagbank-orders", url = "${pagbank.orders.url}")
public interface PagBankOrdersFeign {

    @GetMapping("/orders/{orderId}")
    ResponseEntity<String> consultarOrder(
            @RequestHeader("Authorization") String token,
            @PathVariable("orderId") String orderId);

    @PostMapping("/public-keys")
    ResponseEntity<String> gerarPublicKey(
            @RequestHeader("Authorization") String token,
            @RequestBody String body);
}
