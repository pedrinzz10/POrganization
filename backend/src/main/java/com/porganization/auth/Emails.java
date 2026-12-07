package com.porganization.auth;

import java.util.Locale;

/** Normalização única de e-mail para cadastro, login e redefinição de senha. */
final class Emails {

    private Emails() {
    }

    // trim + minúsculas sem depender do locale da JVM
    static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
