package com.maraberto.realtime.infra;

import com.maraberto.identity.api.EmailDispatchMessage;
import com.maraberto.identity.api.EmailDispatchPort;
import com.maraberto.realtime.infra.mail.SmtpEmailSender;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Despachante direto (sem RabbitMQ) para o perfil mínimo ({@code maraberto.realtime.rabbit.enabled=false}).
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.realtime.rabbit",
        name = "enabled",
        havingValue = "false")
public class DirectEmailDispatcher implements EmailDispatchPort {

    private final SmtpEmailSender smtpEmailSender;

    public DirectEmailDispatcher(SmtpEmailSender smtpEmailSender) {
        this.smtpEmailSender = smtpEmailSender;
    }

    @Override
    public boolean isEnabled() {
        return smtpEmailSender.isEnabled();
    }

    @Override
    public void dispatch(EmailDispatchMessage message) {
        smtpEmailSender.send(message);
    }
}
