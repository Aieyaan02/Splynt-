package com.aieyaan.splynt.product;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.aieyaan.splynt.product.dto.CreateProductRequest;
import com.aieyaan.splynt.product.dto.ProductResponse;
import com.aieyaan.splynt.product.dto.ProductCatalogPage;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/stores/{storeId}/products")
@PreAuthorize(
        "@storeAuthorizationService.canAccess("
                + "authentication, #storeId)"
)
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @org.springframework.web.bind.annotation.PatchMapping("/{productId}/settings")
    @PreAuthorize("@storeAuthorizationService.canManage(authentication, #storeId)")
    public ProductResponse updateSettings(@PathVariable Long storeId, @PathVariable Long productId,
            @Valid @RequestBody com.aieyaan.splynt.product.dto.UpdateProductSettingsRequest request) {
        return productService.updateSettings(storeId, productId, request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductResponse createProduct(
            @PathVariable Long storeId,
            @Valid @RequestBody CreateProductRequest request) {

        return productService.createProduct(storeId, request);
    }

    @GetMapping
    public com.aieyaan.splynt.common.PageResult<ProductResponse> getActiveProducts(
            @PathVariable Long storeId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int size) {
        return productService.getActiveProducts(storeId, page, size);
    }

    @GetMapping("/catalog")
    public ProductCatalogPage getCatalog(
            @PathVariable Long storeId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int size,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "") String query,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "all") String stock,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "") String category) {
        return productService.getCatalog(storeId, page, size, query, stock, category);
    }

    @GetMapping("/categories")
    public com.aieyaan.splynt.common.PageResult<String> getCategories(@PathVariable Long storeId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int size) {
        return productService.getCategories(storeId, page, size);
    }

    @GetMapping("/attention")
    public com.aieyaan.splynt.common.PageResult<ProductResponse> getAttentionProducts(
            @PathVariable Long storeId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int size) {
        return productService.getAttentionProducts(storeId, page, size);
    }

    @GetMapping("/archived")
    public com.aieyaan.splynt.common.PageResult<ProductResponse> getArchivedProducts(
            @PathVariable Long storeId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int size) {
        return productService.getArchivedProducts(storeId, page, size);
    }

    @GetMapping("/low-stock")
    public com.aieyaan.splynt.common.PageResult<ProductResponse> getLowStockProducts(
            @PathVariable Long storeId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int size) {
        return productService.getLowStockProducts(storeId, page, size);
    }

    @GetMapping("/{productId}")
    public ProductResponse getProductById(
            @PathVariable Long storeId,
            @PathVariable Long productId) {

        return productService.getProductById(
                storeId,
                productId
        );
    }

    @GetMapping("/barcode/{barcode}")
    public ProductResponse getProductByBarcode(
            @PathVariable Long storeId,
            @PathVariable String barcode) {

        return productService.getProductByBarcode(
                storeId,
                barcode
        );
    }

    @DeleteMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveProduct(
            @PathVariable Long storeId,
            @PathVariable Long productId) {

        productService.archiveProduct(
                storeId,
                productId
        );
    }

    @PostMapping("/{productId}/restore")
    public ProductResponse restoreProduct(
            @PathVariable Long storeId,
            @PathVariable Long productId) {

        return productService.restoreProduct(
                storeId,
                productId
        );
    }
}
