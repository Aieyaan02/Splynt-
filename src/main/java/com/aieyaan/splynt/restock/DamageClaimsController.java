package com.aieyaan.splynt.restock;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class DamageClaimsController {
    private static final String STORE = "/api/stores/{storeId}/restock/{order}/damage-claims";
    private static final String ADMIN = "/api/platform/fulfillment";
    private final DamageClaims claims;

    public DamageClaimsController(DamageClaims claims) {
        this.claims = claims;
    }

    @GetMapping(STORE)
    @PreAuthorize("@storeAuthorizationService.canManage(authentication, #storeId)")
    public com.aieyaan.splynt.common.PageResult<DamageClaims.Claim> storeClaims(@PathVariable long storeId, @PathVariable String order,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return claims.list(order, storeId, page, size);
    }

    @PostMapping(value = STORE, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@storeAuthorizationService.canManage(authentication, #storeId)")
    public void file(@PathVariable long storeId, @PathVariable String order,
            @RequestParam long productId, @RequestParam BigDecimal quantity, @RequestParam String description,
            @RequestParam("photo") List<MultipartFile> photos) throws IOException {
        claims.file(storeId, order, productId, quantity, description, photos);
    }

    @GetMapping(ADMIN + "/{order}/damage-claims")
    @PreAuthorize("@platformAccess.allowed(authentication)")
    public com.aieyaan.splynt.common.PageResult<DamageClaims.Claim> adminClaims(@PathVariable String order,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return claims.list(order, null, page, size);
    }

    @GetMapping(ADMIN + "/damage-claims/{id}/photo")
    @PreAuthorize("@platformAccess.allowed(authentication)")
    public ResponseEntity<byte[]> photo(@PathVariable String id, @RequestParam(defaultValue = "1") int position) {
        var photo = claims.photo(id, position);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(photo.type()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment")
                .body(photo.bytes());
    }

    public record Review(@NotNull Boolean approve) {}

    @PostMapping(ADMIN + "/damage-claims/{id}/review")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@platformAccess.allowed(authentication)")
    public void review(@PathVariable String id, @Valid @RequestBody Review review) {
        claims.review(id, review.approve());
    }
}
