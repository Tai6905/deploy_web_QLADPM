package com.modernshopflow.catalog.api;

import java.util.List;

/**
 * Lightweight autocomplete suggestion response.
 */
public record AutocompleteResponse(List<Suggestion> suggestions) {

    public record Suggestion(
            Long id,
            String name,
            String type) {}
}
