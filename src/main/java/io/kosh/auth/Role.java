package io.kosh.auth;

/**
 * MERCHANT  a marketplace's developer or finance user; sees only their own merchant's data
 * OPS       Kosh operations staff; read-only views across merchants
 * ADMIN     Kosh administrators
 */
public enum Role { MERCHANT, OPS, ADMIN }
