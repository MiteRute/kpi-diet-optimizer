package com.dietoptimizer.security;

public interface GoogleTokenVerifier {

    GoogleUserClaims verify(String idToken);

    record GoogleUserClaims(String sub, String email) {}
}
