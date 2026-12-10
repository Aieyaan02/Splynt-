package com.aieyaan.splynt.restock;

import com.aieyaan.splynt.restock.RestockService.ReducedItem;
import java.util.List;
import java.math.BigDecimal;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/platform/fulfillment")
@PreAuthorize("@platformAccess.allowed(authentication)")
public class FulfillmentController {
    private final RestockService service;

    public FulfillmentController(RestockService service) {
        this.service = service;
    }

    public record Advance(@NotBlank String status) {}

    public record Quote(@NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal total) {}

    @PostMapping("/{id}/quote")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void quote(@PathVariable String id, @Valid @RequestBody Quote request) {
        service.quote(id, request.total());
    }

    @PutMapping("/{id}/items")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reduceItems(@PathVariable String id,
            @RequestBody @NotEmpty @Size(max = 5000) List<@NotNull @Valid ReducedItem> items) {
        service.reduceForBudget(id, items);
    }

    public record Estimate(@NotNull @jakarta.validation.constraints.Future java.time.OffsetDateTime estimatedArrival) {}

    @PostMapping("/{id}/estimate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void estimate(@PathVariable String id, @Valid @RequestBody Estimate request) {
        service.updateEstimate(id, request.estimatedArrival());
    }

    @GetMapping
    public com.aieyaan.splynt.common.PageResult<RestockService.Order> list(@RequestParam(defaultValue = "0") int page) {
        return service.fulfillment(page);
    }

    @GetMapping("/batch")
    public RestockService.Batch activeBatch(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "0") int itemPage) {
        return service.activeBatch(page, itemPage);
    }

    @PostMapping("/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void startBatch() {
        service.startBatch();
    }

    @PostMapping("/batch/{id}/finish")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void finishBatch(@PathVariable String id) {
        service.finishBatch(id);
    }

    public record Packing(@NotNull Boolean packed) {}

    @PutMapping("/batch/{id}/orders/{orderId}/packing")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pack(@PathVariable String id, @PathVariable String orderId, @Valid @RequestBody Packing request) {
        service.pack(id, orderId, request.packed());
    }

    public record Assignment(@jakarta.validation.constraints.Email @jakarta.validation.constraints.Size(max = 255) String email) {}

    @PutMapping("/batch/{id}/worker")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void assign(@PathVariable String id, @Valid @RequestBody Assignment request) {
        service.assignWorker(id, request.email());
    }

    @GetMapping("/delivery-queue")
    public com.aieyaan.splynt.common.PageResult<RestockService.Order> deliveryQueue(@RequestParam(defaultValue = "0") int page) {
        return service.deliveryQueue(page);
    }

    @PostMapping("/{id}/advance")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void advance(@PathVariable String id, @Valid @RequestBody Advance request) {
        service.advance(id, request.status());
    }
}
