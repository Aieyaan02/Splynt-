package com.aieyaan.splynt.restock;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/platform/fulfillment/product-matches")
@PreAuthorize("@platformAccess.allowed(authentication)")
public class ProductMatchController {
    private final RestockService restock;
    private final ProductMatches matches;
    private final ProductMatchAssistant assistant;

    public ProductMatchController(RestockService restock, ProductMatches matches, ProductMatchAssistant assistant) {
        this.restock = restock;
        this.matches = matches;
        this.assistant = assistant;
    }

    public record Choice(@Positive long first, @Positive long second, @NotNull Boolean same) {}
    public record Comparison(@Positive long first, @Positive long second) {}

    @GetMapping
    public Map<String, Boolean> settings() {
        return Map.of("suggestionsAvailable", assistant.configured());
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@Valid @RequestBody Choice choice) {
        restock.matchPair(choice.first(), choice.second());
        matches.save(choice.first(), choice.second(), choice.same());
    }

    @PostMapping("/suggest")
    public Map<String, ProductMatchAssistant.Suggestion> suggest(@Valid @RequestBody Comparison comparison) {
        if (!assistant.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        var pair = restock.matchPair(comparison.first(), comparison.second());
        try {
            return Map.of("suggestion", assistant.suggest(pair.get(0), pair.get(1)));
        } catch (org.springframework.web.client.RestClientException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI suggestions are temporarily unavailable.");
        }
    }
}
