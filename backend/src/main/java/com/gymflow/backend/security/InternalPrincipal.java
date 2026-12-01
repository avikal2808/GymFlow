package com.gymflow.backend.security;

/** Marker principal for requests authenticated with the internal service API key (n8n). */
public record InternalPrincipal() {

    public static final InternalPrincipal INSTANCE = new InternalPrincipal();
}
