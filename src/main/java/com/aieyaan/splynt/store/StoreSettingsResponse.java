package com.aieyaan.splynt.store;
import com.aieyaan.splynt.tenant.Store;

public record StoreSettingsResponse(Long id, long version, String name,
        String addressLine1, String addressLine2, String city, String state, String postalCode,
        String countryCode, String timezone, String currencyCode) {
    static StoreSettingsResponse from(Store store, boolean includeStreetAddress) {
        return new StoreSettingsResponse(store.getId(), store.getVersion(), store.getName(),
                includeStreetAddress ? store.getAddressLine1() : null,
                includeStreetAddress ? store.getAddressLine2() : null, store.getCity(), store.getState(),
                includeStreetAddress ? store.getPostalCode() : null,
                store.getCountryCode(), store.getTimezone(), store.getCurrencyCode());
    }
}
