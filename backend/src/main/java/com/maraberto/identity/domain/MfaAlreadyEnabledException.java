package com.maraberto.identity.domain;

/**
 * Lançada quando o operador tenta iniciar uma nova configuração de MFA (TOTP)
 * enquanto o segundo fator já está ativo — impede desativação ou substituição
 * silenciosa sem senha e código TOTP.
 */
public class MfaAlreadyEnabledException extends RuntimeException {

    public MfaAlreadyEnabledException() {
        super("O segundo fator (MFA) já está ativo. Desative-o com sua senha e código atual antes de reconfigurar.");
    }
}
