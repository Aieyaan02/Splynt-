package com.aieyaan.splynt.restock;

import java.math.BigDecimal;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.aieyaan.splynt.common.PageResult;

@RestController
@RequestMapping("/api/stores/{storeId}/restock/targets")
@PreAuthorize("@storeAuthorizationService.canManage(authentication, #storeId)")
public class RestockTargetsController {
    private final JdbcTemplate db;

    public RestockTargetsController(JdbcTemplate db) {
        this.db = db;
    }

    public enum Type { CATEGORY, PRODUCT }
    public record Target(Type type, String key, BigDecimal target) {}
    public record Change(@NotNull Type type, @NotBlank @Size(max = 120) String key,
            @DecimalMin("0.000001") @Digits(integer = 8, fraction = 6) BigDecimal target) {}

    @GetMapping
    public PageResult<Target> list(@PathVariable long storeId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        if (page < 0 || page > 100_000 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be non-negative and size must be 1–100.");
        var items = db.query("select rule_type,rule_key,target from restock_targets where store_id=? order by rule_type,rule_key limit ? offset ?",
                (rs, row) -> new Target(Type.valueOf(rs.getString(1)), rs.getString(2), rs.getBigDecimal(3)), storeId, size, page * size);
        long total = db.queryForObject("select count(*) from restock_targets where store_id=?", Long.class, storeId);
        return PageResult.of(items, page, size, total);
    }

    @PutMapping
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void put(@PathVariable long storeId, @Valid @RequestBody Change change) {
        db.queryForList("select id from stores where id=? for update", Long.class, storeId);
        String key = change.key().trim();
        if (change.type() == Type.PRODUCT && change.target() != null) {
            long product;
            try {
                product = Long.parseLong(key);
            } catch (NumberFormatException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a product from this store.");
            }
            if (!Boolean.TRUE.equals(db.queryForObject(
                    "select exists(select 1 from products where store_id=? and id=? and active=true)",
                    Boolean.class, storeId, product))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a product from this store.");
            }
            key = Long.toString(product);
        }
        db.update("delete from restock_targets where store_id=? and rule_type=? and rule_key=?",
                storeId, change.type().name(), key);
        if (change.target() != null) db.update(
                "insert into restock_targets(store_id,rule_type,rule_key,target) values (?,?,?,?)",
                storeId, change.type().name(), key, change.target());
    }
}
