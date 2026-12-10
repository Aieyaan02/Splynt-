package com.aieyaan.splynt.restock;

import java.util.List;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/stores/{storeId}/restock")
@PreAuthorize("@storeAuthorizationService.canManage(authentication, #storeId)")
public class RestockController {
    private final RestockService service;

    public RestockController(RestockService service) {
        this.service = service;
    }

    @GetMapping
    public com.aieyaan.splynt.common.PageResult<RestockService.Order> list(@PathVariable long storeId,
            @RequestParam(defaultValue = "0") int page) {
        return service.list(storeId, page);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RestockService.Order create(@PathVariable long storeId, @Valid @RequestBody RestockService.Draft draft) {
        return service.save(storeId, null, draft);
    }

    @PutMapping("/{id}")
    public RestockService.Order update(@PathVariable long storeId, @PathVariable String id,
            @Valid @RequestBody RestockService.Draft draft) {
        return service.save(storeId, id, draft);
    }

    @PostMapping("/{id}/submit")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void submit(@PathVariable long storeId, @PathVariable String id) {
        service.submit(storeId, id);
    }

    @PostMapping("/{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable long storeId, @PathVariable String id) {
        service.approve(storeId, id);
    }

    @PostMapping("/{id}/receive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void receive(@PathVariable long storeId, @PathVariable String id) {
        service.receive(storeId, id);
    }
}
