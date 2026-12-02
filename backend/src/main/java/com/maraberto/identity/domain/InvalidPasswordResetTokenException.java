package com.maraberto.identity.domain;

/** Lançada quando o token de redefinição de senha é inválido, expirado ou já foi utilizado. */
public class InvalidPasswordResetTokenException extends RuntimeException {

    public InvalidPasswordResetTokenException() {
        super("Link de redefinição de senha inválido ou expirado.");
    }
}
