package com.aieyaan.splynt.restock;

import java.util.List;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class DeliveryInvoiceController {
    private final DeliveryInvoices invoices;

    public DeliveryInvoiceController(DeliveryInvoices invoices) {
        this.invoices = invoices;
    }

    @PostMapping("/api/platform/fulfillment/{id}/invoice")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@platformAccess.allowed(authentication)")
    public void issue(@PathVariable String id, @RequestBody @Valid DeliveryInvoices.Issue request) {
        invoices.issue(id, request);
    }

    @GetMapping("/api/platform/fulfillment/{id}/invoice")
    @PreAuthorize("@platformAccess.allowed(authentication)")
    public ResponseEntity<com.aieyaan.splynt.common.PageResult<DeliveryInvoices.Invoice>> forOrder(@PathVariable String id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invoices.forOrder(id, page, size));
    }

    @PostMapping("/api/platform/fulfillment/{id}/invoice/check")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@platformAccess.allowed(authentication)")
    public void recordCheck(@PathVariable String id, @RequestBody @Valid DeliveryInvoices.Check check) {
        invoices.recordCheck(id, check);
    }

    @PostMapping("/api/platform/fulfillment/{id}/invoice/check/clear")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@platformAccess.allowed(authentication)")
    public void clearCheck(@PathVariable String id) {
        invoices.clearCheck(id);
    }

    @GetMapping("/api/stores/{storeId}/restock/invoices")
    @PreAuthorize("@storeAuthorizationService.canManage(authentication, #storeId)")
    public ResponseEntity<com.aieyaan.splynt.common.PageResult<DeliveryInvoices.Invoice>> recent(@PathVariable long storeId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invoices.recent(storeId, page, size));
    }
}
