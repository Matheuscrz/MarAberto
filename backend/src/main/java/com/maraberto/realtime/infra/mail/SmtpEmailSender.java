package com.maraberto.realtime.infra.mail;

import com.maraberto.identity.api.EmailDispatchMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Adaptador SMTP via Spring {@link JavaMailSender} (compatível com Brevo, Postfix, SES, etc.).
 *
 * <p>Quando {@code maraberto.mail.enabled=false} ou não há {@link JavaMailSender}
 * configurado, atua em modo no-op sem impedir o boot da aplicação.
 */
@Component
public class SmtpEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailSender.class);

    private final boolean enabled;
    private final String from;
    private final String fromName;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    public SmtpEmailSender(
            @Value("${maraberto.mail.enabled:false}") boolean enabled,
            @Value("${maraberto.mail.from:no-reply@maraberto.dev}") String from,
            @Value("${maraberto.mail.from-name:MarAberto}") String fromName,
            ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.enabled = enabled;
        this.from = from;
        this.fromName = fromName;
        this.mailSenderProvider = mailSenderProvider;
    }

    public boolean isEnabled() {
        return enabled && mailSenderProvider.getIfAvailable() != null;
    }

    public void send(EmailDispatchMessage payload) {
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (!enabled || sender == null) {
            log.debug("Envio de e-mail ignorado (SMTP desabilitado).");
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(formatFromAddress(from, fromName));
        message.setTo(payload.toEmail());
        message.setSubject(payload.subject());
        message.setText(payload.body());
        try {
            sender.send(message);
            log.info("E-mail entregue ao servidor SMTP (eventId={})", payload.eventId());
        } catch (MailException exception) {
            log.warn("Falha ao enviar e-mail via SMTP: {}", exception.getMessage());
            throw exception;
        }
    }

    private static String formatFromAddress(String address, String name) {
        if (name == null || name.isBlank() || address.contains("<")) {
            return address;
        }
        return name.trim() + " <" + address.trim() + ">";
    }
}
