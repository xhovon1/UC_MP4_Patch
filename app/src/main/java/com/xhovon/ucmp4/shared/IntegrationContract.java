package com.xhovon.ucmp4.shared;

/** Shared action and guard token for the explicit cross-app foreground-service handoff. */
public final class IntegrationContract {
    public static final String ACTION_QUEUE = "com.xhovon.ucmp4.QUEUE";
    public static final String EXTRA_TOKEN = "ucmp4_internal_token";
    // Prevents accidental third-party starts of the exported service; this is not a cryptographic secret.
    public static final String TOKEN = "ucmp4-android14-uc-15_6_8_1502-7f2d8b91";
    private IntegrationContract() { }
}
