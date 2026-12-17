package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Mirrors {@code licence_page}: a journal policy page deposited as the licence URL and mapped to a code by an admin.
 * {@code state} is ACTIVE or SUSPENDED; {@code policyText} and {@code policyHash} are the policy as last confirmed
 * (hash null: no baseline yet); {@code lastCheck*} are what the monthly check saw last.
 */
public record LicencePage(String pageKey, String code, String state, String readUrl, @Nullable String selector,
    String policyText, @Nullable String policyHash, @Nullable String note, @Nullable String confirmedBy,
    @Nullable Instant confirmedAt, Instant created, @Nullable Instant lastCheckAt, @Nullable String lastCheckOutcome,
    @Nullable String lastCheckText, @Nullable String lastCheckHash, @Nullable Instant unreachableSince,
    @Nullable Instant suspendedAt) {

  public static final String ACTIVE = "ACTIVE";
  public static final String SUSPENDED = "SUSPENDED";

  public boolean suspended() {
    return SUSPENDED.equals(state);
  }
}
